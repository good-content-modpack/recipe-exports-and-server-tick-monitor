package com.goodcontent.runtimetestsupport.gameplay;

import com.goodcontent.runtimetestsupport.fixture.FixtureCleanup;
import com.goodcontent.runtimetestsupport.fixture.FixtureOwner;
import com.goodcontent.runtimetestsupport.fixture.FixturePoisonHealth;
import dev.ghen.thirst.foundation.common.capability.ModCapabilities;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native timed manual use, not a direct finishUsingItem invocation. Known entitlement fixtures
 * are restored after the observation. No production serving/capability state is bypassed. */
@Mod.EventBusSubscriber(modid = "better_runtime_test_support")
public final class PlantDrinkProbe {
    private static Session active;
    private static Result completed;
    private PlantDrinkProbe() {}
    private record Result(Session session, Map<String, Object> report, RuntimeException failure) {}
    private static final class Session {
        final ServerPlayer actor;
        final ServerLevel level;
        final String kind;
        final FixtureOwner owner;
        final int started, previousSlot, slot, thirst, quenched;
        final Item item;
        final ItemStack drink;
        final MobEffectInstance poison, regeneration;
        final FixturePoisonHealth health;
        MobEffectInstance authoredPoison;
        ItemStack result;
        int finishes;
        boolean interrupted;
        Session(ServerPlayer p, String k, int workSlot, Item item) {
            actor = p; level = p.serverLevel(); kind = k; slot = workSlot;
            this.item = item; drink = new ItemStack(item);
            owner = new FixtureOwner(p, level, System.getProperty("bc.pack_test.diagnostics.run_id"), System.getProperty("bc.pack_test.gameplay_world.nonce"));
            started = level.getServer().getTickCount(); previousSlot = p.getInventory().selected;
            health = new FixturePoisonHealth(p.getHealth());
            var cap = p.getCapability(ModCapabilities.PLAYER_THIRST).orElseThrow(() -> new IllegalStateException("native Thirst capability absent"));
            thirst = cap.getThirst(); quenched = cap.getQuenched();
            poison = p.getEffect(MobEffects.POISON) == null ? null : new MobEffectInstance(p.getEffect(MobEffects.POISON));
            regeneration = p.getEffect(MobEffects.REGENERATION) == null ? null : new MobEffectInstance(p.getEffect(MobEffects.REGENERATION));
        }
        int elapsed() { return level.getServer().getTickCount() - started; }
        boolean owns(ServerPlayer p) {
            return owner.matches(p, p.serverLevel(), System.getProperty("bc.pack_test.diagnostics.run_id"),
                    System.getProperty("bc.pack_test.gameplay_world.nonce"));
        }
        boolean ownsStack(ItemStack stack) { return stack == drink || stack == result; }
    }
    public static Map<String, Object> start(ServerPlayer p, String kind) {
        if (active != null || !List.of("plain", "full", "partial", "bogclear", "suncrest").contains(kind))
            throw new IllegalStateException("invalid or overlapping native plant drink fixture");
        if (p.isUsingItem() || p.containerMenu != p.inventoryMenu || !p.containerMenu.getCarried().isEmpty())
            throw new IllegalStateException("plant drink needs an idle fixture actor");
        String id = switch (kind) { case "bogclear", "partial" -> "bogclear_tonic"; case "suncrest" -> "suncrest_tonic"; default -> "orange_juice"; };
        var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("water_collection", id));
        if (item == null || item == Items.AIR) throw new IllegalStateException("selected candidate lacks native plant drink " + id);
        int slot = p.getInventory().selected;
        if (!p.getInventory().getItem(slot).isEmpty()) {
            for (slot = 0; slot < 9 && !p.getInventory().getItem(slot).isEmpty(); slot++) { }
            if (slot == 9) throw new IllegalStateException("plant drink requires an empty hotbar slot");
        }
        var session = new Session(p, kind, slot, item);
        var cap = p.getCapability(ModCapabilities.PLAYER_THIRST).resolve().orElseThrow();
        active = session;
        completed = null;
        try {
            select(p, slot);
            p.removeEffect(MobEffects.POISON); p.removeEffect(MobEffects.REGENERATION);
            cap.setThirst(kind.equals("full") ? 20 : 10); cap.setQuenched(0); cap.updateThirstData(p);
            if (kind.equals("bogclear") || kind.equals("partial")) {
                session.authoredPoison = new MobEffectInstance(MobEffects.POISON, 1200);
                if (!p.addEffect(session.authoredPoison) || p.getEffect(MobEffects.POISON) != session.authoredPoison)
                    throw new IllegalStateException("authored poison was not actually admitted; removal test unqualified");
            }
            p.setItemInHand(InteractionHand.MAIN_HAND, session.drink);
            var outcome = p.gameMode.useItem(p, p.serverLevel(), p.getMainHandItem(), InteractionHand.MAIN_HAND);
            if (kind.equals("full")) {
                if (outcome.consumesAction() || p.isUsingItem()) throw new IllegalStateException("full Thirst admitted native plant drink");
            } else if (!outcome.consumesAction() || !p.isUsingItem()) throw new IllegalStateException("native manual drink did not begin");
            return Map.of("case", kind, "item", "water_collection:" + id, "started_tick", p.tickCount,
                "native_use_result", outcome.toString(), "ready", false, "fixture_thirst", cap.getThirst());
        } catch (RuntimeException failure) {
            throw restore(session, failure);
        }
    }
    /** Called each actual END player tick; observation is never needed to restore the fixture. */
    public static void tick(ServerPlayer p) {
        Session s = active;
        if (s == null || s.actor != p) return;
        try {
            if (!s.owns(p) || !p.isAlive() || p.getInventory().selected != s.slot || !s.ownsStack(p.getMainHandItem()))
                throw new IllegalStateException("plant drink actor or held work stack changed");
            if (s.kind.equals("partial") && !s.interrupted && s.elapsed() >= 16) {
                if (!p.isUsingItem() || p.getUseItemRemainingTicks() <= 0) throw new IllegalStateException("half use lacked active native use");
                p.stopUsingItem(); s.interrupted = true;
            }
            if (s.elapsed() >= 40) {
                Map<String, Object> report = capture(p, s);
                completed = new Result(s, report, restore(s, null));
            }
        } catch (RuntimeException failure) {
            completed = new Result(s, null, restore(s, failure));
        }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void damage(LivingDamageEvent event) {
        var s = active;
        if (s == null || s.authoredPoison == null || event.getEntity() != s.actor) return;
        s.health.damage(event.getAmount(), s.owns(s.actor) && s.actor.getEffect(MobEffects.POISON) == s.authoredPoison
                && event.getSource().is(DamageTypes.MAGIC) && event.getSource().getDirectEntity() == null
                && event.getSource().getEntity() == null);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void heal(LivingHealEvent event) {
        var s = active;
        if (s != null && s.authoredPoison != null && event.getEntity() == s.actor && event.getAmount() > 0)
            s.health.damage(0, false);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void finished(LivingEntityUseItemEvent.Finish event) {
        // Forge passes a copy as event.getItem(); the live use stack still carries identity.
        var s = active;
        if (s != null && event.getEntity() == s.actor && s.owns(s.actor) && s.actor.isUsingItem()
                && s.actor.getInventory().selected == s.slot && s.actor.getUseItem() == s.drink
                && s.actor.getUsedItemHand() == InteractionHand.MAIN_HAND && event.getItem().is(s.item)) {
            s.result = event.getResultStack();
            s.finishes++;
        }
    }
    public static Map<String, Object> observe(ServerPlayer p) {
        if (completed != null && completed.session().owns(p)) {
            if (completed.failure() != null) throw completed.failure();
            return completed.report();
        }
        if (active != null && active.owns(p)) return Map.of("ready", false, "elapsed_native_ticks", active.elapsed());
        throw new IllegalStateException("no native plant drink fixture for this actor");
    }

    private static Map<String, Object> capture(ServerPlayer p, Session s) {
        var cap = p.getCapability(ModCapabilities.PLAYER_THIRST).resolve().orElseThrow();
        Map<String, Object> row = new LinkedHashMap<>();
            boolean denied = s.kind.equals("full") || s.kind.equals("partial");
            if (p.isUsingItem() || s.finishes != (denied ? 0 : 1)) throw new IllegalStateException("native use completion/event count mismatch");
            if (denied) {
                if (!p.getMainHandItem().is(s.kind.equals("full") ? ForgeRegistries.ITEMS.getValue(new ResourceLocation("water_collection:orange_juice"))
                        : ForgeRegistries.ITEMS.getValue(new ResourceLocation("water_collection:bogclear_tonic"))) || p.getMainHandItem().getCount() != 1)
                    throw new IllegalStateException("denied/partial use consumed plant vessel");
                if (cap.getThirst() != (s.kind.equals("full") ? 20 : 10) || cap.getQuenched() != 0)
                    throw new IllegalStateException("denied/partial plant use awarded hydration");
                if (s.kind.equals("partial") && (!s.interrupted || !p.hasEffect(MobEffects.POISON)))
                    throw new IllegalStateException("half-serving released completion-only poison action");
            } else {
                if (!p.getMainHandItem().is(Items.GLASS_BOTTLE) || p.getMainHandItem().getCount() != 1)
                    throw new IllegalStateException("native plant drink did not conserve one glass vessel");
                if (cap.getThirst() <= 10 || cap.getQuenched() <= 0) throw new IllegalStateException("completed plant drink awarded no native hydration");
                if (s.kind.equals("plain") && (p.hasEffect(MobEffects.REGENERATION) || cap.getThirst() != 16 || cap.getQuenched() != 8))
                    throw new IllegalStateException("plain orange juice leaked specialist effect or wrong hydration");
                if (s.kind.equals("bogclear") && p.hasEffect(MobEffects.POISON)) throw new IllegalStateException("completed bogclear failed native poison removal");
                if (s.kind.equals("suncrest") && !p.hasEffect(MobEffects.REGENERATION)) throw new IllegalStateException("suncrest lacks native regeneration");
            }
            row.put("ready", true); row.put("case", s.kind); row.put("elapsed_native_ticks", s.elapsed());
            row.put("finish_events", s.finishes); row.put("thirst", cap.getThirst()); row.put("quenched", cap.getQuenched());
            row.put("held_item", ForgeRegistries.ITEMS.getKey(p.getMainHandItem().getItem()).toString()); row.put("held_count", p.getMainHandItem().getCount());
            row.put("poison", p.hasEffect(MobEffects.POISON)); row.put("regeneration", p.hasEffect(MobEffects.REGENERATION));
            row.put("authored_poison_admitted", s.authoredPoison != null);
            row.put("limitation", "Five manual native cases only; automatic fractional reserve, blackout, every catalogue entitlement and mana/blink require separate cases.");
            return Map.copyOf(row);
    }

    private static void select(ServerPlayer p, int slot) {
        if (p.getInventory().selected == slot) return;
        p.getInventory().selected = slot;
        p.connection.send(new ClientboundSetCarriedItemPacket(slot));
    }

    private static RuntimeException restore(Session s, RuntimeException failure) {
        if (active != s) return failure;
        active = null;
        var p = s.actor;
        return FixtureCleanup.attemptAll(failure,
                () -> { if (p.getUseItem() == s.drink) p.stopUsingItem(); },
                () -> {
                    for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                        var stack = p.getInventory().getItem(i);
                        if (!stack.isEmpty() && s.ownsStack(stack)) p.getInventory().setItem(i, ItemStack.EMPTY);
                    }
                    if (!p.containerMenu.getCarried().isEmpty() && s.ownsStack(p.containerMenu.getCarried()))
                        p.containerMenu.setCarried(ItemStack.EMPTY);
                },
                () -> { if (p.getInventory().selected == s.slot) select(p, s.previousSlot); },
                () -> {
                    var cap = p.getCapability(ModCapabilities.PLAYER_THIRST).resolve().orElseThrow();
                    cap.setThirst(s.thirst); cap.setQuenched(s.quenched); cap.updateThirstData(p);
                },
                () -> {
                    boolean current = !p.hasDisconnected() && p.isAlive() && s.owns(p)
                            && p.server.getPlayerList().getPlayer(p.getUUID()) == p;
                    if (s.health.needsRestore(p.getHealth(), p.getMaxHealth(), current)) p.setHealth(s.health.baseline());
                },
                () -> { p.removeEffect(MobEffects.POISON); if (s.poison != null) p.addEffect(s.poison); },
                () -> { p.removeEffect(MobEffects.REGENERATION); if (s.regeneration != null) p.addEffect(s.regeneration); },
                p.inventoryMenu::broadcastChanges);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (completed != null && completed.session().actor == event.getEntity()) completed = null;
        if (active != null && active.actor == event.getEntity()) reportCleanupFailure(restore(active, null));
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        if (completed != null && completed.session().level.getServer() == event.getServer()) completed = null;
        if (active != null && active.level.getServer() == event.getServer()) reportCleanupFailure(restore(active, null));
    }
    private static void reportCleanupFailure(RuntimeException failure) {
        if (failure != null) com.mojang.logging.LogUtils.getLogger().error("Plant drink fixture cleanup failed", failure);
    }
}
