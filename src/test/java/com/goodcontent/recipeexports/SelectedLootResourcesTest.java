package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.SelectedLootResources;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SelectedLootResourcesTest {
    @TempDir Path root;
    private static final String TABLE="example:chests/test";
    private static final String DEFINITION="example:loot_tables/chests/test.json";
    private static final String TEMPLATE="example:structures/reviewed.nbt";

    @Test void detectsConsumersFromNonemptyDirectoryAndArchiveRoots() throws Exception {
        Path namespace = Files.createDirectories(root.resolve("data/example"));
        Files.createDirectories(namespace.resolve("loot_tables/chests"));
        Files.writeString(namespace.resolve("loot_tables/chests/test.json"), TABLE);
        Files.createDirectories(namespace.resolve("worldgen"));
        Files.writeString(namespace.resolve("worldgen/consumer.json"), TABLE);
        Path archive = root.resolve("resources.zip");
        var compressed = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(compressed)) { gzip.write(TABLE.getBytes(StandardCharsets.UTF_8)); }
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("data/example/structures/reviewed.nbt"));
            zip.write(compressed.toByteArray());
            zip.closeEntry();
        }
        try (var zip = new ZipFile(archive.toFile())) {
            var scan = SelectedLootResources.scan(prefix -> {
                assertFalse(prefix.isBlank());
                Map<String, SelectedLootResources.Input> listed = new LinkedHashMap<>();
                Path base = namespace.resolve(prefix);
                if (Files.isDirectory(base)) try (var paths = Files.walk(base)) {
                    paths.filter(Files::isRegularFile).forEach(p -> listed.put("example:" + namespace.relativize(p), () -> Files.newInputStream(p)));
                } catch (IOException ex) { throw new UncheckedIOException(ex); }
                String zipPrefix = "data/example/" + prefix + "/";
                zip.stream().filter(e -> e.getName().startsWith(zipPrefix)).forEach(e -> listed.put("example:" + e.getName().substring("data/example/".length()), () -> zip.getInputStream(e)));
                return listed;
            }, Map.of(TABLE, DEFINITION), Set.of(DEFINITION, TEMPLATE));
            assertTrue(scan.missing().isEmpty());
            assertEquals(Set.of(TEMPLATE, "example:worldgen/consumer.json"), Set.copyOf(scan.hits().get(TABLE)));
            assertEquals(3, scan.resources());
        }
    }

    @Test void scansActiveSaveConfigurationIndependentlyOfDefaults() throws Exception {
        Path world = Files.createDirectory(root.resolve("active-save"));
        Path serverconfig = Files.createDirectory(world.resolve("serverconfig"));
        Files.writeString(serverconfig.resolve("active.toml"), TABLE);
        Files.writeString(Files.createDirectory(root.resolve("defaultconfigs")).resolve("default.toml"), "none");
        var scan = SelectedLootResources.scanConfig(root, world, Set.of(TABLE), 10);
        assertEquals(java.util.List.of("active-world/serverconfig/active.toml"), scan.hits().get(TABLE));
        assertEquals(2, scan.resources());
        assertEquals(14 + TABLE.length(), scan.bytes());
    }

    @Test void lackOfHitsDoesNotClaimCompleteCoverageWithMissingWitness() throws Exception {
        var scan = SelectedLootResources.scan(prefix -> prefix.equals("loot_tables")
                ? Map.of(DEFINITION, () -> new ByteArrayInputStream(new byte[0])) : Map.of(),
                Map.of(TABLE, DEFINITION), Set.of(TEMPLATE, "example:custom/witness.json"));
        assertTrue(scan.hits().get(TABLE).isEmpty());
        assertEquals(Set.of(TEMPLATE,"example:custom/witness.json"), scan.missing());
        assertTrue(scan.roots().contains("custom"));
    }
}
