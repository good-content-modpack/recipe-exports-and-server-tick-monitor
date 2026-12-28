package com.goodcontent.runtimetestsupport;

import com.goodcontent.runtimetestsupport.fixture.FixtureAsset;
import com.goodcontent.runtimetestsupport.fixture.FixtureOwner;
import com.goodcontent.runtimetestsupport.fixture.FixtureReceipt;
import com.google.gson.Gson;
import com.goodcontent.spiritshardtrading.spirit.CurrencyIdentity;
import com.goodcontent.spiritshardtrading.trader.TraderCampData;
import com.goodcontent.spiritshardtrading.trader.TraderCampPostBlockEntity;
import com.goodcontent.spiritshardtrading.trader.WanderingTraderVisits;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Narrow native ordinary-arrival/expiry witness. Never calls a spawn callback or alters time. */
@Mod.EventBusSubscriber(modid = "better_runtime_test_support")
public final class GameplayTraderProbe {
    private static Observation active;
    private static final class Observation {
        final ServerPlayer actor;
        final MinecraftServer server;
        final FixtureOwner owner;
        final Map<UUID, Visit> visits = new LinkedHashMap<>();
        FixtureAsset<ItemStack, ItemStack> funds;
        long armedTick = -1, sampledTick = -1;
        int sampledFunds;
        RuntimeException sampleFailure;
        boolean finished;
        Observation(ServerPlayer actor) {
            this.actor = actor; server = actor.serverLevel().getServer();
            owner = new FixtureOwner(actor, actor.serverLevel(), property("run_id"), nonce());
        }
        boolean matches(ServerPlayer p) { return owner.matches(p, p.serverLevel(), property("run_id"), nonce()); }
    }
    private static final Gson JSON = new Gson();
    private static final class Restart {
        String schema = "bc.gameplay_trader_restart.v1", run, nonce, player, world;
        String clientHash, serverHash, runtimeHash, supportHash, trader, fireBlock;
        long process, expiry, post, fire, nativeTick;
        int countdown;
    }
    private static final class Visit {
        UUID id;
        long firstTick, lastTick, expiry;
        int firstCountdown, lastCountdown;
        String name, theme;
        BlockPos post, fire;
        boolean ownedPostSeen, ownedFireSeen, expiredRemoved, oldPostRetired, oldFireRetired;
    }
    private GameplayTraderProbe() {}

