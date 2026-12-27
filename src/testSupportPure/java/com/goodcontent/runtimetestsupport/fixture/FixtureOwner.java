package com.goodcontent.runtimetestsupport.fixture;

import java.util.Objects;

/** Binds an in-memory mutation to the original live actor/context, not just an account ID. */
public record FixtureOwner(Object actor, Object context, String run, String nonce) {
    public FixtureOwner {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(context);
        if (run == null || run.isBlank() || nonce == null || nonce.isBlank()) {
            throw new IllegalArgumentException("fixture owner requires a run and nonce");
        }
    }

    public boolean matches(Object actor, Object context, String run, String nonce) {
        return this.actor == actor && this.context == context && this.run.equals(run) && this.nonce.equals(nonce);
    }
}
