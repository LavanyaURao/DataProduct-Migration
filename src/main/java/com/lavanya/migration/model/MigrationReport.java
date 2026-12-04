package com.lavanya.migration.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class MigrationReport {

    private String runId;
    private MigrationMode mode;
    private boolean dryRun;
    private Instant startedAt;
    private Instant completedAt;
    private long totalDurationMs;
    private List<TableMigrationResult> tables = new ArrayList<>();

    public MigrationReport() {
    }

    public MigrationReport(String runId, MigrationMode mode, boolean dryRun, Instant startedAt) {
        this.runId = runId;
        this.mode = mode;
        this.dryRun = dryRun;
        this.startedAt = startedAt;
    }

    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }

    public MigrationMode getMode() { return mode; }
    public void setMode(MigrationMode mode) { this.mode = mode; }

    public boolean isDryRun() { return dryRun; }
    public void setDryRun(boolean dryRun) { this.dryRun = dryRun; }

    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public long getTotalDurationMs() { return totalDurationMs; }
    public void setTotalDurationMs(long totalDurationMs) { this.totalDurationMs = totalDurationMs; }

    public List<TableMigrationResult> getTables() { return tables; }
    public void setTables(List<TableMigrationResult> tables) { this.tables = tables; }

    public long getSucceededCount() {
        return tables.stream()
                .filter(t -> t.getStatus() == TableMigrationResult.Status.SUCCESS
                        || t.getStatus() == TableMigrationResult.Status.DRY_RUN)
                .count();
    }

    public long getSkippedCount() {
        return tables.stream()
                .filter(t -> t.getStatus() == TableMigrationResult.Status.SKIPPED)
                .count();
    }

    public long getFailedCount() {
        return tables.stream()
                .filter(TableMigrationResult::isFailure)
                .count();
    }

    public long getTotalRowsLoaded() {
        return tables.stream().mapToLong(TableMigrationResult::getLoadedRowCount).sum();
    }

    public boolean hasFailures() {
        return getFailedCount() > 0;
    }
}
