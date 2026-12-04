package com.lavanya.migration.config;

import com.lavanya.migration.model.MigrationMode;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Strongly-typed configuration snapshot built from ConfigLoader properties and optional CLI overrides.
 */
public class MigrationConfig {

    // Source (SQL Server / Azure SQL)
    private String sqlServerUrl;
    private String sqlServerUsername;
    private String sqlServerPassword;
    private String sqlServerSchema;
    private int fetchSize;

    // Staging (Azure Data Lake Storage Gen2)
    private String azureAuthMode;
    private String azureConnectionString;
    private String azureAccountUrl;
    private String azureSasToken;
    private String azureFileSystem;
    private String azureDirectory;

    // Target (Snowflake)
    private String snowflakeUrl;
    private String snowflakeUsername;
    private String snowflakePassword;
    private String snowflakePrivateKeyFile;
    private String snowflakePrivateKeyPassphrase;
    private String snowflakeDatabase;
    private String snowflakeSchema;
    private String snowflakeWarehouse;
    private String snowflakeRole;
    private String snowflakeStage;
    private String snowflakeFileFormat;
    private String snowflakeOnError;
    private String snowflakeAuditTable;
    private String snowflakeWatermarkTable;

    // Pipeline options
    private MigrationMode mode;
    private Path outputDir;
    private int threads;
    private int chunkSizeMb;
    private boolean streamGzip;
    private List<String> includeTables;
    private List<String> excludeTables;
    private String defaultWatermarkColumn;
    private String cdcStrategy;
    private boolean validate;
    private boolean validateOnly;
    private boolean keepLocalFiles;
    private boolean dryRun;
    private boolean resume;

    public static MigrationConfig fromConfigLoader() {
        MigrationConfig config = new MigrationConfig();

        // Source
        config.sqlServerUrl = ConfigLoader.getProperty("sqlserver.url", "");
        config.sqlServerUsername = ConfigLoader.getProperty("sqlserver.username", "");
        config.sqlServerPassword = ConfigLoader.getProperty("sqlserver.password", "");
        config.sqlServerSchema = ConfigLoader.getProperty("sqlserver.schema", "dbo");
        config.fetchSize = Math.max(100, ConfigLoader.getInt("sqlserver.fetch-size", 10_000));

        // Azure ADLS Gen2
        config.azureAuthMode = ConfigLoader.getProperty("azure.storage.auth-mode", "connection-string");
        config.azureConnectionString = ConfigLoader.getProperty("azure.storage.connection-string", "");
        config.azureAccountUrl = ConfigLoader.getProperty("azure.storage.account-url", "");
        config.azureSasToken = ConfigLoader.getProperty("azure.storage.sas-token", "");
        config.azureFileSystem = ConfigLoader.getProperty("azure.storage.file-system", "");
        config.azureDirectory = ConfigLoader.getProperty("azure.storage.directory", "");

        // Snowflake
        config.snowflakeUrl = ConfigLoader.getProperty("snowflake.url", "");
        config.snowflakeUsername = ConfigLoader.getProperty("snowflake.username", "");
        config.snowflakePassword = ConfigLoader.getProperty("snowflake.password", "");
        config.snowflakePrivateKeyFile = ConfigLoader.getProperty("snowflake.private-key-file", "");
        config.snowflakePrivateKeyPassphrase = ConfigLoader.getProperty("snowflake.private-key-passphrase", "");
        config.snowflakeDatabase = ConfigLoader.getProperty("snowflake.database", "");
        config.snowflakeSchema = ConfigLoader.getProperty("snowflake.schema", "PUBLIC");
        config.snowflakeWarehouse = ConfigLoader.getProperty("snowflake.warehouse", "");
        config.snowflakeRole = ConfigLoader.getProperty("snowflake.role", "");
        config.snowflakeStage = ConfigLoader.getProperty("snowflake.stage", "migration_stage");
        config.snowflakeFileFormat = ConfigLoader.getProperty("snowflake.file-format", "csv_gzip_format");
        config.snowflakeOnError = ConfigLoader.getProperty("snowflake.on-error", "ABORT_STATEMENT");
        config.snowflakeAuditTable = ConfigLoader.getProperty("snowflake.audit-table", "MIGRATION_AUDIT");
        config.snowflakeWatermarkTable = ConfigLoader.getProperty("snowflake.watermark-table", "MIGRATION_WATERMARKS");

        // Pipeline options
        config.mode = MigrationMode.fromString(ConfigLoader.getProperty("migration.mode", "full"));
        config.outputDir = Paths.get(ConfigLoader.getProperty("migration.output-dir", "output"));
        config.threads = Math.max(1, ConfigLoader.getInt("migration.threads", 4));
        config.chunkSizeMb = Math.max(1, ConfigLoader.getInt("migration.chunk-size-mb", 128));
        config.streamGzip = ConfigLoader.getBoolean("migration.stream-gzip", true);
        config.includeTables = ConfigLoader.getList("migration.tables");
        config.excludeTables = ConfigLoader.getList("migration.exclude-tables");
        config.defaultWatermarkColumn = ConfigLoader.getProperty("migration.watermark-column", "");
        config.cdcStrategy = ConfigLoader.getProperty("migration.cdc-strategy", "native-cdc");
        config.validate = ConfigLoader.getBoolean("migration.validate", true);
        config.validateOnly = false;
        config.keepLocalFiles = ConfigLoader.getBoolean("migration.keep-local-files", false);
        config.dryRun = ConfigLoader.getBoolean("migration.dry-run", false);
        config.resume = ConfigLoader.getBoolean("migration.resume", false);

        return config;
    }

