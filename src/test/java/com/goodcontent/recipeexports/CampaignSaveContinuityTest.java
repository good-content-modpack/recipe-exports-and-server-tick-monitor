package com.goodcontent.recipeexports;

import com.goodcontent.runtimetestsupport.fixture.CampaignSaveContinuity;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CampaignSaveContinuityTest {
    @Test void retainedCheckpointCannotQualifyAnOlderOrDifferentSave() {
        var original = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> CampaignSaveContinuity.resume(null, original, 18_000, 18_000));
        assertThrows(IllegalArgumentException.class, () -> CampaignSaveContinuity.resume(UUID.randomUUID(), original, 18_000, 18_000));
        assertThrows(IllegalArgumentException.class, () -> CampaignSaveContinuity.resume(original, original, 17_999, 18_000));
        assertDoesNotThrow(() -> CampaignSaveContinuity.resume(original, original, 18_000, 18_000));
        assertDoesNotThrow(() -> CampaignSaveContinuity.resume(original, original, 18_100, 18_000));
    }

    @Test void firstOnlineTickAfterRestartOrConnectionGapCannotCreditEarlierTime() {
        assertFalse(CampaignSaveContinuity.nextTick(18_000, 18_000, false));
        assertFalse(CampaignSaveContinuity.nextTick(17_899, 18_000, false));
        assertTrue(CampaignSaveContinuity.nextTick(18_007, 18_000, false));
        assertFalse(CampaignSaveContinuity.nextTick(18_007, 18_000, true));
        assertTrue(CampaignSaveContinuity.nextTick(18_001, 18_000, true));
    }
}
