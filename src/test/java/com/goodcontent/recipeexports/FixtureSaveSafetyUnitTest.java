package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.FixturePoisonHealth;
import com.goodcontent.runtimetestsupport.fixture.FixtureRespawnTiming;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FixtureSaveSafetyUnitTest {
    @Test void deathTicksNeverSubstituteForPostRespawnSettling() {
        int death = 40, respawn = death + 30;
        assertFalse(FixtureRespawnTiming.settled(true, -1, respawn));
        assertFalse(FixtureRespawnTiming.settled(true, respawn, respawn));
        assertFalse(FixtureRespawnTiming.settled(true, respawn, respawn + 2));
        assertFalse(FixtureRespawnTiming.settled(false, respawn, respawn + 3));
        assertTrue(FixtureRespawnTiming.settled(true, respawn, respawn + 3));
    }

    @Test void onlyAnAccountedOwnedPoisonDeltaCanBeRestored() {
        var health = new FixturePoisonHealth(17);
        assertFalse(health.needsRestore(17,20,true));
        health.damage(1,true);
        assertTrue(health.needsRestore(16,20,true));
        assertEquals(17,health.baseline());
        assertThrows(IllegalStateException.class, () -> health.needsRestore(16,20,false));
        assertThrows(IllegalStateException.class, () -> health.needsRestore(15,20,true));
        health.damage(1,false);
        assertThrows(IllegalStateException.class, () -> health.needsRestore(16,20,true));
    }
}
