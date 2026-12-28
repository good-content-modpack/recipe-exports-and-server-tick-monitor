package com.goodcontent.runtimetestsupport.fixture;

import java.util.Objects;
import java.util.function.Supplier;

/** Marks a native transaction before any side effects. Failed transactions cannot be retried. */
public final class FixtureMutation {
    private String active;
    private RuntimeException failure;

    public <T> T run(String action, Supplier<T> operation) {
        if (active != null || failure != null) throw new IllegalStateException("fixture mutation cannot replay: " + active, failure);
        active = Objects.requireNonNull(action);
        try {
            T result = operation.get();
            active = null;
            return result;
        } catch (RuntimeException problem) {
            failure = problem;
            throw problem;
        }
    }

    public String action() { return active; }
    public boolean failed() { return failure != null; }
}
