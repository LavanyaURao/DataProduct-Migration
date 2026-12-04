package com.lavanya.migration.utils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collection;

public class FileUtils {

    private static final Logger log = LoggerFactory.getLogger(FileUtils.class);
    public static final String OUTPUT_FOLDER = "output";

    public static Path createOutputFolder() throws IOException {
        return createOutputFolder(Paths.get(OUTPUT_FOLDER));
    }

    public static Path createOutputFolder(Path outputDir) throws IOException {
        if (Files.notExists(outputDir)) {
            Files.createDirectories(outputDir);
            log.info("Created output directory: {}", outputDir.toAbsolutePath());
        } else {
            log.debug("Output directory already exists: {}", outputDir.toAbsolutePath());
        }
        return outputDir;
    }

    public static void deleteFilesQuietly(Collection<Path> files) {
        if (files == null) {
            return;
        }
        for (Path file : files) {
            try {
                if (file != null && Files.deleteIfExists(file)) {
                    log.debug("Cleaned up local staging file: {}", file);
                }
            } catch (IOException e) {
                log.warn("Unable to delete local staging file {}: {}", file, e.getMessage());
            }
        }
    }
}