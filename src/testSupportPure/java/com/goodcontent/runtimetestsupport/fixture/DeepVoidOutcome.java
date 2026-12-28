package com.goodcontent.runtimetestsupport.fixture;

/** Classify the native END-tick observation without driving a dimension transition. */
public record DeepVoidOutcome(boolean accepted, boolean restoreSourcePose) {
    public static boolean scopedDisable(boolean disabledCase, boolean sameTick, boolean alreadyRead,
                                        Object expectedEvent, Object currentEvent, Object expectedActor, Object currentActor) {
        return disabledCase && sameTick && !alreadyRead && expectedEvent != null && expectedActor != null
                && expectedEvent == currentEvent && expectedActor == currentActor;
    }

    public static DeepVoidOutcome classify(boolean entryExpected, boolean stillInSource, boolean reachedDeepVoid,
                                           boolean nativeEntryFlag, boolean sameTick) {
        boolean matched = entryExpected ? reachedDeepVoid && !stillInSource && nativeEntryFlag : stillInSource && !nativeEntryFlag;
        return new DeepVoidOutcome(sameTick && matched, stillInSource);
    }
}
