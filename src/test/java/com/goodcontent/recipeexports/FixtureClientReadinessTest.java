package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.FixtureKineticLayout;
import com.goodcontent.runtimetestsupport.fixture.FixtureRenderMatch;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FixtureClientReadinessTest {
    @Test void rejectsEightBeforeAnyLegalClientLayoutCanBeStarted() {
        assertFalse(FixtureKineticLayout.validCriticalLoads(8));
        assertThrows(IllegalArgumentException.class, () -> FixtureKineticLayout.forStage("base_excess", 8));
        assertTrue(FixtureKineticLayout.validCriticalLoads(7));
        assertEquals(8, FixtureKineticLayout.forStage("base_excess", 7).mills());
    }

    @Test void delayedExcessLoadCannotPassBoundaryRepeatOrReentry() {
        for (String stage : new String[]{"boundary", "repeat", "reentry"}) {
            var layout = FixtureKineticLayout.forStage(stage, 4);
            assertFalse(layout.extraCellsMatch(i -> i >= 5, i -> i >= 5, i -> false), stage);
            assertFalse(layout.extraCellsMatch(i -> i >= 4, i -> i >= 5, i -> false), stage + " extra mill only");
            assertTrue(layout.extraCellsMatch(i -> i >= 4, i -> i >= 4, i -> false), stage);
        }
        assertTrue(FixtureKineticLayout.forStage("base_excess", 4).extraCellsMatch(i -> i >= 5, i -> i >= 5, i -> false));
    }

    @Test void onlyBelowPhaseRequiresUnusedCogStoneSupport() {
        assertTrue(FixtureKineticLayout.forStage("below",4).extraCellsMatch(i->i>=4, i->i>=4, i->i==3));
        assertFalse(FixtureKineticLayout.forStage("recovered",4).extraCellsMatch(i->i>=4, i->i>=4, i->i==3));
        assertTrue(FixtureKineticLayout.forStage("recovered",4).extraCellsMatch(i->i>=4, i->i>=3, i->false));
    }

    @Test void sameTargetAfterFailedPollNeedsFreshRenderEvents() {
        var frames = new FixtureRenderMatch();
        frames.match(20);
        frames.render(21,true);
        frames.render(21,true);
        assertTrue(frames.framebufferReady(21));
        frames.invalidate();
        frames.render(22,true);
        frames.render(23,true);
        frames.match(24);
        assertFalse(frames.ready(24));
        assertFalse(frames.framebufferReady(25));
        frames.render(25,true);
        assertFalse(frames.framebufferReady(25));
        frames.render(25,true);
        assertTrue(frames.framebufferReady(25));
    }
}
