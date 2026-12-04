package com.lavanya.migration.validation;

import com.lavanya.migration.model.TableMetadata;
import com.lavanya.migration.model.TableMigrationResult;
import com.lavanya.migration.reader.TableReader;
import com.lavanya.migration.translator.DDLTranslator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Validates migrated tables by comparing source SQL Server row counts against target Snowflake row counts.
 */
public class DataValidator {

    private static final Logger log = LoggerFactory.getLogger(DataValidator.class);

    public static void validateRowCounts(Connection sourceConn,
                                         Connection targetConn,
                                         TableMetadata table,
                                         TableMigrationResult result) throws SQLException {
        long sourceCount = TableReader.countSourceRows(sourceConn, table);
        long targetCount = countTargetRows(targetConn, table.tableName());

        result.setSourceRowCount(sourceCount);
        result.setTargetRowCount(targetCount);
        result.setValidated(true);

        boolean matched = (sourceCount == targetCount);
        result.setRowCountMatched(matched);

        if (matched) {
            log.info("Validation PASSED for '{}': source={} == target={}",
                    table.tableName(), sourceCount, targetCount);
        } else {
            String msg = String.format("Row count mismatch for '%s': source=%d, target=%d (delta=%+d)",
                    table.tableName(), sourceCount, targetCount, targetCount - sourceCount);
            log.error("Validation FAILED: {}", msg);
            result.setStatus(TableMigrationResult.Status.VALIDATION_MISMATCH);
            result.setErrorMessage(msg);
        }
    }

    public static long countTargetRows(Connection snowflakeConn, String tableName) throws SQLException {
        String sql = "SELECT COUNT(*) FROM " + DDLTranslator.quoteIdentifierIfNeeded(tableName);
        try (Statement stmt = snowflakeConn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }
}
