package com.lavanya.migration.writer;

import com.lavanya.migration.model.ExtractionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.GZIPOutputStream;

public class CSVWriter {

    private static final Logger log = LoggerFactory.getLogger(CSVWriter.class);
    private static final int IO_BUFFER_SIZE = 64 * 1024;
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    /**
     * Writes ResultSet to a plain UTF-8 RFC 4180 CSV file at output/<tableName>.csv.
     */
    public static long write(ResultSet rs, String tableName) throws SQLException, IOException {
        Path outputDir = Paths.get("output");
        Files.createDirectories(outputDir);
        return write(rs, outputDir.resolve(tableName + ".csv"));
    }

    /**
     * Writes ResultSet to a plain UTF-8 RFC 4180 CSV file at the target path.
     */
    public static long write(ResultSet rs, Path targetFile) throws SQLException, IOException {
        if (targetFile.getParent() != null) {
            Files.createDirectories(targetFile.getParent());
        }

        ResultSetMetaData metaData = rs.getMetaData();
        int columnCount = metaData.getColumnCount();
        long rowCount = 0;

        try (BufferedWriter writer = Files.newBufferedWriter(targetFile, StandardCharsets.UTF_8)) {
            writeHeader(writer, metaData, columnCount);
            while (rs.next()) {
                writeRow(writer, rs, columnCount);
                rowCount++;
            }
        }

        log.info("CSV generated: {} ({} rows)", targetFile, rowCount);
        return rowCount;
    }

    /**
     * Streams ResultSet directly into one or more GZIP-compressed RFC 4180 CSV chunk files
     * without writing uncompressed CSV files to disk. Splits files once compressed output exceeds
     * maxChunkBytes (100-250 MB is optimal for Snowflake parallel COPY INTO).
     */
    public static ExtractionResult writeChunkedGzip(ResultSet rs,
                                                    Path outputDir,
                                                    String tableName,
                                                    long maxChunkBytes,
                                                    String watermarkColumn) throws SQLException, IOException {
        Files.createDirectories(outputDir);
        ResultSetMetaData metaData = rs.getMetaData();
        int columnCount = metaData.getColumnCount();

        int watermarkColIndex = findColumnIndex(metaData, watermarkColumn);

        List<Path> generatedFiles = new ArrayList<>();
        long totalRows = 0;
        long totalCompressedBytes = 0;
        String maxWatermark = null;
        int partIndex = 1;

        ChunkWriter currentChunk = openChunk(outputDir, tableName, partIndex, metaData, columnCount);
        try {
            while (rs.next()) {
                writeRow(currentChunk.writer, rs, columnCount);
                totalRows++;

                if (watermarkColIndex > 0) {
                    Object wmVal = rs.getObject(watermarkColIndex);
                    if (wmVal != null) {
                        maxWatermark = wmVal.toString();
                    }
                }

                // Periodically flush writer and check compressed byte count to roll over to a new chunk
                if ((totalRows & 0x3FF) == 0 && maxChunkBytes > 0) {
                    currentChunk.writer.flush();
                    if (currentChunk.countingOut.getBytesWritten() >= maxChunkBytes) {
                        currentChunk.close();
                        generatedFiles.add(currentChunk.filePath);
                        totalCompressedBytes += Files.size(currentChunk.filePath);

                        partIndex++;
                        currentChunk = openChunk(outputDir, tableName, partIndex, metaData, columnCount);
                    }
                }
            }
        } finally {
            if (!currentChunk.closed) {
                currentChunk.close();
                generatedFiles.add(currentChunk.filePath);
                totalCompressedBytes += Files.size(currentChunk.filePath);
            }
        }

        // If only a single chunk was created, rename <table>_part_001.csv.gz -> <table>.csv.gz for clean naming
        if (generatedFiles.size() == 1) {
            Path singlePart = generatedFiles.get(0);
            Path canonical = outputDir.resolve(tableName + ".csv.gz");
            Files.move(singlePart, canonical, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            generatedFiles.set(0, canonical);
        }

        log.info("Streamed {} rows for '{}' into {} GZIP file(s) ({} bytes compressed)",
                totalRows, tableName, generatedFiles.size(), totalCompressedBytes);

        return new ExtractionResult(tableName, totalRows, totalCompressedBytes, generatedFiles, maxWatermark, null);
    }

    /**
     * Escapes a single field value according to RFC 4180 CSV rules.
     */
    public static String escapeCsvValue(Object value) {
        if (value == null) {
            return "";
        }
        String str;
        if (value instanceof byte[] bytes) {
            str = HEX_FORMAT.formatHex(bytes);
        } else {
            str = value.toString();
        }

        boolean needsQuotes = false;
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            if (c == ',' || c == '"' || c == '\n' || c == '\r') {
                needsQuotes = true;
                break;
            }
        }

        if (!needsQuotes) {
            return str;
        }

        return "\"" + str.replace("\"", "\"\"") + "\"";
    }

