package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.FixtureCutStart;
import com.goodcontent.runtimetestsupport.fixture.FixtureEmiPath;
import com.goodcontent.runtimetestsupport.fixture.FixtureObservationBudget;
import com.goodcontent.runtimetestsupport.fixture.FixtureProbeRequest;
import com.goodcontent.runtimetestsupport.fixture.FixtureShaderFile;
import com.goodcontent.runtimetestsupport.fixture.FixtureSlots;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FixtureClientActionUnitTest {
    @TempDir Path root;

    @Test void noInventoryGrantPlanCanMergeAOneItemRemainderIntoExistingStacks() {
        int[] counts = new int[36];
        Arrays.fill(counts, 63);
        assertThrows(IllegalStateException.class, () -> FixtureSlots.plan(false, i -> counts[i] == 0));
        counts[5] = 0;
        assertThrows(IllegalStateException.class, () -> FixtureSlots.plan(false, i -> counts[i] == 0));
        counts[6] = 0;
        assertEquals(List.of(5,6), FixtureSlots.plan(false, i -> counts[i] == 0).grants());
    }

    @Test void onlyUnupgradedSeparateMenuExpectsATransferDenial() {
        var unupgraded = new FixtureEmiPath("separate-backpack");
        var upgraded = new FixtureEmiPath("separate-upgraded");
        assertTrue(unupgraded.separate() && upgraded.separate());
        assertFalse(unupgraded.expectsTransfer());
        assertTrue(upgraded.expectsTransfer());
        for (String path : List.of("no-backpack", "legacy-equipped", "v2-no-backpack", "vanilla-equipped")) {
            assertTrue(new FixtureEmiPath(path).expectsTransfer());
        }
        assertThrows(IllegalArgumentException.class, () -> new FixtureEmiPath("separate-unknown"));
    }

    @Test void vetoOrInstantBreakCannotArmIdleReleaseSuppression() {
        assertEquals(FixtureCutStart.REJECTED, FixtureCutStart.admitted(false, false));
        assertEquals(FixtureCutStart.REJECTED, FixtureCutStart.admitted(false, true));
        assertEquals(FixtureCutStart.IMMEDIATE, FixtureCutStart.admitted(true, false));
        assertEquals(FixtureCutStart.HELD, FixtureCutStart.admitted(true, true));
    }

    @Test void onlyTheExactActiveCutCanAuthorizeReadOnlyContinuationEvidence() {
        var position = List.of(1, 2, 3);
        var face = new Object();
        assertFalse(FixtureCutStart.activeFor(null, null, position, face, () -> fail("idle")));
        assertThrows(IllegalStateException.class, () -> FixtureCutStart.activeFor(position, face, List.of(4,5,6), face,
                () -> fail("must not inspect an unrelated current session")));
        assertThrows(IllegalStateException.class, () -> FixtureCutStart.activeFor(position, face, position, new Object(),
                () -> fail("wrong face")));
        assertThrows(IllegalStateException.class, () -> FixtureCutStart.activeFor(position, face, position, face, () -> false));
        assertTrue(FixtureCutStart.activeFor(position, face, List.of(1,2,3), face, () -> true));
    }

    @Test void optionalObserverNonceMustRoundTripCanonicallyAndFailedObservationCanRetry() {
        assertTrue(FixtureProbeRequest.canonicalNonce("12345678-abcd-1234-8abc-123456789abc"));
        for (String nonce : List.of("1-1-1-1-1", "12345678-ABCD-1234-8ABC-123456789ABC", "bad", ""))
            assertFalse(FixtureProbeRequest.canonicalNonce(nonce));
        var budget = new FixtureObservationBudget(2);
        assertThrows(IllegalStateException.class, () -> budget.publish("one", sequence -> { throw new IllegalStateException("getter"); }));
        var observed = new java.util.ArrayList<Integer>();
        budget.publish("one", observed::add);
        budget.publish("one", sequence -> fail("duplicate"));
        budget.publish("two", observed::add);
        budget.publish("three", sequence -> fail("overflow"));
        assertEquals(List.of(1,2), observed);
    }

    @Test void shaderEvidenceRequiresExactSupportedOculusVersionBeforeTypedApi() {
        assertTrue(FixtureShaderFile.admitsOculusVersion("1.8.0", true));
        for (String version : List.of("1.8.0+replacement", "1.8.1", "1.7.0", "")) {
            assertFalse(FixtureShaderFile.admitsOculusVersion(version, false));
            assertThrows(IllegalStateException.class, () -> FixtureShaderFile.admitsOculusVersion(version, true));
        }
        assertFalse(FixtureShaderFile.admitsOculusVersion(null, false));
    }

    @Test void shaderNameCannotSubstituteForCandidateDigest() throws Exception {
        byte[] original = {1,2,3};
        String pinned = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original));
        Path historical = Files.write(root.resolve("ComplementaryReimagined_r5.8.1.zip"), original);
        assertEquals(pinned, FixtureShaderFile.observe(historical, pinned, true));
        Files.write(historical, new byte[]{4,5,6});
        assertThrows(IOException.class, () -> FixtureShaderFile.observe(historical, pinned, true));
        assertThrows(IOException.class, () -> FixtureShaderFile.observe(historical, "", true));
        assertNotEquals(pinned, FixtureShaderFile.observe(historical, pinned, false));
    }
}
