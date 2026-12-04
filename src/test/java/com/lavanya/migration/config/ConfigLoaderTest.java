package com.lavanya.migration.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoaderTest {

    @AfterEach
    void tearDown() {
        ConfigLoader.reset();
    }

    @Test
    void resolvesEnvVarPlaceholdersAndDefaults() {
        Map<String, String> fakeEnv = Map.of("DB_PASS", "s3cr3t$val", "ENV_NAME", "prod");

        assertEquals("s3cr3t$val",
                ConfigLoader.resolvePlaceholders("${DB_PASS}", fakeEnv::get));
        assertEquals("fallback_user",
                ConfigLoader.resolvePlaceholders("${MISSING_USER:fallback_user}", fakeEnv::get));
        assertEquals("jdbc:sqlserver://prod-db.local:1433",
                ConfigLoader.resolvePlaceholders("jdbc:sqlserver://${ENV_NAME:dev}-db.local:1433", fakeEnv::get));
        assertEquals("",
                ConfigLoader.resolvePlaceholders("${COMPLETELY_MISSING}", fakeEnv::get));
    }

    @Test
    void loadsPropertiesFileAndTypedGetters(@TempDir Path tempDir) throws IOException {
        Path cfg = tempDir.resolve("test.properties");
        Files.writeString(cfg, """
                sqlserver.url=jdbc:sqlserver://localhost:1433
                migration.threads=8
                migration.validate=true
                migration.tables=Employees, Departments , Salaries
                """);

        ConfigLoader.load(cfg.toString());

        assertEquals("jdbc:sqlserver://localhost:1433", ConfigLoader.getRequiredProperty("sqlserver.url"));
        assertEquals(8, ConfigLoader.getInt("migration.threads", 4));
        assertTrue(ConfigLoader.getBoolean("migration.validate", false));
        assertEquals(List.of("Employees", "Departments", "Salaries"), ConfigLoader.getList("migration.tables"));
        assertThrows(IllegalStateException.class, () -> ConfigLoader.getRequiredProperty("non.existent.key"));
    }

    @Test
    void supportsPerTableWatermarkOverride() {
        Properties props = new Properties();
        props.setProperty("migration.watermark-column", "UpdatedAt");
        props.setProperty("migration.watermark.Orders", "OrderSeqId");
        ConfigLoader.loadFromProperties(props);

        MigrationConfig config = MigrationConfig.fromConfigLoader();
        assertEquals("OrderSeqId", config.getWatermarkColumnForTable("Orders"));
        assertEquals("UpdatedAt", config.getWatermarkColumnForTable("Employees"));
    }
}
