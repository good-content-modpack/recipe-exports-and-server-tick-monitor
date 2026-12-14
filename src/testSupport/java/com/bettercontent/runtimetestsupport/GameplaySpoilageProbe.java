package com.bettercontent.runtimetestsupport;

import com.wdiscute.starcatcher.bobentity.FishingBobEntity;
import com.wdiscute.starcatcher.blocks.tacklebox.TackleBoxContainer;
import com.wdiscute.starcatcher.blocks.tacklebox.TackleBoxMenu;
import com.wdiscute.starcatcher.registry.tackleskin.BaseTackleSkin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.LinkedHashMap;
import java.util.Map;

/** Nonshipping, run-bound caller supplies the strict request envelope. No bridge registrations here. */
public final class GameplaySpoilageProbe {
    private GameplaySpoilageProbe() {}

    public static Map<String, Object> run(ServerPlayer player, String action) {
        require(player.getServer().isSameThread(), "server thread required");
        require(java.util.Set.of("spoilage", "rod-no-backpack", "rod-equipped").contains(action), "unknown action");
        require(ModList.get().isLoaded("better_industrial_heat") && ModList.get().isLoaded("starcatcher"), "actual providers required");
        Item produce = item("better_industrial_heat:spoiled_produce");
        Item meat = item("better_industrial_heat:spoiled_meat");
        require(ComposterBlock.COMPOSTABLES.containsKey(produce) && ComposterBlock.COMPOSTABLES.getFloat(produce) == .65f,
                "production common-setup compost registration missing");
        Item worm = item("starcatcher:worm");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("schema", "bc.gameplay_spoilage.v2"); out.put("action", action);
        out.put("fixture_origin", "authored_items_and_public_timing_fields_native_operations");
        out.put("produce", "better_industrial_heat:spoiled_produce"); out.put("meat", "better_industrial_heat:spoiled_meat");
        out.put("compost_chance", ComposterBlock.COMPOSTABLES.getFloat(produce));
        out.put("bait", "starcatcher:worm");
        player.closeContainer();
        Item rodItem = item("starcatcher:humble_rod");
        ItemStack held = player.getMainHandItem();
        Item tackleBox = item("starcatcher:tackle_box");
        require(held.isEmpty() || held.is(rodItem) || (held.is(tackleBox) && !held.hasTag()), "refusing to replace nonfixture held item");
        ItemStack rod = new ItemStack(rodItem);
        player.setItemInHand(InteractionHand.MAIN_HAND, rod);
        var menu = new TackleBoxMenu(0, player.getInventory(), new TackleBoxContainer() {
            @Override public boolean stillValid(Player viewer) { return viewer == player; }
            @Override public void setChanged() {}
        });
        var slotRod = menu.getSlot(TackleBoxContainer.ROD_SLOT);
        require(slotRod.mayPlace(rod), "rod slot admission missing");
        slotRod.set(rod);
        var bait = menu.getSlot(TackleBoxContainer.BAIT_SLOT);
        require(!bait.mayPlace(new ItemStack(meat)), "retired meat bait bridge is active");
        require(bait.mayPlace(new ItemStack(worm)), "native bait slot admission missing");
        bait.set(new ItemStack(worm, 3));
        menu.update();
        menu.onPlaceRod(rod.copy());
        require(bait.getItem().is(worm) && bait.getItem().getCount() == 3, "native menu persistence missing");
        out.put("persisted_bait_count", 3); out.put("bait_slot", TackleBoxContainer.BAIT_SLOT);
        out.put("spoiled_meat_accepted", false);
        if (action.equals("spoilage")) {
            exerciseCompost(player, produce, out);
            exerciseBobber(player, rod, menu, out);
        } else {
            var handler = CuriosApi.getCuriosInventory(player).resolve().orElseThrow();
            var slot = handler.getStacksHandler("better_backpack").orElseThrow();
            require(slot.getStacks().getSlots() >= 1, "native backpack slot missing");
            Item backpack = item("sophisticatedbackpacks:backpack");
            ItemStack previous = slot.getStacks().getStackInSlot(0);
            require(previous.isEmpty() || previous.is(backpack), "refusing to replace nonfixture backpack");
            require(previous.isEmpty() || previous.getCount() == 1, "unexpected fixture backpack count");
            if (action.equals("rod-equipped")) {
                if (previous.isEmpty()) {
                    ItemStack remainder = slot.getStacks().insertItem(0, new ItemStack(backpack), false);
                    require(remainder.isEmpty(), "native Curios backpack insertion rejected");
                }
            } else if (!previous.isEmpty()) {
                ItemStack extracted = slot.getStacks().extractItem(0, 1, false);
                require(extracted.is(backpack) && extracted.getCount() == 1, "native Curios backpack extraction rejected");
            }
            boolean equipped = !slot.getStacks().getStackInSlot(0).isEmpty();
            require(equipped == action.equals("rod-equipped"), "native equipment state mismatch");
            out.put("backpack_equipped", equipped); out.put("equipment_origin", "authored_fixture_native_curios_handler");
            out.put("equipment_slot", "better_backpack[0]");
            // 5.x edits the rod inside a tackle box, not by crouch-using the rod.
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(tackleBox));
            player.inventoryMenu.broadcastChanges();
            tackleBox.use(player.level(), player, InteractionHand.MAIN_HAND);
            require(player.containerMenu instanceof TackleBoxMenu, "native tackle box did not open");
            var opened = (TackleBoxMenu) player.containerMenu;
            opened.getSlot(TackleBoxContainer.ROD_SLOT).set(rod);
            opened.onPlaceRod(rod);
            var loaded = opened.getSlot(TackleBoxContainer.BAIT_SLOT).getItem();
            require(loaded.is(worm) && loaded.getCount() == 3, "attached bait absent in opened menu");
            out.put("menu_class", player.containerMenu.getClass().getName());
            out.put("menu_id", player.containerMenu.containerId);
            out.put("human_pointer_verdict", "NOT_PERFORMED");
            out.put("human_pointer_reason", "Native menu/API fixture only; no physical or synthetic pointer interaction performed");
            player.containerMenu.broadcastChanges();
        }
        player.inventoryMenu.broadcastChanges();
        return out;
    }

    private static void exerciseCompost(ServerPlayer player, Item produce, Map<String, Object> out) {
        var level = player.serverLevel(); BlockPos pos = player.blockPosition().offset(5, 0, 5);
        var original = level.getBlockState(pos);
        require(level.getBlockEntity(pos) == null, "refusing to replace block entity");
        try {
            var state = Blocks.COMPOSTER.defaultBlockState(); level.setBlockAndUpdate(pos, state);
            var stack = new ItemStack(produce, 2);
            var filled = ComposterBlock.insertItem(null, state, level, stack, pos);
            require(stack.getCount() == 1 && filled.getValue(ComposterBlock.LEVEL) == 1, "native compost insertion failed");
            var ready = state.setValue(ComposterBlock.LEVEL, 8); level.setBlockAndUpdate(pos, ready);
            var before = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).stream().map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
            ComposterBlock.extractProduce(null, ready, level, pos);
            require(level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).stream()
                    .anyMatch(e -> !before.contains(e.getUUID()) && e.getItem().is(Items.BONE_MEAL)), "native fertilizer output missing");
            out.put("compost_consumed", 1); out.put("compost_first_layer", 1); out.put("fertilizer", "minecraft:bone_meal");
            out.put("ready_composter_origin", "authored_level_8_fixture_not_elapsed_maturation");
        } finally { level.setBlockAndUpdate(pos, original); }
    }

    private static void exerciseBobber(ServerPlayer player, ItemStack rod, TackleBoxMenu menu, Map<String, Object> out) {
        var level = player.serverLevel(); BlockPos pos = player.blockPosition().offset(6, 0, 5);
        var lower = level.getBlockState(pos); var upper = level.getBlockState(pos.above());
        require(level.getBlockEntity(pos) == null && level.getBlockEntity(pos.above()) == null, "refusing to replace block entities");
        // Modifiers come from the held equipment, even for a directly constructed bobber.
        var emptyRod = new ItemStack(rod.getItem());
        player.setItemInHand(InteractionHand.MAIN_HAND, emptyRod);
        FishingBobEntity empty;
        try {
            empty = new FishingBobEntity(level, player, emptyRod, new BaseTackleSkin());
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, rod);
        }
        var bob = new FishingBobEntity(level, player, rod, new BaseTackleSkin());
        var bait = menu.getSlot(TackleBoxContainer.BAIT_SLOT);
        try {
            require(bob.minTicksToFish < empty.minTicksToFish && bob.maxTicksToFish < empty.maxTicksToFish, "native lure benefit missing");
            out.put("bait_min_ticks", bob.minTicksToFish); out.put("bait_max_ticks", bob.maxTicksToFish);
            out.put("empty_min_ticks", empty.minTicksToFish); out.put("empty_max_ticks", empty.maxTicksToFish);
            level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState()); level.setBlockAndUpdate(pos.above(), Blocks.WATER.defaultBlockState());
            bob.setPos(pos.getX() + .5, pos.getY() + 1.5, pos.getZ() + .5); bob.setDeltaMovement(Vec3.ZERO);
            bob.biteTick = 1; bob.ticksInFluid = 0;
            bob.tick(); require(bob.ticksInFluid == 0, "native fluid contact failed");
            bob.tick(); require(bob.getEntityData().get(FishingBobEntity.BITING) && bob.ticksInFluid == 1, "native bite transition failed");
            menu.onPlaceRod(rod.copy());
            require(bait.getItem().getCount() == 3, "premature bait consumption");
            bob.timeBiting = bob.nibble; bob.tick();
            require(bob.isRemoved() && bob.timeBiting == bob.nibble + 1, "native timeout transition failed");
            menu.onPlaceRod(rod.copy());
            require(bait.getItem().is(item("starcatcher:worm")) && bait.getItem().getCount() == 2, "native consumption not exactly one");
            out.put("native_states", java.util.List.of("FLYING", "BOBBING", "BITING", "MISSED_BITE"));
            out.put("bait_before_timeout", 3); out.put("bait_after_timeout", 2); out.put("bobber_origin", "real_native_entity_public_tick_not_world_elapsed_fishing");
        } finally {
            bob.discard(); empty.discard(); level.setBlockAndUpdate(pos, lower); level.setBlockAndUpdate(pos.above(), upper);
        }
    }
    private static Item item(String id) {
        var key = new ResourceLocation(id); require(ForgeRegistries.ITEMS.containsKey(key), "missing actual item " + id);
        return ForgeRegistries.ITEMS.getValue(key);
    }
    private static void require(boolean valid, String message) { if (!valid) throw new IllegalStateException("gameplay spoilage: " + message); }
}
