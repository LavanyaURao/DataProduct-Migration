package com.lavanya.migration.translator;

import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.TableMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DDLTranslatorIntegrationTest {

    @Test
    void discoversTablesPreservesPrimaryKeysAndRespectsFilters(@TempDir Path tempDir) throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:h2:mem:ddltest;DB_CLOSE_DELAY=-1");
             Statement stmt = conn.createStatement()) {

            stmt.execute("CREATE SCHEMA IF NOT EXISTS DBO");
            stmt.execute("""
                    CREATE TABLE DBO.EMPLOYEES (
                        EMPLOYEE_ID INT PRIMARY KEY,
                        FIRST_NAME VARCHAR(100) NOT NULL,
                        SALARY DECIMAL(12, 2),
                        HIRE_DATE DATE
                    )
                    """);
            stmt.execute("""
                    CREATE TABLE DBO.AUDIT_SCRATCH (
                        ID INT PRIMARY KEY
                    )
                    """);

            MigrationConfig config = new MigrationConfig();
            config.setSqlServerSchema("DBO");
            config.setOutputDir(tempDir);
            config.setMode(MigrationMode.FULL);
            config.setExcludeTables(List.of("AUDIT_SCRATCH"));

            List<TableMetadata> tables = DDLTranslator.translateAllTables(conn, config);

            assertEquals(1, tables.size());
            TableMetadata emp = tables.get(0);
            assertEquals("EMPLOYEES", emp.tableName());
            assertEquals(List.of("EMPLOYEE_ID"), emp.primaryKeyColumns());

            Path sqlFile = tempDir.resolve("EMPLOYEES.sql");
            assertTrue(Files.exists(sqlFile));
            String fullDdl = Files.readString(sqlFile);
            assertTrue(fullDdl.contains("CREATE OR REPLACE TABLE EMPLOYEES"));
            assertTrue(fullDdl.contains("EMPLOYEE_ID INTEGER NOT NULL"));
            assertTrue(fullDdl.contains("FIRST_NAME VARCHAR(100) NOT NULL"));
            assertTrue(fullDdl.contains("SALARY NUMBER(12,2)"));
            assertTrue(fullDdl.contains("PRIMARY KEY (EMPLOYEE_ID)"));

            String incDdl = DDLTranslator.generateDDL(emp, MigrationMode.INCREMENTAL);
            assertTrue(incDdl.startsWith("CREATE TABLE IF NOT EXISTS EMPLOYEES"));
        }
    }

    @Test
    void quotesReservedKeywordsAndSpecialIdentifiers() {
        assertEquals("\"ORDER\"", DDLTranslator.quoteIdentifierIfNeeded("ORDER"));
        assertEquals("\"First Name\"", DDLTranslator.quoteIdentifierIfNeeded("First Name"));
        assertEquals("EmployeeID", DDLTranslator.quoteIdentifierIfNeeded("EmployeeID"));
    }
}
