package com.goodcontent.runtimetestsupport.fixture;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

/** Plans a reserved hand and two distinct grants without touching inventory. */
public record FixtureSlots(int work, List<Integer> grants) {
    public static FixtureSlots plan(boolean needsHand, IntPredicate admissible) {
        int work = -1;
        if (needsHand) {
            for (int i = 0; i < 9; i++) if (admissible.test(i)) { work = i; break; }
            if (work < 0) throw new IllegalStateException("fixture needs an empty hotbar work slot");
        }
        var grants = new ArrayList<Integer>(2);
        for (int i = 0; i < 36 && grants.size() < 2; i++) if (i != work && admissible.test(i)) grants.add(i);
        if (grants.size() != 2) throw new IllegalStateException("fixture needs two empty recipe input slots");
        return new FixtureSlots(work, List.copyOf(grants));
    }
}