    public String getWatermarkColumnForTable(String tableName) {
        String perTable = ConfigLoader.getProperty("migration.watermark." + tableName);
        if (perTable != null && !perTable.isBlank()) {
            return perTable;
        }
        return defaultWatermarkColumn;
    }

    public long getChunkSizeBytes() {
        return (long) chunkSizeMb * 1024L * 1024L;
    }

    // Getters & Setters
    public String getSqlServerUrl() { return sqlServerUrl; }
    public void setSqlServerUrl(String sqlServerUrl) { this.sqlServerUrl = sqlServerUrl; }

    public String getSqlServerUsername() { return sqlServerUsername; }
    public void setSqlServerUsername(String sqlServerUsername) { this.sqlServerUsername = sqlServerUsername; }

    public String getSqlServerPassword() { return sqlServerPassword; }
    public void setSqlServerPassword(String sqlServerPassword) { this.sqlServerPassword = sqlServerPassword; }

    public String getSqlServerSchema() { return sqlServerSchema; }
    public void setSqlServerSchema(String sqlServerSchema) { this.sqlServerSchema = sqlServerSchema; }

    public int getFetchSize() { return fetchSize; }
    public void setFetchSize(int fetchSize) { this.fetchSize = fetchSize; }

    public String getAzureAuthMode() { return azureAuthMode; }
    public void setAzureAuthMode(String azureAuthMode) { this.azureAuthMode = azureAuthMode; }

    public String getAzureConnectionString() { return azureConnectionString; }
    public void setAzureConnectionString(String azureConnectionString) { this.azureConnectionString = azureConnectionString; }

    public String getAzureAccountUrl() { return azureAccountUrl; }
    public void setAzureAccountUrl(String azureAccountUrl) { this.azureAccountUrl = azureAccountUrl; }

    public String getAzureSasToken() { return azureSasToken; }
    public void setAzureSasToken(String azureSasToken) { this.azureSasToken = azureSasToken; }

    public String getAzureFileSystem() { return azureFileSystem; }
    public void setAzureFileSystem(String azureFileSystem) { this.azureFileSystem = azureFileSystem; }

    public String getAzureDirectory() { return azureDirectory; }
    public void setAzureDirectory(String azureDirectory) { this.azureDirectory = azureDirectory; }

    public String getSnowflakeUrl() { return snowflakeUrl; }
    public void setSnowflakeUrl(String snowflakeUrl) { this.snowflakeUrl = snowflakeUrl; }

    public String getSnowflakeUsername() { return snowflakeUsername; }
    public void setSnowflakeUsername(String snowflakeUsername) { this.snowflakeUsername = snowflakeUsername; }

    public String getSnowflakePassword() { return snowflakePassword; }
    public void setSnowflakePassword(String snowflakePassword) { this.snowflakePassword = snowflakePassword; }

    public String getSnowflakePrivateKeyFile() { return snowflakePrivateKeyFile; }
    public void setSnowflakePrivateKeyFile(String snowflakePrivateKeyFile) { this.snowflakePrivateKeyFile = snowflakePrivateKeyFile; }

