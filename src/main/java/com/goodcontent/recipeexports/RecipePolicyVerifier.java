package com.goodcontent.recipeexports;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraftforge.registries.ForgeRegistries;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.function.Predicate;

/** Operator-only check of committed recipe-manager bytes, not pending KubeJS event JSON. */
public final class RecipePolicyVerifier {
    public record Outcome(Path report, boolean passed) {}
    record NetworkBytes(byte[] expected, byte[] actual) {}
    @FunctionalInterface interface LoadedDefinition {
        NetworkBytes compare(ResourceLocation id, JsonObject raw) throws Exception;
    }

    private RecipePolicyVerifier() {}

    public static Outcome verify(MinecraftServer server) throws Exception {
        return verify(server.getServerDirectory().toPath(), (id, raw) -> {
            var serializerId = resourceId(raw.get("type"));
            RecipeSerializer<?> serializer = ForgeRegistries.RECIPE_SERIALIZERS.getValue(serializerId);
            if (serializer == null) throw new IllegalArgumentException("missing serializer " + serializerId);
            Recipe<?> expected = serializer.fromJson(id, raw);
            Recipe<?> actual = server.getRecipeManager().byKey(id).orElseThrow();
            if (actual.getSerializer() != serializer) throw new IllegalArgumentException("wrong loaded serializer");
            return new NetworkBytes(encode(expected), encode(actual));
        }, id -> server.getRecipeManager().byKey(id).isPresent());
    }

    static Outcome verify(Path root, LoadedDefinition definitions, Predicate<ResourceLocation> present) throws Exception {
        Path output = root.resolve("generated/runtime-dumps/recipe-policy-verification.json");
        Files.createDirectories(output.getParent());
        // Invalidate the previous verdict even if this attempt cannot parse policy.
        Files.deleteIfExists(output);
        byte[] policyBytes = Files.readAllBytes(root.resolve("kubejs/config/cooking_recipes.json"));
        JsonObject policy = JsonParser.parseString(new String(policyBytes, StandardCharsets.UTF_8)).getAsJsonObject();
        var enabled = policy.get("enabled");
        if (!"better_cooking:recipe_policy.v1".equals(text(policy.get("schema"))) || enabled == null
                || !enabled.isJsonPrimitive() || !enabled.getAsJsonPrimitive().isBoolean() || !enabled.getAsBoolean()) {
            throw new IllegalArgumentException("not an enabled recipe-only policy");
        }
        JsonArray rows = new JsonArray();
        boolean passed = true;
        var seen = new HashSet<ResourceLocation>();
        for (var element : policy.getAsJsonArray("definitions")) {
            JsonObject row = indexedRow(rows.size());
            try {
                JsonObject definition = element.getAsJsonObject();
                var id = resourceId(definition.get("id"));
                row.addProperty("id", id.toString());
                if (!seen.add(id)) throw new IllegalArgumentException("duplicate definition");
                var bytes = definitions.compare(id, definition.getAsJsonObject("json"));
                boolean equal = Arrays.equals(bytes.expected(), bytes.actual());
                row.addProperty("expected_network_sha256", hash(bytes.expected()));
                row.addProperty("actual_network_sha256", hash(bytes.actual()));
                row.addProperty("status", equal ? "passed" : "failed");
                passed &= equal;
            } catch (Exception failure) {
                passed = false;
                reject(row, failure);
            }
            rows.add(row);
        }
        JsonArray removalRows = new JsonArray();
        var seenRemovals = new HashSet<ResourceLocation>();
        for (var entry : policy.getAsJsonArray("remove_ids")) {
            JsonObject row = indexedRow(removalRows.size());
            try {
                var id = resourceId(entry);
                row.addProperty("id", id.toString());
                if (!seenRemovals.add(id)) throw new IllegalArgumentException("duplicate removal");
                boolean loaded = present.test(id);
                row.addProperty("loaded", loaded);
                row.addProperty("status", loaded ? "failed" : "passed");
                if (loaded) row.addProperty("error", "recipe still loaded after required removal");
                passed &= !loaded;
            } catch (Exception failure) {
                passed = false;
                reject(row, failure);
            }
            removalRows.add(row);
        }
        JsonObject result = new JsonObject();
        result.addProperty("schema", "bc.recipe_policy_verification.v1");
        result.addProperty("status", passed ? "passed" : "failed");
        result.addProperty("generated_at", Instant.now().toString());
        result.addProperty("policy_file_sha256", hash(policyBytes));
        result.addProperty("definition_count", rows.size());
        result.add("definitions", rows);
        result.add("removals", removalRows);
        Path temporary = Files.createTempFile(output.getParent(), "recipe-policy-", ".json.tmp");
        try {
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
            Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return new Outcome(output, passed);
    }

    private static JsonObject indexedRow(int index) {
        JsonObject row = new JsonObject();
        row.addProperty("index", index);
        return row;
    }

    private static String text(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().isBlank()) throw new IllegalArgumentException("expected a nonblank string");
        return value.getAsString();
    }

    private static ResourceLocation resourceId(JsonElement value) {
        String raw = text(value);
        ResourceLocation id = ResourceLocation.tryParse(raw);
        if (id == null || id.getPath().isEmpty()) throw new IllegalArgumentException("invalid resource ID: " + raw);
        return id;
    }

    private static void reject(JsonObject row, Exception failure) {
        row.addProperty("status", "failed");
        row.addProperty("error", failure.toString());
    }

    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static byte[] encode(Recipe<?> recipe) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ((RecipeSerializer) recipe.getSerializer()).toNetwork(buffer, recipe);
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.getBytes(buffer.readerIndex(), bytes);
            return bytes;
        } finally { buffer.release(); }
    }
}
