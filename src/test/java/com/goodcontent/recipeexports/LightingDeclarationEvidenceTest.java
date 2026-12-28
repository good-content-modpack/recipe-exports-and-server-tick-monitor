package com.goodcontent.recipeexports;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class LightingDeclarationEvidenceTest {
    @Test void fixedLuminanceRequiresAnExactBoundedInteger() {
        for (int level : List.of(0, 15)) {
            var result = classify("\"test:lamp\"", "false", Integer.toString(level));
            assertTrue(result.accepted());
            assertEquals(level, result.row().get("light_level").getAsInt());
        }
        for (String value : List.of("-1", "16", "0.1", "15.1", "4294967296", "4294967311", "1e9999", "null", "[]", "true")) {
            var result = classify("\"test:lamp\"", "true", value);
            assertFalse(result.accepted(), value);
            assertEquals("invalid_luminance", result.row().get("reason").getAsString(), value);
        }
    }

    @Test void blockSentinelOnNonBlockItemDoesNotPerformRegistryLookup() {
        var definition = JsonParser.parseString("{\"item\":\"test:wand\",\"luminance\":\"block\"}").getAsJsonObject();
        var result = LightingExporter.classifyDefinition("test:definition", "fixture.jar", definition,
                id -> new LightingExporter.ResolvedItem(true, null, 0), id -> { throw new AssertionError("sentinel is not an ID"); });
        assertFalse(result.accepted());
        assertEquals("block_luminance_requires_block_item", result.row().get("reason").getAsString());
    }

    @Test void malformedTypedFieldsAreRowRejectionsAndNotCoerced() {
        for (String value : List.of("null", "{}", "[\"test:lamp\"]", "7", "true")) {
            var result = classify(value, "false", "1");
            assertFalse(result.accepted(), value);
            assertEquals("invalid_item", result.row().get("reason").getAsString());
        }
        for (String value : List.of("null", "{}", "[true]", "7", "\"true\"")) {
            var result = classify("\"test:lamp\"", value, "1");
            assertFalse(result.accepted(), value);
            assertEquals("invalid_water_sensitive", result.row().get("reason").getAsString());
        }
        assertFalse(classify("\"test:lamp\"", null, "1").row().get("water_sensitive").getAsBoolean());
    }

    @Test void discoveryRetainsConflictsAndWalksOnlyEachDirectPortableTree(@TempDir Path root) throws IOException {
        Path first = root.resolve("first"), second = root.resolve("second");
        Path excluded = Files.createDirectories(first.resolve("assets/test/models/dynamiclights/item"));
        for (int i = 0; i < 100; i++) Files.writeString(excluded.resolve(i + ".json"), "{}");
        definition(first, "nested/shared", "test:lamp", 2);
        definition(first, "different", "test:lamp", 3);
        definition(second, "nested/shared", "test:lamp", 6);
        definition(second, "single", "test:other", 9);
        var issues = new JsonArray();
        var walks = new ArrayList<Path>();
        var visited = new ArrayList<Path>();
        var resources = LightingExporter.scanResources(List.of(
                new LightingExporter.ModResources(() -> "first.jar", () -> first),
                new LightingExporter.ModResources(() -> "inaccessible.jar", () -> { throw new IllegalStateException("root"); }),
                new LightingExporter.ModResources(() -> "second.jar", () -> second)), issues, path -> {
                    walks.add(path); return Files.walk(path).peek(visited::add);
                });
        assertEquals(List.of(first.resolve("assets/test/dynamiclights/item"), second.resolve("assets/test/dynamiclights/item")), walks);
        assertEquals(8, visited.size()); // two roots, two nested dirs, four declarations; not 100 model files
        assertEquals(1, issues.size());
        JsonObject rootFailure = issues.get(0).getAsJsonObject();
        assertEquals("portable_resource_scan", rootFailure.get("kind").getAsString());
        assertEquals("inaccessible.jar", rootFailure.get("id").getAsString());
        var accepted = new JsonArray();
        var rejected = new JsonArray();
        LightingExporter.readDeclarations(resources, accepted, rejected, issues, id -> new LightingExporter.ResolvedItem(true, null, 0), id -> null);
        assertEquals(4, accepted.size());
        assertTrue(rejected.isEmpty());
        List<Integer> levels = new ArrayList<>();
        for (var value : accepted) {
            JsonObject row = value.getAsJsonObject();
            int level = row.get("light_level").getAsInt();
            levels.add(level);
            boolean sameId = level == 2 || level == 6;
            assertEquals(sameId, row.get("definition_id_collision").getAsBoolean());
            assertEquals(level != 9, row.get("item_declarations_overlap").getAsBoolean());
            if (sameId) assertEquals("test:nested/shared", row.get("definition").getAsString());
        }
        assertEquals(List.of(3, 2, 6, 9), levels);
    }

    private static LightingExporter.DefinitionResult classify(String item, String water, String level) {
        String json = "{\"item\":" + item + ",\"luminance\":" + level + (water == null ? "" : ",\"water_sensitive\":" + water) + "}";
        return LightingExporter.classifyDefinition("test:definition", "fixture.jar", JsonParser.parseString(json).getAsJsonObject(),
                id -> new LightingExporter.ResolvedItem(true, null, 0), id -> null);
    }

    private static void definition(Path root, String definition, String item, int light) throws IOException {
        Path path = root.resolve("assets/test/dynamiclights/item/" + definition + ".json");
        Files.createDirectories(path.getParent());
        Files.writeString(path, "{\"item\":\"" + item + "\",\"luminance\":" + light + "}");
    }
}
