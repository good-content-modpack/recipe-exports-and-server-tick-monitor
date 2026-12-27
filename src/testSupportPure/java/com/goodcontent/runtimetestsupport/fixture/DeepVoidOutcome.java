package com.goodcontent.runtimetestsupport.fixture;

/** Classify the native END-tick observation without driving a dimension transition. */
public record DeepVoidOutcome(boolean accepted, boolean restoreSourcePose) {
    public static DeepVoidOutcome classify(boolean entryExpected, boolean stillInSource, boolean reachedDeepVoid,
                                           boolean nativeEntryFlag, boolean sameTick) {
        boolean matched = entryExpected ? reachedDeepVoid && !stillInSource && nativeEntryFlag : stillInSource && !nativeEntryFlag;
        return new DeepVoidOutcome(sameTick && matched, stillInSource);
    }
}
