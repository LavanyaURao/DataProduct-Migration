package com.lavanya.migration.validation;

import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.MigrationReport;
import com.lavanya.migration.model.TableMigrationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportGeneratorTest {

    @Test
    void formatsConsoleSummaryAndWritesJsonReport(@TempDir Path tempDir) throws Exception {
        MigrationReport report = new MigrationReport("run_001", MigrationMode.FULL, false, Instant.now());

        TableMigrationResult ok = new TableMigrationResult("Employees", MigrationMode.FULL);
        ok.setSourceRowCount(200);
        ok.setLoadedRowCount(200);
        ok.setTargetRowCount(200);
        ok.setValidated(true);
        ok.setRowCountMatched(true);
        ok.setDurationMs(420);
        report.getTables().add(ok);

        report.setCompletedAt(Instant.now());
        report.setTotalDurationMs(450);

        String console = ReportGenerator.formatConsoleSummary(report);
        assertTrue(console.contains("Employees"));
        assertTrue(console.contains("PASS"));
        assertTrue(console.contains("Succeeded: 1"));
        assertFalse(report.hasFailures());

        Path jsonFile = ReportGenerator.writeJsonReport(report, tempDir);
        assertTrue(Files.exists(jsonFile));
        String json = Files.readString(jsonFile);
        assertTrue(json.contains("\"runId\" : \"run_001\""));
        assertTrue(json.contains("\"tableName\" : \"Employees\""));
    }
}
