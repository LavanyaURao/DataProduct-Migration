package com.lavanya.migration.db;

import com.lavanya.migration.config.ConfigLoader;
import com.lavanya.migration.config.MigrationConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseConnection {

    public static Connection getConnection() throws SQLException {
        String url = ConfigLoader.getRequiredProperty("sqlserver.url");
        String username = ConfigLoader.getProperty("sqlserver.username", "");
        String password = ConfigLoader.getProperty("sqlserver.password", "");
        return openConnection(url, username, password);
    }

    public static Connection getConnection(MigrationConfig config) throws SQLException {
        if (config.getSqlServerUrl() == null || config.getSqlServerUrl().isBlank()) {
            throw new IllegalStateException("Missing required configuration property: 'sqlserver.url'");
        }
        return openConnection(config.getSqlServerUrl(), config.getSqlServerUsername(), config.getSqlServerPassword());
    }

    private static Connection openConnection(String url, String username, String password) throws SQLException {
        if (url.startsWith("jdbc:sqlserver:")) {
            try {
                Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            } catch (ClassNotFoundException ignored) {
                // DriverManager service discovery will still attempt to load available drivers
            }
        }
        return DriverManager.getConnection(url, username, password);
    }
}