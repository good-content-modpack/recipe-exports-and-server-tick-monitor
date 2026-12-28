package com.goodcontent.recipeexports;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.TreeSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.RegistryManager;

/** Exact PT fixture evidence, separate from the analytical recipe normalization contract. */
final class QualificationDump {
    static final String RUN = System.getenv("GC_PT_DUMP");
    private static final Gson GSON = new Gson();
    private QualificationDump() {}

    private static <T> JsonObject forge(IForgeRegistry<T> registry) {
        var out = new JsonObject();
        out.add("keys", GSON.toJsonTree(registry.getKeys().stream().map(Object::toString).sorted().toList()));
        var tags = new JsonObject();
        if (registry.tags() != null) registry.tags().stream().filter(tag -> tag.isBound()).forEach(tag ->
                tags.add(tag.getKey().location().toString(), GSON.toJsonTree(tag.stream()
                        .map(value -> registry.getKey(value).toString()).toList())));
        out.add("tags", tags);
        return out;
    }

    // Packet ingredients refer to this run's registry IDs, not lexical key order.
    private static <T> JsonObject ids(Registry<T> registry) {
        var result = new JsonObject();
        registry.entrySet().forEach(entry -> result.addProperty(entry.getKey().location().toString(),
                registry.getId(entry.getValue())));
        return result;
    }

    private static JsonObject inventory(RegistryAccess access, String side) {
        var out = new JsonObject();
        out.addProperty("schema", "gc.pt.inventory.v1");
        out.addProperty("run", RUN);
        out.addProperty("side", side);
        var mods = new JsonObject();
        ModList.get().getMods().forEach(info -> mods.addProperty(info.getModId(), info.getVersion().toString()));
        out.add("mods", mods);
        var registries = new JsonObject();
        java.util.stream.Stream.concat(BuiltInRegistries.REGISTRY.stream(), access.registries().map(entry -> entry.value()))
                .forEach(registry -> {
                    var row = new JsonObject();
                    row.add("keys", GSON.toJsonTree(registry.keySet().stream().map(Object::toString).sorted().toList()));
                    row.add("network_ids", ids(registry));
                    var tags = new JsonObject();
                    registry.getTags().forEach(pair -> tags.add(pair.getFirst().location().toString(),
                            GSON.toJsonTree(pair.getSecond().stream().map(holder ->
                                    holder.unwrapKey().orElseThrow().location().toString()).toList())));
                    row.add("tags", tags);
                    registries.add(registry.key().location().toString(), row);
                });
        out.add("registries", registries);
        var extra = new JsonObject();
        var manager = RegistryManager.ACTIVE;
        var names = new TreeSet<>(manager.takeSnapshot(false).keySet());
        names.addAll(manager.takeSnapshot(true).keySet());
        names.forEach(name -> extra.add(name.toString(), forge(manager.getRegistry(name))));
        out.add("forge", extra);
        return out;
    }

    static void client(RegistryAccess access, Path root) throws IOException {
        RuntimeSnapshotWriter.writeAtomic(root.resolve("pt-client.json"), inventory(access, "client"));
    }

    static int server(MinecraftServer server) {
        try {
            var out = inventory(server.registryAccess(), "server");
            var recipes = new JsonObject();
            var all = server.getRecipeManager().getRecipes();
            for (var recipe : all) {
                // Use the live serializer, not static output guessing for dynamic recipes.
                var buf = new FriendlyByteBuf(Unpooled.buffer());
                try {
                    ClientboundUpdateRecipesPacket.toNetwork(buf, recipe);
                    byte[] bytes = new byte[buf.readableBytes()];
                    buf.readBytes(bytes);
                    recipes.addProperty(recipe.getId().toString(), Base64.getEncoder().encodeToString(bytes));
                } finally {
                    buf.release();
                }
            }
            out.addProperty("recipe_count", all.size());
            out.add("recipes_network_base64", recipes);
            out.add("loot", RuntimeEvidenceExporter.loot(server));
            out.add("worldgen", RuntimeEvidenceExporter.worldgen(server.registryAccess()));
            out.add("dimensions", RuntimeEvidenceExporter.dimensions(server));
            var root = server.getServerDirectory().toPath();
            RuntimeSnapshotWriter.writeAtomic(root.resolve("pt-server.json"), out);
            return 1;
        } catch (Exception error) {
            RecipeGraphMod.LOGGER.error("PT server inventory failed", error);
            return 0;
        }
    }
}
