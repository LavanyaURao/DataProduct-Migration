package com.lavanya.migration.translator;

import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.ColumnMetadata;
import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.TableMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

public class DDLTranslator {

    private static final Logger log = LoggerFactory.getLogger(DDLTranslator.class);

    private static final Set<String> RESERVED_KEYWORDS = Set.of(
            "ACCOUNT", "ALL", "ALTER", "AND", "ANY", "AS", "BETWEEN", "BY", "CASE", "CAST",
            "CHECK", "COLUMN", "CONNECT", "CONSTRAINT", "CREATE", "CROSS", "CURRENT", "CURRENT_DATE",
            "CURRENT_TIME", "CURRENT_TIMESTAMP", "CURRENT_USER", "DATABASE", "DELETE", "DISTINCT",
            "DROP", "ELSE", "EXISTS", "FALSE", "FOLLOWING", "FOR", "FROM", "FULL", "GRANT", "GROUP",
            "HAVING", "ILIKE", "IN", "INCREMENT", "INNER", "INSERT", "INTERSECT", "INTO", "IS",
            "ISSUE", "JOIN", "LATERAL", "LEFT", "LIKE", "LOCALTIME", "LOCALTIMESTAMP", "MINUS",
            "NATURAL", "NOT", "NULL", "OF", "ON", "OR", "ORDER", "ORGANIZATION", "QUALIFY", "REGEXP",
            "REVOKE", "RIGHT", "RLIKE", "ROW", "ROWS", "SAMPLE", "SCHEMA", "SELECT", "SET", "SOME",
            "START", "TABLE", "TABLESAMPLE", "THEN", "TO", "TRIGGER", "TRUE", "TRY_CAST", "UNION",
            "UNIQUE", "UPDATE", "USER", "USING", "VALUES", "VIEW", "WHEN", "WHENEVER", "WHERE", "WITH"
    );

    /**
     * Backward-compatible entry point translating all dbo tables to output/.
     */
    public static void translateAllTables(Connection connection) throws SQLException, IOException {
        MigrationConfig config = MigrationConfig.fromConfigLoader();
        translateAllTables(connection, config);
    }

    /**
     * Discovers all eligible tables, generates Snowflake DDL files, and returns discovered TableMetadata.
     */
    public static List<TableMetadata> translateAllTables(Connection connection, MigrationConfig config)
            throws SQLException, IOException {
        List<TableMetadata> tables = discoverTables(connection, config);
        Path outputDir = config.getOutputDir() != null ? config.getOutputDir() : Paths.get("output");

        for (TableMetadata table : tables) {
            String ddl = generateDDL(table, config.getMode());
            DDLWriter.writeDDL(outputDir, table.tableName(), ddl);
        }

        log.info("Translated Snowflake DDL for {} table(s) in schema '{}'",
                tables.size(), config.getSqlServerSchema());
        return tables;
    }

    public static List<TableMetadata> discoverTables(Connection connection, MigrationConfig config)
            throws SQLException {
        String schemaPattern = (config.getSqlServerSchema() == null || config.getSqlServerSchema().isBlank())
                ? null : config.getSqlServerSchema();

        Set<String> includeSet = config.getIncludeTables() == null ? Set.of()
                : config.getIncludeTables().stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> excludeSet = config.getExcludeTables() == null ? Set.of()
                : config.getExcludeTables().stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());

        DatabaseMetaData metaData = connection.getMetaData();
        List<TableMetadata> discovered = new ArrayList<>();

        try (ResultSet tables = metaData.getTables(null, schemaPattern, "%", new String[]{"TABLE"})) {
            while (tables.next()) {
                String tableSchema = tables.getString("TABLE_SCHEM");
                String tableName = tables.getString("TABLE_NAME");

                if (isSystemTable(tableName)) {
                    continue;
                }

                String lowerName = tableName.toLowerCase(Locale.ROOT);
                if (!includeSet.isEmpty() && !includeSet.contains(lowerName)) {
                    continue;
                }
                if (excludeSet.contains(lowerName)) {
                    log.debug("Excluding table '{}' per migration.exclude-tables", tableName);
                    continue;
                }

                List<ColumnMetadata> columns = readColumns(metaData, tableSchema, tableName);
                List<String> primaryKeys = readPrimaryKeys(metaData, tableSchema, tableName);
                discovered.add(new TableMetadata(tableSchema, tableName, columns, primaryKeys));
            }
        }

