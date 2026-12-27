package com.goodcontent.runtimetestsupport.fixture;

import java.util.function.BiPredicate;

/** Equal data does not confer ownership of a replacement object. */
public record FixtureAsset<I, S>(I instance, S expected) {
    public boolean matches(I observed, S state, BiPredicate<S, S> sameState) {
        return instance == observed && sameState.test(expected, state);
    }
}
