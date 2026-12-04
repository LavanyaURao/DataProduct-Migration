package com.lavanya.migration.snowflake;

import com.lavanya.migration.cdc.CdcExtractor;
import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.LoadResult;
import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.TableMetadata;
import com.lavanya.migration.translator.DDLTranslator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class SnowflakeDataLoader {

    private static final Logger log = LoggerFactory.getLogger(SnowflakeDataLoader.class);

    /**
     * Backward-compatible entry point loading all .csv.gz files from configured output directory.
     */
    public static void loadAllTables() throws SQLException, ClassNotFoundException, IOException {
        MigrationConfig config = MigrationConfig.fromConfigLoader();
        try (Connection connection = SnowflakeConnection.getConnection(config)) {
            SnowflakeConnection.configureSession(connection, config);
            try (Stream<Path> paths = Files.walk(config.getOutputDir())) {
                List<Path> gzFiles = paths
                        .filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".csv.gz"))
                        .sorted()
                        .toList();
                for (Path gzFile : gzFiles) {
                    String fileName = gzFile.getFileName().toString();
                    String tableName = fileName.replace(".csv.gz", "");
                    loadTableFiles(connection, tableName, List.of(fileName), config);
                }
            }
        }
    }

    /**
     * Full load: executes COPY INTO directly into the target table from staged ADLS files and
     * parses Snowflake's COPY result set for exact rows_parsed, rows_loaded, and errors_seen.
     */
    public static LoadResult loadTableFiles(Connection connection,
                                            String tableName,
                                            List<String> stagedRemotePaths,
                                            MigrationConfig config) throws SQLException {
        if (stagedRemotePaths == null || stagedRemotePaths.isEmpty()) {
            return new LoadResult(tableName, 0, 0, 0, null);
        }

        String copySql = buildCopyIntoSql(tableName, stagedRemotePaths, config);
        log.info("Loading '{}' into Snowflake via COPY INTO ({} file(s))", tableName, stagedRemotePaths.size());
        log.debug("COPY SQL: {}", copySql);

        return executeCopyAndParseResult(connection, tableName, copySql);
    }

    /**
     * Incremental / CDC load:
     * 1. Creates a temporary staging table matching the target table (plus __CDC_OPERATION for CDC).
     * 2. Loads staged .csv.gz files into the temporary table via COPY INTO.
     * 3. Executes MERGE INTO the target table (supporting UPDATE, INSERT, and CDC DELETE).
     */
    public static LoadResult loadAndMergeIncremental(Connection connection,
                                                     TableMetadata table,
                                                     List<String> stagedRemotePaths,
                                                     MigrationConfig config) throws SQLException {
        if (stagedRemotePaths == null || stagedRemotePaths.isEmpty()) {
            return new LoadResult(table.tableName(), 0, 0, 0, null);
        }

        boolean isCdc = config.getMode() == MigrationMode.CDC;
        String stageTableName = table.tableName() + "_STG_" + System.currentTimeMillis();
        String quotedTarget = DDLTranslator.quoteIdentifierIfNeeded(table.tableName());
        String quotedStage = DDLTranslator.quoteIdentifierIfNeeded(stageTableName);

        try (Statement stmt = connection.createStatement()) {
            stmt.execute("CREATE TEMPORARY TABLE " + quotedStage + " LIKE " + quotedTarget);
            if (isCdc) {
                stmt.execute("ALTER TABLE " + quotedStage + " ADD COLUMN "
                        + CdcExtractor.CDC_OPERATION_COLUMN + " VARCHAR(1)");
            }
        }

        LoadResult stageLoad = loadTableFiles(connection, stageTableName, stagedRemotePaths, config);

        String mergeSql = buildMergeIntoSql(table, stageTableName, isCdc);
        log.info("Merging {} staged row(s) into '{}' (mode={})",
                stageLoad.rowsLoaded(), table.tableName(), config.getMode());
        log.debug("MERGE SQL: {}", mergeSql);

        try (Statement stmt = connection.createStatement()) {
            stmt.execute(mergeSql);
            stmt.execute("DROP TABLE IF EXISTS " + quotedStage);
        }

        return new LoadResult(
                table.tableName(),
                stageLoad.rowsParsed(),
                stageLoad.rowsLoaded(),
                stageLoad.errorsSeen(),
                stageLoad.firstError());
    }

    /**
     * Builds the Snowflake COPY INTO statement using configured stage, file format, and ON_ERROR policy.
     */
    public static String buildCopyIntoSql(String targetTable,
                                          List<String> stagedRemotePaths,
                                          MigrationConfig config) {
        String stageName = config.getSnowflakeStage().startsWith("@")
                ? config.getSnowflakeStage()
                : "@" + config.getSnowflakeStage();

        String quotedTable = DDLTranslator.quoteIdentifierIfNeeded(targetTable);
        String fileList = stagedRemotePaths.stream()
                .map(path -> "'" + path.replace("'", "''") + "'")
                .collect(Collectors.joining(", "));

        return "COPY INTO " + quotedTable
                + " FROM " + stageName
                + " FILES = (" + fileList + ")"
                + " FILE_FORMAT = (FORMAT_NAME = '" + config.getSnowflakeFileFormat() + "')"
                + " ON_ERROR = " + config.getSnowflakeOnError();
    }

    /**
     * Builds a Snowflake MERGE INTO statement for watermark incremental or CDC upserts/deletes.
     */
    public static String buildMergeIntoSql(TableMetadata table, String stageTableName, boolean isCdc) {
        if (table.primaryKeyColumns().isEmpty()) {
            throw new IllegalStateException(
                    "Incremental/CDC MERGE requires at least one primary key column on table '"
                            + table.tableName() + "'");
        }

        String quotedTarget = DDLTranslator.quoteIdentifierIfNeeded(table.tableName());
        String quotedStage = DDLTranslator.quoteIdentifierIfNeeded(stageTableName);

        String joinCondition = table.primaryKeyColumns().stream()
                .map(pk -> {
                    String q = DDLTranslator.quoteIdentifierIfNeeded(pk);
                    return "tgt." + q + " = src." + q;
                })
                .collect(Collectors.joining(" AND "));

        List<String> nonPkCols = table.columnNames().stream()
                .filter(c -> table.primaryKeyColumns().stream().noneMatch(pk -> pk.equalsIgnoreCase(c)))
                .toList();

        StringBuilder sql = new StringBuilder();
        sql.append("MERGE INTO ").append(quotedTarget).append(" AS tgt ")
                .append("USING ").append(quotedStage).append(" AS src ")
                .append("ON ").append(joinCondition).append(" ");

        if (isCdc) {
            sql.append("WHEN MATCHED AND src.").append(CdcExtractor.CDC_OPERATION_COLUMN)
                    .append(" = 'D' THEN DELETE ");
        }

        if (!nonPkCols.isEmpty()) {
            String updateAssignments = nonPkCols.stream()
                    .map(col -> {
                        String q = DDLTranslator.quoteIdentifierIfNeeded(col);
                        return "tgt." + q + " = src." + q;
                    })
                    .collect(Collectors.joining(", "));
            if (isCdc) {
                sql.append("WHEN MATCHED AND src.").append(CdcExtractor.CDC_OPERATION_COLUMN)
                        .append(" != 'D' THEN UPDATE SET ").append(updateAssignments).append(" ");
            } else {
                sql.append("WHEN MATCHED THEN UPDATE SET ").append(updateAssignments).append(" ");
            }
        }

        String allTargetCols = table.columnNames().stream()
                .map(DDLTranslator::quoteIdentifierIfNeeded)
                .collect(Collectors.joining(", "));
        String allSrcCols = table.columnNames().stream()
                .map(col -> "src." + DDLTranslator.quoteIdentifierIfNeeded(col))
                .collect(Collectors.joining(", "));

        if (isCdc) {
            sql.append("WHEN NOT MATCHED AND src.").append(CdcExtractor.CDC_OPERATION_COLUMN)
                    .append(" != 'D' THEN INSERT (").append(allTargetCols)
                    .append(") VALUES (").append(allSrcCols).append(")");
        } else {
            sql.append("WHEN NOT MATCHED THEN INSERT (").append(allTargetCols)
                    .append(") VALUES (").append(allSrcCols).append(")");
        }

        return sql.toString();
    }

    private static LoadResult executeCopyAndParseResult(Connection connection,
                                                        String tableName,
                                                        String copySql) throws SQLException {
        long totalParsed = 0;
        long totalLoaded = 0;
        long totalErrors = 0;
        String firstError = null;

        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery(copySql)) {

            ResultSetMetaData md = rs.getMetaData();
            int parsedIdx = findColumn(md, "rows_parsed");
            int loadedIdx = findColumn(md, "rows_loaded");
            int errorsIdx = findColumn(md, "errors_seen");
            int firstErrIdx = findColumn(md, "first_error");

            while (rs.next()) {
                if (parsedIdx > 0) totalParsed += rs.getLong(parsedIdx);
                if (loadedIdx > 0) totalLoaded += rs.getLong(loadedIdx);
                if (errorsIdx > 0) totalErrors += rs.getLong(errorsIdx);
                if (firstErrIdx > 0 && firstError == null) {
                    String err = rs.getString(firstErrIdx);
                    if (err != null && !err.isBlank()) {
                        firstError = err;
                    }
                }
            }
        }

        if (totalErrors > 0) {
            log.warn("COPY INTO '{}' completed with {} error row(s) (loaded={}/{}, firstError={})",
                    tableName, totalErrors, totalLoaded, totalParsed, firstError);
        } else {
            log.info("COPY INTO '{}' loaded {} row(s) cleanly", tableName, totalLoaded);
        }

        return new LoadResult(tableName, totalParsed, totalLoaded, totalErrors, firstError);
    }

    private static int findColumn(ResultSetMetaData md, String target) throws SQLException {
        int count = md.getColumnCount();
        for (int i = 1; i <= count; i++) {
            if (md.getColumnLabel(i).toLowerCase(Locale.ROOT).equals(target)) {
                return i;
            }
        }
        return -1;
    }
}