package com.lavanya.migration.model;

import java.util.List;

public record TableMetadata(
        String schemaName,
        String tableName,
        List<ColumnMetadata> columns,
        List<String> primaryKeyColumns
) {
    public List<String> columnNames() {
        return columns.stream().map(ColumnMetadata::name).toList();
    }
}
