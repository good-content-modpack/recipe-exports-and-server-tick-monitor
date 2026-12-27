package com.goodcontent.recipeexports;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class RecipePolicyVerifierTest {
    @TempDir Path root;

    private Path policy(String rows, String removals) throws Exception {
        Path config = Files.createDirectories(root.resolve("kubejs/config")).resolve("cooking_recipes.json");
        Files.writeString(config, "{\"schema\":\"better_cooking:recipe_policy.v1\",\"enabled\":true,\"definitions\":"
                + rows + ",\"remove_ids\":" + removals + "}");
        return config;
    }

    private static JsonObject read(Path path) throws Exception {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

    private static RecipePolicyVerifier.NetworkBytes bytes(int expected, int actual) {
        return new RecipePolicyVerifier.NetworkBytes(new byte[]{(byte) expected}, new byte[]{(byte) actual});
    }

    @Test void failedBytesAndUnexpectedRecipeRemovalAreReportedAsCommandFailures() throws Exception {
        for (boolean mismatch : List.of(true, false)) {
            policy("[{\"id\":\"minecraft:bread\",\"json\":{}}]", "[\"minecraft:stone\"]");
            var outcome = RecipePolicyVerifier.verify(root, (id, raw) -> bytes(1, mismatch ? 2 : 1), id -> !mismatch);
            var report = read(outcome.report());
            assertEquals("failed", report.get("status").getAsString());
            var definition = report.getAsJsonArray("definitions").get(0).getAsJsonObject();
            var removal = report.getAsJsonArray("removals").get(0).getAsJsonObject();
            assertEquals(mismatch ? "failed" : "passed", definition.get("status").getAsString());
            assertEquals("minecraft:stone", removal.get("id").getAsString());
            assertEquals(!mismatch, removal.get("loaded").getAsBoolean());
            assertEquals(mismatch ? "passed" : "failed", removal.get("status").getAsString());
            List<Component> successes = new ArrayList<>(), failures = new ArrayList<>();
            assertEquals(0, RecipeGraphCommands.reportRecipePolicy(outcome, successes::add, failures::add));
            assertTrue(successes.isEmpty());
            assertEquals(1, failures.size());
            assertTrue(failures.get(0).getString().contains(outcome.report().toString()));
        }
    }

    @Test void malformedAndAliasRowsDoNotMaskOtherDefinitionsOrRemovals() throws Exception {
        policy("[null,{\"json\":{}},{\"id\":\"bread\",\"json\":{}},{\"id\":\"minecraft:bread\",\"json\":{}},"
                + "{\"id\":\"minecraft:stick\",\"json\":{}}]", "[null,\"stone\",\"minecraft:stone\",\"minecraft:dirt\"]");
        List<String> compared = new ArrayList<>(), queried = new ArrayList<>();
        var outcome = RecipePolicyVerifier.verify(root, (id, raw) -> { compared.add(id.toString()); return bytes(1, 1); },
                id -> { queried.add(id.toString()); return false; });
        assertFalse(outcome.passed());
        assertEquals(List.of("minecraft:bread", "minecraft:stick"), compared);
        assertEquals(List.of("minecraft:stone", "minecraft:dirt"), queried);
        JsonObject document = read(outcome.report());
        var rows = document.getAsJsonArray("definitions");
        assertEquals(5, rows.size());
        assertEquals(0, rows.get(0).getAsJsonObject().get("index").getAsInt());
        assertEquals("failed", rows.get(1).getAsJsonObject().get("status").getAsString());
        assertTrue(rows.get(3).getAsJsonObject().get("error").getAsString().contains("duplicate definition"));
        assertEquals("passed", rows.get(4).getAsJsonObject().get("status").getAsString());
        var removals = document.getAsJsonArray("removals");
        assertEquals(4, removals.size());
        assertEquals("failed", removals.get(0).getAsJsonObject().get("status").getAsString());
        assertEquals("failed", removals.get(2).getAsJsonObject().get("status").getAsString());
        assertEquals("passed", removals.get(3).getAsJsonObject().get("status").getAsString());
    }

    @Test void malformedOrDisabledReloadInvalidatesPriorPass() throws Exception {
        for (String invalid : List.of("[]", "{\"schema\":\"better_cooking:recipe_policy.v1\",\"enabled\":false}")) {
            var config = policy("[]", "[]");
            var outcome = RecipePolicyVerifier.verify(root, (id, raw) -> bytes(0, 0), id -> false);
            assertTrue(outcome.passed());
            assertEquals(1, RecipeGraphCommands.reportRecipePolicy(outcome, message -> {}, message -> fail(message.getString())));
            assertTrue(Files.isRegularFile(outcome.report()));
            Files.writeString(config, invalid);
            assertThrows(RuntimeException.class, () -> RecipePolicyVerifier.verify(root, (id, raw) -> bytes(0, 0), id -> false));
            assertFalse(Files.exists(outcome.report()));
        }
    }
}
