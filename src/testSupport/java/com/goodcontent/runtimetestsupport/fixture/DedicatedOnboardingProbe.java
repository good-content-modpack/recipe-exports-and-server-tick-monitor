package com.goodcontent.runtimetestsupport.fixture;

import com.goodcontent.scoutyourspawn.client.ClassSelectionState;
import com.goodcontent.scoutyourspawn.client.ClientOnboardingActions;
import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;

/** A requested real production onboarding action. No game-mode, flight, selection or server-state writes. */
@Mod.EventBusSubscriber(modid = "better_runtime_test_support", value = Dist.CLIENT)
public final class DedicatedOnboardingProbe {
    private static final OnboardingAttempt ATTEMPT = new OnboardingAttempt();
    private DedicatedOnboardingProbe() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) throws Exception {
        if (event.phase != TickEvent.Phase.END || System.getProperty("bc.pack_test.offline_client.run", "").isEmpty()) return;
        FixtureClientInput binding = FixtureClientInput.fromProperties(System.getProperties());
        Minecraft client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (client.player == null || client.level == null || client.gameMode == null || listener == null
                || !listener.getConnection().isConnected()) return;
        var connection = listener.getConnection();
        if (client.hasSingleplayerServer()) throw new IllegalStateException("dedicated onboarding cannot drive an integrated world");
        binding.requireActual(client.gameDirectory.toPath(), client.player.getUUID(),
            client.player.getGameProfile().getName(), client.getUser().getAccessToken());
        if (ATTEMPT.completeOn(connection, binding) || !client.level.hasChunk(client.player.chunkPosition().x, client.player.chunkPosition().z)) return;
        var request = binding.bridge().resolve("onboarding-" + binding.nonce() + ".request");
        if (!Files.isRegularFile(request)) return;
        binding.requireOnboardingRequest(Files.readString(request));
        if (!ATTEMPT.submittedOn(connection, binding)) {
            if (!ClassSelectionState.INSTANCE.getActiveInCurrentWorld() || !ClassSelectionState.INSTANCE.getSelectionRequired()) return;
            if (!client.player.isSpectator() || client.gameMode.getPlayerMode() != GameType.SPECTATOR) return;
            if (!ClientOnboardingActions.INSTANCE.submitSpawnOnly(client))
                throw new IllegalStateException("normal dedicated onboarding submission failed");
            ATTEMPT.submitted(connection, binding);
            LogManager.getLogger("DedicatedOnboardingProbe").info("BC_DEDICATED_ONBOARDING_SUBMITTED run={} nonce={} uuid={} action=ClientOnboardingActions.submitSpawnOnly",
                binding.run(), binding.nonce(), binding.playerId());
            return;
        }
        boolean survival = client.player.isAlive() && !client.player.isSpectator() && !client.player.isCreative()
                && client.gameMode.getPlayerMode() == GameType.SURVIVAL;
        if (!ATTEMPT.confirm(connection, binding, survival, ClassSelectionState.INSTANCE.getSelectionRequired())) return;
        LogManager.getLogger("DedicatedOnboardingProbe").info("BC_DEDICATED_ONBOARDING_READY run={} nonce={} uuid={} mode=survival dimension={} chunk_loaded=true submitted=true",
            binding.run(), binding.nonce(), binding.playerId(), client.level.dimension().location());
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ATTEMPT.logout(event.getConnection());
    }
}
