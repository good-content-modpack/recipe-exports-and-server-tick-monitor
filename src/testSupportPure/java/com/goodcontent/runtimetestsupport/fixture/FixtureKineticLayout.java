package com.goodcontent.runtimetestsupport.fixture;

/** The authored eight-column overload footprint, including non-member cells. */
public record FixtureKineticLayout(int cogs, int mills, int stoneSupportColumn) {
    public static final int MIN_CRITICAL_LOADS = 2;
    public static final int MAX_CRITICAL_LOADS = 7;

    public static boolean validCriticalLoads(int critical) {
        return critical >= MIN_CRITICAL_LOADS && critical <= MAX_CRITICAL_LOADS;
    }

    public static FixtureKineticLayout forStage(String stage, int critical) {
        if (!validCriticalLoads(critical)) throw new IllegalArgumentException("overload critical load out of server plan range");
        return switch (stage) {
            case "below" -> new FixtureKineticLayout(critical, critical - 1, critical - 1);
            case "recovered" -> new FixtureKineticLayout(critical, critical - 1, -1);
            case "boundary", "repeat", "reentry" -> new FixtureKineticLayout(critical, critical, -1);
            case "base_excess" -> new FixtureKineticLayout(critical + 1, critical + 1, -1);
            default -> throw new IllegalArgumentException("unknown overload stage");
        };
    }

    public boolean extraCellsMatch(java.util.function.IntPredicate emptyCog,
                                   java.util.function.IntPredicate emptyMill,
                                   java.util.function.IntPredicate stoneSupport) {
        for (int i = cogs; i < 8; i++) if (!emptyCog.test(i)) return false;
        for (int i = mills; i < 8; i++) {
            if (!(i == stoneSupportColumn ? stoneSupport.test(i) : emptyMill.test(i))) return false;
        }
        return true;
    }
}
