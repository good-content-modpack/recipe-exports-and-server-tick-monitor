package com.goodcontent.runtimetestsupport.fixture;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;

/** Enumerates selected pack data through nonempty 1.20.1 resource-manager prefixes. */
public final class SelectedLootResources {
    private static final int LIMIT = 32 * 1024 * 1024;
    private static final long TOTAL = 1024L * 1024 * 1024;
    private static final Set<String> ROOTS = Set.of("advancements", "damage_type", "dimension", "dimension_type", "forge",
            "functions", "loot_modifiers", "loot_tables", "predicates", "recipes", "item_modifiers", "structures", "tags",
            "trim_material", "trim_pattern", "worldgen");
    private SelectedLootResources() {}

    @FunctionalInterface public interface Input { InputStream open() throws IOException; }
    public record Scan(Map<String, List<String>> hits, Set<String> missing, Set<String> roots, int resources, long bytes) {}

    public static Scan scan(Function<String, Map<String, Input>> list, Map<String, String> definitions,
                            Set<String> requiredResources) throws IOException {
        Set<String> roots = new TreeSet<>(ROOTS);
        Set<String> unseen = new TreeSet<>(requiredResources);
        unseen.addAll(definitions.values());
        for (String id : unseen) {
            int colon = id.indexOf(':'), slash = id.indexOf('/', colon + 1);
            if (colon <= 0 || slash <= colon + 1) throw new IOException("Unscannable reviewed data resource: " + id);
            roots.add(id.substring(colon + 1, slash));
        }
        Set<String> unique = new LinkedHashSet<>();
        Map<String, List<String>> hits = new LinkedHashMap<>();
        definitions.keySet().forEach(id -> hits.put(id, new ArrayList<>()));
        long bytes = 0;
        for (String prefix : roots) {
            for (var entry : list.apply(prefix).entrySet()) {
                String key = entry.getKey();
                if (!key.substring(key.indexOf(':') + 1).startsWith(prefix + "/") || !unique.add(key))
                    throw new IOException("Invalid or duplicate selected resource: " + key);
                if (unique.size() > 100_000) throw new IOException("Selected-consumer resource bound exceeded");
                byte[] raw;
                try (var input = entry.getValue().open()) { raw = read(input); }
                bytes += raw.length;
                if (raw.length > 2 && raw[0] == (byte) 0x1f && raw[1] == (byte) 0x8b) {
                    try (var input = new GZIPInputStream(new ByteArrayInputStream(raw))) { raw = read(input); }
                    bytes += raw.length;
                }
                if (bytes > TOTAL) throw new IOException("Selected-consumer aggregate byte bound exceeded");
                String text = new String(raw, StandardCharsets.UTF_8);
                for (var definition : definitions.entrySet()) {
                    String id = definition.getKey();
                    if (!definition.getValue().equals(key) && (text.contains(id) || text.contains(id.substring(id.indexOf(':') + 1))))
                        hits.get(id).add(key);
                }
                unseen.remove(key);
            }
        }
        hits.replaceAll((id, items) -> items.stream().sorted().toList());
        return new Scan(Map.copyOf(hits), Set.copyOf(unseen), Set.copyOf(roots), unique.size(), bytes);
    }

    public record ConfigScan(Map<String, List<String>> hits, int resources, long bytes) {}

    public static ConfigScan scanConfig(Path root, Path world, Set<String> ids, long bytes) throws IOException {
        Map<String, Path> roots = new LinkedHashMap<>();
        for (String directory : List.of("config", "defaultconfigs", "kubejs/server_scripts", "kubejs/startup_scripts"))
            roots.put(directory, root.resolve(directory));
        roots.put("active-world/serverconfig", world.resolve("serverconfig"));
        Map<String, List<String>> hits = new LinkedHashMap<>();
        ids.forEach(id -> hits.put(id, new ArrayList<>()));
        int count = 0;
        for (var entry : roots.entrySet()) {
            Path base = entry.getValue().toAbsolutePath().normalize();
            for (Path part = base; part != null; part = part.getParent()) {
                if (Files.isSymbolicLink(part)) throw new IOException("symlink in reviewed code-configuration inputs: " + part);
            }
            try {
                if (!Files.readAttributes(base, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory())
                    throw new IOException("expected code-configuration directory: " + base);
            } catch (NoSuchFileException missing) {
                continue;
            }
            try (var walk = Files.walk(base)) {
                var paths = walk.iterator();
                while (paths.hasNext()) {
                    Path path = paths.next();
                    var attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attrs.isSymbolicLink()) throw new IOException("symlink in reviewed code-configuration inputs: " + path);
                    if (!attrs.isRegularFile()) continue;
                    if (++count > 100_000 || attrs.size() > LIMIT) throw new IOException("code-configuration scan bound exceeded");
                    byte[] raw;
                    try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) { raw = read(input); }
                    bytes += raw.length;
                    if (bytes > TOTAL) throw new IOException("consumer byte bound exceeded");
                    String text = new String(raw, StandardCharsets.UTF_8);
                    for (String id : ids) if (text.contains(id) || text.contains(id.substring(id.indexOf(':') + 1)))
                        hits.get(id).add(entry.getKey() + "/" + base.relativize(path));
                }
            }
        }
        hits.replaceAll((id, items) -> items.stream().sorted().toList());
        return new ConfigScan(Map.copyOf(hits), count, bytes);
    }

    public static byte[] read(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(LIMIT + 1);
        if (bytes.length > LIMIT) throw new IOException("Selected-consumer individual byte bound exceeded");
        return bytes;
    }
}
