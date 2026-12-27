package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.DeepVoidOutcome;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class DeepVoidOutcomeTest {
    @Test void failedAndCapabilityOnlyEntriesMustBothRestoreTheSourcePose() {
        for (boolean flag : new boolean[]{false, true}) {
            var outcome = DeepVoidOutcome.classify(true, true, false, flag, true);
            assertFalse(outcome.accepted());
            assertTrue(outcome.restoreSourcePose());
        }
    }

    @Test void successfulEntryDoesNotTeleportBackOrAcceptAnotherDestination() {
        var outcome = DeepVoidOutcome.classify(true, false, true, true, true);
        assertTrue(outcome.accepted());
        assertFalse(outcome.restoreSourcePose());
        assertFalse(DeepVoidOutcome.classify(true, false, false, true, true).accepted());
    }

    @Test void controlAndLateObservationHaveDistinctVerdicts() {
        var control = DeepVoidOutcome.classify(false, true, false, false, true);
        assertTrue(control.accepted());
        assertTrue(control.restoreSourcePose());
        var late = DeepVoidOutcome.classify(false, true, false, false, false);
        assertFalse(late.accepted());
        assertTrue(late.restoreSourcePose());
    }
}
