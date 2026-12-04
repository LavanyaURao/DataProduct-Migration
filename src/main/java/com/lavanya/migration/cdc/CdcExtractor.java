package com.lavanya.migration.cdc;

import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.ExtractionResult;
import com.lavanya.migration.model.TableMetadata;
import com.lavanya.migration.translator.DDLTranslator;
import com.lavanya.migration.writer.CSVWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.stream.Collectors;

/**
 * Extracts incremental changes from SQL Server using native Change Data Capture (CDC)
 * or SQL Server Change Tracking, emitting a synthetic __CDC_OPERATION column ('I', 'U', 'D')
 * so Snowflake can apply INSERT, UPDATE, and DELETE operations via MERGE INTO.
 */
public class CdcExtractor {

    private static final Logger log = LoggerFactory.getLogger(CdcExtractor.class);
    private static final HexFormat HEX = HexFormat.of();

    public static final String CDC_OPERATION_COLUMN = "__CDC_OPERATION";

    public static ExtractionResult extractNativeCdc(Connection connection,
                                                    TableMetadata table,
                                                    MigrationConfig config,
                                                    byte[] lastProcessedLsn) throws SQLException, IOException {
        String schema = (table.schemaName() == null || table.schemaName().isBlank())
                ? "dbo" : table.schemaName();
        String captureInstance = schema + "_" + table.tableName();

        byte[] maxLsn = queryMaxLsn(connection);
        if (maxLsn == null) {
            log.info("No CDC LSN available yet in SQL Server for table '{}'", table.tableName());
            return new ExtractionResult(table.tableName(), 0, 0, java.util.List.of(), null, lastProcessedLsn);
        }

        byte[] fromLsn;
        if (lastProcessedLsn != null && lastProcessedLsn.length > 0) {
            fromLsn = queryNextLsn(connection, lastProcessedLsn);
        } else {
            fromLsn = queryMinLsn(connection, captureInstance);
        }

        if (fromLsn == null || compareLsn(fromLsn, maxLsn) > 0) {
            log.info("No new CDC changes for '{}' since LSN 0x{}",
                    table.tableName(), lastProcessedLsn == null ? "NONE" : HEX.formatHex(lastProcessedLsn));
            return new ExtractionResult(table.tableName(), 0, 0, java.util.List.of(), null, maxLsn);
        }

        String sql = buildNativeCdcQuery(captureInstance, table);
        log.info("Extracting SQL Server native CDC for '{}' from LSN 0x{} to 0x{}",
                table.tableName(), HEX.formatHex(fromLsn), HEX.formatHex(maxLsn));

        try (PreparedStatement ps = connection.prepareStatement(
                sql, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
            ps.setFetchSize(config.getFetchSize());
            ps.setBytes(1, fromLsn);
            ps.setBytes(2, maxLsn);

            try (ResultSet rs = ps.executeQuery()) {
                ExtractionResult raw = CSVWriter.writeChunkedGzip(
                        rs,
                        config.getOutputDir(),
                        table.tableName() + "_cdc",
                        config.getChunkSizeBytes(),
                        null);
                return new ExtractionResult(
                        table.tableName(),
                        raw.rowCount(),
                        raw.totalBytes(),
                        raw.generatedFiles(),
                        HEX.formatHex(maxLsn),
                        maxLsn);
            }
        }
    }

    /**
     * Builds the SQL Server CDC query projecting all table columns plus a normalized __CDC_OPERATION ('I', 'U', 'D').
     * SQL Server __$operation codes: 1 = DELETE, 2 = INSERT, 4 = UPDATE (after image).
     */
    public static String buildNativeCdcQuery(String captureInstance, TableMetadata table) {
        String cols = table.columnNames().stream()
                .map(DDLTranslator::quoteIdentifierIfNeeded)
                .collect(Collectors.joining(", "));

        return "SELECT " + cols + ", "
                + "CASE __$operation "
                + "WHEN 1 THEN 'D' "
                + "WHEN 2 THEN 'I' "
                + "WHEN 4 THEN 'U' "
                + "END AS " + CDC_OPERATION_COLUMN + " "
                + "FROM cdc.fn_cdc_get_net_changes_" + captureInstance + "(?, ?, 'all') "
                + "WHERE __$operation IN (1, 2, 4)";
    }

    /**
     * Builds a SQL Server Change Tracking query using CHANGETABLE(CHANGES ...) for environments
     * that use Change Tracking instead of full CDC.
     */
    public static String buildChangeTrackingQuery(TableMetadata table) {
        if (table.primaryKeyColumns().isEmpty()) {
            throw new IllegalStateException(
                    "Change Tracking requires a primary key on table '" + table.tableName() + "'");
        }

        String qualified = (table.schemaName() == null || table.schemaName().isBlank())
                ? DDLTranslator.quoteIdentifierIfNeeded(table.tableName())
                : DDLTranslator.quoteIdentifierIfNeeded(table.schemaName()) + "."
                + DDLTranslator.quoteIdentifierIfNeeded(table.tableName());

        String selectCols = table.columnNames().stream()
                .map(col -> {
                    String q = DDLTranslator.quoteIdentifierIfNeeded(col);
                    return table.primaryKeyColumns().contains(col)
                            ? "COALESCE(t." + q + ", ct." + q + ") AS " + q
                            : "t." + q;
                })
                .collect(Collectors.joining(", "));

        String joinCond = table.primaryKeyColumns().stream()
                .map(pk -> {
                    String q = DDLTranslator.quoteIdentifierIfNeeded(pk);
                    return "t." + q + " = ct." + q;
                })
                .collect(Collectors.joining(" AND "));

        return "SELECT " + selectCols + ", ct.SYS_CHANGE_OPERATION AS " + CDC_OPERATION_COLUMN + " "
                + "FROM CHANGETABLE(CHANGES " + qualified + ", ?) AS ct "
                + "LEFT JOIN " + qualified + " AS t ON " + joinCond;
    }

    private static byte[] queryMaxLsn(Connection connection) throws SQLException {
        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT sys.fn_cdc_get_max_lsn()")) {
            return rs.next() ? rs.getBytes(1) : null;
        }
    }

    private static byte[] queryMinLsn(Connection connection, String captureInstance) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT sys.fn_cdc_get_min_lsn(?)")) {
            ps.setString(1, captureInstance);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    private static byte[] queryNextLsn(Connection connection, byte[] lsn) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT sys.fn_cdc_increment_lsn(?)")) {
            ps.setBytes(1, lsn);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    private static int compareLsn(byte[] a, byte[] b) {
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int diff = Byte.toUnsignedInt(a[i]) - Byte.toUnsignedInt(b[i]);
            if (diff != 0) {
                return diff;
            }
        }
        return Integer.compare(a.length, b.length);
    }
}