    private static void writeHeader(BufferedWriter writer,
                                    ResultSetMetaData metaData,
                                    int columnCount) throws SQLException, IOException {
        for (int i = 1; i <= columnCount; i++) {
            writer.write(escapeCsvValue(metaData.getColumnLabel(i)));
            if (i < columnCount) {
                writer.write(',');
            }
        }
        writer.write('\n');
    }

    private static void writeRow(BufferedWriter writer,
                                 ResultSet rs,
                                 int columnCount) throws SQLException, IOException {
        for (int i = 1; i <= columnCount; i++) {
            Object value = rs.getObject(i);
            writer.write(escapeCsvValue(value));
            if (i < columnCount) {
                writer.write(',');
            }
        }
        writer.write('\n');
    }

    private static int findColumnIndex(ResultSetMetaData metaData, String columnName) throws SQLException {
        if (columnName == null || columnName.isBlank()) {
            return -1;
        }
        int count = metaData.getColumnCount();
        for (int i = 1; i <= count; i++) {
            if (columnName.equalsIgnoreCase(metaData.getColumnLabel(i))
                    || columnName.equalsIgnoreCase(metaData.getColumnName(i))) {
                return i;
            }
        }
        return -1;
    }

    private static ChunkWriter openChunk(Path outputDir,
                                         String tableName,
                                         int partIndex,
                                         ResultSetMetaData metaData,
                                         int columnCount) throws IOException, SQLException {
        String fileName = String.format("%s_part_%03d.csv.gz", tableName, partIndex);
        Path filePath = outputDir.resolve(fileName);
        CountingOutputStream countingOut = new CountingOutputStream(
                new BufferedOutputStream(Files.newOutputStream(filePath), IO_BUFFER_SIZE));
        GZIPOutputStream gzipOut = new GZIPOutputStream(countingOut, IO_BUFFER_SIZE, true);
        BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(gzipOut, StandardCharsets.UTF_8), IO_BUFFER_SIZE);

        writeHeader(writer, metaData, columnCount);
        return new ChunkWriter(filePath, countingOut, writer);
    }

    private static final class ChunkWriter {
        final Path filePath;
        final CountingOutputStream countingOut;
        final BufferedWriter writer;
        boolean closed = false;

        ChunkWriter(Path filePath, CountingOutputStream countingOut, BufferedWriter writer) {
            this.filePath = filePath;
            this.countingOut = countingOut;
            this.writer = writer;
        }

        void close() throws IOException {
            if (!closed) {
                closed = true;
                writer.close();
            }
        }
    }

    private static final class CountingOutputStream extends OutputStream {
        private final OutputStream delegate;
        private long bytesWritten = 0;

        CountingOutputStream(OutputStream delegate) {
            this.delegate = delegate;
        }

        @Override
        public void write(int b) throws IOException {
            delegate.write(b);
            bytesWritten++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            delegate.write(b, off, len);
            bytesWritten += len;
        }

        @Override
        public void flush() throws IOException {
            delegate.flush();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }

        long getBytesWritten() {
            return bytesWritten;
        }
    }
}