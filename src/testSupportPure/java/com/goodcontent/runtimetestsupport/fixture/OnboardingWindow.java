package com.goodcontent.runtimetestsupport.fixture;

/** Proof is scoped to one submitted action and one continuously eligible server actor. */
public final class OnboardingWindow {
    public record Span(int first, int last) {}

    private Object action, actor;
    private int first, last;

    public Span observe(Object submittedAction, Object currentActor, int tick, boolean survival) {
        if (submittedAction == null || currentActor == null || tick < 0 || !survival) {
            clear();
            return null;
        }
        if (submittedAction != action || currentActor != actor || (long) tick != (long) last + 1) {
            action = submittedAction;
            actor = currentActor;
            first = tick;
        }
        last = tick;
        return tick - first >= 40 ? new Span(first, tick) : null;
    }

    public void clear() {
        action = null;
        actor = null;
        first = last = 0;
    }
}
