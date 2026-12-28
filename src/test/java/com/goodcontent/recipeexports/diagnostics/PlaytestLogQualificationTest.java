package com.goodcontent.recipeexports.diagnostics;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Additional pure regression coverage; a sink receipt is not a native multiplayer observation. */
final class PlaytestLogQualificationTest {
    private static final class Sink implements PlaytestLog.Sink {
        final List<String> records = new ArrayList<>();
        boolean summary = true;
        @Override public boolean enabled(String category, String level) {
            return !category.equals("summary") || summary;
        }
        @Override public void write(String category, String level, String message) {
            records.add(level + " " + message);
        }
    }

    @Test void disabledSummaryStillExpiresAggregationWithoutPublishingAFalseReceipt() {
        Sink sink = new Sink(); sink.summary = false;
        AtomicLong clock = new AtomicLong();
        PlaytestLog log = new PlaytestLog("recipe_exports", sink, clock::get, new Properties());
        log.debug("export", "dump.started", PlaytestLog.Context.server("minecraft:overworld", 1),
                "started", "operator_command", () -> "");
        assertEquals(1, log.aggregationKeys());
        clock.set(30_000_000_000L);
        log.summary("server");
        assertEquals(0, log.aggregationKeys());
        assertTrue(sink.records.stream().noneMatch(row -> row.contains("logging.summary")));
        sink.summary = true;
        log.summary("server");
        assertTrue(sink.records.stream().noneMatch(row -> row.contains("logging.summary")),
                "re-enabling summaries must not resurrect previously discarded observations");
    }

    @Test void longAggregationKeysKeepDistinctCounts() {
        Sink sink = new Sink();
        PlaytestLog log = new PlaytestLog("recipe_exports", sink, () -> 0L, new Properties());
        String category = "a".repeat(96);
        for (String reason : List.of("first", "second", "second"))
            log.debug(category, "dump", PlaytestLog.Context.server("minecraft:overworld", 1), "observed", reason, null);
        log.reset("server");
        var fields = java.util.Arrays.stream(sink.records.get(sink.records.size() - 1).split(" "))
                .filter(field -> field.startsWith("count.") || field.startsWith("count_key."))
                .map(field -> field.split("=", 2))
                .collect(java.util.stream.Collectors.toMap(pair -> pair[0], pair -> pair[1]));
        assertEquals(4, fields.size());
        var counts = new java.util.HashMap<String, Integer>();
        for (int i = 0; i < 2; i++) counts.put(fields.get("count_key." + i), Integer.parseInt(fields.get("count." + i)));
        assertEquals(java.util.Map.of(category + ".dump:first", 1, category + ".dump:second", 2), counts);
    }

    @Test void statusIsSingleAnnouncementAndCarriesFailClosedSourceIdentity() {
        Sink sink = new Sink();
        PlaytestLog log = new PlaytestLog("recipe_exports", sink, () -> 0L, new Properties());
        assertEquals("UNKNOWN", log.sourceIdentity((java.io.InputStream) null));
        log.status("common", "0.1.0", log.sourceIdentity((java.io.InputStream) null),
                () -> PlaytestLog.fields("enabled", true));
        log.status("server", "unexpected", "forged", () -> { throw new AssertionError("duplicate status evaluated"); });
        assertEquals(1, sink.records.size());
        String row = sink.records.get(0);
        assertTrue(row.startsWith("INFO BC_PLAYTEST schema=bc.playtest.v1 "));
        assertTrue(row.contains("event=logging.status"));
        assertTrue(row.contains("source=UNKNOWN"));
        assertTrue(row.contains("detail_per_minute=120"));
        assertTrue(row.contains("max_keys=256"));
        assertTrue(row.contains("trace_focus=false"));
    }

