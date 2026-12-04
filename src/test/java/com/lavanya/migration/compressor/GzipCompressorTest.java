package com.lavanya.migration.compressor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GzipCompressorTest {

    @Test
    void compressesAllCsvFilesAndPreservesContent(@TempDir Path tempDir) throws Exception {
        String contentA = "Id,Name\n1,Alice\n2,Bob\n";
        String contentB = "DeptId,DeptName\n10,Engineering\n";

        Files.writeString(tempDir.resolve("Employees.csv"), contentA, StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("Departments.csv"), contentB, StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("ignore.sql"), "CREATE TABLE X (ID INT);", StandardCharsets.UTF_8);

        List<Path> compressed = GzipCompressor.compressAllCsvFiles(tempDir);

        assertEquals(2, compressed.size());
        Path empGz = tempDir.resolve("Employees.csv.gz");
        Path deptGz = tempDir.resolve("Departments.csv.gz");
        assertTrue(Files.exists(empGz));
        assertTrue(Files.exists(deptGz));

        try (GZIPInputStream gis = new GZIPInputStream(Files.newInputStream(empGz))) {
            assertEquals(contentA, new String(gis.readAllBytes(), StandardCharsets.UTF_8));
        }
        try (GZIPInputStream gis = new GZIPInputStream(Files.newInputStream(deptGz))) {
            assertEquals(contentB, new String(gis.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
