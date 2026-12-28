package com.goodcontent.recipeexports;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DebugGeometryPublicationTest {
    @Test void failedPartialWritePreservesEarlierCensusAndCompletingWriteReplacesIt(@TempDir Path root) throws Exception {
        Path capture = Files.writeString(root.resolve("capture.json"), "{\"old\":1}");
        var failure = new IOException("simulated failed census write");
        assertSame(failure, assertThrows(IOException.class, () -> DebugGeometryProbe.publish(capture, temporary -> {
            assertEquals(root, temporary.getParent());
            Files.writeString(temporary, "{\"new\":");
            throw failure;
        })));
        assertEquals("{\"old\":1}", Files.readString(capture));
        try (var files = Files.list(root)) { assertEquals(1, files.count()); }

        DebugGeometryProbe.publish(capture, temporary -> Files.writeString(temporary, "{\"new\":2}"));
        assertEquals("{\"new\":2}", Files.readString(capture));
        try (var files = Files.list(root)) { assertEquals(1, files.count()); }
    }
}
