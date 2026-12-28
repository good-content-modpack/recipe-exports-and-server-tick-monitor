package com.goodcontent.runtimetestsupport.fixture;

import java.util.Set;

/** Exact native menu scenarios; only the unupgraded separate bag is unsupported. */
public record FixtureEmiPath(String id) {
    private static final Set<String> PATHS = Set.of("no-backpack", "equipped", "legacy-no-backpack", "legacy-equipped",
            "v2-no-backpack", "v2-equipped", "vanilla-no-backpack", "vanilla-equipped", "separate-backpack", "separate-upgraded");

    public FixtureEmiPath {
        if (!PATHS.contains(id)) throw new IllegalArgumentException("unknown EMI fixture path: " + id);
    }

    public boolean separate() { return id.startsWith("separate-"); }
    public boolean equipped() { return id.equals("equipped") || id.endsWith("-equipped"); }
    public boolean expectsTransfer() { return !id.equals("separate-backpack"); }
}
