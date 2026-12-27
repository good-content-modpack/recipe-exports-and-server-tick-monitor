package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.LifecycleClientProof;
import com.goodcontent.runtimetestsupport.fixture.LifecycleClientProof.Landing;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class LifecycleClientProofTest {
    @Test void screenMustCurrentlyEnableTheOriginalActionAndOnlyOnePacketIsRequested() {
        var connection = new Object();
        var original = new Object();
        var witness = new LifecycleClientProof(connection, original);
        var nativeCalls = new AtomicInteger();
        assertFalse(witness.requestIfReady(connection, original, false, nativeCalls::incrementAndGet));
        assertFalse(witness.requestIfReady(connection, new Object(), true, nativeCalls::incrementAndGet));
        assertFalse(witness.requestIfReady(new Object(), original, true, nativeCalls::incrementAndGet));
        assertTrue(witness.requestIfReady(connection, original, true, nativeCalls::incrementAndGet));
        assertFalse(witness.requestIfReady(connection, original, true, nativeCalls::incrementAndGet));
        assertEquals(1, nativeCalls.get());
    }

    @Test void replacementRequiresAnAppliedPositionFromTheOriginalConnection() {
        var connection = new String("same address");
        var reconnect = new String("same address");
        var original = new String("same UUID");
        var replacement = new String("same UUID");
        var witness = new LifecycleClientProof(connection, original);
        witness.positionApplied(connection, replacement, false); // Before sending the native action.
        assertTrue(witness.requestIfReady(connection, original, true, () -> {}));
        witness.positionApplied(connection, original, false);
        witness.positionApplied(reconnect, replacement, true);
        assertEquals(Landing.PENDING, witness.landing(connection, replacement));
        witness.positionApplied(connection, replacement, true);
        assertEquals(Landing.INSIDE, witness.landing(connection, replacement));
        witness.logout(connection);
        assertFalse(witness.activeOn(connection));
        assertEquals(Landing.PENDING, witness.landing(reconnect, replacement));
    }

    @Test void confirmedOutsideLandingCannotBeTurnedIntoPassByLaterMovement() {
        var connection = new Object();
        var original = new Object();
        var replacement = new Object();
        var witness = new LifecycleClientProof(connection, original);
        assertTrue(witness.requestIfReady(connection, original, true, () -> {}));
        witness.positionApplied(connection, replacement, false);
        witness.positionApplied(connection, replacement, true);
        assertEquals(Landing.OUTSIDE, witness.landing(connection, replacement));
    }
}