        discovered.sort(Comparator.comparing(TableMetadata::tableName, String.CASE_INSENSITIVE_ORDER));
        return discovered;
    }

    public static String generateDDL(TableMetadata table, MigrationMode mode) {
        StringBuilder ddl = new StringBuilder();
        String createClause = (mode == MigrationMode.FULL)
                ? "CREATE OR REPLACE TABLE "
                : "CREATE TABLE IF NOT EXISTS ";

        ddl.append(createClause)
                .append(quoteIdentifierIfNeeded(table.tableName()))
                .append(" (\n");

        List<String> definitions = new ArrayList<>();
        for (ColumnMetadata col : table.columns()) {
            StringBuilder colDef = new StringBuilder();
            colDef.append("    ")
                    .append(quoteIdentifierIfNeeded(col.name()))
                    .append(" ")
                    .append(col.snowflakeType());
            if (!col.nullable()) {
                colDef.append(" NOT NULL");
            }
            definitions.add(colDef.toString());
        }

        if (!table.primaryKeyColumns().isEmpty()) {
            String pkList = table.primaryKeyColumns().stream()
                    .map(DDLTranslator::quoteIdentifierIfNeeded)
                    .collect(Collectors.joining(", "));
            definitions.add("    PRIMARY KEY (" + pkList + ")");
        }

        ddl.append(String.join(",\n", definitions));
        ddl.append("\n);");
        return ddl.toString();
    }

    public static String quoteIdentifierIfNeeded(String identifier) {
        if (identifier == null) {
            return "";
        }
        boolean simple = identifier.matches("[A-Za-z_][A-Za-z0-9_$]*");
        boolean reserved = RESERVED_KEYWORDS.contains(identifier.toUpperCase(Locale.ROOT));
        if (!simple || reserved) {
            return "\"" + identifier.replace("\"", "\"\"") + "\"";
        }
        return identifier;
    }

    private static List<ColumnMetadata> readColumns(DatabaseMetaData metaData,
                                                    String schema,
                                                    String tableName) throws SQLException {
        List<ColumnMetadata> columns = new ArrayList<>();
        try (ResultSet rs = metaData.getColumns(null, schema, tableName, "%")) {
            while (rs.next()) {
                String columnName = rs.getString("COLUMN_NAME");
                String sqlType = rs.getString("TYPE_NAME");
                int columnSize = rs.getInt("COLUMN_SIZE");
                int decimalDigits = rs.getInt("DECIMAL_DIGITS");
                boolean nullable = !"NO".equalsIgnoreCase(rs.getString("IS_NULLABLE"));
                String snowflakeType = DataTypeMapper.mapToSnowflakeType(sqlType, columnSize, decimalDigits);

                columns.add(new ColumnMetadata(
                        columnName, sqlType, columnSize, decimalDigits, nullable, snowflakeType));
            }
        }
        return columns;
    }

    private static List<String> readPrimaryKeys(DatabaseMetaData metaData,
                                                String schema,
                                                String tableName) throws SQLException {
        TreeMap<Short, String> orderedPks = new TreeMap<>();
        try (ResultSet rs = metaData.getPrimaryKeys(null, schema, tableName)) {
            while (rs.next()) {
                short keySeq = rs.getShort("KEY_SEQ");
                String columnName = rs.getString("COLUMN_NAME");
                orderedPks.put(keySeq, columnName);
            }
        }
        return new ArrayList<>(orderedPks.values());
    }

    private static boolean isSystemTable(String tableName) {
        String lower = tableName.toLowerCase(Locale.ROOT);
        return lower.startsWith("trace_")
                || lower.equals("sysdiagrams")
                || lower.startsWith("msreplication_")
                || lower.startsWith("spt_");
    }
}