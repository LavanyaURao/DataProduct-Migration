package com.lavanya.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainCliTest {

    @Test
    void executesEndToEndDryRunAgainstH2ViaCliFlags(@TempDir Path tempDir) throws Exception {
        String jdbcUrl = "jdbc:h2:mem:clitest;DB_CLOSE_DELAY=-1";
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE SCHEMA IF NOT EXISTS DBO");
            stmt.execute("CREATE TABLE DBO.DEPARTMENTS (DEPT_ID INT PRIMARY KEY, DEPT_NAME VARCHAR(50) NOT NULL)");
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
                "--tables", "DEPARTMENTS"
        );

        assertEquals(0, exitCode);
        assertTrue(Files.exists(outDir.resolve("DEPARTMENTS.sql")));
    }

    @Test
    void returnsNonZeroExitCodeWhenConfigFileIsMissing() {
        int exitCode = new CommandLine(new Main()).execute();
        assertEquals(2, exitCode);
    }
}
