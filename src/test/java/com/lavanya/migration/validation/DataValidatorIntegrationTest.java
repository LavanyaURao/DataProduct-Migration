package com.lavanya.migration.validation;

import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.TableMetadata;
import com.lavanya.migration.model.TableMigrationResult;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataValidatorIntegrationTest {

    @Test
    void passesWhenSourceAndTargetRowCountsMatch() throws Exception {
        try (Connection src = DriverManager.getConnection("jdbc:h2:mem:val_src_ok;DB_CLOSE_DELAY=-1");
             Connection tgt = DriverManager.getConnection("jdbc:h2:mem:val_tgt_ok;DB_CLOSE_DELAY=-1");
             Statement s1 = src.createStatement();
             Statement s2 = tgt.createStatement()) {

            s1.execute("CREATE SCHEMA IF NOT EXISTS DBO");
            s1.execute("CREATE TABLE DBO.PROJECTS (ID INT PRIMARY KEY, NAME VARCHAR(50))");
            s1.execute("INSERT INTO DBO.PROJECTS VALUES (1, 'Alpha'), (2, 'Beta'), (3, 'Gamma')");

            s2.execute("CREATE TABLE PROJECTS (ID INT PRIMARY KEY, NAME VARCHAR(50))");
            s2.execute("INSERT INTO PROJECTS VALUES (1, 'Alpha'), (2, 'Beta'), (3, 'Gamma')");

            TableMetadata table = new TableMetadata("DBO", "PROJECTS", List.of(), List.of("ID"));
            TableMigrationResult result = new TableMigrationResult("PROJECTS", MigrationMode.FULL);

            DataValidator.validateRowCounts(src, tgt, table, result);

            assertTrue(result.isValidated());
            assertTrue(result.isRowCountMatched());
            assertEquals(3L, result.getSourceRowCount());
            assertEquals(3L, result.getTargetRowCount());
            assertEquals(TableMigrationResult.Status.SUCCESS, result.getStatus());
            assertFalse(result.isFailure());
        }
    }

    @Test
    void flagsValidationMismatchWhenTargetIsMissingRows() throws Exception {
        try (Connection src = DriverManager.getConnection("jdbc:h2:mem:val_src_bad;DB_CLOSE_DELAY=-1");
             Connection tgt = DriverManager.getConnection("jdbc:h2:mem:val_tgt_bad;DB_CLOSE_DELAY=-1");
             Statement s1 = src.createStatement();
             Statement s2 = tgt.createStatement()) {

            s1.execute("CREATE SCHEMA IF NOT EXISTS DBO");
            s1.execute("CREATE TABLE DBO.SALARIES (ID INT PRIMARY KEY, AMOUNT INT)");
            s1.execute("INSERT INTO DBO.SALARIES VALUES (1, 100), (2, 200), (3, 300)");

            s2.execute("CREATE TABLE SALARIES (ID INT PRIMARY KEY, AMOUNT INT)");
            s2.execute("INSERT INTO SALARIES VALUES (1, 100), (2, 200)");

            TableMetadata table = new TableMetadata("DBO", "SALARIES", List.of(), List.of("ID"));
            TableMigrationResult result = new TableMigrationResult("SALARIES", MigrationMode.FULL);

            DataValidator.validateRowCounts(src, tgt, table, result);

            assertTrue(result.isValidated());
            assertFalse(result.isRowCountMatched());
            assertEquals(3L, result.getSourceRowCount());
            assertEquals(2L, result.getTargetRowCount());
            assertEquals(TableMigrationResult.Status.VALIDATION_MISMATCH, result.getStatus());
            assertTrue(result.isFailure());
            assertNotNull(result.getErrorMessage());
            assertTrue(result.getErrorMessage().contains("mismatch"));
        }
    }
}
