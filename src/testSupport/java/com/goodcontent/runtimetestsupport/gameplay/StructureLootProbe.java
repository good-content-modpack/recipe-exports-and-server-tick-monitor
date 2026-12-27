package com.goodcontent.runtimetestsupport.gameplay;

import com.goodcontent.runtimetestsupport.fixture.FixtureCleanup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native CHEST-context rolls in authored ordinary chests. This does NOT claim generated
 * structure reachability or Lootr per-player cache qualification; those are separate cases. */
public final class StructureLootProbe {
    private StructureLootProbe() {}
    public static final List<String> TABLES = List.of(
        "minecraft:chests/shipwreck_supply", "minecraft:chests/simple_dungeon",
        "rats:chest/pet_shop", "rats:chest/pet_shop_upstairs",
        "alexscaves:chests/underground_cabin_abyssal_chasm", "alexscaves:chests/underground_cabin_candy_cavity",
        "alexscaves:chests/underground_cabin_forlorn_hollows", "alexscaves:chests/underground_cabin_magnetic_caves",
        "alexscaves:chests/underground_cabin_primordial_caves", "alexscaves:chests/underground_cabin_toxic_caves",
        "wares:chests/village/desert_warehouse", "wares:chests/village/plains_warehouse",
        "wares:chests/village/savanna_warehouse", "wares:chests/village/snowy_warehouse", "wares:chests/village/taiga_warehouse",
        "fallout_wastelands_:chests/raider", "fallout_wastelands_:chests/raidertier_1", "fallout_wastelands_:chests/scraptier_1",
        "kaisyn:village/village_birch_forest_house", "kaisyn:village/village_forest_ruins/forest_ruins_butcher",
        "kaisyn:village/village_forest_ruins/forest_ruins_library", "kaisyn:village/village_forest_ruins/forest_ruins_temple",
        "wythers:chests/village/forest_ruins_big_house");

