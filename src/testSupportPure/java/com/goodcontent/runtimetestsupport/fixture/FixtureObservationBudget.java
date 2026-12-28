package com.goodcontent.runtimetestsupport.fixture;

import java.util.HashSet;
import java.util.Set;
import java.util.function.IntConsumer;

/** A bounded dedupe slot belongs only to an observation that was actually emitted. */
public final class FixtureObservationBudget {
    private final Set<String> observed = new HashSet<>();
    private final int limit;
    private boolean emitting;

    public FixtureObservationBudget(int limit) {
        if (limit < 1) throw new IllegalArgumentException("invalid observation budget");
        this.limit = limit;
    }

    public synchronized void publish(String key, IntConsumer emit) {
        if (emitting || observed.size() >= limit || observed.contains(key)) return;
        emitting = true;
        try {
            emit.accept(observed.size() + 1);
            observed.add(key);
        } finally {
            emitting = false;
        }
    }
}
