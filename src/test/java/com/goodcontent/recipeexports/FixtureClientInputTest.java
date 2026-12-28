package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.FixtureClientInput;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FixtureClientInputTest {
    private static final UUID NONCE = UUID.fromString("2a1c3406-1041-4f5c-aa00-222222222222");
    private static final UUID PLAYER = UUID.nameUUIDFromBytes("OfflinePlayer:SmokeClient1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    private static final String RUN = "20261025T234000Z-123";
    private static Properties properties(Path root) {
        Properties p = new Properties();
        Path fixture = root.toAbsolutePath().normalize().resolve("fixture");
        Path bridge = fixture.resolve("runtime-diagnostics");
        String prefix = "bc.pack_test.offline_client.";
        p.setProperty(prefix + "run", RUN);
        p.setProperty(prefix + "nonce", NONCE.toString());
        p.setProperty(prefix + "uuid", PLAYER.toString());
        p.setProperty(prefix + "player", "SmokeClient1");
        p.setProperty(prefix + "root", fixture.resolve("client-1").toString());
        p.setProperty(prefix + "bridge", bridge.toString());
        p.setProperty("bc.pack_test.diagnostics.run_id", RUN);
        p.setProperty("bc.pack_test.diagnostics.dir", bridge.toString());
        p.setProperty("bc.pack_test.diagnostics.mode", "dist");
        for (String kind : java.util.List.of("client", "server", "runtime", "support"))
            p.setProperty("bc.pack_test.diagnostics." + kind + "_sha256", "a".repeat(64));
        return p;
    }
    private static FixtureClientInput fixture(Path root) throws Exception {
        Path parent = root.toRealPath();
        Path fixture = Files.createDirectory(parent.resolve("fixture"));
        Files.createDirectory(fixture.resolve("client-1"));
        Files.createDirectory(fixture.resolve("runtime-diagnostics"));
        return FixtureClientInput.fromProperties(properties(parent));
    }
    @Test void requiresExplicitEmptyTokenAndExactOfflineIdentity(@TempDir Path root) throws Exception {
        var input = fixture(root);
        input.requireActual(input.client(), PLAYER, "SmokeClient1", "");
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(input.client(), PLAYER, "SmokeClient1", "real-token"));
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(input.client(), PLAYER, "SmokeClient1", "0"));
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(input.client(), PLAYER, "SmokeClient1", null));
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(input.client(), UUID.randomUUID(), "SmokeClient1", ""));
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(input.client(), PLAYER, "DifferentUser", ""));
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(input.client().resolveSibling("client-2"), PLAYER, "SmokeClient1", ""));
    }
    @Test void lexicalAliasesAndChangedPhysicalDirectoryCannotAuthorize(@TempDir Path root) throws Exception {
        var input = fixture(root);
        Path outside = Files.createDirectories(root.resolve("outside/inside"));
        Path alias = Files.createSymbolicLink(input.client().getParent().resolve("alias"), outside);
        Path ambiguous = alias.resolve("../client-1");
        assertEquals(input.client(), ambiguous.normalize());
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(ambiguous, PLAYER, "SmokeClient1", ""));
        Files.delete(input.client());
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(input.client(), PLAYER, "SmokeClient1", ""));
        Files.createSymbolicLink(input.client(), outside);
        assertThrows(IllegalArgumentException.class, () -> input.requireActual(input.client(), PLAYER, "SmokeClient1", ""));
    }
    @Test void missingOrCrossRunCandidateBindingsFailClosed(@TempDir Path root) {
        assertThrows(IllegalArgumentException.class, () -> FixtureClientInput.fromProperties(new Properties()));
        for (String field : properties(root).stringPropertyNames()) {
            Properties p = properties(root); p.remove(field);
            assertThrows(IllegalArgumentException.class, () -> FixtureClientInput.fromProperties(p), field);
        }
        for (String mode : java.util.List.of("dev", "candidate", "production", "", "debug-with-waivers")) {
            Properties p = properties(root); p.setProperty("bc.pack_test.diagnostics.mode", mode);
            assertThrows(IllegalArgumentException.class, () -> FixtureClientInput.fromProperties(p), mode);
        }
        Properties debug = properties(root); debug.setProperty("bc.pack_test.diagnostics.mode", "debug");
        assertDoesNotThrow(() -> FixtureClientInput.fromProperties(debug));
        Properties stale = properties(root); stale.setProperty("bc.pack_test.diagnostics.run_id", "20261024T234000Z-123");
        assertThrows(IllegalArgumentException.class, () -> FixtureClientInput.fromProperties(stale));
    }
    @Test void nonfixtureRootsAndMalformedHashBindingsFailClosed(@TempDir Path root) {
        for (Path invalid : java.util.List.of(root.getRoot(), Path.of("relative", "fixture", "client-1"),
                root.resolve("fixture/client-1/.."), root.resolve("fixture/client-other"), root.resolve("normal/client-1"), root.resolve("fixture/server"))) {
            Properties p = properties(root); p.setProperty("bc.pack_test.offline_client.root", invalid.toString());
            assertThrows(IllegalArgumentException.class, () -> FixtureClientInput.fromProperties(p), invalid.toString());
        }
        for (String kind : java.util.List.of("client", "server", "runtime", "support")) {
            Properties p = properties(root); p.setProperty("bc.pack_test.diagnostics." + kind + "_sha256", "not-a-candidate-hash");
            assertThrows(IllegalArgumentException.class, () -> FixtureClientInput.fromProperties(p), kind);
        }
        Properties p = properties(root); p.setProperty("bc.pack_test.offline_client.bridge", root.resolve("other/fixture/runtime-diagnostics").toString());
        assertThrows(IllegalArgumentException.class, () -> FixtureClientInput.fromProperties(p));
    }
    @Test void unnamedFilesystemRootCannotBeAFixtureParent(@TempDir Path root) {
        Path volume = root.getRoot();
        for (String client : java.util.List.of("client", "client-1")) {
            Properties p = properties(root);
            p.setProperty("bc.pack_test.offline_client.root", volume.resolve(client).toString());
            String bridge = volume.resolve("runtime-diagnostics").toString();
            p.setProperty("bc.pack_test.offline_client.bridge", bridge);
            p.setProperty("bc.pack_test.diagnostics.dir", bridge);
            assertThrows(IllegalArgumentException.class, () -> FixtureClientInput.fromProperties(p));
        }
    }
    @Test void onboardingIsExactRunNonceAndPlayerBound(@TempDir Path root) {
        var input = FixtureClientInput.fromProperties(properties(root));
        String request = RUN + "\n" + NONCE + "\n" + PLAYER + "\n";
        input.requireOnboardingRequest(request);
        for (String invalid : java.util.List.of(request.replace(RUN, "stale"), request.replace(NONCE.toString(), UUID.randomUUID().toString()),
                request.replace(PLAYER.toString(), UUID.randomUUID().toString()), request + "extra\n", request.strip()))
            assertThrows(IllegalArgumentException.class, () -> input.requireOnboardingRequest(invalid));
    }
}
