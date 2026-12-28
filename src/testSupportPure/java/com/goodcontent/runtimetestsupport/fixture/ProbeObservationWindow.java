package com.goodcontent.runtimetestsupport.fixture;

import java.util.LinkedHashMap;
import java.util.Map;

/** Shared observation accounting; the surrounding fixture lock serializes commits and resets. */
public final class ProbeObservationWindow {
    private volatile long generation;
    private volatile boolean open = true;
    private final Map<String, Long> particles = new LinkedHashMap<>();
    private final Map<String, Long> lifetimeParticles = new LinkedHashMap<>();
    private long lateSources;

    public long generation() { return generation; }
    public boolean open() { return open; }
    public void arm() { generation++; particles.clear(); }
    public void stop() { open = false; generation++; }
    public boolean admitSource(long startedGeneration) {
        if (open && generation == startedGeneration) return true;
        lateSources++;
        return false;
    }
    public long lateSources() { return lateSources; }
    public void particle(String type) {
        if (!open) return;
        particles.merge(type, 1L, Long::sum);
        lifetimeParticles.merge(type, 1L, Long::sum);
    }
    public Map<String, Long> particles() { return Map.copyOf(particles); }
    public long lifetimeParticleCount(String type) { return lifetimeParticles.getOrDefault(type, 0L); }
}
