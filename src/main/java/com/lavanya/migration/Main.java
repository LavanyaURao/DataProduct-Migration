package com.lavanya.migration;

import com.lavanya.migration.config.ConfigLoader;
import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.MigrationReport;
import com.lavanya.migration.pipeline.MigrationOrchestrator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

@Command(
        name = "data-product-migration",
        mixinStandardHelpOptions = true,
        version = "DataProduct-Migration 2.0.0",
        description = "Migrates tables and data from SQL Server / Azure SQL to Snowflake via ADLS Gen2 "
                + "with full, incremental watermark, and CDC modes."
)
public class Main implements Callable<Integer> {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    @Parameters(
            index = "0",
            arity = "0..1",
            paramLabel = "<config-file>",
            description = "Path to external config.properties file (can also be supplied via -c / --config)."
    )
    private String positionalConfigFile;

    @Option(
            names = {"-c", "--config"},
            paramLabel = "<file>",
            description = "Path to external config.properties file."
    )
    private String optionConfigFile;

    @Option(
            names = {"-m", "--mode"},
            paramLabel = "<mode>",
            description = "Migration mode: full, incremental, or cdc (overrides config)."
    )
    private String mode;

    @Option(
            names = {"-t", "--tables"},
            paramLabel = "<t1,t2>",
            description = "Comma-separated list of tables to include (overrides config)."
    )
    private String includeTables;

    @Option(
            names = {"-e", "--exclude-tables"},
            paramLabel = "<t1,t2>",
            description = "Comma-separated list of tables to exclude (overrides config)."
    )
    private String excludeTables;

    @Option(
            names = {"--threads"},
            paramLabel = "<n>",
            description = "Number of concurrent table migration worker threads (overrides config)."
    )
    private Integer threads;

    @Option(
            names = {"--dry-run"},
            description = "Discover schema and generate Snowflake DDL files locally without executing in Snowflake or ADLS."
    )
    private Boolean dryRun;

    @Option(
            names = {"--validate"},
            negatable = true,
            description = "Enable or disable post-load source vs. target row count validation (--no-validate to skip)."
    )
    private Boolean validate;

    @Option(
            names = {"--validate-only"},
            description = "Only run source vs. target row count reconciliation without extracting or loading data."
    )
    private boolean validateOnly;

    @Option(
            names = {"--resume"},
            description = "Skip tables that already succeeded in the most recent run in MIGRATION_AUDIT."
    )
    private Boolean resume;

    @Option(
            names = {"--keep-local-files"},
            description = "Keep local staging files in output-dir after upload and load."
    )
    private Boolean keepLocalFiles;

    public static void main(String[] args) {
        int exitCode = new CommandLine(new Main()).execute(args);
        System.exit(exitCode);
    }

    @Override
    public Integer call() {
        String configPath = (optionConfigFile != null && !optionConfigFile.isBlank())
                ? optionConfigFile
                : positionalConfigFile;

        if (configPath == null || configPath.isBlank()) {
            System.err.println("Error: Missing required configuration file. Provide <config-file> or --config <file>.");
            CommandLine.usage(this, System.err);
            return 2;
        }

        try {
            ConfigLoader.load(configPath);
            MigrationConfig config = buildEffectiveConfig();

            MigrationOrchestrator orchestrator = new MigrationOrchestrator(config);
            MigrationReport report = orchestrator.execute();

            if (report.hasFailures()) {
                log.error("Migration finished with {} failed table(s).", report.getFailedCount());
                return 1;
            }

            log.info("Migration completed successfully!");
            return 0;

        } catch (Exception e) {
            log.error("Migration pipeline failed: {}", e.getMessage(), e);
            return 1;
        }
    }

    public MigrationConfig buildEffectiveConfig() {
        MigrationConfig config = MigrationConfig.fromConfigLoader();
        if (mode != null && !mode.isBlank()) {
            config.setMode(MigrationMode.fromString(mode));
        }
        if (includeTables != null && !includeTables.isBlank()) {
            config.setIncludeTables(parseCsvList(includeTables));
        }
        if (excludeTables != null && !excludeTables.isBlank()) {
            config.setExcludeTables(parseCsvList(excludeTables));
        }
        if (threads != null) {
            config.setThreads(threads);
        }
        if (dryRun != null) {
            config.setDryRun(dryRun);
        }
        if (validate != null) {
            config.setValidate(validate);
        }
        config.setValidateOnly(validateOnly);
        if (resume != null) {
            config.setResume(resume);
        }
        if (keepLocalFiles != null) {
            config.setKeepLocalFiles(keepLocalFiles);
        }
        return config;
    }

    private static List<String> parseCsvList(String raw) {
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}