package com.lavanya.migration.model;

public enum MigrationMode {
    FULL,
    INCREMENTAL,
    CDC;

    public static MigrationMode fromString(String value) {
        if (value == null || value.isBlank()) {
            return FULL;
        }
        return switch (value.trim().toLowerCase()) {
            case "full" -> FULL;
            case "incremental", "watermark" -> INCREMENTAL;
            case "cdc" -> CDC;
            default -> throw new IllegalArgumentException(
                    "Unsupported migration mode: '" + value + "'. Valid values: full, incremental, cdc");
        };
    }
}
