package com.goodcontent.runtimetestsupport.gameplay;

import com.goodcontent.runtimetestsupport.fixture.FixtureCleanup;
import com.goodcontent.runtimetestsupport.fixture.FixtureOwner;
import com.goodcontent.runtimetestsupport.fixture.FixtureSlots;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import top.theillusivec4.curios.api.CuriosApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native equipment/items/menu operations only. No custom storage, root repair, fabricated
 * upgrades, custom transfer packets or synthetic input. Separate new bag has NO crafting upgrade. */
@Mod.EventBusSubscriber(modid = "better_runtime_test_support")
public final class EmiWorldProbe {
    private static FixtureOwner owner;
    private static ServerPlayer actor;
    private static int previousSelected;
    private static final List<ItemStack> inputs = new ArrayList<>();
    private static ItemStack equippedByFixture, heldByFixture;
    private static List<CompoundTag> equippedProof, heldProof;
    private static AbstractContainerMenu ownedMenu;
    private static boolean fallbackInstalled;
    private static String path;
    private static final UUID FALLBACK_SCHEMA = UUID.fromString("7b41142d-581b-4d9b-a3bc-0199257f5fe1");
    private static boolean legacyMenu;
    private EmiWorldProbe() {}
    public static Map<String, Object> prepare(ServerPlayer p, String kind) {
        if (!List.of("no-backpack", "equipped", "legacy-no-backpack", "legacy-equipped", "v2-no-backpack", "v2-equipped", "vanilla-no-backpack", "vanilla-equipped", "separate-backpack", "separate-upgraded", "restore").contains(kind)) throw new IllegalStateException("unknown EMI fixture path");
        if (owner != null) requireOwner(p);
        if (kind.equals("restore") && owner == null) throw new IllegalStateException("no EMI fixture to restore");
        // Refuse pending menu work instead of moving or overriding cursor/crafting items.
        if (p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                || p.inventoryMenu.slots.stream().anyMatch(slot -> slot.container instanceof CraftingContainer && !slot.getItem().isEmpty()))
            throw new IllegalStateException("EMI phase setup requires no pending menu, cursor or inventory crafting inputs");
        var curios = CuriosApi.getCuriosInventory(p).resolve().orElseThrow();
        var slots = curios.getStacksHandler("better_backpack").orElseThrow().getStacks();
        var ring = curios.getStacksHandler("ring").orElseThrow();
        boolean equipped = kind.equals("equipped") || kind.endsWith("-equipped");
        boolean separate = kind.startsWith("separate-");
        var bag = slots.getStackInSlot(0);
        if (!bag.isEmpty() && bag != equippedByFixture) throw new IllegalStateException("EMI fixture requires empty or owned backpack slot");
        var plan = kind.equals("restore") ? null : FixtureSlots.plan(equipped || separate, i -> isWorkSlot(p.getInventory().getItem(i)));
        var bagItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation("sophisticatedbackpacks:backpack"));
        if ((equipped || separate) && (bagItem == null || bagItem == Items.AIR)) throw new IllegalStateException("native backpack item missing");
        if (owner == null) {
            boolean previousLegacy = top.theillusivec4.curios.common.CuriosConfig.SERVER.enableLegacyMenu.get();
            owner = new FixtureOwner(p, p.serverLevel().getServer(), run(), nonce());
            actor = p; legacyMenu = previousLegacy;
            previousSelected = p.getInventory().selected;
        }
        try {
            resetOwned(p);
            if (kind.equals("restore")) {
                select(p, previousSelected);
                clearSession();
                p.inventoryMenu.broadcastChanges(); return Map.of("restored", true);
            }
            path = kind;
        int work = plan.work();
        List<Integer> grants = plan.grants();
        if (kind.startsWith("legacy-")) top.theillusivec4.curios.common.CuriosConfig.SERVER.enableLegacyMenu.set(true);
        if (kind.startsWith("v2-")) top.theillusivec4.curios.common.CuriosConfig.SERVER.enableLegacyMenu.set(false);
        if (kind.startsWith("vanilla-")) {
            // A real native temporary +1 schema modifier makes Journal's readiness guard
            // fall back without deleting slots/items or suppressing network responses.
            ring.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(FALLBACK_SCHEMA,
                "native fixture partial-schema fallback", 1, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
            fallbackInstalled = true;
            ring.update();
        }
        if (work >= 0) {
            select(p, work);
            if (!p.getMainHandItem().isEmpty()) throw new IllegalStateException("EMI reserved hotbar slot changed");
        }
        for (int i : grants) if (!p.getInventory().getItem(i).isEmpty()) throw new IllegalStateException("EMI input slot changed");
        grantInputs(p, grants);
        if (equipped) {
            var equippedBag = new ItemStack(bagItem);
            if (!p.getMainHandItem().isEmpty()) throw new IllegalStateException("EMI equipped bag work slot changed");
            p.setItemInHand(InteractionHand.MAIN_HAND, equippedBag);
            try {
                bagItem.use(p.level(), p, InteractionHand.MAIN_HAND); // Native initialization owns UUID/storage; never repair root NBT.
                if (!p.containerMenu.getClass().getName().contains("sophisticatedbackpacks")) throw new IllegalStateException("native equipped bag initialization did not open");
                p.closeContainer();
                var wrapper = equippedBag.getCapability(net.p3pp3rf1y.sophisticatedbackpacks.api.CapabilityBackpackWrapper.getCapabilityInstance()).resolve().orElseThrow();
                if (!wrapper.getInventoryHandler().insertItem(0, new ItemStack(Items.COPPER_INGOT, 7), false).isEmpty()) throw new IllegalStateException("native equipped bag payload insertion rejected");
                if (!slots.getStackInSlot(0).isEmpty() || !slots.insertItem(0, equippedBag, false).isEmpty())
                    throw new IllegalStateException("native Curios insertion rejected");
                equippedByFixture = slots.getStackInSlot(0);
                equippedProof = backpackPayload(equippedByFixture);
            } finally {
                if (p.getInventory().getItem(work) == equippedBag) p.getInventory().setItem(work, ItemStack.EMPTY);
                if (p.getInventory().selected == work) select(p, previousSelected);
            }
        }
        if (separate) {
            // Native Item.use owns initialization, menu and packets. No root/upgrade NBT authored.
            if (!p.getMainHandItem().isEmpty()) throw new IllegalStateException("EMI separate bag work slot changed");
            heldByFixture = new ItemStack(bagItem);
            p.setItemInHand(InteractionHand.MAIN_HAND, heldByFixture);
            useHeldBackpack(p);
            heldProof = backpackPayload(heldByFixture);
            if (!p.containerMenu.getClass().getName().contains("sophisticatedbackpacks")) throw new IllegalStateException("native separate backpack did not open");
            if (kind.equals("separate-upgraded")) {
                p.closeContainer();
                var wrapper = p.getMainHandItem().getCapability(net.p3pp3rf1y.sophisticatedbackpacks.api.CapabilityBackpackWrapper.getCapabilityInstance()).resolve().orElseThrow();
                var upgrade = ForgeRegistries.ITEMS.getValue(new ResourceLocation("sophisticatedbackpacks:crafting_upgrade"));
                if (upgrade == null || upgrade == Items.AIR || !wrapper.getUpgradeHandler().insertItem(0, new ItemStack(upgrade), false).isEmpty()
                        || !wrapper.getUpgradeHandler().getStackInSlot(0).is(upgrade)) throw new IllegalStateException("native crafting upgrade admission/payment failed");
                wrapper.setOpenTabId(0); // Native saved tab control, after REAL upgrade insertion.
                heldProof = backpackPayload(heldByFixture);
                useHeldBackpack(p);
                if (!(p.containerMenu instanceof net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase<?> storage)
                        || storage.getOpenOrFirstCraftingContainer(RecipeType.CRAFTING).isEmpty()) throw new IllegalStateException("installed native upgrade produced no independent crafting container");
            }
        }
        p.inventoryMenu.broadcastChanges(); p.containerMenu.broadcastChanges();
        return Map.of("path", kind, "backpack_equipped", !slots.getStackInSlot(0).isEmpty(),
            "server_menu", p.containerMenu.getClass().getName(), "menu_id", p.containerMenu.containerId,
            "fixture", "owned native inventory grants, Curios insertion and native upgrade-handler insertion only; no root/upgrade NBT authored");
        } catch (RuntimeException failure) {
            throw FixtureCleanup.attemptAll(failure, () -> resetOwned(p), () -> select(p, previousSelected));
        }
    }
    private static void useHeldBackpack(ServerPlayer p) {
        if (p.getMainHandItem() != heldByFixture || p.containerMenu != p.inventoryMenu)
            throw new IllegalStateException("native separate bag ownership changed before opening");
        try { heldByFixture.getItem().use(p.level(), p, InteractionHand.MAIN_HAND); }
        finally { if (p.containerMenu != p.inventoryMenu) ownedMenu = p.containerMenu; }
    }
    private static List<CompoundTag> backpackPayload(ItemStack stack) {
        var wrapper = stack.getCapability(net.p3pp3rf1y.sophisticatedbackpacks.api.CapabilityBackpackWrapper.getCapabilityInstance())
                .resolve().orElseThrow();
        var result = new ArrayList<CompoundTag>();
        for (var items : List.<net.minecraftforge.items.IItemHandler>of(wrapper.getInventoryHandler(), wrapper.getUpgradeHandler())) {
            CompoundTag slots = new CompoundTag();
            slots.putInt("size", items.getSlots());
            for (int i = 0; i < items.getSlots(); i++) slots.put(Integer.toString(i), items.getStackInSlot(i).save(new CompoundTag()));
            result.add(slots);
        }
        return List.copyOf(result);
    }
    private static boolean ownsInput(ItemStack stack) {
        return !stack.isEmpty() && stack.getCount() <= 16 && !stack.hasTag() && inputs.stream().anyMatch(owned -> owned == stack);
    }
    private static boolean isWorkSlot(ItemStack stack) {
        return stack.isEmpty() || ownsInput(stack) || stack == heldByFixture;
    }
    private static void grantInputs(ServerPlayer p, List<Integer> grants) {
        var logs = new ItemStack(Items.OAK_LOG, 16);
        var planks = new ItemStack(Items.OAK_PLANKS, 16);
        p.getInventory().setItem(grants.get(0), logs); inputs.add(logs);
        p.getInventory().setItem(grants.get(1), planks); inputs.add(planks);
    }
    private static void clearInputs(ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            if (ownsInput(p.getInventory().getItem(i))) p.getInventory().setItem(i, ItemStack.EMPTY);
        }
        inputs.clear();
    }
    private static void resetOwned(ServerPlayer p) {
        var failure = FixtureCleanup.attemptAll(null,
                () -> {
                    if (ownedMenu != null && p.containerMenu == ownedMenu) p.closeContainer();
                    ownedMenu = null;
                },
                () -> {
                    if (heldByFixture != null) for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                        if (p.getInventory().getItem(i) == heldByFixture) {
                            if (!backpackPayload(heldByFixture).equals(heldProof)) throw new IllegalStateException("EMI held backpack payload changed; preserved");
                            p.getInventory().setItem(i, ItemStack.EMPTY);
                        }
                    }
                    heldByFixture = null; heldProof = null;
                },
                () -> clearInputs(p),
                () -> {
                    var curios = CuriosApi.getCuriosInventory(p).resolve().orElseThrow();
                    if (fallbackInstalled) {
                        var ring = curios.getStacksHandler("ring").orElseThrow();
                        ring.removeModifier(FALLBACK_SCHEMA); ring.update();
                        fallbackInstalled = false;
                    }
                },
                () -> {
                    if (equippedByFixture == null) return;
                    var slots = CuriosApi.getCuriosInventory(p).resolve().orElseThrow().getStacksHandler("better_backpack").orElseThrow().getStacks();
                    if (slots.getStackInSlot(0) == equippedByFixture) {
                        if (!backpackPayload(equippedByFixture).equals(equippedProof)) throw new IllegalStateException("EMI equipped backpack payload changed; preserved");
                        if (slots.extractItem(0, 1, false).isEmpty()) throw new IllegalStateException("EMI owned backpack extraction rejected");
                    }
                    equippedByFixture = null; equippedProof = null;
                },
                () -> top.theillusivec4.curios.common.CuriosConfig.SERVER.enableLegacyMenu.set(legacyMenu));
        if (failure != null) throw failure;
    }
    private static String run() { return System.getProperty("bc.pack_test.diagnostics.run_id"); }
    private static String nonce() { return System.getProperty("bc.pack_test.gameplay_world.nonce"); }
    private static void requireOwner(ServerPlayer player) {
        if (owner == null || !owner.matches(player, player.serverLevel().getServer(), run(), nonce()))
            throw new IllegalStateException("EMI fixture actor/server/run changed or not armed");
    }
    private static void select(ServerPlayer player, int slot) {
        if (player.getInventory().selected == slot) return;
        player.getInventory().selected = slot;
        player.connection.send(new ClientboundSetCarriedItemPacket(slot));
    }
    private static void clearSession() {
        owner = null; actor = null; path = null; inputs.clear();
        equippedByFixture = null; heldByFixture = null; equippedProof = null; heldProof = null;
        ownedMenu = null; fallbackInstalled = false;
    }
    private static void endSession() {
        var failure = FixtureCleanup.attemptAll(null, () -> resetOwned(actor), () -> select(actor, previousSelected));
        clearSession();
        if (failure != null) com.mojang.logging.LogUtils.getLogger().error("EMI fixture cleanup failed", failure);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (actor == event.getEntity()) endSession();
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        if (owner != null && owner.context() == event.getServer()) endSession();
    }

    public static Map<String, Object> inputs(ServerPlayer p, boolean full) {
        requireOwner(p);
        List<Integer> grants = new ArrayList<>(2);
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            var stack = p.getInventory().getItem(i);
            if ((stack.is(Items.OAK_LOG) || stack.is(Items.OAK_PLANKS)) && !ownsInput(stack))
                throw new IllegalStateException("EMI input change cannot remove or mask foreign recipe materials");
            if (full && i < 36 && grants.size() < 2 && (stack.isEmpty() || ownsInput(stack))) grants.add(i);
        }
        if (full && grants.size() != 2) throw new IllegalStateException("declared native fixture inputs cannot be restored");
        clearInputs(p);
        if (full) grantInputs(p, grants);
        p.inventoryMenu.broadcastChanges(); p.containerMenu.broadcastChanges();
        return Map.of("inputs", full ? "restored" : "removed", "origin", "temporary fixture-owned native input stacks only");
    }
    public static Map<String, Object> verifyTransfer(ServerPlayer p, String recipeId) {
        requireOwner(p);
        CraftingContainer matrix = null; ResultContainer output = null;
        var nativeSlots = new ArrayList<>(p.containerMenu.slots);
        if (p.containerMenu instanceof net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase<?> storage) {
            var upgrade = storage.getOpenOrFirstCraftingContainer(RecipeType.CRAFTING);
            if (upgrade.isPresent()) {
                if (upgrade.get().getCraftMatrix() instanceof CraftingContainer c) matrix = c;
                nativeSlots.addAll(upgrade.get().getSlots());
            }
        }
        for (var slot : nativeSlots) {
            if (slot.container instanceof CraftingContainer c) matrix = c;
            if (slot.container instanceof ResultContainer r) output = r;
        }
        if (path.equals("separate-backpack")) {
            if (matrix != null || output != null) throw new IllegalStateException("unupgraded separate native backpack acquired personal crafting");
            return Map.of("ready", true, "path", path, "native_transfer", "correctly_unsupported_no_crafting_upgrade", "menu_class", p.containerMenu.getClass().getName());
        }
        if (matrix == null || output == null) throw new IllegalStateException("native matrix/result container missing");
        int width = path.equals("separate-upgraded") ? 3 : 2;
        if (matrix.getWidth() != width || matrix.getHeight() != width) throw new IllegalStateException("personal/upgrade native matrix dimensions crossed ownership boundary");
        var recipe = p.serverLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, matrix, p.serverLevel());
        if (recipe.isEmpty() || output.getItem(0).isEmpty()) return Map.of("ready", false, "waiting", "native server transfer/result packet");
        if (!recipe.get().getId().equals(new ResourceLocation(recipeId))) throw new IllegalStateException("native recipe selection differs from EMI backing recipe");
        var expected = recipe.get().assemble(matrix, p.serverLevel().registryAccess());
        var actual = output.getItem(0);
        if (!ItemStack.isSameItemSameTags(expected, actual) || expected.getCount() != actual.getCount()) throw new IllegalStateException("native crafting output differs from actual server recipe");
        return Map.of("ready", true, "path", path, "native_recipe", recipeId, "matrix_width", matrix.getWidth(),
            "matrix_height", matrix.getHeight(), "result", ForgeRegistries.ITEMS.getKey(actual.getItem()).toString(),
            "result_count", actual.getCount(), "menu_class", p.containerMenu.getClass().getName());
    }
}
