package com.goodcontent.runtimetestsupport.fixture;

/** Only a natively accepted ongoing cut may suppress the game's idle release. */
public enum FixtureCutStart {
    REJECTED, IMMEDIATE, HELD;

    public static boolean activeFor(Object activePosition, Object activeFace, Object requestedPosition, Object requestedFace,
                                    java.util.function.BooleanSupplier inputStillBound) {
        if (activePosition == null) return false;
        if (!activePosition.equals(requestedPosition) || activeFace != requestedFace || !inputStillBound.getAsBoolean())
            throw new IllegalStateException("held-cut observation does not match the active target/face/session");
        return true;
    }

    public static FixtureCutStart admitted(boolean accepted, boolean destroying) {
        if (!accepted) return REJECTED;
        return destroying ? HELD : IMMEDIATE;
    }
}
