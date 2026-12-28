package com.goodcontent.runtimetestsupport.fixture;

/** Native frames are admissible only after the most recent uninterrupted match. */
public final class FixtureRenderMatch {
    private int first = -1, renderTick = -1, renders;
    private boolean inFrustum;

    public void match(int tick) {
        if (first < 0) first = tick;
    }

    public void invalidate() {
        first = -1;
        renderTick = -1;
        renders = 0;
        inFrustum = false;
    }

    public void render(int tick, boolean visible) {
        if (first < 0 || tick <= first) return;
        renderTick = tick;
        renders = Math.min(1000, renders + 1);
        inFrustum = visible;
    }

    public boolean ready(int tick) { return first >= 0 && tick > first; }
    public boolean framebufferReady(int tick) { return ready(tick) && renders >= 2 && inFrustum; }
    public int renderTick() { return renderTick; }
    public int renders() { return renders; }
    public boolean inFrustum() { return inFrustum; }
}
