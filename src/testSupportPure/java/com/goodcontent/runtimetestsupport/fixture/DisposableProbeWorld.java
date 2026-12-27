package com.goodcontent.runtimetestsupport.fixture;

import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;

/** Destructive gameplay probes are allowed only on a fresh, single-use save, never an operator save. */
public record DisposableProbeWorld(Path world, String binding) {
    public static DisposableProbeWorld claim(Path directory, Path openedWorld, String run, String nonce) throws IOException {
        Path base = directory.toAbsolutePath().normalize();
        Path world = openedWorld.toAbsolutePath().normalize();
        if (!UUID.fromString(nonce).toString().equals(nonce) || !run.matches("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,127}")
                || !base.resolve("probe-" + nonce).equals(world) || !world.toRealPath().equals(world))
            throw new IOException("Gameplay probes need a new server-local level-name=probe-<nonce>");
        try (var entries = Files.list(world)) {
            for (Path file : entries.toList()) {
                // Forge may have initialized per-world settings and empty storage directories before this event.
                String name = file.getFileName().toString();
                if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
                    if (name.equals("serverconfig") || name.equals("datapacks")) continue;
                    if (name.equals("playerdata") || name.equals("data")) {
                        try (var files = Files.list(file)) { if (files.findAny().isEmpty()) continue; }
                    }
                }
                if (!name.equals("session.lock") || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Refusing nonempty gameplay fixture: " + file);
            }
        }
        var lease = new DisposableProbeWorld(world, run + "\n" + nonce);
        Files.writeString(lease.marker(), lease.binding, StandardOpenOption.CREATE_NEW);
        return lease;
    }

    private Path marker() { return world.resolve(".gameplay-probe-claimed"); }

    public void requireOwned(Path openedWorld, String run, String nonce) throws IOException {
        if (!binding.equals(run + "\n" + nonce) || !world.equals(openedWorld.toAbsolutePath().normalize())
                || !world.toRealPath().equals(world) || !Files.isRegularFile(marker(), LinkOption.NOFOLLOW_LINKS)
                || !binding.equals(Files.readString(marker()))) throw new IOException("Gameplay fixture ownership changed");
    }
}
