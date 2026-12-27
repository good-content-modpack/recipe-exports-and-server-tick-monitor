package com.goodcontent.runtimetestsupport.fixture;

/** Readiness of one native respawn action on its original network connection. */
public final class LifecycleClientProof {
    public enum Landing { PENDING, INSIDE, OUTSIDE }

    private Object connection;
    private Object original;
    private Object replacement;
    private Landing landing = Landing.PENDING;
    private boolean requested;

    public LifecycleClientProof(Object connection, Object original) {
        this.connection = java.util.Objects.requireNonNull(connection);
        this.original = java.util.Objects.requireNonNull(original);
    }

    public boolean activeOn(Object connection) { return this.connection != null && this.connection == connection; }
    public boolean requested() { return requested; }
    public boolean originalActor(Object actor) { return actor == original; }

    public boolean requestIfReady(Object connection, Object actor, boolean enabledRespawnButton, Runnable nativeRespawn) {
        if (!activeOn(connection) || actor != original || requested || !enabledRespawnButton) return false;
        requested = true; // An exceptional native call must not be sent again.
        nativeRespawn.run();
        return true;
    }

    public void positionApplied(Object connection, Object actor, boolean inside) {
        if (!activeOn(connection) || !requested || actor == null || actor == original) return;
        if (replacement == null) {
            replacement = actor;
            landing = inside ? Landing.INSIDE : Landing.OUTSIDE;
        }
    }

    public Landing landing(Object connection, Object actor) {
        return activeOn(connection) && replacement == actor ? landing : Landing.PENDING;
    }

    public void logout(Object connection) {
        if (!activeOn(connection)) return;
        this.connection = null;
        original = null;
        replacement = null;
        landing = Landing.PENDING;
    }
}
