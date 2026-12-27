package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.FixtureAsset;
import com.goodcontent.runtimetestsupport.fixture.FixtureCleanup;
import com.goodcontent.runtimetestsupport.fixture.FixtureOwner;
import com.goodcontent.runtimetestsupport.fixture.FixtureSlots;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class FixtureOwnershipTest {
    @Test void rejectsReplacementActorEvenWithEqualAccountAndRejectsCrossRun() {
        var actor = new String("fixture-account");
        var server = new Object();
        var owner = new FixtureOwner(actor, server, "run", "nonce");
        assertFalse(owner.matches(new String("fixture-account"), server, "run", "nonce"));
        assertFalse(owner.matches(actor, new Object(), "run", "nonce"));
        assertFalse(owner.matches(actor, server, "other-run", "nonce"));
        assertFalse(owner.matches(actor, server, "run", "other-nonce"));
        assertTrue(owner.matches(actor, server, "run", "nonce"));
        assertThrows(IllegalArgumentException.class, () -> new FixtureOwner(actor, server, "run", " "));
    }

    @Test void rejectsSameTypeReplacementAndOriginalObjectWithChangedPayload() {
        var authored = new String("humble_rod");
        var fixture = new FixtureAsset<>(authored, "native bait:3");
        assertTrue(fixture.matches(authored, new String("native bait:3"), String::equals));
        assertFalse(fixture.matches(new String("humble_rod"), "native bait:3", String::equals));
        assertFalse(fixture.matches(authored, "customized bait:1", String::equals));
        var blockState = new Object();
        var originalEntity = new Object();
        var colony = new FixtureAsset<>(originalEntity, blockState);
        assertFalse(colony.matches(new Object(), blockState, (a, b) -> a == b));
        assertFalse(colony.matches(originalEntity, new Object(), (a, b) -> a == b));
        assertTrue(colony.matches(originalEntity, blockState, (a, b) -> a == b));
    }

    @Test void restoresTheWrittenPrefixInReverseEvenIfOneRestoreFails() {
        var writes = new ArrayList<>(List.of("first support", "first target", "second support"));
        var visited = new ArrayList<String>();
        var placementFailure = new IllegalStateException("second target placement failed");
        var replaced = new IllegalStateException("foreign replacement at first target");
        assertSame(placementFailure, FixtureCleanup.restoreReverse(placementFailure, writes, cell -> {
            visited.add(cell);
            if (cell.equals("first target")) throw replaced;
            writes.remove(cell);
        }));
        assertEquals(List.of("second support", "first target", "first support"), visited);
        assertEquals(List.of("first target"), writes);
        assertArrayEquals(new Throwable[] {replaced}, placementFailure.getSuppressed());
    }

    @Test void reservesAnEmptyWorkSlotBeforeAnyGrantsAndRejectsInsufficientSpace() {
        var empty = FixtureSlots.plan(true, i -> true);
        assertEquals(0, empty.work());
        assertEquals(List.of(1, 2), empty.grants());
        var occupied = FixtureSlots.plan(true, i -> i == 3 || i == 17 || i == 26);
        assertEquals(3, occupied.work());
        assertEquals(List.of(17, 26), occupied.grants());
        assertThrows(IllegalStateException.class, () -> FixtureSlots.plan(true, i -> i >= 9));
        assertThrows(IllegalStateException.class, () -> FixtureSlots.plan(true, i -> i <= 1));
    }

    @Test void restorationContinuesAfterFailureAndRetainsOriginalFailure() {
        var calls = new ArrayList<String>();
        var original = new IllegalStateException("rejected native use");
        var cleanup = new IllegalStateException("slot restore failed");
        assertSame(original, FixtureCleanup.attemptAll(original,
                () -> { calls.add("slot"); throw cleanup; },
                () -> calls.add("hydration"), () -> calls.add("effects")));
        assertEquals(List.of("slot", "hydration", "effects"), calls);
        assertArrayEquals(new Throwable[] {cleanup}, original.getSuppressed());
        assertNull(FixtureCleanup.attemptAll(null, () -> {}));
        assertSame(cleanup, FixtureCleanup.attemptAll(null, () -> { throw cleanup; }));
    }
}
