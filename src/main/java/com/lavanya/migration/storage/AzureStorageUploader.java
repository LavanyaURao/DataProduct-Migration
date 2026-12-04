package com.lavanya.migration.storage;

import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.storage.file.datalake.DataLakeFileClient;
import com.azure.storage.file.datalake.DataLakeFileSystemClient;
import com.azure.storage.file.datalake.DataLakeServiceClient;
import com.azure.storage.file.datalake.DataLakeServiceClientBuilder;
import com.lavanya.migration.config.MigrationConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public class AzureStorageUploader {

    private static final Logger log = LoggerFactory.getLogger(AzureStorageUploader.class);

    private static volatile DataLakeFileSystemClient defaultFileSystemClient;
    private static volatile String defaultDirectory = "";

    private final DataLakeFileSystemClient fileSystemClient;
    private final String directory;

    public AzureStorageUploader(MigrationConfig config) {
        this.fileSystemClient = buildFileSystemClient(config);
        this.directory = normalizeDirectory(config.getAzureDirectory());
    }

    /**
     * Backward-compatible static initializer.
     */
    public static void initialize() {
        MigrationConfig config = MigrationConfig.fromConfigLoader();
        defaultFileSystemClient = buildFileSystemClient(config);
        defaultDirectory = normalizeDirectory(config.getAzureDirectory());
    }

    /**
     * Backward-compatible static upload of all .gz files in output/.
     */
    public static void uploadAllFiles() throws IOException {
        if (defaultFileSystemClient == null) {
            throw new IllegalStateException("AzureStorageUploader has not been initialized.");
        }
        try (Stream<Path> paths = Files.walk(Paths.get("output"))) {
            List<Path> gzFiles = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".gz"))
                    .toList();
            for (Path gzFile : gzFiles) {
                uploadToClient(defaultFileSystemClient, defaultDirectory, gzFile);
            }
        }
    }

    /**
     * Thread-safe upload of one or more GZIP chunk files for a table.
     * Returns the relative remote paths inside the ADLS Gen2 container.
     */
    public List<String> uploadFiles(List<Path> files) throws IOException {
        List<String> remotePaths = new ArrayList<>();
        for (Path file : files) {
            String remotePath = uploadToClient(fileSystemClient, directory, file);
            remotePaths.add(remotePath);
        }
        return remotePaths;
    }

    public String uploadFile(Path filePath) throws IOException {
        return uploadToClient(fileSystemClient, directory, filePath);
    }

    private static String uploadToClient(DataLakeFileSystemClient fsClient,
                                         String directory,
                                         Path filePath) throws IOException {
        String fileName = filePath.getFileName().toString();
        String remotePath = directory.isEmpty() ? fileName : directory + "/" + fileName;
        long sizeBytes = Files.size(filePath);

        log.info("Uploading {} ({} bytes) to ADLS Gen2 path '{}'", fileName, sizeBytes, remotePath);

        DataLakeFileClient fileClient = fsClient.getFileClient(remotePath);
        if (!fileClient.exists()) {
            fileClient.create();
        }

        try (InputStream inputStream = Files.newInputStream(filePath)) {
            fileClient.upload(inputStream, sizeBytes, true);
        }

        log.info("Uploaded {} to ADLS Gen2", remotePath);
        return remotePath;
    }

    private static DataLakeFileSystemClient buildFileSystemClient(MigrationConfig config) {
        String fileSystem = config.getAzureFileSystem();
        if (fileSystem == null || fileSystem.isBlank()) {
            throw new IllegalStateException("Missing required configuration property: 'azure.storage.file-system'");
        }

        String authMode = config.getAzureAuthMode() == null
                ? "connection-string"
                : config.getAzureAuthMode().trim().toLowerCase();

        DataLakeServiceClientBuilder builder = new DataLakeServiceClientBuilder();

        switch (authMode) {
            case "connection-string" -> {
                if (config.getAzureConnectionString() == null || config.getAzureConnectionString().isBlank()) {
                    throw new IllegalStateException(
                            "Missing required configuration property: 'azure.storage.connection-string'");
                }
                builder.connectionString(config.getAzureConnectionString());
                log.info("Connecting to ADLS Gen2 using connection string (container='{}')", fileSystem);
            }
            case "sas" -> {
                requireAccountUrl(config);
                if (config.getAzureSasToken() == null || config.getAzureSasToken().isBlank()) {
                    throw new IllegalStateException(
                            "Missing required configuration property: 'azure.storage.sas-token'");
                }
                builder.endpoint(config.getAzureAccountUrl()).sasToken(config.getAzureSasToken());
                log.info("Connecting to ADLS Gen2 using SAS token (container='{}')", fileSystem);
            }
            case "managed-identity", "default-credential" -> {
                requireAccountUrl(config);
                builder.endpoint(config.getAzureAccountUrl())
                        .credential(new DefaultAzureCredentialBuilder().build());
                log.info("Connecting to ADLS Gen2 using DefaultAzureCredential / Managed Identity (container='{}')",
                        fileSystem);
            }
            default -> throw new IllegalArgumentException(
                    "Unsupported azure.storage.auth-mode: '" + authMode
                            + "'. Valid values: connection-string, sas, managed-identity");
        }

        DataLakeServiceClient serviceClient = builder.buildClient();
        return serviceClient.getFileSystemClient(fileSystem);
    }

    private static void requireAccountUrl(MigrationConfig config) {
        if (config.getAzureAccountUrl() == null || config.getAzureAccountUrl().isBlank()) {
            throw new IllegalStateException(
                    "Missing required configuration property: 'azure.storage.account-url'");
        }
    }

    private static String normalizeDirectory(String dir) {
        if (dir == null || dir.isBlank()) {
            return "";
        }
        String trimmed = dir.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}