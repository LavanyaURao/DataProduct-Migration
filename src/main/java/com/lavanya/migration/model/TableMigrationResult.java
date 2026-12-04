package com.lavanya.migration.model;

import java.util.List;

public class TableMigrationResult {

    public enum Status {
        SUCCESS,
        SKIPPED,
        DRY_RUN,
        VALIDATION_MISMATCH,
        FAILED
    }

    private String tableName;
    private MigrationMode mode;
    private Status status;
    private long sourceRowCount;
    private long extractedRowCount;
    private long loadedRowCount;
    private long errorRowCount;
    private long targetRowCount;
    private boolean validated;
    private boolean rowCountMatched;
    private long totalBytes;
    private int fileCount;
    private List<String> uploadedFiles;
    private long durationMs;
    private String errorMessage;

    public TableMigrationResult() {
    }

    public TableMigrationResult(String tableName, MigrationMode mode) {
        this.tableName = tableName;
        this.mode = mode;
        this.status = Status.SUCCESS;
    }

    public String getTableName() { return tableName; }
    public void setTableName(String tableName) { this.tableName = tableName; }

    public MigrationMode getMode() { return mode; }
    public void setMode(MigrationMode mode) { this.mode = mode; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public long getSourceRowCount() { return sourceRowCount; }
    public void setSourceRowCount(long sourceRowCount) { this.sourceRowCount = sourceRowCount; }

    public long getExtractedRowCount() { return extractedRowCount; }
    public void setExtractedRowCount(long extractedRowCount) { this.extractedRowCount = extractedRowCount; }

    public long getLoadedRowCount() { return loadedRowCount; }
    public void setLoadedRowCount(long loadedRowCount) { this.loadedRowCount = loadedRowCount; }

    public long getErrorRowCount() { return errorRowCount; }
    public void setErrorRowCount(long errorRowCount) { this.errorRowCount = errorRowCount; }

    public long getTargetRowCount() { return targetRowCount; }
    public void setTargetRowCount(long targetRowCount) { this.targetRowCount = targetRowCount; }

    public boolean isValidated() { return validated; }
    public void setValidated(boolean validated) { this.validated = validated; }

    public boolean isRowCountMatched() { return rowCountMatched; }
    public void setRowCountMatched(boolean rowCountMatched) { this.rowCountMatched = rowCountMatched; }

    public long getTotalBytes() { return totalBytes; }
    public void setTotalBytes(long totalBytes) { this.totalBytes = totalBytes; }

    public int getFileCount() { return fileCount; }
    public void setFileCount(int fileCount) { this.fileCount = fileCount; }

    public List<String> getUploadedFiles() { return uploadedFiles; }
    public void setUploadedFiles(List<String> uploadedFiles) { this.uploadedFiles = uploadedFiles; }

    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public boolean isFailure() {
        return status == Status.FAILED || status == Status.VALIDATION_MISMATCH;
    }
}
