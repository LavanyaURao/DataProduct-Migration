package com.lavanya.migration.snowflake;

import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.ColumnMetadata;
import com.lavanya.migration.model.LoadResult;
import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.TableMetadata;
import com.lavanya.migration.model.TableMigrationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SnowflakeComponentsTest {

    @Test
    void executesDdlFileAgainstDatabase(@TempDir Path tempDir) throws Exception {
        Path ddlFile = tempDir.resolve("EMPLOYEES.sql");
        Files.writeString(ddlFile, "CREATE TABLE EMPLOYEES (ID INT PRIMARY KEY, NAME VARCHAR(100) NOT NULL);");

        try (Connection conn = DriverManager.getConnection("jdbc:h2:mem:sf_ddl_test;DB_CLOSE_DELAY=-1")) {
            SnowflakeDDLExecutor.executeDDLFile(conn, ddlFile);

            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM EMPLOYEES")) {
                assertTrue(rs.next());
                assertEquals(0L, rs.getLong(1));
            }
        }
    }

    @Test
    void parsesSnowflakeCopyIntoResultSetAcrossMultipleChunks() throws Exception {
        Connection conn = mock(Connection.class);
        Statement stmt = mock(Statement.class);
        ResultSet rs = mock(ResultSet.class);
        ResultSetMetaData md = mock(ResultSetMetaData.class);

        when(conn.createStatement()).thenReturn(stmt);
        when(stmt.executeQuery(anyString())).thenReturn(rs);
        when(rs.getMetaData()).thenReturn(md);

        when(md.getColumnCount()).thenReturn(4);
        when(md.getColumnLabel(1)).thenReturn("rows_parsed");
        when(md.getColumnLabel(2)).thenReturn("rows_loaded");
        when(md.getColumnLabel(3)).thenReturn("errors_seen");
        when(md.getColumnLabel(4)).thenReturn("first_error");

        // Simulate 2 chunk files loaded, second chunk has 2 bad rows
        when(rs.next()).thenReturn(true, true, false);
        when(rs.getLong(1)).thenReturn(1000L, 500L);
        when(rs.getLong(2)).thenReturn(1000L, 498L);
        when(rs.getLong(3)).thenReturn(0L, 2L);
        when(rs.getString(4)).thenReturn(null, "Numeric value 'abc' is not recognized");

        MigrationConfig config = new MigrationConfig();
        config.setSnowflakeStage("migration_stage");
        config.setSnowflakeFileFormat("csv_gzip_format");
        config.setSnowflakeOnError("CONTINUE");

        LoadResult res = SnowflakeDataLoader.loadTableFiles(
                conn,
                "Orders",
                List.of("Orders_part_001.csv.gz", "Orders_part_002.csv.gz"),
                config);

        assertEquals(1500L, res.rowsParsed());
        assertEquals(1498L, res.rowsLoaded());
        assertEquals(2L, res.errorsSeen());
        assertTrue(res.hasErrors());
        assertEquals("Numeric value 'abc' is not recognized", res.firstError());
    }

    @Test
    void executesCdcTempStageCopyMergeAndCleanup() throws Exception {
        Connection conn = mock(Connection.class);
        Statement stmt = mock(Statement.class);
        ResultSet rs = mock(ResultSet.class);
        ResultSetMetaData md = mock(ResultSetMetaData.class);

        when(conn.createStatement()).thenReturn(stmt);
        when(stmt.executeQuery(anyString())).thenReturn(rs);
        when(rs.getMetaData()).thenReturn(md);
        when(md.getColumnCount()).thenReturn(3);
        when(md.getColumnLabel(1)).thenReturn("rows_parsed");
        when(md.getColumnLabel(2)).thenReturn("rows_loaded");
        when(md.getColumnLabel(3)).thenReturn("errors_seen");
        when(rs.next()).thenReturn(true, false);
        when(rs.getLong(1)).thenReturn(25L);
        when(rs.getLong(2)).thenReturn(25L);
        when(rs.getLong(3)).thenReturn(0L);

        MigrationConfig config = new MigrationConfig();
        config.setMode(MigrationMode.CDC);
        config.setSnowflakeStage("migration_stage");
        config.setSnowflakeFileFormat("csv_gzip_format");
        config.setSnowflakeOnError("ABORT_STATEMENT");

        TableMetadata table = new TableMetadata(
                "dbo",
                "Employees",
                List.of(
                        new ColumnMetadata("Id", "int", 10, 0, false, "INTEGER"),
                        new ColumnMetadata("Name", "varchar", 100, 0, false, "VARCHAR(100)")
                ),
                List.of("Id")
        );

        LoadResult res = SnowflakeDataLoader.loadAndMergeIncremental(
                conn, table, List.of("Employees_cdc.csv.gz"), config);

        assertEquals("Employees", res.tableName());
        assertEquals(25L, res.rowsLoaded());
        assertFalse(res.hasErrors());
        verify(stmt, atLeastOnce()).execute(org.mockito.ArgumentMatchers.contains("CREATE TEMPORARY TABLE"));
        verify(stmt, atLeastOnce()).execute(org.mockito.ArgumentMatchers.contains("ADD COLUMN __CDC_OPERATION"));
        verify(stmt, atLeastOnce()).execute(org.mockito.ArgumentMatchers.contains("MERGE INTO Employees"));
        verify(stmt, atLeastOnce()).execute(org.mockito.ArgumentMatchers.contains("DROP TABLE IF EXISTS"));
    }

    @Test
    void persistsAuditAndWatermarksInMetadataStore() throws Exception {
        // Use H2 in standard mode with TIMESTAMP_NTZ domain alias to emulate Snowflake types
        try (Connection conn = DriverManager.getConnection("jdbc:h2:mem:meta_test;DB_CLOSE_DELAY=-1");
             Statement init = conn.createStatement()) {
            init.execute("CREATE DOMAIN IF NOT EXISTS TIMESTAMP_NTZ AS TIMESTAMP");

            MigrationConfig config = new MigrationConfig();
            config.setSnowflakeAuditTable("MIGRATION_AUDIT");
            config.setSnowflakeWatermarkTable("MIGRATION_WATERMARKS");

            MigrationMetadataStore.ensureMetadataTables(conn, config);

            TableMigrationResult r1 = new TableMigrationResult("Employees", MigrationMode.FULL);
            r1.setStatus(TableMigrationResult.Status.SUCCESS);
            r1.setSourceRowCount(200);
            r1.setLoadedRowCount(200);
            r1.setTargetRowCount(200);
            r1.setDurationMs(350);

            TableMigrationResult r2 = new TableMigrationResult("Salaries", MigrationMode.FULL);
            r2.setStatus(TableMigrationResult.Status.FAILED);
            r2.setErrorMessage("Simulated network timeout");
            r2.setDurationMs(120);

            MigrationMetadataStore.recordAudit(conn, config, "run_42", r1);
            MigrationMetadataStore.recordAudit(conn, config, "run_42", r2);

            Set<String> completed = MigrationMetadataStore.getCompletedTablesFromLatestRun(conn, config);
            assertEquals(Set.of("employees"), completed);

            byte[] lsn1 = new byte[]{0x00, 0x00, 0x01, 0x2A};
            byte[] lsn2 = new byte[]{0x00, 0x00, 0x01, 0x3F};
            MigrationMetadataStore.saveWatermark(conn, config, "Employees", "UpdatedAt", "2026-07-20T10:00:00", lsn1);
            assertEquals("2026-07-20T10:00:00",
                    MigrationMetadataStore.getLastWatermark(conn, config, "Employees"));
            assertArrayEquals(lsn1, MigrationMetadataStore.getLastLsn(conn, config, "Employees"));

            // Update existing watermark via MERGE
            MigrationMetadataStore.saveWatermark(conn, config, "Employees", "UpdatedAt", "2026-07-21T15:30:00", lsn2);
            assertEquals("2026-07-21T15:30:00",
                    MigrationMetadataStore.getLastWatermark(conn, config, "Employees"));
            assertArrayEquals(lsn2, MigrationMetadataStore.getLastLsn(conn, config, "Employees"));
        }
    }
}
