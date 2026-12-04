package com.lavanya.migration.writer;

import com.lavanya.migration.model.ExtractionResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CSVWriterTest {

    @Test
    void escapesRfc4180SpecialCharacters() {
        assertEquals("", CSVWriter.escapeCsvValue(null));
        assertEquals("plain", CSVWriter.escapeCsvValue("plain"));
        assertEquals("\"hello, world\"", CSVWriter.escapeCsvValue("hello, world"));
        assertEquals("\"say \"\"hi\"\"\"", CSVWriter.escapeCsvValue("say \"hi\""));
        assertEquals("\"line1\nline2\"", CSVWriter.escapeCsvValue("line1\nline2"));
        assertEquals("0a0bff", CSVWriter.escapeCsvValue(new byte[]{0x0a, 0x0b, (byte) 0xff}));
    }

    @Test
    void streamsResultSetDirectlyToGzipWithRfc4180Escaping(@TempDir Path tempDir) throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:h2:mem:csvtest;DB_CLOSE_DELAY=-1");
             Statement stmt = conn.createStatement()) {

            stmt.execute("CREATE TABLE Notes (Id INT PRIMARY KEY, Body VARCHAR(200), UpdatedAt INT)");
            stmt.execute("INSERT INTO Notes VALUES (1, 'Hello, \"World\"', 100)");
            stmt.execute("INSERT INTO Notes VALUES (2, NULL, 250)");

            try (ResultSet rs = stmt.executeQuery("SELECT Id, Body, UpdatedAt FROM Notes ORDER BY Id")) {
                ExtractionResult result = CSVWriter.writeChunkedGzip(
                        rs, tempDir, "Notes", 1024 * 1024, "UpdatedAt");

                assertEquals(2, result.rowCount());
                assertEquals("250", result.maxWatermarkValue());
                assertEquals(1, result.generatedFiles().size());

                Path gzFile = result.generatedFiles().get(0);
                assertEquals("Notes.csv.gz", gzFile.getFileName().toString());
                assertTrue(Files.exists(gzFile));

                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(new GZIPInputStream(Files.newInputStream(gzFile)),
                                StandardCharsets.UTF_8))) {
                    List<String> lines = reader.lines().toList();
                    assertEquals(3, lines.size());
                    assertEquals("ID,BODY,UPDATEDAT", lines.get(0));
                    assertEquals("1,\"Hello, \"\"World\"\"\",100", lines.get(1));
                    assertEquals("2,,250", lines.get(2));
                }
            }
        }
    }
}
