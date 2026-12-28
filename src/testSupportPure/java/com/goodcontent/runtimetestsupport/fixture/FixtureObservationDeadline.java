package com.goodcontent.runtimetestsupport.fixture;

/** An observation at the exact deadline can qualify; an overdue one never can. */
public enum FixtureObservationDeadline {
    WAITING, MATCHED, EXPIRED;

    public static FixtureObservationDeadline evaluate(int elapsed, int timeout, boolean matched) {
        if (elapsed > timeout) return EXPIRED;
        if (matched) return MATCHED;
        return elapsed == timeout ? EXPIRED : WAITING;
    }
}
