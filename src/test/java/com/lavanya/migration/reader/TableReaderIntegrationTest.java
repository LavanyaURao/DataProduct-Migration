package com.lavanya.migration.reader;

import com.lavanya.migration.config.MigrationConfig;
import com.lavanya.migration.model.ExtractionResult;
import com.lavanya.migration.model.MigrationMode;
import com.lavanya.migration.model.TableMetadata;
import com.lavanya.migration.translator.DDLTranslator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TableReaderIntegrationTest {

    @Test
    void extractsFullAndIncrementalWatermarkSlices(@TempDir Path tempDir) throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:h2:mem:readertest;DB_CLOSE_DELAY=-1");
             Statement stmt = conn.createStatement()) {

            stmt.execute("CREATE SCHEMA IF NOT EXISTS DBO");
            stmt.execute("CREATE TABLE DBO.ORDERS (ORDER_ID INT PRIMARY KEY, AMOUNT DECIMAL(10,2))");
            stmt.execute("INSERT INTO DBO.ORDERS VALUES (1, 10.50), (2, 20.00), (3, 35.75), (4, 99.99)");

            MigrationConfig config = new MigrationConfig();
            config.setSqlServerSchema("DBO");
            config.setOutputDir(tempDir);
            config.setFetchSize(500);
            config.setChunkSizeMb(10);
            config.setStreamGzip(true);
            config.setMode(MigrationMode.FULL);

            List<TableMetadata> tables = DDLTranslator.discoverTables(conn, config);
            TableMetadata orders = tables.get(0);

            assertEquals(4L, TableReader.countSourceRows(conn, orders));

            ExtractionResult full = TableReader.extractFullTable(conn, orders, config);
            assertEquals(4L, full.rowCount());
            assertEquals(1, full.generatedFiles().size());

            // Now extract only rows with ORDER_ID > 2
            ExtractionResult inc = TableReader.extractIncrementalTable(conn, orders, config, "ORDER_ID", "2");
            assertEquals(2L, inc.rowCount());
            assertEquals("4", inc.maxWatermarkValue());
        }
    }
}
