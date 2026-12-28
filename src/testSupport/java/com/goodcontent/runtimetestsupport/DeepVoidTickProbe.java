package com.goodcontent.runtimetestsupport;

import com.goodcontent.runtimetestsupport.fixture.DeepVoidOutcome;
import com.goodcontent.runtimetestsupport.diagnostics.NonfiniteRotationMixinPlugin;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.eventbus.api.Event;
import net.sombrius.thedeepvoid.configuration.DeepVoidConfigConfiguration;
import net.sombrius.thedeepvoid.network.TheDeepVoidModVariables;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** One-shot same-dimension setup and observation around the REAL native END player tick.
 * Does not call the upstream procedure or teleport into the target. The disabled case
 * substitutes one provider config read for this exact native tick, never the saved config. */
@Mod.EventBusSubscriber(modid = "better_runtime_test_support")
public final class DeepVoidTickProbe {
    private static final boolean ENABLED = Boolean.getBoolean("bc.pack_test.deepvoid");
    private static final String RUN = System.getProperty("bc.pack_test.diagnostics.run_id", "");
    private static final Set<UUID> consumed = new HashSet<>();
    private static Armed armed;
    private static boolean readObserved;
    private record Armed(UUID nonce, String kind, ServerPlayer actor, ServerLevel source, int tick,
                         Vec3 origin, Vec3 originalMotion, float yaw, float pitch, TickEvent.PlayerTickEvent event) {}
    private DeepVoidTickProbe() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void before(TickEvent.PlayerTickEvent event) throws Exception {
        if (!ENABLED || event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || armed != null) return;
        if (!player.getGameProfile().getName().equals(System.getProperty("bc.pack_test.diagnostics.player"))) return;
        Path request = Path.of(System.getProperty("bc.pack_test.diagnostics.dir")).resolve("deepvoid.request");
        if (!Files.isRegularFile(request)) return;
        if (Files.isSymbolicLink(request) || !System.getProperty("bc.pack_test.diagnostics.mode", "").equals("debug"))
            throw new IllegalStateException("native Deep Void request is outside its Debug fixture");
        String[] fields = Files.readString(request).split("\n");
        if (fields.length != 4 || !fields[0].equals(RUN) || !UUID.fromString(fields[2]).equals(player.getUUID()))
            throw new IllegalStateException("native Deep Void request identity mismatch");
        UUID nonce = UUID.fromString(fields[1]);
        if (consumed.contains(nonce)) {
            Files.delete(request);
            LogManager.getLogger("DeepVoidTickProbe").warn("BC_DEEPVOID_REJECTED run={} nonce={} reason=repeated_request", RUN, nonce);
            return;
        }
        String kind = fields[3];
        if (!Set.of("above", "disabled", "entry").contains(kind) || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
                || !player.serverLevel().dimension().equals(Level.OVERWORLD))
            throw new IllegalStateException("native Deep Void arm requires an eligible real Survival Overworld player");
        int bottom = player.serverLevel().getMinBuildHeight();
        if (bottom >= -64) throw new IllegalStateException("native Deep Void scenario did not load the packaged extended-bottom Overworld");
        if (player.getY() < bottom) throw new IllegalStateException("Deep Void fixture requires a safe source pose before setup");
        boolean enabled = (boolean) DeepVoidConfigConfiguration.PLAYERSTELEPORTINVOID.get();
        if (!enabled) throw new IllegalStateException("packaged native void route is disabled; do not override its eligibility");
        if (kind.equals("disabled") && !NonfiniteRotationMixinPlugin.deepVoidControlInstalled())
            throw new IllegalStateException("pinned disposable Deep Void read override not installed");
        var variables = player.getCapability(TheDeepVoidModVariables.PLAYER_VARIABLES_CAPABILITY)
            .orElseThrow(() -> new IllegalStateException("real network player lacks native Deep Void capability"));
        if (variables.naturalTeleport) throw new IllegalStateException("native Deep Void case started with an already-set entry capability");
        if (consumed.size() >= 3) throw new IllegalStateException("native Deep Void case count exceeded its bounded contract");
        Files.delete(request); // No restart replay or automatically repeated native operation.
        consumed.add(nonce);
        double threshold = bottom - 6.0;
        Armed current = new Armed(nonce, kind, player, player.serverLevel(), player.server.getTickCount(),
                player.position(), player.getDeltaMovement(), player.getYRot(), player.getXRot(), event);
        readObserved = false;
        armed = current;
        try {
            // Same-dimension setup only. The upstream tick owns the transition.
            double y = kind.equals("above") ? threshold + 0.001 : threshold - 0.001;
            player.setDeltaMovement(Vec3.ZERO);
            player.connection.teleport(player.getX(), y, player.getZ(), player.getYRot(), player.getXRot());
            LogManager.getLogger("DeepVoidTickProbe").info("BC_DEEPVOID_BEFORE run={} nonce={} case={} uuid={} tick={} dimension={} bottom={} threshold={} y={} mode=survival natural={} void_enabled={} other_enabled={} end_enabled={}",
                RUN, nonce, kind, player.getUUID(), current.tick(), current.source().dimension().location(), bottom, threshold, player.getY(), variables.naturalTeleport,
                !kind.equals("disabled"), DeepVoidConfigConfiguration.ALLOWOTHERWORLDTP.get(), DeepVoidConfigConfiguration.PLAYERSTELEPORTINEND.get());
        } catch (RuntimeException | Error failure) {
            try { release(current, player.serverLevel() == current.source()); }
            catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    /** Called only by the pinned provider read; never writes ForgeConfigSpec or its backing file. */
    public static boolean consumeDisabledRead(Event event, Entity actor) {
        Armed current = armed;
        if (current == null || !current.actor().server.isSameThread()) return false;
        boolean match = DeepVoidOutcome.scopedDisable(current.kind().equals("disabled"),
                current.actor().server.getTickCount() == current.tick(), readObserved, current.event(), event, current.actor(), actor);
        if (match) readObserved = true;
        return match;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void after(TickEvent.PlayerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Armed current = armed;
        if (current == null || current.actor() != player || current.event() != event) return;
        boolean stillInSource = player.serverLevel() == current.source();
        boolean restorePose = stillInSource;
        try {
            var variables = player.getCapability(TheDeepVoidModVariables.PLAYER_VARIABLES_CAPABILITY)
                .orElseThrow(() -> new IllegalStateException("native Deep Void capability disappeared after its player tick"));
            var destination = player.serverLevel().dimension().location();
            var outcome = DeepVoidOutcome.classify(current.kind().equals("entry"), stillInSource,
                    destination.toString().equals("the_deep_void:deep_void"), variables.naturalTeleport,
                    player.server.getTickCount() == current.tick());
            restorePose = outcome.restoreSourcePose();
            var logger = LogManager.getLogger("DeepVoidTickProbe");
            boolean accepted = outcome.accepted() && (!current.kind().equals("disabled") || readObserved);
            if (!accepted) logger.warn("BC_DEEPVOID_REJECTED run={} nonce={} case={} dimension={} natural={}",
                    RUN, current.nonce(), current.kind(), destination, variables.naturalTeleport);
            logger.info("BC_DEEPVOID_AFTER run={} nonce={} case={} uuid={} tick={} dimension={} bottom={} y={} natural={} mode={} accepted={}",
                RUN, current.nonce(), current.kind(), player.getUUID(), player.server.getTickCount(), destination,
                player.serverLevel().getMinBuildHeight(), player.getY(), variables.naturalTeleport,
                player.gameMode.getGameModeForPlayer().getName(), accepted);
        } finally {
            release(current, restorePose);
        }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        Armed current = armed;
        if (current == null || current.actor().server != event.getServer()) return;
        release(current, current.actor().serverLevel() == current.source());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void retireUnfinished(TickEvent.ServerTickEvent event) {
        Armed current = armed;
        if (event.phase != TickEvent.Phase.END || current == null || current.actor().server != event.getServer()) return;
        LogManager.getLogger("DeepVoidTickProbe").warn("BC_DEEPVOID_REJECTED run={} nonce={} reason=missing_native_end_observation", RUN, current.nonce());
        release(current, current.actor().serverLevel() == current.source());
    }

    private static void release(Armed current, boolean restoreSourcePose) {
        armed = null;
        readObserved = false;
        var actor = current.actor();
        if (restoreSourcePose && actor.isAlive() && actor.connection != null && !actor.hasDisconnected()
                && actor.server.getPlayerList().getPlayer(actor.getUUID()) == actor) {
            var origin = current.origin();
            actor.setDeltaMovement(current.originalMotion());
            actor.connection.teleport(origin.x, origin.y, origin.z, current.yaw(), current.pitch());
        }
    }
}
