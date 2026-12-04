package com.lavanya.migration.snowflake;

import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.TableMigrationResult;
import com.lavanya.migration.translator.DDLTranslator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

/**
 * Manages Snowflake governance tables (MIGRATION_AUDIT and MIGRATION_WATERMARKS)
 * for idempotent --resume runs, audit logging, and incremental/CDC state tracking.
 */
public class MigrationMetadataStore {

    private static final Logger log = LoggerFactory.getLogger(MigrationMetadataStore.class);
    private static final HexFormat HEX = HexFormat.of();

    public static void ensureMetadataTables(Connection connection, MigrationConfig config) throws SQLException {
        String auditTable = DDLTranslator.quoteIdentifierIfNeeded(config.getSnowflakeAuditTable());
        String watermarkTable = DDLTranslator.quoteIdentifierIfNeeded(config.getSnowflakeWatermarkTable());

        String createAudit = "CREATE TABLE IF NOT EXISTS " + auditTable + " ("
                + "RUN_ID VARCHAR(64) NOT NULL, "
                + "TABLE_NAME VARCHAR(255) NOT NULL, "
                + "MODE VARCHAR(32) NOT NULL, "
                + "STATUS VARCHAR(32) NOT NULL, "
                + "SOURCE_ROWS NUMBER(38,0), "
                + "LOADED_ROWS NUMBER(38,0), "
                + "ERROR_ROWS NUMBER(38,0), "
                + "TARGET_ROWS NUMBER(38,0), "
                + "DURATION_MS NUMBER(38,0), "
                + "ERROR_MESSAGE VARCHAR(4000), "
                + "UPDATED_AT TIMESTAMP_NTZ DEFAULT CURRENT_TIMESTAMP()"
                + ")";

        String createWatermarks = "CREATE TABLE IF NOT EXISTS " + watermarkTable + " ("
                + "TABLE_NAME VARCHAR(255) NOT NULL PRIMARY KEY, "
                + "WATERMARK_COLUMN VARCHAR(255), "
                + "LAST_WATERMARK VARCHAR(512), "
                + "LAST_LSN_HEX VARCHAR(128), "
                + "UPDATED_AT TIMESTAMP_NTZ DEFAULT CURRENT_TIMESTAMP()"
                + ")";

        try (Statement stmt = connection.createStatement()) {
            stmt.execute(createAudit);
            stmt.execute(createWatermarks);
        }
        log.debug("Ensured Snowflake governance tables: {}, {}", auditTable, watermarkTable);
    }

    public static Set<String> getCompletedTablesFromLatestRun(Connection connection, MigrationConfig config)
            throws SQLException {
        String auditTable = DDLTranslator.quoteIdentifierIfNeeded(config.getSnowflakeAuditTable());
        String sql = "SELECT TABLE_NAME FROM " + auditTable
                + " WHERE STATUS = 'SUCCESS' "
                + " AND RUN_ID = (SELECT RUN_ID FROM " + auditTable + " ORDER BY UPDATED_AT DESC LIMIT 1)";

        Set<String> completed = new HashSet<>();
        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                completed.add(rs.getString(1).toLowerCase());
            }
        }
        return completed;
    }

    public static void recordAudit(Connection connection,
                                   MigrationConfig config,
                                   String runId,
                                   TableMigrationResult result) throws SQLException {
        String auditTable = DDLTranslator.quoteIdentifierIfNeeded(config.getSnowflakeAuditTable());
        String sql = "INSERT INTO " + auditTable
                + " (RUN_ID, TABLE_NAME, MODE, STATUS, SOURCE_ROWS, LOADED_ROWS, ERROR_ROWS, TARGET_ROWS, DURATION_MS, ERROR_MESSAGE) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, runId);
            ps.setString(2, result.getTableName());
            ps.setString(3, result.getMode().name());
            ps.setString(4, result.getStatus().name());
            ps.setLong(5, result.getSourceRowCount());
            ps.setLong(6, result.getLoadedRowCount());
            ps.setLong(7, result.getErrorRowCount());
            ps.setLong(8, result.getTargetRowCount());
            ps.setLong(9, result.getDurationMs());
            ps.setString(10, truncate(result.getErrorMessage(), 4000));
            ps.executeUpdate();
        }
    }

    public static String getLastWatermark(Connection connection,
                                          MigrationConfig config,
                                          String tableName) throws SQLException {
        String watermarkTable = DDLTranslator.quoteIdentifierIfNeeded(config.getSnowflakeWatermarkTable());
        String sql = "SELECT LAST_WATERMARK FROM " + watermarkTable + " WHERE TABLE_NAME = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public static byte[] getLastLsn(Connection connection,
                                    MigrationConfig config,
                                    String tableName) throws SQLException {
        String watermarkTable = DDLTranslator.quoteIdentifierIfNeeded(config.getSnowflakeWatermarkTable());
        String sql = "SELECT LAST_LSN_HEX FROM " + watermarkTable + " WHERE TABLE_NAME = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String hex = rs.getString(1);
                    return (hex != null && !hex.isBlank()) ? HEX.parseHex(hex) : null;
                }
                return null;
            }
        }
    }

    public static void saveWatermark(Connection connection,
                                     MigrationConfig config,
                                     String tableName,
                                     String watermarkColumn,
                                     String lastWatermark,
                                     byte[] lastLsn) throws SQLException {
        String watermarkTable = DDLTranslator.quoteIdentifierIfNeeded(config.getSnowflakeWatermarkTable());
        String lsnHex = (lastLsn != null && lastLsn.length > 0) ? HEX.formatHex(lastLsn) : null;

        String sql = "MERGE INTO " + watermarkTable + " tgt "
                + "USING (SELECT CAST(? AS VARCHAR(255)) AS TABLE_NAME, "
                + "CAST(? AS VARCHAR(255)) AS WATERMARK_COLUMN, "
                + "CAST(? AS VARCHAR(512)) AS LAST_WATERMARK, "
                + "CAST(? AS VARCHAR(128)) AS LAST_LSN_HEX) src "
                + "ON tgt.TABLE_NAME = src.TABLE_NAME "
                + "WHEN MATCHED THEN UPDATE SET "
                + "  tgt.WATERMARK_COLUMN = src.WATERMARK_COLUMN, "
                + "  tgt.LAST_WATERMARK = COALESCE(src.LAST_WATERMARK, tgt.LAST_WATERMARK), "
                + "  tgt.LAST_LSN_HEX = COALESCE(src.LAST_LSN_HEX, tgt.LAST_LSN_HEX), "
                + "  tgt.UPDATED_AT = CURRENT_TIMESTAMP() "
                + "WHEN NOT MATCHED THEN INSERT (TABLE_NAME, WATERMARK_COLUMN, LAST_WATERMARK, LAST_LSN_HEX) "
                + "VALUES (src.TABLE_NAME, src.WATERMARK_COLUMN, src.LAST_WATERMARK, src.LAST_LSN_HEX)";

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, tableName);
            ps.setString(2, watermarkColumn);
            ps.setString(3, lastWatermark);
            ps.setString(4, lsnHex);
            ps.executeUpdate();
        }
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
