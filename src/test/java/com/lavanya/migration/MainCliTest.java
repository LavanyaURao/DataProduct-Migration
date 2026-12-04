package com.lavanya.migration;

import com.lavanya.migration.config.ConfigLoader;
import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.MigrationMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainCliTest {

    @AfterEach
    void tearDown() {
        ConfigLoader.reset();
    }

    @Test
    void executesEndToEndDryRunAgainstH2ViaCliFlags(@TempDir Path tempDir) throws Exception {
        String jdbcUrl = "jdbc:h2:mem:clitest;DB_CLOSE_DELAY=-1";
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE SCHEMA IF NOT EXISTS DBO");
            stmt.execute("CREATE TABLE DBO.DEPARTMENTS (DEPT_ID INT PRIMARY KEY, DEPT_NAME VARCHAR(50) NOT NULL)");
            stmt.execute("CREATE TABLE DBO.TEMP_SKIP (ID INT PRIMARY KEY)");
        }

        Path outDir = tempDir.resolve("out");
        Path configFile = tempDir.resolve("config.properties");
        Files.writeString(configFile, """
                sqlserver.url=%s
                sqlserver.username=sa
                sqlserver.password=
                sqlserver.schema=DBO
                migration.output-dir=%s
                """.formatted(jdbcUrl, outDir.toString().replace("\\", "/")));

        int exitCode = new CommandLine(new Main()).execute(
                "--config", configFile.toString(),
                "--mode", "full",
                "--dry-run",
                "--exclude-tables", "TEMP_SKIP"
        );

        assertEquals(0, exitCode);
        assertTrue(Files.exists(outDir.resolve("DEPARTMENTS.sql")));
        assertFalse(Files.exists(outDir.resolve("TEMP_SKIP.sql")));
    }

    @Test
    void supportsLegacyPositionalConfigArgument(@TempDir Path tempDir) throws Exception {
        String jdbcUrl = "jdbc:h2:mem:clitest_pos;DB_CLOSE_DELAY=-1";
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE SCHEMA IF NOT EXISTS DBO");
            stmt.execute("CREATE TABLE DBO.PROJECTS (ID INT PRIMARY KEY)");
        }

        Path outDir = tempDir.resolve("out_pos");
        Path configFile = tempDir.resolve("legacy.properties");
        Files.writeString(configFile, """
                sqlserver.url=%s
                sqlserver.username=sa
                sqlserver.password=
                sqlserver.schema=DBO
                migration.output-dir=%s
                migration.dry-run=true
                """.formatted(jdbcUrl, outDir.toString().replace("\\", "/")));

        int exitCode = new CommandLine(new Main()).execute(configFile.toString());

        assertEquals(0, exitCode);
        assertTrue(Files.exists(outDir.resolve("PROJECTS.sql")));
    }

    @Test
    void cliFlagsOverrideConfigProperties() {
        Properties props = new Properties();
        props.setProperty("migration.mode", "full");
        props.setProperty("migration.threads", "2");
        props.setProperty("migration.validate", "true");
        ConfigLoader.loadFromProperties(props);

        Main cmd = new Main();
        new CommandLine(cmd).parseArgs(
                "-c", "dummy.properties",
                "-m", "cdc",
                "--threads", "8",
                "--no-validate",
                "--resume",
                "--keep-local-files",
                "-t", "Employees,Salaries"
        );

        MigrationConfig effective = cmd.buildEffectiveConfig();
        assertEquals(MigrationMode.CDC, effective.getMode());
        assertEquals(8, effective.getThreads());
        assertFalse(effective.isValidate());
        assertTrue(effective.isResume());
        assertTrue(effective.isKeepLocalFiles());
        assertEquals(List.of("Employees", "Salaries"), effective.getIncludeTables());
    }

    @Test
    void returnsNonZeroExitCodeWhenConfigFileIsMissing() {
        int exitCode = new CommandLine(new Main()).execute();
        assertEquals(2, exitCode);
    }
}
