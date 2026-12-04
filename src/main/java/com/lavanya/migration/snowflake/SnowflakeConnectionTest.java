package com.lavanya.migration.snowflake;

import com.lavanya.migration.config.ConfigLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;

public class SnowflakeConnectionTest {

    private static final Logger log = LoggerFactory.getLogger(SnowflakeConnectionTest.class);

    public static void main(String[] args) {
        if (args.length != 1) {
            System.out.println("Usage: java -cp DataProductMigration.jar com.lavanya.migration.snowflake.SnowflakeConnectionTest <config-file>");
            System.exit(1);
        }

        ConfigLoader.load(args[0]);

        log.info("Testing connection to Snowflake...");
        try (Connection connection = SnowflakeConnection.getConnection()) {
            log.info("Snowflake connection successful! Product: {} {}",
                    connection.getMetaData().getDatabaseProductName(),
                    connection.getMetaData().getDatabaseProductVersion());
        } catch (Exception e) {
            log.error("Snowflake connection failed", e);
            System.exit(1);
        }
    }
}