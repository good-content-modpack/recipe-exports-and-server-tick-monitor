package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.FixtureReceipt;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class FixtureReceiptTest {
    private static final String RUNTIME = "a".repeat(64);
    private static final String TRADER = """
            {"schema":"bc.gameplay_trader_restart.v1","run":"unit","nonce":"nonce","player":"player","world":"/fixture/world",
             "clientHash":"client","serverHash":"server","runtimeHash":"%s","supportHash":"support",
             "trader":"trader","fireBlock":"minecraft:campfire","process":7,"expiry":400,"post":20,"fire":25,"nativeTick":100,"countdown":10}
            """.formatted(RUNTIME);
    private static final String CAMPAIGN = """
            {"schema":"bc.observed_campaign_presence.v1","history_origin":"observed_native_online_ticks",
             "run":"unit","nonce":"nonce","player":"player","world":"/fixture/world","worldIdentity":"unit-save",
             "candidateClient":"client","candidateServer":"server","runtimeHash":"runtime","supportHash":"support",
             "beforeFamiliar":false,"halfFamiliar":false,"resumeFamiliar":false,"finalFamiliar":false,"half":true,"resumed":false,"complete":false,
             "offline_ticks_counted":0,"firstTicks":18000,"firstNanos":900000000000,"lastNativeTick":18300,
             "firstNativeStart":300,"firstNativeEnd":18300,"firstMonotonicStart":-1000000000,"firstMonotonicEnd":901000000000,
             "secondTicks":0,"secondNanos":0,"secondNativeStart":0,"secondNativeEnd":0,"secondMonotonicStart":0,"secondMonotonicEnd":0}
            """;

    @Test void traderMustExplicitlyBindTheRuntimeAndValidNativeClock() throws Exception {
        assertDoesNotThrow(() -> FixtureReceipt.trader(FixtureReceipt.parse(TRADER), RUNTIME));
        var missingSchema = FixtureReceipt.parse(TRADER);
        missingSchema.remove("schema");
        assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.trader(missingSchema, RUNTIME));
        var missingPid = FixtureReceipt.parse(TRADER);
        missingPid.remove("process");
        assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.trader(missingPid, RUNTIME));
        var missingClock = FixtureReceipt.parse(TRADER);
        missingClock.remove("nativeTick");
        assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.trader(missingClock, RUNTIME));
        assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.trader(FixtureReceipt.parse(TRADER), "b".repeat(64)));
        for (String bad : new String[]{TRADER.replace("\"nativeTick\":100", "\"nativeTick\":400"),
                TRADER.replace("\"nativeTick\":100", "\"nativeTick\":\"100\""), TRADER.replace("\"process\":7", "\"process\":0")}) {
            assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.trader(FixtureReceipt.parse(bad), RUNTIME));
        }
    }

    @Test void campaignWitnessNeedsExplicitTypedFieldsAndCredibleNativeSpan() throws Exception {
        assertDoesNotThrow(() -> FixtureReceipt.campaign(FixtureReceipt.parse(CAMPAIGN), 900000000000L));
        var missing = FixtureReceipt.parse(CAMPAIGN);
        missing.remove("firstNativeStart");
        assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.campaign(missing, 900000000000L));
        for (String bad : new String[]{CAMPAIGN.replace("\"firstNativeStart\":300", "\"firstNativeStart\":1000"),
                CAMPAIGN.replace("\"firstMonotonicEnd\":901000000000", "\"firstMonotonicEnd\":890000000000"),
                CAMPAIGN.replace("\"offline_ticks_counted\":0", "\"offline_ticks_counted\":1"),
                CAMPAIGN.replace("\"resumed\":false", "\"resumed\":\"false\"")}) {
            assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.campaign(FixtureReceipt.parse(bad), 900000000000L));
        }
    }

    @Test void duplicateAndCoercedNumbersAreRejectedAtParseBoundary() {
        assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.parse("{\"tick\":12,\"tick\":11}"));
        assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.parse("{\"tick\":12.0}"));
        assertThrows(IllegalArgumentException.class, () -> FixtureReceipt.parse("{\"tick\":9223372036854775808}"));
    }
}
