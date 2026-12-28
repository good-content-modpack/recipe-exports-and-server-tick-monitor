package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.FixtureObservationDeadline;
import com.goodcontent.runtimetestsupport.fixture.FixtureProbeRequest;
import com.goodcontent.runtimetestsupport.fixture.ProbeObservationWindow;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FixtureProbeRequestUnitTest {
    @TempDir Path root;
    private static final String RUN = "20261231T000000Z-9", NONCE = "32345678-abcd-1234-abcd-123456789abc";

    @Test void nativeClientActionGroupsAreAdmittedWithoutAdmittingOtherRequests() {
        Set<String> local = Set.of("capture", "arm");
        Set<String> overload = Set.of("overload-client-start", "overload-client-observe", "overload-client-finish", "overload-client-abort");
        Set<String> systems = Set.of("systems-client-observe", "systems-client-finish");
        Set<String> hooks = Set.of("world-hooks-client-ready");
        for (var actions : java.util.List.of(local, overload, systems, hooks)) {
            for (var action : actions) assertDoesNotThrow(() -> FixtureProbeRequest.requireAction(action, local, overload, systems, hooks));
        }
        assertThrows(IllegalArgumentException.class, () -> FixtureProbeRequest.requireAction("overload-start", local, overload, systems, hooks));
    }

    @Test void durableIdentityRejectsTheSameOrOlderSequenceWithAnyLabelAfterReentry() throws Exception {
        Path request = Files.writeString(root.resolve("gameplay-world.request"), "first payload");
        assertThrows(IllegalArgumentException.class, () -> FixtureProbeRequest.claim(request, "gameplay-world", RUN, NONCE, 3, "../bad"));
        assertTrue(Files.isRegularFile(request));
        FixtureProbeRequest.claim(request, "gameplay-world", RUN, NONCE, 3, "first");
        assertFalse(Files.exists(request));
        assertEquals("first payload", Files.readString(root.resolve("gameplay-world-3-first.consumed")));
        Files.writeString(request, "cannot replay");
        assertThrows(IllegalArgumentException.class, () -> FixtureProbeRequest.claim(request, "gameplay-world", RUN, NONCE, 3, "changed-label"));
        assertThrows(IllegalArgumentException.class, () -> FixtureProbeRequest.claim(request, "gameplay-world", RUN, NONCE, 2, "backwards"));
        assertTrue(Files.isRegularFile(request));
        FixtureProbeRequest.claim(request, "gameplay-world", RUN, "42345678-abcd-1234-abcd-123456789abc", 1, "fresh-session");
        assertTrue(Files.isRegularFile(root.resolve("gameplay-world-1-fresh-session.consumed")));
    }

    @Test void terminalFailurePublicationNeverReplacesAnEarlierResult() throws Exception {
        var path = root.resolve("fixture.json");
        var failed = "{\"status\":\"failed\",\"passed\":false}";
        FixtureProbeRequest.publish(path, failed);
        assertThrows(FileAlreadyExistsException.class, () -> FixtureProbeRequest.publish(path, "{\"status\":\"passed\"}"));
        assertEquals(failed, Files.readString(path));
        try (var files = Files.list(root)) { assertEquals(1, files.count()); }
    }

    @Test void lastDeviceBusTickCanQualifyButLaterMatchesNeverCan() {
        assertEquals(FixtureObservationDeadline.WAITING, FixtureObservationDeadline.evaluate(419, 420, false));
        assertEquals(FixtureObservationDeadline.MATCHED, FixtureObservationDeadline.evaluate(420, 420, true));
        assertEquals(FixtureObservationDeadline.EXPIRED, FixtureObservationDeadline.evaluate(420, 420, false));
        for (int elapsed : new int[]{421, 430}) {
            assertEquals(FixtureObservationDeadline.EXPIRED, FixtureObservationDeadline.evaluate(elapsed, 420, true));
        }
    }

    @Test void cueCallbacksCannotCrossArmOrStopAndLiveParticleBaselinesNeverReset() {
        var windows = new ProbeObservationWindow();
        long original = windows.generation();
        windows.particle("puff"); windows.particle("puff");
        long baseline = windows.lifetimeParticleCount("puff");
        windows.arm();
        assertTrue(windows.particles().isEmpty());
        assertFalse(windows.admitSource(original));
        long later = windows.generation();
        assertTrue(windows.admitSource(later));
        windows.particle("puff");
        assertEquals(1L, windows.particles().get("puff"));
        assertEquals(1, windows.lifetimeParticleCount("puff") - baseline);
        windows.stop();
        assertFalse(windows.admitSource(later));
        assertEquals(2, windows.lateSources());
    }
}
