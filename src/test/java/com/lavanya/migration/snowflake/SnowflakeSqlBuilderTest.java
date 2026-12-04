package com.lavanya.migration.snowflake;

import com.lavanya.migration.cdc.CdcExtractor;
import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.ColumnMetadata;
import com.lavanya.migration.model.TableMetadata;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnowflakeSqlBuilderTest {

    private TableMetadata sampleTable() {
        return new TableMetadata(
                "dbo",
                "Employees",
                List.of(
                        new ColumnMetadata("EmployeeID", "int identity", 10, 0, false, "INTEGER"),
                        new ColumnMetadata("FirstName", "nvarchar", 100, 0, false, "VARCHAR(100)"),
                        new ColumnMetadata("Salary", "decimal", 12, 2, true, "NUMBER(12,2)")
                ),
                List.of("EmployeeID")
        );
    }

    @Test
    void buildsConfigurableCopyIntoSql() {
        MigrationConfig config = new MigrationConfig();
        config.setSnowflakeStage("prod_stage");
        config.setSnowflakeFileFormat("my_csv_gz");
        config.setSnowflakeOnError("ABORT_STATEMENT");

        String sql = SnowflakeDataLoader.buildCopyIntoSql(
                "Employees",
                List.of("2026/Employees_part_001.csv.gz", "2026/Employees_part_002.csv.gz"),
                config);

        assertEquals(
                "COPY INTO Employees FROM @prod_stage "
                        + "FILES = ('2026/Employees_part_001.csv.gz', '2026/Employees_part_002.csv.gz') "
                        + "FILE_FORMAT = (FORMAT_NAME = 'my_csv_gz') "
                        + "ON_ERROR = ABORT_STATEMENT",
                sql);
    }

    @Test
    void buildsIncrementalAndCdcMergeIntoSql() {
        TableMetadata table = sampleTable();

        String incrementalMerge = SnowflakeDataLoader.buildMergeIntoSql(table, "Employees_STG", false);
        assertTrue(incrementalMerge.contains("MERGE INTO Employees AS tgt USING Employees_STG AS src ON tgt.EmployeeID = src.EmployeeID"));
        assertTrue(incrementalMerge.contains("WHEN MATCHED THEN UPDATE SET tgt.FirstName = src.FirstName, tgt.Salary = src.Salary"));
        assertTrue(incrementalMerge.contains("WHEN NOT MATCHED THEN INSERT (EmployeeID, FirstName, Salary) VALUES (src.EmployeeID, src.FirstName, src.Salary)"));
        assertFalse(incrementalMerge.contains("THEN DELETE"));

        String cdcMerge = SnowflakeDataLoader.buildMergeIntoSql(table, "Employees_STG", true);
        assertTrue(cdcMerge.contains("WHEN MATCHED AND src.__CDC_OPERATION = 'D' THEN DELETE"));
        assertTrue(cdcMerge.contains("WHEN MATCHED AND src.__CDC_OPERATION != 'D' THEN UPDATE SET"));
        assertTrue(cdcMerge.contains("WHEN NOT MATCHED AND src.__CDC_OPERATION != 'D' THEN INSERT"));
    }

    @Test
    void buildsSqlServerCdcAndChangeTrackingQueries() {
        TableMetadata table = sampleTable();

        String cdcSql = CdcExtractor.buildNativeCdcQuery("dbo_Employees", table);
        assertTrue(cdcSql.contains("FROM cdc.fn_cdc_get_net_changes_dbo_Employees(?, ?, 'all')"));
        assertTrue(cdcSql.contains("AS __CDC_OPERATION"));

        String ctSql = CdcExtractor.buildChangeTrackingQuery(table);
        assertTrue(ctSql.contains("FROM CHANGETABLE(CHANGES dbo.Employees, ?) AS ct"));
        assertTrue(ctSql.contains("COALESCE(t.EmployeeID, ct.EmployeeID) AS EmployeeID"));
    }

    @Test
    void configuresKeyPairJwtAuthenticationProperties() {
        MigrationConfig config = new MigrationConfig();
        config.setSnowflakeUsername("svc_migrator");
        config.setSnowflakePrivateKeyFile("/keys/rsa_key.p8");
        config.setSnowflakePrivateKeyPassphrase("topsecret");
        config.setSnowflakeRole("SYSADMIN");

        Properties props = SnowflakeConnection.buildConnectionProperties(config);
        assertEquals("SNOWFLAKE_JWT", props.getProperty("authenticator"));
        assertEquals("/keys/rsa_key.p8", props.getProperty("private_key_file"));
        assertEquals("topsecret", props.getProperty("private_key_file_pwd"));
        assertFalse(props.containsKey("password"));
    }
}