    public static Map<String, Object> run(ServerPlayer player, String action) throws Exception {
        if (!Boolean.getBoolean("bc.pack_test.gameplay_world") || !"debug".equals(System.getProperty("bc.pack_test.diagnostics.mode")))
            fail("requires bound Debug world feature probe");
        if (!eligible(player)) fail("requires actual connected living Overworld Survival anchor");
        var observation = active;
        if (observation != null && !observation.matches(player)) fail("trader observation belongs to another actor, level or run");
        if (action.equals("trader-resume")) return resume(player);
        if (action.startsWith("trader-funds")) {
            int total = switch (action) { case "trader-funds0" -> 0; case "trader-funds9" -> 9; case "trader-funds10" -> 10;
                default -> throw new IllegalArgumentException("unknown trader funds action"); };
            if (observation == null) observation = new Observation(player);
            if (observation.armedTick >= 0) fail("cannot mutate funds after native observer arm");
            for (Entity entity : player.serverLevel().getAllEntities())
                if (entity instanceof WanderingTrader trader && trader.isAlive()
                        && trader.getPersistentData().getLong("spirit_shard_trading:visit_expiry") > 0
                        && trader.distanceToSqr(player) <= 256.0 * 256.0)
                    fail("ordinary visit appeared before threshold10 authored funds");
            int previous = -1, empty = -1;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                ItemStack stack = player.getInventory().getItem(slot);
                if (CurrencyIdentity.fromItemId(ForgeRegistries.ITEMS.getKey(stack.getItem())) != null) {
                    if (observation.funds == null || !observation.funds.matches(stack, stack, ItemStack::matches) || previous >= 0)
                        fail("refusing to replace foreign currency in trader fixture");
                    previous = slot;
                } else if (slot < 36 && empty < 0 && stack.isEmpty()) empty = slot;
            }
            if (total > 0) {
                var item = ForgeRegistries.ITEMS.getValue(CurrencyIdentity.IMPACT.itemId());
                int work = previous >= 0 ? previous : empty;
                if (item == null || work < 0 || previous >= 36) fail("fixture funds could not fit");
                var grant = new ItemStack(item, total);
                player.getInventory().setItem(work, grant);
                observation.funds = new FixtureAsset<>(grant, grant.copy());
            } else {
                if (previous >= 0) player.getInventory().setItem(previous, ItemStack.EMPTY);
                observation.funds = null;
            }
            active = observation;
            player.inventoryMenu.broadcastChanges();
            return Map.of("action", action, "funds_origin", "authored_inventory_fixture_not_pickup_history",
                    "total_loose_currency", funds(player), "arrival_threshold", 10,
                    "ordinary_visits_before_authoring", 0, "native_tick", player.serverLevel().getGameTime());
        }
        if (action.equals("trader-arm")) {
            if (observation == null) observation = new Observation(player);
            int armedFunds = funds(player);
            if (observation.armedTick >= 0 || armedFunds < 10) fail("arm once after retaining threshold funds");
            observation.sampledFunds = armedFunds;
            observation.armedTick = player.serverLevel().getGameTime();
            active = observation;
            return report(observation);
        }
        if (observation == null || observation.armedTick < 0) fail("missing matching trader observer");
        if (observation.sampleFailure != null) throw observation.sampleFailure;
        if (action.equals("trader-complete")) {
            if (observation.visits.size() < 2) fail("two successive actual production ordinary visits not observed");
            Visit first = observation.visits.values().iterator().next();
            if (!first.expiredRemoved || !first.oldPostRetired || !first.oldFireRetired || !first.ownedPostSeen || !first.ownedFireSeen)
                fail("first visit lacks natural expiry/removal/owned post-fire retirement");
            if (observation.sampledTick < first.expiry) fail("no completed server END sample at native expiry");
            saveRestart(observation);
            observation.finished = true;
        } else if (!action.equals("trader-observe")) fail("unknown trader action");
        return report(observation);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.ServerTickEvent event) {
        var observation = active;
        if (event.phase != TickEvent.Phase.END || observation == null || observation.server != event.getServer()
                || observation.armedTick < 0 || observation.finished || observation.sampleFailure != null) return;
        var player = observation.actor;
        if (event.getServer().getPlayerList().getPlayer(player.getUUID()) == player && eligible(player) && observation.matches(player)) {
            try {
                sample(observation);
            } catch (RuntimeException failure) {
                observation.sampleFailure = failure;
            }
        }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        if (active != null && active.server == event.getServer()) active = null;
    }

    private static boolean eligible(ServerPlayer p) {
        return p.serverLevel().dimension().equals(Level.OVERWORLD) && p.isAlive() && p.connection != null
                && p.connection.connection.isConnected() && p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL;
    }

    private static void sample(Observation observation) {
        var player = observation.actor;
        var visits = observation.visits;
        UUID playerId = player.getUUID();
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(Level.OVERWORLD)) fail("anchor left ordinary visit dimension");
        int observedFunds = funds(player);
        if (observedFunds < 10) fail("threshold funds were lost during natural arrival soak");
        long now = level.getGameTime();
        int nearby = 0;
        List<BlockPos> activeFires = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof WanderingTrader trader) || !trader.isAlive()) continue;
            long expiry = trader.getPersistentData().getLong("spirit_shard_trading:visit_expiry");
            if (expiry <= 0) continue; // A fair/command-authored vanilla trader is not an ordinary visit witness.
            if (trader.distanceToSqr(player) <= 256.0 * 256.0) nearby++;
            CompoundTag camp = TraderCampData.forTrader(trader).save(new CompoundTag());
            if (!camp.hasUUID("AnchorOwner") || !playerId.equals(camp.getUUID("AnchorOwner"))) continue;
            Visit visit = visits.get(trader.getUUID());
            int countdown = trader.getDespawnDelay();
            if (visit == null) {
                if (expiry <= now || expiry - now > WanderingTraderVisits.VISIT_TICKS || countdown <= 0 || countdown > 12000)
                    fail("ordinary visit lacks finite native countdown");
                visit = new Visit(); visit.id = trader.getUUID(); visit.firstTick = now; visit.expiry = expiry;
                visit.firstCountdown = countdown; visit.lastCountdown = countdown;
                visit.name = trader.getDisplayName().getString();
                visit.theme = trader.getPersistentData().getString(WanderingTraderVisits.THEME_TAG);
                visits.put(visit.id, visit);
            }
            if (visit.expiry != expiry || countdown > visit.lastCountdown || camp.getLong("ExpiresAt") != expiry)
                fail("ordinary expiry/countdown reset");
            visit.lastTick = now; visit.lastCountdown = countdown;
            visit.post = BlockPos.of(camp.getLong("TargetPos"));
            if (level.getBlockEntity(visit.post) instanceof TraderCampPostBlockEntity post) {
                if (!visit.id.equals(post.traderId()) || post.saveForItem().getLong("VisitExpiry") != expiry)
                    fail("native post ownership/expiry mismatch");
                visit.ownedPostSeen = true;
            }
            if (camp.contains("FirePos")) {
                visit.fire = BlockPos.of(camp.getLong("FirePos")); activeFires.add(visit.fire);
                if (!level.getBlockState(visit.fire).isAir()) visit.ownedFireSeen = true;
            }
        }
        if (nearby > 1) fail("multiple ordinary visits inside native local cap256");
        for (Visit visit : visits.values()) {
            if (now < visit.expiry) continue;
            Entity old = level.getEntity(visit.id);
            if (old != null && old.isAlive()) fail("ordinary visit survived actual native expiry");
            visit.expiredRemoved = true;
            if (visit.post != null && level.hasChunkAt(visit.post)) {
                var post = level.getBlockEntity(visit.post);
                visit.oldPostRetired = !(post instanceof TraderCampPostBlockEntity owned && visit.id.equals(owned.traderId()));
            }
            if (visit.fire != null && level.hasChunkAt(visit.fire))
                visit.oldFireRetired = level.getBlockState(visit.fire).isAir() || activeFires.contains(visit.fire);
        }
        observation.sampledFunds = observedFunds;
        observation.sampledTick = now;
    }

    private static Path restartPath(ServerPlayer player) {
        Path root = player.server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Path path = root.resolve("observed-trader-restart.json");
        safe(path); return path;
    }
    private static void saveRestart(Observation observation) throws Exception {
        var player = observation.actor;
        ServerLevel level = player.serverLevel();
        Visit active = null;
        for (Visit visit : observation.visits.values()) {
            Entity entity = level.getEntity(visit.id);
            if (entity instanceof WanderingTrader trader && trader.isAlive() && visit.expiry > level.getGameTime()) active = visit;
        }
        if (active == null || active.post == null || active.fire == null || !active.ownedPostSeen || !active.ownedFireSeen)
            fail("active second visit lacks native camp for restart checkpoint");
        Path path = restartPath(player);
        if (Files.exists(path)) fail("restart checkpoint already exists");
        Restart saved = new Restart();
        saved.run = property("run_id"); saved.nonce = nonce();
        saved.player = player.getUUID().toString(); saved.world = path.getParent().toString();
        saved.clientHash = property("client_sha256"); saved.serverHash = property("server_sha256");
        saved.runtimeHash = property("runtime_sha256"); saved.supportHash = property("support_sha256");
        saved.process = ProcessHandle.current().pid(); saved.trader = active.id.toString(); saved.expiry = active.expiry;
        saved.nativeTick = level.getGameTime(); saved.post = active.post.asLong(); saved.fire = active.fire.asLong();
        saved.fireBlock = ForgeRegistries.BLOCKS.getKey(level.getBlockState(active.fire).getBlock()).toString();
        saved.countdown = ((WanderingTrader) level.getEntity(active.id)).getDespawnDelay();
        Path pending = path.resolveSibling("observed-trader-restart.json.next"); safe(pending);
        Files.writeString(pending, JSON.toJson(saved)); Files.move(pending, path, StandardCopyOption.ATOMIC_MOVE);
    }
    private static Map<String, Object> resume(ServerPlayer player) throws Exception {
        Path path = restartPath(player);
        if (!Files.isRegularFile(path) || Files.size(path) > 8192) fail("missing native trader restart checkpoint");
        var raw = FixtureReceipt.parse(Files.readString(path));
        FixtureReceipt.trader(raw, property("runtime_sha256"));
        Restart saved = JSON.fromJson(raw, Restart.class);
        if (!property("run_id").equals(saved.run)
                || !nonce().equals(saved.nonce)
                || !player.getUUID().toString().equals(saved.player) || !path.getParent().toString().equals(saved.world)
                || !property("client_sha256").equals(saved.clientHash) || !property("server_sha256").equals(saved.serverHash)
                || !property("support_sha256").equals(saved.supportHash) || saved.process == ProcessHandle.current().pid())
            fail("trader restart binding mismatch or no actual process restart");
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Entity entity = level.getEntity(UUID.fromString(saved.trader));
        if (!(entity instanceof WanderingTrader trader) || !trader.isAlive()) fail("saved ordinary trader absent after process restart");
        WanderingTrader trader = (WanderingTrader) entity;
        CompoundTag camp = TraderCampData.forTrader(trader).save(new CompoundTag());
        if (now < saved.nativeTick || now >= saved.expiry
                || trader.getPersistentData().getLong("spirit_shard_trading:visit_expiry") != saved.expiry
                || trader.getDespawnDelay() <= 0 || trader.getDespawnDelay() > saved.countdown
                || !camp.hasUUID("AnchorOwner") || !player.getUUID().equals(camp.getUUID("AnchorOwner"))
                || camp.getLong("ExpiresAt") != saved.expiry || camp.getLong("TargetPos") != saved.post
                || !camp.contains("FirePos") || camp.getLong("FirePos") != saved.fire)
            fail("same ordinary visit expiry/owner/camp/countdown did not survive restart");
        BlockPos postPos = BlockPos.of(saved.post), firePos = BlockPos.of(saved.fire);
        if (!(level.getBlockEntity(postPos) instanceof TraderCampPostBlockEntity post)
                || !trader.getUUID().equals(post.traderId()) || post.saveForItem().getLong("VisitExpiry") != saved.expiry
                || level.getBlockState(firePos).isAir()
                || !ForgeRegistries.BLOCKS.getKey(level.getBlockState(firePos).getBlock()).toString().equals(saved.fireBlock))
            fail("same owned native post/fire did not survive process restart");
        return Map.of("history_origin", "actual_server_process_restart", "same_trader_uuid", saved.trader,
                "immutable_expiry", saved.expiry, "before_native_tick", saved.nativeTick, "after_native_tick", now,
                "before_process", saved.process, "after_process", ProcessHandle.current().pid(),
                "same_owned_post_fire", true, "countdown_after", trader.getDespawnDelay());
    }
    private static String nonce() {
        String value = System.getProperty("bc.pack_test.gameplay_world.nonce", "");
        if (!UUID.fromString(value).toString().equals(value)) fail("invalid restart nonce");
        return value;
    }
    private static String property(String key) {
        String value = System.getProperty("bc.pack_test.diagnostics." + key, "");
        if (value.isBlank() || (key.endsWith("sha256") && !value.matches("[a-f0-9]{64}"))) fail("missing restart binding " + key);
        return value;
    }
    private static void safe(Path path) {
        for (Path part = path; part != null; part = part.getParent())
            if (Files.isSymbolicLink(part)) fail("symlink trader checkpoint boundary");
    }

    private static int funds(ServerPlayer player) {
        int total = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (CurrencyIdentity.fromItemId(ForgeRegistries.ITEMS.getKey(stack.getItem())) != null) total += stack.getCount();
        }
        return total;
    }
    private static Map<String, Object> report(Observation observation) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Visit v : observation.visits.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("uuid", v.id.toString()); row.put("name", v.name); row.put("theme", v.theme);
            row.put("first_native_tick", v.firstTick); row.put("last_native_tick", v.lastTick); row.put("immutable_expiry", v.expiry);
            row.put("first_countdown", v.firstCountdown); row.put("last_countdown", v.lastCountdown);
            row.put("owned_post_seen", v.ownedPostSeen); row.put("owned_fire_seen", v.ownedFireSeen);
            row.put("expired_removed", v.expiredRemoved); row.put("old_post_retired", v.oldPostRetired); row.put("old_fire_retired", v.oldFireRetired);
            row.put("post", v.post == null ? "unobserved" : v.post.toShortString());
            row.put("fire", v.fire == null ? "unobserved" : v.fire.toShortString()); rows.add(row);
        }
        return Map.of("history_origin", "native_production_spawner_observation", "armed_native_tick", observation.armedTick,
                "current_native_tick", observation.sampledTick, "sample_pending", observation.sampledTick < 0,
                "funds_origin", "authored_inventory_fixture_not_pickup_history",
                "loose_currency", observation.sampledFunds, "visits", rows, "complete", observation.finished,
                "selection_scope", "observed_actual_names_only_not_all_eight_weight_distribution_acceptance");
    }
    private static void fail(String reason) { throw new IllegalStateException("gameplay trader: " + reason); }
}
