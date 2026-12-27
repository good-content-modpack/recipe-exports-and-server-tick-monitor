package com.goodcontent.runtimetestsupport.gameplay;

import com.goodcontent.runtimetestsupport.fixture.FixtureOwner;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Candidate resource -> real registered native stacks, four balanced native inventory pages.
 * Never invents an icon or tooltip. Requires a disposable actor with empty main inventory. */
@Mod.EventBusSubscriber(modid = "better_runtime_test_support")
public final class PlantStockProbe {
    private static final int SLOTS = 36;
    private static Session active;
    private record Session(ServerPlayer actor, MinecraftServer server, FixtureOwner owner,
                           List<JsonObject> catalogue, ItemStack[] displayed) {}

    public static Map<String, Object> run(ServerPlayer player, JsonObject input) throws Exception {
        String run = System.getProperty("bc.pack_test.diagnostics.run_id");
        String nonce = System.getProperty("bc.pack_test.gameplay_world.nonce");
        var server = player.serverLevel().getServer();
        Session current = active;
        if (current != null && !current.owner().matches(player, server, run, nonce))
            throw new IllegalStateException("native plant stock belongs to another actor or run");
        if (input.get("action").getAsString().equals("plant-stock-finish")) {
            if (current == null) throw new IllegalStateException("native plant stock session absent");
            clear(current);
            return Map.of("restored", true);
        }
        int page = input.get("page").getAsInt();
        if (page < 0 || page > 3) throw new IllegalArgumentException("native stock page outside declared four-page workload");
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty())
            throw new IllegalStateException("native plant stock needs a closed menu and empty cursor");
        var inventory = player.getInventory();
        for (int i = 0; i < SLOTS; i++) {
            var stack = inventory.getItem(i);
            if (!stack.isEmpty() && (current == null || stack != current.displayed()[i]))
                throw new IllegalStateException("native plant stock cannot overwrite foreign inventory at slot " + i);
        }
        if (current == null) {
            var catalogue = new ArrayList<JsonObject>();
            var provider = ModList.get().getModFileById("water_collection");
            if (provider == null) throw new IllegalStateException("selected candidate plant provider missing");
            try (var stream = java.nio.file.Files.newInputStream(provider.getFile().findResource("plant_drinks.json"))) {
                var matrix = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                if (matrix.get("version").getAsInt() != 1 || matrix.get("serving_mb").getAsInt() != 250)
                    throw new IllegalStateException("unsupported candidate plant catalogue");
                for (var element : matrix.getAsJsonArray("drinks")) {
                    var row = element.getAsJsonObject();
                    boolean available = true;
                    for (var mod : row.getAsJsonArray("mods")) available &= ModList.get().isLoaded(mod.getAsString());
                    if (!available) continue;
                    var id = new ResourceLocation(row.get("item").getAsString());
                    if (!ForgeRegistries.ITEMS.containsKey(id)) throw new IllegalStateException("active native plant stock item absent: " + id);
                    catalogue.add(row);
                }
            }
            if (catalogue.size() < 4 || catalogue.size() > 144) throw new IllegalStateException("native catalogue exceeds declared four-by-36 page workload");
            current = new Session(player, server, new FixtureOwner(player, server, run, nonce), List.copyOf(catalogue), new ItemStack[SLOTS]);
        }
        var ids = new ArrayList<String>();
        var profiles = new ArrayList<JsonObject>();
        var display = new ItemStack[SLOTS];
        for (int slot = 0; slot < SLOTS; slot++) {
            int index = page + slot * 4;
            ItemStack stack = ItemStack.EMPTY;
            if (index < current.catalogue().size()) {
                var row = current.catalogue().get(index);
                String id = row.get("item").getAsString();
                stack = new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation(id)));
                profiles.add(row.deepCopy()); ids.add(id);
            } else ids.add("minecraft:air");
            display[slot] = stack;
        }
        active = current;
        for (int i = 0; i < SLOTS; i++) {
            inventory.setItem(i, display[i]);
            current.displayed()[i] = display[i];
        }
        player.inventoryMenu.broadcastChanges();
        return Map.of("page", page, "page_count", 4, "active_profiles", current.catalogue().size(), "items", ids,
            "profiles", profiles, "origin", "selected-candidate catalogue and actual native registry stacks; icons require framebuffer review");
    }

    private static void clear(Session session) {
        active = null;
        var player = session.actor();
        var inventory = player.getInventory();
        var display = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ItemStack, Boolean>());
        for (var stack : session.displayed()) if (stack != null && !stack.isEmpty()) display.add(stack);
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (display.contains(inventory.getItem(i))) inventory.setItem(i, ItemStack.EMPTY);
        }
        if (display.contains(player.containerMenu.getCarried())) player.containerMenu.setCarried(ItemStack.EMPTY);
        player.inventoryMenu.broadcastChanges();
        player.containerMenu.broadcastChanges();
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (active != null && active.actor() == event.getEntity()) clear(active);
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        if (active != null && active.server() == event.getServer()) clear(active);
    }
}
