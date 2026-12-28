package com.goodcontent.runtimetestsupport.gameplay;

import com.goodcontent.runtimetestsupport.fixture.FixtureCutStart;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

import java.util.UUID;

/** Reviewed test-only authored held-cut driver. This is explicitly MUTATING fixture control,
 * not an observer or human-pointer acceptance. Only native no-input release is suppressed;
 * all progress/chips/server packets still come from actual public native mining calls at 20Hz. */
public final class GameplayCutDriver {
    private static BlockPos target;
    private static Direction face;
    private static Run active;
    private record Run(Object player, Object level, Object connection, MultiPlayerGameMode mode,
                       BlockState state, String run, String nonce, String candidate) {}
    private static long deadline, lastTick = -1;
    private GameplayCutDriver() {}
    public static FixtureCutStart start(Minecraft mc, JsonObject request, BlockPos pos, Direction direction, long tick) {
        if (!Boolean.getBoolean("bc.pack_test.gameplay_client") || mc.player == null
                || !"bc.gameplay_client_request.v1".equals(request.get("schema").getAsString())
                || !mc.player.getUUID().toString().equals(request.get("player").getAsString())
                || !System.getProperty("bc.pack_test.diagnostics.run_id", "").equals(request.get("run").getAsString())
                || !System.getProperty("bc.pack_test.gameplay_client.nonce", "").equals(request.get("nonce").getAsString())
                || !UUID.fromString(request.get("nonce").getAsString()).toString().equals(request.get("nonce").getAsString()))
            throw new IllegalStateException("held-cut action binding mismatch");
        String client = System.getProperty("bc.pack_test.diagnostics.client_sha256", "");
        String server = System.getProperty("bc.pack_test.diagnostics.server_sha256", "");
        for (String kind : new String[]{"client", "server", "runtime", "support"})
            if (!System.getProperty("bc.pack_test.diagnostics." + kind + "_sha256", "").matches("[a-f0-9]{64}"))
                throw new IllegalStateException("held-cut requires exact candidate/support binding");
        if (!client.equals(request.get("client_sha256").getAsString()) || !server.equals(request.get("server_sha256").getAsString()))
            throw new IllegalStateException("held-cut candidate mismatch");
        if (!pos.equals(new BlockPos(1_000_000, 316, 1_000_020))) throw new IllegalStateException("held-cut exact fixture target mismatch");
        if (!validInput(mc, pos)) throw new IllegalStateException("invalid held-cut start");
        var state = mc.level.getBlockState(pos);
        var species = com.ferreusveritas.dynamictrees.tree.species.Species.REGISTRY.get(new net.minecraft.resources.ResourceLocation("dynamictrees:apple_oak"));
        if (!state.is(Blocks.OAK_LOG) && (species == null || !species.isValid()
                || species.getFamily().getBranch().filter(state::is).isEmpty()))
            throw new IllegalStateException("held-cut target is not the authored oak fixture");
        var requested = new Run(mc.player, mc.level, mc.getConnection(), mc.gameMode, state,
                request.get("run").getAsString(), request.get("nonce").getAsString(), client);
        stop(mc);
        if (!validInput(mc, pos) || !matches(mc, pos, requested) || mc.gameMode.isDestroying())
            throw new IllegalStateException("held-cut binding drifted or unrelated native cut already active");
        // Start hook disarms any previous drive. An instant native break is
        // accepted without attaching a driver to a finished destruction.
        boolean accepted = mc.gameMode.startDestroyBlock(pos, direction);
        FixtureCutStart outcome = FixtureCutStart.admitted(accepted, mc.gameMode.isDestroying());
        if (outcome == FixtureCutStart.REJECTED) throw new IllegalStateException("native held-cut start rejected");
        if (outcome == FixtureCutStart.HELD) {
            target = pos.immutable(); face = direction; active = requested; lastTick = tick;
            deadline = System.nanoTime() + 90_000_000_000L;
        }
        return outcome;
    }
    private static boolean validInput(Minecraft mc, BlockPos pos) {
        return GameplayClientProbe.observing()
                && "debug".equals(System.getProperty("bc.pack_test.diagnostics.mode"))
                && mc.level != null && mc.level.dimension().equals(Level.OVERWORLD) && mc.getConnection() != null
                && mc.getConnection().getConnection().isConnected()
                && mc.player != null && mc.player.isAlive() && !mc.player.isUsingItem()
                && mc.gameMode != null && mc.gameMode.getPlayerMode() == GameType.SURVIVAL && mc.screen == null
                && !mc.options.keyAttack.isDown() && !mc.options.keyUse.isDown()
                && mc.player.getEyePosition().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) <= 36
                && mc.level.hasChunkAt(pos) && mc.level.getWorldBorder().isWithinBounds(pos)
                && mc.level.mayInteract(mc.player, pos);
    }
    private static boolean matches(Minecraft mc, BlockPos pos, Run session) {
        return session.player() == mc.player && session.level() == mc.level && session.connection() == mc.getConnection()
                && session.mode() == mc.gameMode && session.state() == mc.level.getBlockState(pos)
                && session.run().equals(System.getProperty("bc.pack_test.diagnostics.run_id"))
                && session.nonce().equals(System.getProperty("bc.pack_test.gameplay_client.nonce"))
                && session.candidate().equals(System.getProperty("bc.pack_test.diagnostics.client_sha256"));
    }
    private static boolean valid(Minecraft mc) {
        return target != null && System.nanoTime() < deadline && validInput(mc, target)
                && mc.gameMode.isDestroying() && matches(mc, target, active);
    }
    /** Called at most once per actual ClientTick END, never from rendering or polling frequency. */
    public static void tick(Minecraft mc, long tick) {
        if (target == null) return;
        if (!valid(mc) || mc.level.getBlockState(target).isAir()) { stop(mc); return; }
        if (tick <= lastTick) return;
        lastTick = tick;
        boolean continuing = mc.gameMode.continueDestroyBlock(target, face);
        if (!continuing || !mc.gameMode.isDestroying()) stop(mc);
    }
    /** Suppress only Minecraft.continueAttack's idle release, never explicit native aborts. */
    public static boolean suppressIdleRelease(MultiPlayerGameMode mode, boolean attacking) {
        Minecraft mc = Minecraft.getInstance();
        return !attacking && active != null && active.mode() == mode && valid(mc);
    }
    public static boolean activeFor(Minecraft mc, BlockPos position, Direction direction) {
        return FixtureCutStart.activeFor(target, face, position, direction, () -> valid(mc));
    }
    public static void stop(Minecraft mc) {
        Run previous = active;
        disarm();
        if (previous != null && previous.mode() == mc.gameMode && previous.level() == mc.level
                && previous.connection() == mc.getConnection() && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
    }
    public static void disarm() { target = null; face = null; active = null; deadline = 0; lastTick = -1; }
}
