package com.goodcontent.recipeexports.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiagnosticSupportBoundaryTest {
    private static final Path ROOT = Path.of("src/testSupport/java/com/goodcontent/runtimetestsupport");
    private static final Path DRIVER = Path.of("mixin/diagnostics/GameplayCutDriverMixin.java");
    private static final Path IDLE_RELEASE = Path.of("mixin/diagnostics/GameplayCutIdleReleaseMixin.java");

    // Pin both hooks, including the exact idle call site and its mandatory native forwarding path.
    private static final String DRIVER_BODY = """
        {
            @Inject(method = "startDestroyBlock", at = @At("HEAD"), require = 1)
            private void bc$newTarget(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> ci) {
                GameplayCutDriver.stop(Minecraft.getInstance());
            }
            @Inject(method = "stopDestroyBlock", at = @At("HEAD"), require = 1)
            private void bc$nativeAbort(CallbackInfo ci) {
                GameplayCutDriver.disarm();
            }
        }
        """;
    private static final String IDLE_BODY = """
        {
            @Redirect(method = "continueAttack(Z)V", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;stopDestroyBlock()V"), require = 1, allow = 1)
            private void bc$idleRelease(MultiPlayerGameMode mode, boolean attacking) {
                if (!GameplayCutDriver.suppressIdleRelease(mode, attacking)) mode.stopDestroyBlock();
            }
        }
        """;

    private static String compact(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\r\\n]*", "").replaceAll("\\s+", "");
    }

    private static void assertBoundary(Path relative, String source) {
        boolean driver = DRIVER.equals(relative);
        // Authored native queen setup/transition is not player/storage manipulation. Permit
        // only these exact public bee-slot actions, each at most once in this fixture. All
        // additional writes, changed slots/factories and copies into other observers fail.
        if (relative.equals(Path.of("gameplay/ColonyWorldProbe.java"))) {
            source = compact(source);
            for (String action : List.of(
                    "apiary.getBeeItems().setStackInSlot(0, species.toStack(ItemsRegistration.QUEEN.get()));",
                    "apiary.getBeeItems().setStackInSlot(0, species == Species.INVALID ? net.minecraft.world.item.ItemStack.EMPTY : species.toStack(ItemsRegistration.QUEEN.get()));")) {
                String exact = compact(action);
                int start = source.indexOf(exact);
                if (start < 0) continue;
                assertEquals(start, source.lastIndexOf(exact), "authored bee action must occur at most once");
                source = source.substring(0, start) + source.substring(start + exact.length());
            }
        }
        for (String token : List.of("bc.native.inventory", "bc.journal.contract", "NativeContract", "NativeCheckpoint",
                "NativeClientPacketMixin", "setStackInSlot", "setInvulnerable", "callback.cancel",
                "callback.setReturnValue", "entity.setYRot", "entity.setXRot"))
            assertFalse(source.contains(token), relative + ": " + token);
        String code = compact(source);
        assertFalse(code.contains(".setReturnValue("), relative + ": return override");
        assertFalse(code.contains("cancellable=true"), relative + ": cancellable observer");
        assertFalse(code.contains(".cancel("), relative + ": cancelling observer");
        boolean idle = IDLE_RELEASE.equals(relative);
        if (!driver && !idle) {
            assertFalse(code.contains("GameplayCutDriver.suppressIdleRelease("), relative + ": redirected idle release outside driver");
            if (relative.startsWith("mixin"))
                assertFalse(code.contains("GameplayCutDriver."), relative + ": native cut driver hook outside its mixins");
            return;
        }
        assertTrue(code.contains("importnet.minecraft.client.multiplayer.MultiPlayerGameMode;"));
        String declaration = idle ? "@Mixin(Minecraft.class)publicabstractclassGameplayCutIdleReleaseMixin"
                : "@Mixin(value=MultiPlayerGameMode.class,priority=2000)publicabstractclassGameplayCutDriverMixin";
        int start = code.indexOf(declaration);
        assertTrue(start >= 0, "driver must target the exact native client class and priority");
        assertEquals(compact(idle ? IDLE_BODY : DRIVER_BODY), code.substring(start + declaration.length()), "exact reviewed action only");
    }

    private static void assertDriverGates(String source, String plugin) {
        String code = compact(source);
        assertTrue(code.contains(compact("""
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
            """)), "input gates must be conjunctive at start and while active");
        assertTrue(code.contains(compact("""
            private static boolean matches(Minecraft mc, BlockPos pos, Run session) {
                return session.player() == mc.player && session.level() == mc.level && session.connection() == mc.getConnection()
                    && session.mode() == mc.gameMode && session.state() == mc.level.getBlockState(pos)
                    && session.run().equals(System.getProperty("bc.pack_test.diagnostics.run_id"))
                    && session.nonce().equals(System.getProperty("bc.pack_test.gameplay_client.nonce"))
                    && session.candidate().equals(System.getProperty("bc.pack_test.diagnostics.client_sha256"));
            }
            """)), "exact live actor, mode, connection, candidate and target remain bound");
        assertTrue(code.contains(compact("""
            private static boolean valid(Minecraft mc) {
                return target != null && System.nanoTime() < deadline && validInput(mc, target) && mc.gameMode.isDestroying() && matches(mc, target, active);
            }
            public static void tick(Minecraft mc, long tick) {
                if (target == null) return;
                if (!valid(mc) || mc.level.getBlockState(target).isAir()) { stop(mc); return; }
                if (tick <= lastTick) return;
                lastTick = tick;
                boolean continuing = mc.gameMode.continueDestroyBlock(target, face);
                if (!continuing || !mc.gameMode.isDestroying()) stop(mc);
            }
            public static boolean suppressIdleRelease(MultiPlayerGameMode mode, boolean attacking) {
                Minecraft mc = Minecraft.getInstance();
                return !attacking && active != null && active.mode() == mode && valid(mc);
            }
            """)));
        assertTrue(code.contains(compact("""
            public static void stop(Minecraft mc) {
                Run previous = active;
                disarm();
                if (previous != null && previous.mode() == mc.gameMode && previous.level() == mc.level
                    && previous.connection() == mc.getConnection() && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
            }
            """)), "explicit stop disarms before native release and never acts on a new connection");
        assertTrue(code.contains(compact("""
            if (!validInput(mc, pos) || !matches(mc, pos, requested) || mc.gameMode.isDestroying())
                throw new IllegalStateException("held-cut binding drifted or unrelated native cut already active");
            boolean accepted = mc.gameMode.startDestroyBlock(pos, direction);
            FixtureCutStart outcome = FixtureCutStart.admitted(accepted, mc.gameMode.isDestroying());
            if (outcome == FixtureCutStart.REJECTED) throw new IllegalStateException("native held-cut start rejected");
            if (outcome == FixtureCutStart.HELD) {
                target = pos.immutable(); face = direction; active = requested; lastTick = tick;
                deadline = System.nanoTime() + 90_000_000_000L;
            }
            return outcome;
            """)), "preflight must occur before native START; arming must occur after START");
        assertTrue(code.contains(compact("""
            if (!state.is(Blocks.OAK_LOG) && (species == null || !species.isValid()
                || species.getFamily().getBranch().filter(state::is).isEmpty()))
                throw new IllegalStateException("held-cut target is not the authored oak fixture");
            """)));
        for (String guard : List.of("deadline = System.nanoTime() + 90_000_000_000L;",
                "if (!Boolean.getBoolean(\"bc.pack_test.gameplay_client\") || mc.player == null",
                "if (!pos.equals(new BlockPos(1_000_000, 316, 1_000_020)))",
                "if (tick <= lastTick) return;",
                "if (!client.equals(request.get(\"client_sha256\").getAsString()) || !server.equals(request.get(\"server_sha256\").getAsString()))"))
            assertTrue(code.contains(compact(guard)), guard);
        String gate = compact(plugin);
        assertTrue(gate.contains("enabled=explicitFixture(run,directory);"));
        assertTrue(gate.contains(compact("""
            if (!enabled) return false;
            if ("net.sombrius.thedeepvoid.procedures.IfPlayerFallsInVoidProcedure".equals(target)
                    && "com.goodcontent.runtimetestsupport.mixin.diagnostics.DeepVoidControlMixin".equals(mixin)) {
                if (!Boolean.getBoolean("bc.pack_test.deepvoid") || !"debug".equals(System.getProperty("bc.pack_test.diagnostics.mode"))) return false;
                var loading = FMLLoader.getLoadingModList();
                return loading != null && loading.getMods().stream().anyMatch(mod ->
                        "the_deep_void".equals(mod.getModId()) && "1.99.6".equals(mod.getVersion().toString()));
            }
            if (gameplayMixin(target, mixin, System.getProperty("bc.pack_test.diagnostics.mode", ""),
                    Boolean.getBoolean("bc.pack_test.gameplay_client"))) return true;
            """)));
        assertTrue(gate.contains(compact("""
            public static boolean gameplayMixin(String target, String mixin, String mode, boolean requested) {
                if (!requested || !"debug".equals(mode)) return false;
                if ("net.minecraft.client.particle.ParticleEngine".equals(target))
                    return "com.goodcontent.runtimetestsupport.mixin.diagnostics.GameplayParticleMixin".equals(mixin);
                if ("net.minecraft.client.Minecraft".equals(target))
                    return "com.goodcontent.runtimetestsupport.mixin.diagnostics.GameplayCutIdleReleaseMixin".equals(mixin);
                if ("net.minecraft.client.multiplayer.ClientPacketListener".equals(target))
                    return "com.goodcontent.runtimetestsupport.mixin.diagnostics.LifecycleClientPositionMixin".equals(mixin);
                return "net.minecraft.client.multiplayer.MultiPlayerGameMode".equals(target)
                    && Set.of("com.goodcontent.runtimetestsupport.mixin.diagnostics.GameplayCutMixin",
                        "com.goodcontent.runtimetestsupport.mixin.diagnostics.GameplayCutDriverMixin").contains(mixin);
            }
            """)), "exact client target plus Debug opt-in");
    }

    @Test void reservedNamespaceContainsExactlyRegisteredMixinTypes() throws Exception {
        String reserved = "com.goodcontent.runtimetestsupport.mixin";
        String config = Files.readString(Path.of("src/testSupport/resources/better_runtime_test_support.mixins.json"));
        assertTrue(config.contains("\"package\": \"" + reserved + "\""));
        assertTrue(config.contains("\"plugin\": \"com.goodcontent.runtimetestsupport.diagnostics.NonfiniteRotationMixinPlugin\""));
        var registered = new java.util.HashSet<String>();
        for (String manifest : List.of("better_runtime_test_support.mixins.json", "better_runtime_offline_fixture.mixins.json")) {
            var document = com.google.gson.JsonParser.parseString(Files.readString(
                    Path.of("src/testSupport/resources").resolve(manifest))).getAsJsonObject();
            String namespace = document.get("package").getAsString();
            assertTrue(namespace.equals(reserved) || namespace.startsWith(reserved + "."));
            for (String side : List.of("mixins", "client", "server")) {
                if (!document.has(side)) continue;
                for (var name : document.getAsJsonArray(side)) {
                    assertTrue(registered.add(namespace + "." + name.getAsString()), "duplicate mixin");
                }
            }
        }
        assertFalse(registered.isEmpty());
        var actual = new java.util.HashSet<String>();
        for (Path sourceRoot : List.of(Path.of("src/testSupport/java"), Path.of("src/testSupportPure/java"))) {
            try (var paths = Files.walk(sourceRoot)) {
                for (Path path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                    String source = Files.readString(path);
                    var namespace = java.util.regex.Pattern.compile("(?m)^package ([\\w.]+);").matcher(source);
                    assertTrue(namespace.find(), path.toString());
                    String name = path.getFileName().toString().replace(".java", "");
                    String qualified = namespace.group(1) + "." + name;
                    boolean inside = namespace.group(1).equals(reserved) || namespace.group(1).startsWith(reserved + ".");
                    boolean mixin = java.util.regex.Pattern.compile("@Mixin\\s*\\(").matcher(source).find();
                    assertEquals(inside, mixin, "normal helpers/entrypoints/plugins cannot occupy reserved namespace: " + path);
                    assertEquals(qualified.replace('.', '/') + ".java", sourceRoot.relativize(path).toString().replace('\\', '/'));
                    if (inside) {
                        assertFalse(source.contains("@Mod("));
                        assertFalse(source.contains("implements IMixinConfigPlugin"));
                        assertTrue(java.util.regex.Pattern.compile("(?m)^public (?:abstract )?(?:class|interface) " + name + "\\b").matcher(source).find());
                        actual.add(qualified);
                    }
                }
            }
        }
        assertEquals(registered, actual);
        String entrypoint = Files.readString(ROOT.resolve("RuntimeTestSupport.java"));
        assertTrue(entrypoint.contains("package com.goodcontent.runtimetestsupport;"));
        assertTrue(entrypoint.contains("@Mod("));
        assertFalse(Files.readString(ROOT.resolve("gameplay/WorldHooksInteractionWorldProbe.java")).contains("@Mixin("));
    }

    @Test void ordinaryLootCleanupCannotMaterializeOrScatterAuthoredLoot() throws Exception {
        String source = compact(Files.readString(ROOT.resolve("gameplay/StructureLootProbe.java")));
        String guardedCleanup = compact("""
            var failure = FixtureCleanup.attemptAll(null, this::closeMenu, () -> {
                if (chest == null) return;
                if (!level.hasChunkAt(pos) || level.getBlockEntity(pos) != chest)
                    throw new IllegalStateException("refusing to remove replaced fixture chest");
                chest.setLootTable(null, 0);
                chest.clearContent();
                if (!chest.isEmpty() || !level.setBlock(pos, original, 3))
                    throw new IllegalStateException("could not remove empty owned fixture chest");
                chest = null;
            });
            """);
        assertTrue(source.contains(guardedCleanup));
        assertEquals(source.indexOf("level.setBlock(pos,original,3)"), source.lastIndexOf("level.setBlock(pos,original,3)"));
        assertFalse(source.contains("level.setBlock(pos,Blocks.AIR"));
    }

    @Test void lifecyclePositionWitnessOnlyObservesAppliedNativePackets() throws Exception {
        var witness = Path.of("mixin/diagnostics/LifecycleClientPositionMixin.java");
        String source = Files.readString(ROOT.resolve(witness));
        assertBoundary(witness, source);
        String declaration = compact("""
            @Mixin(ClientPacketListener.class)
            public abstract class LifecycleClientPositionMixin {
                @Inject(method = "handleMovePlayer", at = @At("RETURN"), require = 1)
                private void bc$observeAppliedPosition(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
                    PlayerLifecycleClientProbe.positionApplied((ClientPacketListener) (Object) this);
                }
            }
            """);
        assertTrue(compact(source).endsWith(declaration));
    }

    @Test void authoredHoldRemainsBoundAndOptIn() throws Exception {
        assertDriverGates(Files.readString(ROOT.resolve("gameplay/GameplayCutDriver.java")),
                Files.readString(ROOT.resolve("diagnostics/NonfiniteRotationMixinPlugin.java")));
    }

    @Test void actionExceptionCannotLeakIntoObserversOrOtherOperations() throws Exception {
        String driver = Files.readString(ROOT.resolve(DRIVER));
        assertBoundary(DRIVER, driver);
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("mixin/diagnostics/GameplayCutMixin.java"), driver));
        for (String mutated : List.of(
                driver.replace("GameplayCutDriver.disarm();", ""),
                driver.replace("method = \"stopDestroyBlock\"", "method = \"continueDestroyBlock\""),
                driver.replace("method = \"startDestroyBlock\"", "method = \"startDestroyBlock\", cancellable = true"),
                driver.replace("GameplayCutDriver.disarm();", "ci.cancel();"),
                driver.replace("GameplayCutDriver.disarm();", "ci.setReturnValue(false);"),
                driver.replace("GameplayCutDriver.disarm();", "inventory.setStackInSlot(0, stack);")))
            assertThrows(AssertionError.class, () -> assertBoundary(DRIVER, mutated));
        String idle = Files.readString(ROOT.resolve(IDLE_RELEASE));
        assertBoundary(IDLE_RELEASE, idle);
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("mixin/diagnostics/GameplayCutMixin.java"), idle));
        for (String mutated : List.of(idle.replace("!GameplayCutDriver.suppressIdleRelease(mode, attacking)", "true"),
                idle.replace("mode.stopDestroyBlock();", "return;"),
                idle.replace("continueAttack(Z)V", "tick()V"),
                idle.replace("require = 1, allow = 1", "require = 0")))
            assertThrows(AssertionError.class, () -> assertBoundary(IDLE_RELEASE, mutated));
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("GameplaySpoilageProbe.java"), "inventory.setStackInSlot(0, stack);"));
        assertBoundary(Path.of("gameplay/ColonyWorldProbe.java"), "apiary.getBeeItems().setStackInSlot(0, species.toStack(ItemsRegistration.QUEEN.get()));");
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("gameplay/ColonyWorldProbe.java"), "apiary.getBeeItems().setStackInSlot(0, species.toStack(ItemsRegistration.QUEEN.get())); inventory.setStackInSlot(0, stack);"));
        String transition = "apiary.getBeeItems().setStackInSlot(0, species == Species.INVALID ? net.minecraft.world.item.ItemStack.EMPTY : species.toStack(ItemsRegistration.QUEEN.get()));";
        assertBoundary(Path.of("gameplay/ColonyWorldProbe.java"), transition);
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("gameplay/ColonyWorldProbe.java"), transition + transition));
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("gameplay/ColonyWorldProbe.java"), transition.replace("setStackInSlot(0", "setStackInSlot(1")));
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("gameplay/ColonyWorldProbe.java"), transition.replace("ItemsRegistration.QUEEN", "ItemsRegistration.DRONE")));
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("gameplay/OtherProbe.java"), transition));
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("gameplay/ColonyWorldProbe.java"), transition + "inventory.setStackInSlot(0, stack);"));
        assertThrows(AssertionError.class, () -> assertBoundary(Path.of("mixin/diagnostics/GameplayParticleMixin.java"), "@Inject(cancellable=true) void observe() { ci.cancel(); }"));
    }

    @Test void weakenedDriverGatesAreRejected() throws Exception {
        String driver = Files.readString(ROOT.resolve("gameplay/GameplayCutDriver.java"));
        String plugin = Files.readString(ROOT.resolve("diagnostics/NonfiniteRotationMixinPlugin.java"));
        for (String guard : List.of("target != null", "GameplayClientProbe.observing()", "System.nanoTime() < deadline",
                "mc.gameMode.getPlayerMode() == GameType.SURVIVAL", "<= 36", "90_000_000_000L",
                "!attacking", "disarm();", "!mc.options.keyAttack.isDown()", "mc.level.mayInteract(mc.player, pos)",
                "!validInput(mc, pos) || !matches(mc, pos, requested)", "mc.gameMode.startDestroyBlock(pos, direction)"))
            assertThrows(AssertionError.class, () -> assertDriverGates(driver.replace(guard, "true"), plugin), guard);
        assertThrows(AssertionError.class, () -> assertDriverGates(driver, plugin.replace("if (!enabled) return false;", "")));
        assertThrows(AssertionError.class, () -> assertDriverGates(driver, plugin.replace("!requested ||", "")));
    }
    private static void assertWhaleReadOnly(String source) {
        String code = compact(source);
        assertFalse(code.contains("@Mixin"));
        for (String operation : List.of(".set", ".add", ".remove", ".discard(", ".kill(", ".teleport",
                ".send", ".cancel(", ".write", ".delete", ".create", ".move(", ".copy(", ".put(",
                ".execute(", ".invoke(", ".getDeclared", "java.lang.reflect", "Unsafe"))
            assertFalse(code.contains(operation), "whale observer action: " + operation);
    }

    @Test void whaleObserverIsReadOnlyAndClientOnly() throws Exception {
        String observer = Files.readString(ROOT.resolve("whale/WhaleClientObserver.java"));
        String pure = Files.readString(Path.of("src/testSupportPure/java/com/goodcontent/runtimetestsupport/whale/WhaleObservation.java"));
        assertWhaleReadOnly(observer);
        assertWhaleReadOnly(pure);
        assertTrue(observer.contains("value = Dist.CLIENT"));
        assertTrue(observer.contains("event.phase != TickEvent.Phase.END"));
        assertTrue(observer.contains("if (!(event.getLevel() instanceof ClientLevel level)) return;"));
        assertTrue(observer.contains("if (level != mc.level || !mc.isSameThread()) return;"));
        assertTrue(observer.contains("if (!WhaleObservation.candidateJoin(state, configured, entity.getUUID().toString()) || !active(mc)) return;"));
        assertTrue(observer.contains("mc.level.getEntity(entity.getId()) == entity"));
        assertTrue(observer.contains("ClientPlayerNetworkEvent.LoggingOut"));
        assertTrue(observer.contains("mc.getConnection() != null && mc.getConnection().getConnection().isConnected()"));
        assertTrue(observer.contains("boolean online = networkConnected(mc)"));
        assertTrue(observer.contains("networkConnected(mc), mc.level instanceof ClientLevel"));
        assertFalse(pure.contains("import net.minecraft"));
        for (String mutation : List.of("entity.setYRot(0);", "event.setCanceled(true);", "entity.discard();",
                "connection.send(packet);", "Files.write(path, bytes);", "@Mixin(Entity.class)"))
            assertThrows(AssertionError.class, () -> assertWhaleReadOnly(observer + mutation));
    }

    @Test void remnantReadinessReleasesTheExactUnloadedLevelButNotItsReplayBudget() throws Exception {
        String source = Files.readString(ROOT.resolve("gameplay/WorldHooksInteractionClientProbe.java"));
        assertTrue(source.contains("levelUnloaded(net.minecraftforge.event.level.LevelEvent.Unload event)"));
        assertTrue(source.contains("if (event.getLevel() == observedLevel) invalidate();"));
        assertTrue(source.contains("logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event)"));
        assertTrue(source.contains("if (observedLevel != null) invalidate();"));
        String invalidate = source.substring(source.indexOf("private static void invalidate()"), source.indexOf("public static void levelUnloaded"));
        for (String required : List.of("FRAMES.invalidate()", "observedLevel = null", "observedTarget = null", "observedSmoldering = false"))
            assertTrue(invalidate.contains(required), required);
        for (String durable : List.of("bound", "owner", "requests", "lastSequence", "startedNanos"))
            assertFalse(invalidate.contains(durable), durable);
    }

    @Test void observersRemainNonCancellingAndStorageFree() throws Exception {
        Path root=Path.of("src/testSupport/java/com/goodcontent/runtimetestsupport");
        try(var paths=Files.walk(root)) {
            for(Path p:paths.filter(Files::isRegularFile).toList()) {
                assertBoundary(root.relativize(p), Files.readString(p));
            }
        }
        String rotation=Files.readString(root.resolve("mixin/diagnostics/NonfiniteRotationMixin.java"));
        String species=Files.readString(root.resolve("mixin/diagnostics/UntamedSpeciesObservationMixin.java"));
        assertTrue(rotation.contains("cancellable = false"));assertTrue(species.contains("cancellable = false"));
        assertTrue(species.contains("require = 1"));assertTrue(species.contains("getNumberOfSpecies"));
        String plugin=Files.readString(root.resolve("diagnostics/NonfiniteRotationMixinPlugin.java"));
        assertTrue(plugin.contains("bc.pack_test.diagnostics.run_id"));assertTrue(plugin.contains("4.0.4"));
        assertFalse(plugin.contains("ServerGamePacketListenerImpl"));
        String config=Files.readString(Path.of("src/testSupport/resources/better_runtime_test_support.mixins.json"));
        assertFalse(config.contains("Packet"));assertTrue(config.contains("NonfiniteRotationMixin"));assertTrue(config.contains("UntamedSpeciesObservationMixin"));
    }
}
