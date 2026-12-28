package com.goodcontent.recipeexports.performance;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class DistantHorizonsMonitorTest {
    @Test void pressureRecoveryAndShutdownLeaveGenerationToDh() {
        var enabled = new AtomicBoolean(true);
        var monitor = new DistantHorizonsGenerationControl.Monitor(enabled::get);
        var governor = new PerformanceGovernor(new PerformanceGovernorPolicy.Settings(2, 50, 40, 100, 2), monitor);
        governor.sample(20);
        assertEquals(PerformanceGovernor.Transition.PAUSE_SKIPPED, governor.sample(150));
        assertTrue(governor.status().budgetPaused());
        assertTrue(governor.status().distantGenerationBaseEnabled());
        assertFalse(governor.status().overrideActive());
        enabled.set(false);
        assertEquals(PerformanceGovernor.Transition.NONE, governor.sample(20));
        assertEquals(PerformanceGovernor.Transition.NONE, governor.sample(20));
        assertEquals(PerformanceGovernor.Transition.RECOVERED_WITHOUT_OVERRIDE, governor.sample(20));
        assertFalse(governor.status().budgetPaused());
        assertFalse(governor.status().distantGenerationBaseEnabled());
        assertEquals(PerformanceGovernor.Transition.PAUSE_SKIPPED, governor.sample(150));
        assertTrue(governor.closeObserved());
        assertFalse(monitor.overrideActive());
        assertFalse(enabled.get());
    }
}
