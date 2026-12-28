package com.goodcontent.runtimetestsupport.fixture;

import java.util.UUID;

/** A measurement checkpoint cannot establish the identity or time of the save that reopened it. */
public final class CampaignSaveContinuity {
    private CampaignSaveContinuity() {}

    public static void resume(UUID savedIdentity, UUID claimedIdentity, long gameTime, long lastCreditedTick) {
        if (savedIdentity == null || !savedIdentity.equals(claimedIdentity))
            throw new IllegalArgumentException("campaign checkpoint does not match native save identity");
        if (lastCreditedTick <= 0 || gameTime < lastCreditedTick)
            throw new IllegalArgumentException("native save game time predates campaign checkpoint");
    }

    public static boolean nextTick(long gameTime, long lastCreditedTick, boolean continuingVisit) {
        return gameTime > lastCreditedTick && (!continuingVisit || gameTime - lastCreditedTick == 1);
    }
}
