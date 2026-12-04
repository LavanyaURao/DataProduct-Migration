package com.lavanya.migration.translator;

public class DataTypeMapper {

    private static final int SNOWFLAKE_MAX_VARCHAR_LENGTH = 16_777_216;
    private static final int SNOWFLAKE_MAX_NUMBER_PRECISION = 38;

    public static String mapToSnowflakeType(String sqlServerType,
                                            int columnSize,
                                            int decimalDigits) {
        if (sqlServerType == null || sqlServerType.isBlank()) {
            return "VARCHAR";
        }

        // Normalize SQL Server JDBC metadata types such as "int identity", "bigint() identity", "numeric() identity"
        String normalized = sqlServerType.trim().toUpperCase()
                .replace(" IDENTITY", "")
                .replace("()", "")
                .trim();

        return switch (normalized) {
            case "INT", "INTEGER" -> "INTEGER";
            case "BIGINT" -> "BIGINT";
            case "SMALLINT" -> "SMALLINT";
            case "TINYINT" -> "NUMBER(3)";
            case "BIT", "BOOLEAN" -> "BOOLEAN";
            case "FLOAT", "REAL", "DOUBLE", "DOUBLE PRECISION" -> "FLOAT";

            case "DECIMAL", "NUMERIC" -> {
                int precision = (columnSize <= 0)
                        ? SNOWFLAKE_MAX_NUMBER_PRECISION
                        : Math.min(columnSize, SNOWFLAKE_MAX_NUMBER_PRECISION);
                int scale = Math.max(0, Math.min(decimalDigits, precision));
                yield "NUMBER(" + precision + "," + scale + ")";
            }

            case "MONEY" -> "NUMBER(19,4)";
            case "SMALLMONEY" -> "NUMBER(10,4)";

            case "CHAR", "NCHAR", "CHARACTER" -> formatStringType("CHAR", columnSize);
            case "VARCHAR", "NVARCHAR", "CHARACTER VARYING" -> formatStringType("VARCHAR", columnSize);
            case "TEXT", "NTEXT", "CLOB" -> "VARCHAR";

            case "DATE" -> "DATE";
            case "TIME" -> "TIME";
            case "DATETIME", "DATETIME2", "SMALLDATETIME", "TIMESTAMP" -> "TIMESTAMP_NTZ";
            case "DATETIMEOFFSET", "TIMESTAMP WITH TIME ZONE" -> "TIMESTAMP_TZ";

            case "UNIQUEIDENTIFIER", "UUID" -> "VARCHAR(36)";
            case "XML", "JSON" -> "VARIANT";
            case "GEOGRAPHY", "GEOMETRY" -> "GEOGRAPHY";

            case "BINARY", "VARBINARY", "IMAGE", "ROWVERSION", "BLOB" -> "BINARY";

            default -> "VARCHAR";
        };
    }

    private static String formatStringType(String baseType, int columnSize) {
        // SQL Server VARCHAR(MAX) / NVARCHAR(MAX) report 2147483647, 1073741823, or <= 0
        if (columnSize <= 0 || columnSize >= 1_073_741_823 || columnSize > SNOWFLAKE_MAX_VARCHAR_LENGTH) {
            return "VARCHAR";
        }
        return baseType + "(" + columnSize + ")";
    }
}