package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.OnboardingAttempt;
import com.goodcontent.runtimetestsupport.fixture.OnboardingWindow;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class OnboardingProofTest {
    @Test void previousConnectionCannotProveAlreadySurvivingReplacement() {
        var first = new String("same-address");
        var second = new String("same-address");
        var binding = "same UUID and nonce";
        var attempt = new OnboardingAttempt();
        assertFalse(attempt.confirm(first, binding, true, false));
        attempt.submitted(first, binding);
        assertFalse(attempt.confirm(first, binding, true, true));
        assertFalse(attempt.confirm(first, binding, false, false));
        assertTrue(attempt.confirm(first, binding, true, false));
        assertFalse(attempt.confirm(first, binding, true, false));
        assertFalse(attempt.confirm(second, binding, true, false));
        attempt.logout(first);
        assertFalse(attempt.completeOn(first, binding));
        assertFalse(attempt.confirm(second, binding, true, false));
        attempt.submitted(second, binding);
        attempt.logout(first); // Late logout from another connection cannot invalidate a new action.
        assertTrue(attempt.confirm(second, binding, true, false));
    }

    @Test void survivalMustBeContinuousAndFollowTheBoundSubmission() {
        var window = new OnboardingWindow();
        var player = new Object();
        var action = new Object();
        for (int i = 0; i <= 90; i++) assertNull(window.observe(null, player, i, true));
        for (int i = 91; i <= 125; i++) assertNull(window.observe(action, player, i, true));
        assertNull(window.observe(action, player, 126, false));
        for (int i = 127; i < 167; i++) assertNull(window.observe(action, player, i, true));
        assertEquals(new OnboardingWindow.Span(127, 167), window.observe(action, player, 167, true));
        assertNull(window.observe(action, player, 169, true)); // Missed server tick.
        var replacement = new Object();
        assertNull(window.observe(action, replacement, 170, true));
        for (int i = 171; i < 210; i++) assertNull(window.observe(action, replacement, i, true));
        assertEquals(new OnboardingWindow.Span(170, 210), window.observe(action, replacement, 210, true));
        assertNull(window.observe(new Object(), replacement, 211, true));
    }
}