    @Test void deniedAndExpiredTraceNoticesNeverCarryTheRejectedContext() {
        for (boolean throughProbe : List.of(false, true)) {
            Sink sink = new Sink();
            AtomicLong clock = new AtomicLong();
            String uuid = "00000000-0000-0000-0000-000000000007";
            var context = new PlaytestLog.Context("server", "private:dimension", 17, uuid, "123,456,789");
            var absent = new PlaytestLog("recipe_exports", sink, clock::get, new Properties());
            if (throughProbe) assertFalse(absent.traceEnabled("export"));
            absent.trace("export", "trace.sample", context, "observed", "test", null);
            assertEquals(1, sink.records.size());
            assertTrue(sink.records.get(0).contains("focus_required"));
            Properties props = new Properties();
            props.setProperty("bc.playtest.trace.recipe_exports.dimension", context.dimension());
            props.setProperty("bc.playtest.trace.recipe_exports.subject", uuid);
            var focused = new PlaytestLog("recipe_exports", sink, clock::get, props);
            focused.trace("export", "trace.sample", context, "observed", "test", null);
            clock.set(60_000_000_000L);
            if (throughProbe) assertFalse(focused.traceEnabled("export"));
            focused.trace("export", "trace.sample", context, "observed", "test", null);
            var notices = sink.records.stream().filter(r -> r.startsWith("INFO ")).toList();
            assertEquals(2, notices.size());
            assertTrue(notices.get(1).contains("trace_expired"));
            for (String row : notices) {
                assertTrue(row.contains("side=common"));
                assertFalse(row.contains("dimension="));
                assertFalse(row.contains("subject="));
                assertFalse(row.contains("pos="));
                assertFalse(row.contains("tick="));
            }
        }
    }

    @Test void truncationDropsWholeQuotedFieldsAndLeavesTheMarkerOutsidePayload() {
        Sink sink = new Sink();
        var log = new PlaytestLog("recipe_exports", sink, () -> 0L, new Properties());
        String small = PlaytestLog.fields("preserved", "small \\\" text");
        log.event("export", "dump", "server", "observed", "test",
                () -> small + PlaytestLog.fields("large", "a \\\"\\\\".repeat(2000), "trailing", "unexpected"));
        String row = sink.records.get(0);
        assertTrue(row.endsWith(small + " truncated=true"));
        assertFalse(row.contains(" large="));
        assertFalse(row.contains(" trailing="));
        assertTrue(row.length() <= PlaytestLog.MAX_RECORD + "DEBUG ".length());
    }

    @Test void sharedServerCountersHaveNoClientTickOrLogoutSubscriber() throws Exception {
        // The class is inspected without initializing Forge or constructing a client event.
        var pending = new ArrayList<Class<?>>();
        pending.add(PlaytestDiagnostics.class);
        for (int i = 0; i < pending.size(); i++) {
            var owner = pending.get(i);
            pending.addAll(List.of(owner.getDeclaredClasses()));
            for (var method : owner.getDeclaredMethods()) for (var event : method.getParameterTypes()) {
                assertNotEquals("ClientTickEvent", event.getSimpleName());
                assertNotEquals("LoggingOut", event.getSimpleName());
            }
        }
    }

    @Test void unknownEventDataCannotInjectAnotherLogRecord() {
        Sink sink = new Sink();
        PlaytestLog log = new PlaytestLog("recipe_exports", sink, () -> 0L, new Properties());
        log.debug("export\nBC_PLAYTEST", "dump\rstarted", PlaytestLog.Context.server("minecraft:overworld", 42),
                "observed", "operator_command", () -> PlaytestLog.fields("payload", "first\nBC_PLAYTEST schema=forged\rsecond"));
        assertEquals(1, sink.records.size());
        String row = sink.records.get(0);
        assertFalse(row.contains("\n"));
        assertFalse(row.contains("\r"));
        assertTrue(row.contains("tick=42"));
        assertTrue(row.contains("dimension=minecraft:overworld"));
        assertTrue(row.contains("\\nBC_PLAYTEST"));
        assertTrue(row.length() <= PlaytestLog.MAX_RECORD + "DEBUG ".length());
    }
}
