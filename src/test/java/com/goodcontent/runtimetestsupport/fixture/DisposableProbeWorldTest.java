package com.goodcontent.runtimetestsupport.fixture;

import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DisposableProbeWorldTest {
    @Test void rejectsLiveSaveAndCrashReuse(@TempDir Path base) throws IOException {
        String nonce = UUID.randomUUID().toString();
        Path world = Files.createDirectory(base.resolve("probe-" + nonce));
        Path save = Files.writeString(world.resolve("level.dat"), "keep");
        assertThrows(IOException.class, () -> DisposableProbeWorld.claim(base, world, "run", nonce));
        assertEquals("keep", Files.readString(save));
        Files.delete(save);
        Files.createFile(world.resolve("session.lock"));
        var lease = DisposableProbeWorld.claim(base, world, "run", nonce);
        lease.requireOwned(world, "run", nonce);
        assertThrows(IOException.class, () -> DisposableProbeWorld.claim(base, world, "run", nonce));
        assertThrows(IOException.class, () -> lease.requireOwned(world, "another", nonce));
        assertThrows(IOException.class, () -> lease.requireOwned(base.resolve("world"), "run", nonce));
    }
}
