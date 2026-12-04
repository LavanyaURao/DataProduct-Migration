package com.lavanya.migration.snowflake;

import com.lavanya.migration.config.ConfigLoader;
import com.lavanya.migration.config.MigrationConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

public class SnowflakeConnection {

    private static final Logger log = LoggerFactory.getLogger(SnowflakeConnection.class);

    public static Connection getConnection() throws SQLException, ClassNotFoundException {
        return getConnection(MigrationConfig.fromConfigLoader());
    }

    public static Connection getConnection(MigrationConfig config) throws SQLException, ClassNotFoundException {
        if (config.getSnowflakeUrl() == null || config.getSnowflakeUrl().isBlank()) {
            throw new IllegalStateException("Missing required configuration property: 'snowflake.url'");
        }

        Properties properties = buildConnectionProperties(config);

        // Explicitly load Snowflake JDBC Driver for fat-JAR reliability
        Class.forName("net.snowflake.client.jdbc.SnowflakeDriver");

        return DriverManager.getConnection(config.getSnowflakeUrl(), properties);
    }

    public static Properties buildConnectionProperties(MigrationConfig config) {
        Properties properties = new Properties();
        putIfPresent(properties, "user", config.getSnowflakeUsername());
        putIfPresent(properties, "db", config.getSnowflakeDatabase());
        putIfPresent(properties, "schema", config.getSnowflakeSchema());
        putIfPresent(properties, "warehouse", config.getSnowflakeWarehouse());
        putIfPresent(properties, "role", config.getSnowflakeRole());

        // Prefer key-pair authentication when configured; fall back to password auth
        if (config.getSnowflakePrivateKeyFile() != null && !config.getSnowflakePrivateKeyFile().isBlank()) {
            properties.put("authenticator", "SNOWFLAKE_JWT");
            properties.put("private_key_file", config.getSnowflakePrivateKeyFile());
            if (config.getSnowflakePrivateKeyPassphrase() != null
                    && !config.getSnowflakePrivateKeyPassphrase().isBlank()) {
                properties.put("private_key_file_pwd", config.getSnowflakePrivateKeyPassphrase());
            }
            log.debug("Using Snowflake key-pair (JWT) authentication");
        } else {
            putIfPresent(properties, "password", config.getSnowflakePassword());
            log.debug("Using Snowflake username/password authentication");
        }

        return properties;
    }

    public static void configureSession(Connection connection, MigrationConfig config) throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            if (isPresent(config.getSnowflakeRole())) {
                stmt.execute("USE ROLE " + config.getSnowflakeRole());
            }
            if (isPresent(config.getSnowflakeWarehouse())) {
                stmt.execute("USE WAREHOUSE " + config.getSnowflakeWarehouse());
            }
            if (isPresent(config.getSnowflakeDatabase())) {
                stmt.execute("USE DATABASE " + config.getSnowflakeDatabase());
            }
            if (isPresent(config.getSnowflakeSchema())) {
                stmt.execute("USE SCHEMA " + config.getSnowflakeSchema());
            }
        }
    }

    private static void putIfPresent(Properties properties, String key, String value) {
        if (isPresent(value)) {
            properties.put(key, value);
        }
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }
}