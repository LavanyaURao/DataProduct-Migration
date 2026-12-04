package com.lavanya.migration.model;

public record ColumnMetadata(
        String name,
        String sqlServerType,
        int columnSize,
        int decimalDigits,
        boolean nullable,
        String snowflakeType
) {
}
