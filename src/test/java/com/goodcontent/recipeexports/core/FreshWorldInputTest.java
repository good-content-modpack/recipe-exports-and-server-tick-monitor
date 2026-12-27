package com.goodcontent.recipeexports.core;

import org.junit.jupiter.api.Test;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FreshWorldInputTest {
    @Test void refusesPreseededEscapedAndNonDebugInputsBeforeNativeCreation() throws Exception {
        // The build directory may be redirected; the positive fixture must have ordinary ancestry.
        Path parent = Path.of("build").toRealPath().resolve("test-fixtures");
        Files.createDirectories(parent);
        Path fixture = Files.createTempDirectory(parent, "fresh-contract-");
        try {
            Path game = fixture.resolve("client");
            Files.createDirectories(game.resolve("saves"));
            UUID nonce = UUID.randomUUID();
            Path world = game.resolve("saves/Fresh-" + nonce);
            var input = new FreshWorldInput("run-1", nonce, "Fresh-" + nonce, UUID.randomUUID(), world);
            assertDoesNotThrow(() -> input.requireEmptyNativeInput(game, fixture, "debug", false));
            assertThrows(IllegalStateException.class, () -> input.requireEmptyNativeInput(game, fixture, "dist", false));
            assertThrows(IllegalStateException.class, () -> input.requireEmptyNativeInput(game, fixture, "debug", true));
            assertThrows(IllegalStateException.class, () -> input.requireEmptyNativeInput(fixture.resolve("different-client"), fixture, "debug", false));
            assertThrows(IllegalStateException.class, () -> input.requireEmptyNativeInput(game, fixture.resolve("other-fixture"), "debug", false));
            Files.createDirectory(world);
            Files.writeString(world.resolve("level.dat"), "authored negative-control bytes, not a valid native save");
            assertThrows(IllegalStateException.class, () -> input.requireEmptyNativeInput(game, fixture, "debug", false));
            Files.delete(world.resolve("level.dat")); Files.delete(world);
        } finally {
            try (var paths = Files.walk(fixture)) { for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); }
        }
    }
    @Test void refusesLinkedAncestorEvenWhenTheTargetWorldIsAbsent() throws Exception {
        Path fixture = Files.createTempDirectory(Path.of("build").toRealPath(), "fresh-symlink-");
        try {
            Path game = Files.createDirectory(fixture.resolve("client"));
            Path real = Files.createDirectory(fixture.resolve("real-saves"));
            try {
                Files.createSymbolicLink(game.resolve("saves"), real);
            } catch (AccessDeniedException | UnsupportedOperationException unsupported) {
                assumeTrue(false, "test filesystem cannot create symbolic links: " + unsupported);
            } catch (FileSystemException failure) {
                if (failure.getReason() == null || !failure.getReason().toLowerCase(java.util.Locale.ROOT).contains("privilege")) throw failure;
                assumeTrue(false, "missing symbolic link privilege: " + failure);
            }
            UUID nonce = UUID.randomUUID();
            Path world = game.resolve("saves/Fresh-" + nonce);
            var input = new FreshWorldInput("run-1", nonce, world.getFileName().toString(), UUID.randomUUID(), world);
            assertThrows(IllegalStateException.class, () -> input.requireEmptyNativeInput(game, fixture, "debug", false));
        } finally {
            try (var paths = Files.walk(fixture)) { for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); }
        }
    }

    @Test void indeterminateWorldExistenceIsNotProofOfAnEmptySaveName() throws Exception {
        Path fixture = Files.createTempDirectory(Path.of("build").toRealPath(), "fresh-inaccessible-");
        Path game = Files.createDirectory(fixture.resolve("client"));
        Path saves = Files.createDirectory(game.resolve("saves"));
        try {
            assumeTrue(Files.getFileStore(saves).supportsFileAttributeView("posix"));
            Files.setPosixFilePermissions(saves, PosixFilePermissions.fromString("---------"));
            try {
                UUID nonce = UUID.randomUUID();
                Path world = saves.resolve("Fresh-" + nonce);
                assumeTrue(!Files.notExists(world, LinkOption.NOFOLLOW_LINKS), "process can still access restricted directory");
                var input = new FreshWorldInput("run-1", nonce, world.getFileName().toString(), UUID.randomUUID(), world);
                var error = assertThrows(IllegalStateException.class, () -> input.requireEmptyNativeInput(game, fixture, "debug", false));
                assertTrue(error.getMessage().contains("requires proven absence"));
            } finally {
                Files.setPosixFilePermissions(saves, PosixFilePermissions.fromString("rwx------"));
            }
        } finally {
            Files.delete(saves); Files.delete(game); Files.delete(fixture);
        }
    }

    @Test void exitRequestMustMatchTheExactRunNonceAndWorld() {
        UUID nonce = UUID.randomUUID();
        Path root = Path.of("build/test-fixtures/client/saves/Fresh-" + nonce).toAbsolutePath().normalize();
        var input = new FreshWorldInput("run-1", nonce, "Fresh-" + nonce, UUID.randomUUID(), root);
        assertTrue(input.matchesExit("run-1\n" + nonce + "\n" + root + "\n"));
        assertFalse(input.matchesExit("run-2\n" + nonce + "\n" + root + "\n"));
        assertFalse(input.matchesExit("run-1\n" + UUID.randomUUID() + "\n" + root + "\n"));
        assertFalse(input.matchesExit("run-1\n" + nonce + "\n" + root.resolve("different") + "\n"));
        assertThrows(IllegalArgumentException.class, () -> new FreshWorldInput("run-1", nonce, "other", UUID.randomUUID(), root));
    }
}
