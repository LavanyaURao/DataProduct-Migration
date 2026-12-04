package com.lavanya.migration.model;

import java.nio.file.Path;
import java.util.List;

public record ExtractionResult(
        String tableName,
        long rowCount,
        long totalBytes,
        List<Path> generatedFiles,
        String maxWatermarkValue,
        byte[] maxCdcLsn
) {
    public ExtractionResult(String tableName, long rowCount, long totalBytes, List<Path> generatedFiles) {
        this(tableName, rowCount, totalBytes, generatedFiles, null, null);
    }
}
