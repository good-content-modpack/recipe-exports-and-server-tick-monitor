package com.goodcontent.runtimetestsupport.fixture;

/** The replacement must settle for three actual server ticks after its event, not after the death. */
public final class FixtureRespawnTiming {
    private FixtureRespawnTiming() {}

    public static boolean settled(boolean boundReplacement, int respawnTick, int currentTick) {
        return boundReplacement && respawnTick >= 0 && (long) currentTick - respawnTick >= 3;
    }
}
