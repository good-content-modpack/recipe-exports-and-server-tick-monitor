package com.goodcontent.runtimetestsupport.fixture;

import java.util.ArrayList;
import java.util.Collection;
import java.util.function.Consumer;

/** Keeps the first failure while giving every independent restoration a chance to run. */
public final class FixtureCleanup {
    private FixtureCleanup() {}

    public static <T> RuntimeException restoreReverse(RuntimeException failure, Collection<T> edits, Consumer<T> restore) {
        var snapshot = new ArrayList<>(edits);
        for (int i = snapshot.size() - 1; i >= 0; i--) {
            T edit = snapshot.get(i);
            failure = attemptAll(failure, () -> restore.accept(edit));
        }
        return failure;
    }

    public static RuntimeException attemptAll(RuntimeException failure, Runnable... restorations) {
        for (Runnable restoration : restorations) {
            try {
                restoration.run();
            } catch (RuntimeException cleanup) {
                if (failure == null) failure = cleanup;
                else if (failure != cleanup) failure.addSuppressed(cleanup);
            }
        }
        return failure;
    }
}
