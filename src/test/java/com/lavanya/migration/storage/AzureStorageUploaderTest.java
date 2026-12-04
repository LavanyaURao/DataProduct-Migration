package com.lavanya.migration.storage;

import com.lavanya.migration.config.MigrationConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AzureStorageUploaderTest {

    @Test
    void rejectsMissingFileSystem() {
        MigrationConfig config = new MigrationConfig();
        config.setAzureAuthMode("connection-string");
        config.setAzureFileSystem("");

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> new AzureStorageUploader(config));
        assertTrue(ex.getMessage().contains("azure.storage.file-system"));
    }

    @Test
    void rejectsMissingConnectionString() {
        MigrationConfig config = new MigrationConfig();
        config.setAzureAuthMode("connection-string");
        config.setAzureFileSystem("migration-container");
        config.setAzureConnectionString("");

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> new AzureStorageUploader(config));
        assertTrue(ex.getMessage().contains("azure.storage.connection-string"));
    }

    @Test
    void rejectsMissingSasCredentials() {
        MigrationConfig config = new MigrationConfig();
        config.setAzureAuthMode("sas");
        config.setAzureFileSystem("migration-container");
        config.setAzureAccountUrl("https://myacct.dfs.core.windows.net");
        config.setAzureSasToken("");

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> new AzureStorageUploader(config));
        assertTrue(ex.getMessage().contains("azure.storage.sas-token"));
    }

    @Test
    void rejectsUnsupportedAuthMode() {
        MigrationConfig config = new MigrationConfig();
        config.setAzureAuthMode("invalid-mode");
        config.setAzureFileSystem("migration-container");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new AzureStorageUploader(config));
        assertTrue(ex.getMessage().contains("Unsupported azure.storage.auth-mode"));
    }
}
