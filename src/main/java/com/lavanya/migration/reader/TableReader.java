package com.lavanya.migration.reader;

import com.lavanya.migration.compressor.GzipCompressor;
import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.ExtractionResult;
import com.lavanya.migration.model.TableMetadata;
import com.lavanya.migration.translator.DDLTranslator;
import com.lavanya.migration.writer.CSVWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class TableReader {

    private static final Logger log = LoggerFactory.getLogger(TableReader.class);

    /**
     * Backward-compatible entry point extracting all dbo tables to CSV.
     */
    public static void readTables(Connection connection) throws SQLException, IOException {
        MigrationConfig config = MigrationConfig.fromConfigLoader();
        List<TableMetadata> tables = DDLTranslator.discoverTables(connection, config);
        for (TableMetadata table : tables) {
            extractFullTable(connection, table, config);
        }
    }

    /**
     * Extracts all rows of a single table (full historical load).
     */
    public static ExtractionResult extractFullTable(Connection connection,
                                                    TableMetadata table,
                                                    MigrationConfig config) throws SQLException, IOException {
        String qualifiedTable = qualifyTableName(table.schemaName(), table.tableName());
        String sql = "SELECT * FROM " + qualifiedTable;
        log.info("Extracting full table: {}", qualifiedTable);

        try (Statement stmt = connection.createStatement(
                ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
            stmt.setFetchSize(config.getFetchSize());
            try (ResultSet rs = stmt.executeQuery(sql)) {
                return writeResultSet(rs, table.tableName(), config, null);
            }
        }
    }

    /**
     * Extracts incremental rows where watermarkColumn > lastWatermark (or all rows if lastWatermark is null).
     */
    public static ExtractionResult extractIncrementalTable(Connection connection,
                                                           TableMetadata table,
                                                           MigrationConfig config,
                                                           String watermarkColumn,
                                                           String lastWatermark) throws SQLException, IOException {
        if (watermarkColumn == null || watermarkColumn.isBlank()) {
            throw new IllegalArgumentException(
                    "No watermark column configured for table '" + table.tableName()
                            + "'. Set 'migration.watermark." + table.tableName()
                            + "' or 'migration.watermark-column'.");
        }

        String qualifiedTable = qualifyTableName(table.schemaName(), table.tableName());
        String quotedCol = DDLTranslator.quoteIdentifierIfNeeded(watermarkColumn);

        String sql;
        boolean hasPriorWatermark = lastWatermark != null && !lastWatermark.isBlank();
        if (hasPriorWatermark) {
            sql = "SELECT * FROM " + qualifiedTable
                    + " WHERE " + quotedCol + " > ?"
                    + " ORDER BY " + quotedCol + " ASC";
            log.info("Extracting incremental rows for {} where {} > '{}'",
                    qualifiedTable, watermarkColumn, lastWatermark);
        } else {
            sql = "SELECT * FROM " + qualifiedTable + " ORDER BY " + quotedCol + " ASC";
            log.info("No prior watermark for {}; performing initial watermark load ordered by {}",
                    qualifiedTable, watermarkColumn);
        }

        try (PreparedStatement ps = connection.prepareStatement(
                sql, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
            ps.setFetchSize(config.getFetchSize());
            if (hasPriorWatermark) {
                ps.setObject(1, parseWatermarkParam(lastWatermark));
            }
            try (ResultSet rs = ps.executeQuery()) {
                return writeResultSet(rs, table.tableName(), config, watermarkColumn);
            }
        }
    }

    /**
     * Counts total rows in the source table for reconciliation validation.
     */
    public static long countSourceRows(Connection connection, TableMetadata table) throws SQLException {
        String sql = "SELECT COUNT(*) FROM " + qualifyTableName(table.schemaName(), table.tableName());
        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    public static String qualifyTableName(String schemaName, String tableName) {
        String quotedTable = DDLTranslator.quoteIdentifierIfNeeded(tableName);
        if (schemaName == null || schemaName.isBlank()) {
            return quotedTable;
        }
        return DDLTranslator.quoteIdentifierIfNeeded(schemaName) + "." + quotedTable;
    }

    private static ExtractionResult writeResultSet(ResultSet rs,
                                                   String tableName,
                                                   MigrationConfig config,
                                                   String watermarkColumn) throws SQLException, IOException {
        if (config.isStreamGzip()) {
            return CSVWriter.writeChunkedGzip(
                    rs,
                    config.getOutputDir(),
                    tableName,
                    config.getChunkSizeBytes(),
                    watermarkColumn);
        } else {
            Path csvPath = config.getOutputDir().resolve(tableName + ".csv");
            long rows = CSVWriter.write(rs, csvPath);
            Path gzPath = GzipCompressor.compressFile(csvPath);
            List<Path> files = new ArrayList<>();
            files.add(gzPath);
            return new ExtractionResult(tableName, rows, Files.size(gzPath), files);
        }
    }

    private static Object parseWatermarkParam(String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ignored) {
            // Fall through for ISO timestamps / strings
            return raw.trim();
        }
    }
}