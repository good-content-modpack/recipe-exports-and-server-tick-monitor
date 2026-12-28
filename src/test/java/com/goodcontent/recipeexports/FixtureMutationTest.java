package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.FixtureMutation;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FixtureMutationTest {
    @Test void failureInSecondProviderDoesNotReplayCommittedFirstProvider() {
        var mutation = new FixtureMutation();
        var trace = new ArrayList<String>();
        var denied = new IllegalStateException("wireless denied");
        var actual = assertThrows(IllegalStateException.class, () -> mutation.run("rpc-wireless", () -> {
            assertEquals("rpc-wireless", mutation.action());
            trace.add("sticker extended");
            trace.add("sticker retracted");
            throw denied;
        }));
        assertSame(denied, actual);
        assertTrue(mutation.failed());
        assertEquals("rpc-wireless", mutation.action());
        assertSame(denied, assertThrows(IllegalStateException.class, () -> mutation.run("rpc-wireless", () -> {
            fail("new request must not replay the callback");
            return null;
        })).getCause());
        assertEquals(List.of("sticker extended", "sticker retracted"), trace);
    }

    @Test void successfulMutationAllowsNextPhase() {
        var mutation = new FixtureMutation();
        assertEquals("prepared", mutation.run("start", () -> "prepared"));
        assertNull(mutation.action());
        assertEquals("closed", mutation.run("finish", () -> "closed"));
        assertFalse(mutation.failed());
    }
}
