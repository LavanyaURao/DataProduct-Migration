package com.lavanya.migration.translator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class DDLWriter {

    private static final Logger log = LoggerFactory.getLogger(DDLWriter.class);

    public static Path writeDDL(String tableName, String ddl) throws IOException {
        return writeDDL(Paths.get("output"), tableName, ddl);
    }

    public static Path writeDDL(Path outputDir, String tableName, String ddl) throws IOException {
        if (Files.notExists(outputDir)) {
            Files.createDirectories(outputDir);
        }
        Path ddlFile = outputDir.resolve(tableName + ".sql");
        Files.writeString(ddlFile, ddl, StandardCharsets.UTF_8);
        log.info("DDL generated: {}", ddlFile);
        return ddlFile;
    }
}