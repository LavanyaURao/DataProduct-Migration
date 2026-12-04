package com.lavanya.migration.compressor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

public class GzipCompressor {

    private static final Logger log = LoggerFactory.getLogger(GzipCompressor.class);
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final String DEFAULT_OUTPUT_FOLDER = "output";

    public static List<Path> compressAllCsvFiles() throws IOException {
        return compressAllCsvFiles(Paths.get(DEFAULT_OUTPUT_FOLDER));
    }

    public static List<Path> compressAllCsvFiles(Path outputDir) throws IOException {
        List<Path> compressedFiles = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(outputDir)) {
            List<Path> csvFiles = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".csv"))
                    .toList();

            for (Path csvFile : csvFiles) {
                compressedFiles.add(compressFile(csvFile));
            }
        }
        return compressedFiles;
    }

    public static Path compressFile(Path csvFile) throws IOException {
        Path gzipFile = Paths.get(csvFile.toString() + ".gz");

        try (InputStream fis = Files.newInputStream(csvFile);
             OutputStream fos = Files.newOutputStream(gzipFile);
             GZIPOutputStream gzipOut = new GZIPOutputStream(fos, BUFFER_SIZE)) {

            byte[] buffer = new byte[BUFFER_SIZE];
            int length;
            while ((length = fis.read(buffer)) > 0) {
                gzipOut.write(buffer, 0, length);
            }
        }

        log.info("Compressed {} -> {} ({} bytes)",
                csvFile.getFileName(), gzipFile.getFileName(), Files.size(gzipFile));
        return gzipFile;
    }
}