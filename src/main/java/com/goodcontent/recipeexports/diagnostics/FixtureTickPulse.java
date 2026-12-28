package com.goodcontent.recipeexports.diagnostics;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Server-thread-only, two big-endian longs. Odd generation denotes a tick in progress. */
final class FixtureTickPulse {
    private static MappedByteBuffer page;
    private static long generation;

    private FixtureTickPulse() {}

    static void pulse(boolean start) {
        if (page == null) {
            try (var file = FileChannel.open(Path.of("gc-fixture-ticks.bin"), StandardOpenOption.CREATE,
                    StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                page = file.map(FileChannel.MapMode.READ_WRITE, 0, 16);
                page.putLong(8, 0L);
                page.putLong(0, ProcessHandle.current().pid());
            } catch (IOException failure) {
                throw new UncheckedIOException("Cannot publish test tick clock", failure);
            }
        }
        if (start) generation += 2;
        page.putLong(8, start ? generation - 1 : generation);
    }

    static void close() {
        if (page != null) page.putLong(8, 0L);
        page = null;
    }
}
