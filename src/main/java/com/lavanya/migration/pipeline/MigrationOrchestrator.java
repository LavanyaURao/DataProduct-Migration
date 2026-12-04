package com.lavanya.migration.pipeline;

import com.lavanya.migration.cdc.CdcExtractor;
import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.db.DatabaseConnection;
import com.lavanya.migration.model.ExtractionResult;
import com.lavanya.migration.model.LoadResult;
import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.MigrationReport;
import com.lavanya.migration.model.TableMetadata;
import com.lavanya.migration.model.TableMigrationResult;
import com.lavanya.migration.reader.TableReader;
import com.lavanya.migration.snowflake.MigrationMetadataStore;
import com.lavanya.migration.snowflake.SnowflakeConnection;
import com.lavanya.migration.snowflake.SnowflakeDDLExecutor;
import com.lavanya.migration.snowflake.SnowflakeDataLoader;
import com.lavanya.migration.storage.AzureStorageUploader;
import com.lavanya.migration.translator.DDLTranslator;
import com.lavanya.migration.utils.FileUtils;
import com.lavanya.migration.validation.DataValidator;
import com.lavanya.migration.validation.ReportGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Coordinates the full end-to-end migration pipeline with parallel table processing,
 * dry-run preview, --validate-only reconciliation, --resume idempotency, and audit reporting.
 */