    public static Map<String, Object> run(ServerPlayer player) {
        var level = player.serverLevel();
        var pos = new BlockPos(1_000_006, 316, 1_000_000);
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty())
            throw new IllegalStateException("native loot fixture requires an idle actor with no carried stack");
        int selected = player.getInventory().selected, work = selected;
        if (!player.getInventory().getItem(work).isEmpty()) {
            for (work = 0; work < 9 && !player.getInventory().getItem(work).isEmpty(); work++) { }
            if (work == 9) throw new IllegalStateException("native loot fixture needs an empty hotbar slot");
        }
        List<Map<String, Object>> samples = new ArrayList<>();
        try {
            select(player, work);
            player.teleportTo(level, pos.getX() + .5, 316, pos.getZ() + 2.5, 180, 20);
            for (String table : TABLES) {
                var key = new ResourceLocation(table);
                if (!player.server.getLootData().getKeys(net.minecraft.world.level.storage.loot.LootDataType.TABLE).contains(key))
                    throw new IllegalStateException("selected native loot table missing: " + key);
                for (int seed = 1; seed <= 16; seed++) try (var sample = new ChestSample(player, pos)) {
                    var chest = sample.place(key, seed);
                    sample.open();
                    List<Map<String, Object>> stacks = new ArrayList<>();
                    int total = 0;
                    for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                        var stack = chest.getItem(slot);
                        if (stack.isEmpty()) continue;
                        String id = ForgeRegistries.ITEMS.getKey(stack.getItem()).toString();
                        if ((stack.is(Items.POTION) || stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION))
                                && PotionUtils.getPotion(stack) != Potions.WATER)
                            throw new IllegalStateException("selected chest leaked nonwater potion " + key + ": " + stack);
                        if (id.endsWith("_seeds") || id.equals("minecraft:beetroot_seeds") || id.equals("minecraft:wheat_seeds"))
                            throw new IllegalStateException("selected chest leaked seed progression " + key + ": " + id);
                        total += stack.getCount();
                        stacks.add(Map.of("slot", slot, "item", id, "count", stack.getCount(), "nbt", stack.save(new CompoundTag()).toString()));
                    }
                    if (total == 0) throw new IllegalStateException("selected native chest unexpectedly empty: " + key + " seed=" + seed);
                    CompoundTag first = chest.saveWithFullMetadata();
                    if (first.contains("LootTable")) throw new IllegalStateException("native first open failed to unpack table");
                    sample.closeMenu();
                    sample.open();
                    if (!first.equals(chest.saveWithFullMetadata())) throw new IllegalStateException("ordinary native chest rerolled on second open");
                    samples.add(Map.of("table", table, "seed", seed, "items", stacks, "native_second_open_unchanged", true));
                }
            }
            // Empty contexts must stay empty after the actual global modifier pipeline.
            for (String table : List.of("minecraft:empty", "the_bumblezone:structures/sempiternal_sanctum/sudoku_failed")) try (var sample = new ChestSample(player, pos)) {
                var chest = sample.place(new ResourceLocation(table), 41);
                sample.open();
                for (int slot = 0; slot < chest.getContainerSize(); slot++)
                    if (!chest.getItem(slot).isEmpty()) throw new IllegalStateException("negative loot table gained filler: " + table);
            }
        } finally {
            if (player.getInventory().selected == work) select(player, selected);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tables", TABLES); result.put("samples", samples); result.put("seeds_per_table", 16);
        result.put("context", "native ordinary CHEST opened through ServerPlayerGameMode.useItemOn");
        result.put("negative_empty_tables", List.of("minecraft:empty", "the_bumblezone:structures/sempiternal_sanctum/sudoku_failed"));
        result.put("limitations", "Authored ordinary chests; not generated structure reachability, Lootr per-player caching, exhaustive RNG or complete progression-forbidden item qualification.");
        return result;
    }

    private static void select(ServerPlayer player, int slot) {
        if (player.getInventory().selected == slot) return;
        player.getInventory().selected = slot;
        player.connection.send(new ClientboundSetCarriedItemPacket(slot));
    }

    private static final class ChestSample implements AutoCloseable {
        final ServerPlayer player;
        final ServerLevel level;
        final BlockPos pos;
        final BlockState original;
        ChestBlockEntity chest;
        ChestMenu menu;

        ChestSample(ServerPlayer player, BlockPos pos) {
            this.player = player; level = player.serverLevel(); this.pos = pos;
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new IllegalStateException("native loot fixture would overwrite a foreign or unloaded block");
            original = level.getBlockState(pos);
        }

        ChestBlockEntity place(ResourceLocation table, long seed) {
            if (!level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3)
                    || !(level.getBlockEntity(pos) instanceof ChestBlockEntity placed))
                throw new IllegalStateException("native fixture chest placement failed");
            chest = placed;
            chest.setLootTable(table, seed);
            return placed;
        }

        void open() {
            if (level.getBlockEntity(pos) != chest || player.containerMenu != player.inventoryMenu || !player.getMainHandItem().isEmpty())
                throw new IllegalStateException("native fixture chest/mutation context drifted");
            try {
                var action = player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false));
                if (!action.consumesAction()) throw new IllegalStateException("native fixture chest interaction refused");
            } finally {
                if (player.containerMenu instanceof ChestMenu opened && opened.getContainer() == chest) menu = opened;
            }
            if (menu == null) throw new IllegalStateException("native fixture did not open owned chest");
        }

        void closeMenu() {
            if (menu != null && player.containerMenu == menu) player.closeContainer();
            menu = null;
        }

        @Override public void close() {
            var failure = FixtureCleanup.attemptAll(null, this::closeMenu, () -> {
                if (chest == null) return;
                if (!level.hasChunkAt(pos) || level.getBlockEntity(pos) != chest)
                    throw new IllegalStateException("refusing to remove replaced fixture chest");
                // Detach a still-pending table first: clearContent and removal must not unpack it.
                chest.setLootTable(null, 0);
                chest.clearContent();
                if (!chest.isEmpty() || !level.setBlock(pos, original, 3))
                    throw new IllegalStateException("could not remove empty owned fixture chest");
                chest = null;
            });
            if (failure != null) throw failure;
        }
    }
}
