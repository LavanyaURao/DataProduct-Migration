package com.lavanya.migration.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.lavanya.migration.model.MigrationReport;
import com.lavanya.migration.model.TableMigrationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class ReportGenerator {

    private static final Logger log = LoggerFactory.getLogger(ReportGenerator.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    public static String formatConsoleSummary(MigrationReport report) {
        StringBuilder sb = new StringBuilder();
        String divider = "+--------------------------+---------------------+------------+------------+------------+---------+-----------+";

        sb.append("\n").append(divider).append("\n");
        sb.append(String.format("| %-105s |\n",
                "DATA PRODUCT MIGRATION SUMMARY  |  Run ID: " + report.getRunId()
                        + "  |  Mode: " + report.getMode()
                        + (report.isDryRun() ? " (DRY RUN)" : "")));
        sb.append(divider).append("\n");
        sb.append(String.format("| %-24s | %-19s | %10s | %10s | %10s | %-7s | %9s |\n",
                "Table", "Status", "Source", "Loaded", "Target", "Valid?", "Time (ms)"));
        sb.append(divider).append("\n");

        for (TableMigrationResult t : report.getTables()) {
            String validStr = !t.isValidated() ? "N/A" : (t.isRowCountMatched() ? "PASS" : "FAIL");
            sb.append(String.format("| %-24s | %-19s | %10d | %10d | %10d | %-7s | %9d |\n",
                    truncate(t.getTableName(), 24),
                    t.getStatus().name(),
                    t.getSourceRowCount(),
                    t.getLoadedRowCount(),
                    t.getTargetRowCount(),
                    validStr,
                    t.getDurationMs()));
        }

        sb.append(divider).append("\n");
        sb.append(String.format(
                "| Totals: %d table(s) | Succeeded: %d | Skipped: %d | Failed: %d | Rows Loaded: %d | Duration: %d ms\n",
                report.getTables().size(),
                report.getSucceededCount(),
                report.getSkippedCount(),
                report.getFailedCount(),
                report.getTotalRowsLoaded(),
                report.getTotalDurationMs()));
        sb.append(divider).append("\n");
        return sb.toString();
    }

    public static Path writeJsonReport(MigrationReport report, Path outputDir) throws IOException {
        Files.createDirectories(outputDir);
        Path reportPath = outputDir.resolve("migration_report_" + report.getRunId() + ".json");
        MAPPER.writeValue(reportPath.toFile(), report);
        log.info("Migration JSON report written to: {}", reportPath.toAbsolutePath());
        return reportPath;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) return "";
        return value.length() <= maxLen ? value : value.substring(0, maxLen - 3) + "...";
    }
}