public class MigrationOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(MigrationOrchestrator.class);
    private static final DateTimeFormatter RUN_ID_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").withZone(ZoneOffset.UTC);

    private final MigrationConfig config;

    public MigrationOrchestrator(MigrationConfig config) {
        this.config = config;
    }

    public MigrationReport execute() throws Exception {
        Instant startedAt = Instant.now();
        String runId = RUN_ID_FMT.format(startedAt) + "_" + UUID.randomUUID().toString().substring(0, 6);
        MigrationReport report = new MigrationReport(runId, config.getMode(), config.isDryRun(), startedAt);

        log.info("Starting DataProduct-Migration runId={} mode={} threads={} dryRun={} validateOnly={} resume={}",
                runId, config.getMode(), config.getThreads(), config.isDryRun(),
                config.isValidateOnly(), config.isResume());

        FileUtils.createOutputFolder(config.getOutputDir());

        // 1. Discover tables & generate Snowflake DDL files
        List<TableMetadata> tables;
        try (Connection discoveryConn = DatabaseConnection.getConnection(config)) {
            log.info("Connected to source SQL Server database");
            tables = DDLTranslator.translateAllTables(discoveryConn, config);
        }

        if (tables.isEmpty()) {
            log.warn("No eligible tables found in schema '{}'. Nothing to migrate.", config.getSqlServerSchema());
            return finalizeReport(report, startedAt);
        }

        // 2. Dry-run exits after generating & logging translated DDLs
        if (config.isDryRun()) {
            log.info("DRY RUN enabled — skipping Snowflake DDL deployment, ADLS upload, and data load.");
            for (TableMetadata table : tables) {
                TableMigrationResult res = new TableMigrationResult(table.tableName(), config.getMode());
                res.setStatus(TableMigrationResult.Status.DRY_RUN);
                report.getTables().add(res);
            }
            return finalizeReport(report, startedAt);
        }

        // 3. Validate-only mode compares existing source & target row counts without moving data
        if (config.isValidateOnly()) {
            return executeValidateOnly(tables, report, startedAt);
        }

        // 4. Prepare Snowflake metadata/audit tables & determine already-completed tables if --resume
        Set<String> completedTables = Collections.emptySet();
        try (Connection sfInitConn = SnowflakeConnection.getConnection(config)) {
            SnowflakeConnection.configureSession(sfInitConn, config);
            MigrationMetadataStore.ensureMetadataTables(sfInitConn, config);
            if (config.isResume()) {
                completedTables = MigrationMetadataStore.getCompletedTablesFromLatestRun(sfInitConn, config);
                log.info("Resume enabled — {} table(s) already succeeded in latest run and will be skipped",
                        completedTables.size());
            }
        }

        // 5. Initialize shared thread-safe ADLS Gen2 uploader
        AzureStorageUploader uploader = new AzureStorageUploader(config);

        // 6. Process tables concurrently using a bounded thread pool
        int poolSize = Math.min(config.getThreads(), tables.size());
        ExecutorService executor = Executors.newFixedThreadPool(poolSize);
        List<Future<TableMigrationResult>> futures = new ArrayList<>();
        Set<String> finalCompleted = completedTables;

        for (TableMetadata table : tables) {
            futures.add(executor.submit(() -> migrateSingleTable(runId, table, uploader, finalCompleted)));
        }

        executor.shutdown();
        try {
            for (Future<TableMigrationResult> future : futures) {
                report.getTables().add(future.get());
            }
        } finally {
            executor.awaitTermination(5, TimeUnit.MINUTES);
        }

        return finalizeReport(report, startedAt);
    }

    private TableMigrationResult migrateSingleTable(String runId,
                                                    TableMetadata table,
                                                    AzureStorageUploader uploader,
                                                    Set<String> completedTables) {
        long tableStart = System.currentTimeMillis();
        TableMigrationResult result = new TableMigrationResult(table.tableName(), config.getMode());

        if (completedTables.contains(table.tableName().toLowerCase(Locale.ROOT))) {
            log.info("Skipping '{}' (already completed in previous run)", table.tableName());
            result.setStatus(TableMigrationResult.Status.SKIPPED);
            result.setDurationMs(System.currentTimeMillis() - tableStart);
            return result;
        }

        List<Path> localFilesToClean = new ArrayList<>();

        try (Connection sourceConn = DatabaseConnection.getConnection(config);
             Connection sfConn = SnowflakeConnection.getConnection(config)) {

            SnowflakeConnection.configureSession(sfConn, config);

            // Step A: Deploy table DDL to Snowflake
            String ddl = DDLTranslator.generateDDL(table, config.getMode());
            SnowflakeDDLExecutor.executeDDL(sfConn, table.tableName() + ".sql", ddl);

            // Step B: Extract from SQL Server based on configured mode
            ExtractionResult extraction = extractTable(sourceConn, sfConn, table);
            result.setExtractedRowCount(extraction.rowCount());
            result.setTotalBytes(extraction.totalBytes());
            result.setFileCount(extraction.generatedFiles().size());
            localFilesToClean.addAll(extraction.generatedFiles());

            // Step C: Upload compressed chunks to ADLS Gen2 & load/merge into Snowflake
            if (extraction.rowCount() > 0 && !extraction.generatedFiles().isEmpty()) {
                List<String> remotePaths = uploader.uploadFiles(extraction.generatedFiles());
                result.setUploadedFiles(remotePaths);

                LoadResult loadResult;
                if (config.getMode() == MigrationMode.FULL) {
                    loadResult = SnowflakeDataLoader.loadTableFiles(sfConn, table.tableName(), remotePaths, config);
                } else {
                    loadResult = SnowflakeDataLoader.loadAndMergeIncremental(sfConn, table, remotePaths, config);
                }

                result.setLoadedRowCount(loadResult.rowsLoaded());
                result.setErrorRowCount(loadResult.errorsSeen());
                if (loadResult.hasErrors()) {
                    result.setErrorMessage(loadResult.firstError());
                }
            } else {
                log.info("No rows to upload/load for '{}' (mode={})", table.tableName(), config.getMode());
            }

            // Step D: Persist updated watermark / CDC LSN for incremental runs
            if (config.getMode() == MigrationMode.INCREMENTAL && extraction.maxWatermarkValue() != null) {
                MigrationMetadataStore.saveWatermark(
                        sfConn, config, table.tableName(),
                        config.getWatermarkColumnForTable(table.tableName()),
                        extraction.maxWatermarkValue(), null);
            } else if (config.getMode() == MigrationMode.CDC && extraction.maxCdcLsn() != null) {
                MigrationMetadataStore.saveWatermark(
                        sfConn, config, table.tableName(),
                        "CDC_LSN", extraction.maxWatermarkValue(), extraction.maxCdcLsn());
            }

            // Step E: Post-load reconciliation validation
            if (config.isValidate()) {
                DataValidator.validateRowCounts(sourceConn, sfConn, table, result);
            } else {
                result.setSourceRowCount(extraction.rowCount());
            }

            // Step F: Record audit entry in Snowflake
            result.setDurationMs(System.currentTimeMillis() - tableStart);
            MigrationMetadataStore.recordAudit(sfConn, config, runId, result);

            // Step G: Clean up local staging files unless --keep-local-files
            if (!config.isKeepLocalFiles() && !result.isFailure()) {
                FileUtils.deleteFilesQuietly(localFilesToClean);
            }

        } catch (Exception e) {
            log.error("Migration failed for table '{}': {}", table.tableName(), e.getMessage(), e);
            result.setStatus(TableMigrationResult.Status.FAILED);
            result.setErrorMessage(e.getMessage());
            result.setDurationMs(System.currentTimeMillis() - tableStart);

            // Best-effort failure audit logging
            try (Connection auditConn = SnowflakeConnection.getConnection(config)) {
                SnowflakeConnection.configureSession(auditConn, config);
                MigrationMetadataStore.recordAudit(auditConn, config, runId, result);
            } catch (Exception auditEx) {
                log.warn("Could not record audit failure for '{}': {}", table.tableName(), auditEx.getMessage());
            }
        }

        return result;
    }

    private ExtractionResult extractTable(Connection sourceConn,
                                          Connection sfConn,
                                          TableMetadata table) throws Exception {
        return switch (config.getMode()) {
            case FULL -> TableReader.extractFullTable(sourceConn, table, config);
            case INCREMENTAL -> {
                String wmCol = config.getWatermarkColumnForTable(table.tableName());
                String lastWm = MigrationMetadataStore.getLastWatermark(sfConn, config, table.tableName());
                yield TableReader.extractIncrementalTable(sourceConn, table, config, wmCol, lastWm);
            }
            case CDC -> {
                byte[] lastLsn = MigrationMetadataStore.getLastLsn(sfConn, config, table.tableName());
                yield CdcExtractor.extractNativeCdc(sourceConn, table, config, lastLsn);
            }
        };
    }

    private MigrationReport executeValidateOnly(List<TableMetadata> tables,
                                                MigrationReport report,
                                                Instant startedAt) throws Exception {
        log.info("Running --validate-only reconciliation across {} table(s)", tables.size());
        try (Connection sourceConn = DatabaseConnection.getConnection(config);
             Connection sfConn = SnowflakeConnection.getConnection(config)) {
            SnowflakeConnection.configureSession(sfConn, config);
            for (TableMetadata table : tables) {
                long t0 = System.currentTimeMillis();
                TableMigrationResult res = new TableMigrationResult(table.tableName(), config.getMode());
                try {
                    DataValidator.validateRowCounts(sourceConn, sfConn, table, res);
                } catch (Exception e) {
                    res.setStatus(TableMigrationResult.Status.FAILED);
                    res.setErrorMessage(e.getMessage());
                }
                res.setDurationMs(System.currentTimeMillis() - t0);
                report.getTables().add(res);
            }
        }
        return finalizeReport(report, startedAt);
    }

    private MigrationReport finalizeReport(MigrationReport report, Instant startedAt) {
        Instant completedAt = Instant.now();
        report.setCompletedAt(completedAt);
        report.setTotalDurationMs(completedAt.toEpochMilli() - startedAt.toEpochMilli());

        String summary = ReportGenerator.formatConsoleSummary(report);
        log.info(summary);

        try {
            ReportGenerator.writeJsonReport(report, config.getOutputDir());
        } catch (Exception e) {
            log.warn("Failed to write JSON reconciliation report: {}", e.getMessage());
        }

        return report;
    }
}
