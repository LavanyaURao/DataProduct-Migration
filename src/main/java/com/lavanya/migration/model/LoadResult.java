package com.lavanya.migration.model;

public record LoadResult(
        String tableName,
        long rowsParsed,
        long rowsLoaded,
        long errorsSeen,
        String firstError
) {
    public boolean hasErrors() {
        return errorsSeen > 0;
    }
}
