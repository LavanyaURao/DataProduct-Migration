package com.lavanya.migration.snowflake;

import com.lavanya.migration.config.MigrationConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Stream;

public class SnowflakeDDLExecutor {

    private static final Logger log = LoggerFactory.getLogger(SnowflakeDDLExecutor.class);

    public static void executeAllDDL() throws SQLException, ClassNotFoundException, IOException {
        MigrationConfig config = MigrationConfig.fromConfigLoader();
        executeAllDDL(config);
    }

    public static void executeAllDDL(MigrationConfig config)
            throws SQLException, ClassNotFoundException, IOException {
        Path outputDir = config.getOutputDir() != null ? config.getOutputDir() : Paths.get("output");

        try (Connection connection = SnowflakeConnection.getConnection(config)) {
            SnowflakeConnection.configureSession(connection, config);

            List<Path> sqlFiles;
            try (Stream<Path> paths = Files.walk(outputDir)) {
                sqlFiles = paths
                        .filter(Files::isRegularFile)
                        .filter(path -> path.toString().endsWith(".sql"))
                        .sorted()
                        .toList();
            }

            for (Path sqlFile : sqlFiles) {
                executeDDLFile(connection, sqlFile);
            }

            log.info("Executed {} DDL file(s) in Snowflake", sqlFiles.size());
        }
    }

    public static void executeDDLFile(Connection connection, Path filePath) throws IOException, SQLException {
        String sql = Files.readString(filePath, StandardCharsets.UTF_8);
        executeDDL(connection, filePath.getFileName().toString(), sql);
    }

    public static void executeDDL(Connection connection, String label, String sql) throws SQLException {
        log.info("Executing Snowflake DDL: {}", label);
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
        log.info("Snowflake DDL succeeded: {}", label);
    }
}