    public String getSnowflakePrivateKeyPassphrase() { return snowflakePrivateKeyPassphrase; }
    public void setSnowflakePrivateKeyPassphrase(String snowflakePrivateKeyPassphrase) { this.snowflakePrivateKeyPassphrase = snowflakePrivateKeyPassphrase; }

    public String getSnowflakeDatabase() { return snowflakeDatabase; }
    public void setSnowflakeDatabase(String snowflakeDatabase) { this.snowflakeDatabase = snowflakeDatabase; }

    public String getSnowflakeSchema() { return snowflakeSchema; }
    public void setSnowflakeSchema(String snowflakeSchema) { this.snowflakeSchema = snowflakeSchema; }

    public String getSnowflakeWarehouse() { return snowflakeWarehouse; }
    public void setSnowflakeWarehouse(String snowflakeWarehouse) { this.snowflakeWarehouse = snowflakeWarehouse; }

    public String getSnowflakeRole() { return snowflakeRole; }
    public void setSnowflakeRole(String snowflakeRole) { this.snowflakeRole = snowflakeRole; }

    public String getSnowflakeStage() { return snowflakeStage; }
    public void setSnowflakeStage(String snowflakeStage) { this.snowflakeStage = snowflakeStage; }

    public String getSnowflakeFileFormat() { return snowflakeFileFormat; }
    public void setSnowflakeFileFormat(String snowflakeFileFormat) { this.snowflakeFileFormat = snowflakeFileFormat; }

    public String getSnowflakeOnError() { return snowflakeOnError; }
    public void setSnowflakeOnError(String snowflakeOnError) { this.snowflakeOnError = snowflakeOnError; }

    public String getSnowflakeAuditTable() { return snowflakeAuditTable; }
    public void setSnowflakeAuditTable(String snowflakeAuditTable) { this.snowflakeAuditTable = snowflakeAuditTable; }

    public String getSnowflakeWatermarkTable() { return snowflakeWatermarkTable; }
    public void setSnowflakeWatermarkTable(String snowflakeWatermarkTable) { this.snowflakeWatermarkTable = snowflakeWatermarkTable; }

    public MigrationMode getMode() { return mode; }
    public void setMode(MigrationMode mode) { this.mode = mode; }

    public Path getOutputDir() { return outputDir; }
    public void setOutputDir(Path outputDir) { this.outputDir = outputDir; }

    public int getThreads() { return threads; }
    public void setThreads(int threads) { this.threads = Math.max(1, threads); }

    public int getChunkSizeMb() { return chunkSizeMb; }
    public void setChunkSizeMb(int chunkSizeMb) { this.chunkSizeMb = Math.max(1, chunkSizeMb); }

    public boolean isStreamGzip() { return streamGzip; }
    public void setStreamGzip(boolean streamGzip) { this.streamGzip = streamGzip; }

    public List<String> getIncludeTables() { return includeTables; }
    public void setIncludeTables(List<String> includeTables) { this.includeTables = includeTables; }

    public List<String> getExcludeTables() { return excludeTables; }
    public void setExcludeTables(List<String> excludeTables) { this.excludeTables = excludeTables; }

    public String getDefaultWatermarkColumn() { return defaultWatermarkColumn; }
    public void setDefaultWatermarkColumn(String defaultWatermarkColumn) { this.defaultWatermarkColumn = defaultWatermarkColumn; }

    public String getCdcStrategy() { return cdcStrategy; }
    public void setCdcStrategy(String cdcStrategy) { this.cdcStrategy = cdcStrategy; }

    public boolean isValidate() { return validate; }
    public void setValidate(boolean validate) { this.validate = validate; }

    public boolean isValidateOnly() { return validateOnly; }
    public void setValidateOnly(boolean validateOnly) { this.validateOnly = validateOnly; }

    public boolean isKeepLocalFiles() { return keepLocalFiles; }
    public void setKeepLocalFiles(boolean keepLocalFiles) { this.keepLocalFiles = keepLocalFiles; }

    public boolean isDryRun() { return dryRun; }
    public void setDryRun(boolean dryRun) { this.dryRun = dryRun; }

    public boolean isResume() { return resume; }
    public void setResume(boolean resume) { this.resume = resume; }
}
