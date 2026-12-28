package com.goodcontent.recipeexports.performance;

import java.util.Objects;

public final class PerformanceGovernor {
    private final PerformanceGovernorPolicy policy;
    private final DistantGenerationControl distantGeneration;
    private boolean pauseApplied;
    private String lastReason = "warming up";

    public PerformanceGovernor(
            final PerformanceGovernorPolicy.Settings settings,
            final DistantGenerationControl distantGeneration) {
        this.policy = new PerformanceGovernorPolicy(settings);
        this.distantGeneration = Objects.requireNonNull(distantGeneration);
    }

    public Transition sample(final double milliseconds) {
        final PerformanceGovernorPolicy.Decision decision = policy.sample(milliseconds);
        lastReason = decision.reason();
        if (decision.action() == PerformanceGovernorPolicy.Action.NONE) return Transition.NONE;
        try {
            if (decision.action() == PerformanceGovernorPolicy.Action.PAUSE) {
                if (!pauseApplied) pauseApplied = distantGeneration.pause();
                return pauseApplied ? Transition.PAUSED : Transition.PAUSE_SKIPPED;
            }
            if (!pauseApplied) return Transition.RECOVERED_WITHOUT_OVERRIDE;
            distantGeneration.resume();
            pauseApplied = false;
            return Transition.RESUMED;
        } catch (RuntimeException | LinkageError error) {
            lastReason = "Distant Horizons API failure: " + error.getClass().getSimpleName();
            return Transition.ADAPTER_FAILED;
        }
    }

    public void close() { closeObserved(); }

    boolean closeObserved() {
        try {
            distantGeneration.resume();
            pauseApplied = false;
            return true;
        } catch (RuntimeException | LinkageError error) {
            // Failure remains visible even at INFO; shutdown is never blocked.
            org.slf4j.LoggerFactory.getLogger("bc.playtest.recipe_exports.failure")
                .warn("Distant Horizons override clear failed during shutdown", error);
            return false;
        }
    }

    public Status status() {
        try {
            return new Status(
                    policy.snapshot(),
                    policy.isPaused(),
                    distantGeneration.isAvailable(),
                    distantGeneration.baseEnabled(),
                    distantGeneration.overrideActive(),
                    distantGeneration.description(),
                    lastReason);
        } catch (RuntimeException | LinkageError error) {
            return new Status(
                    policy.snapshot(), policy.isPaused(), false, false, false,
                    error.getClass().getSimpleName(), lastReason);
        }
    }

    public record Status(
            TickBudgetWindow.Snapshot tickTimes,
            boolean budgetPaused,
            boolean adapterAvailable,
            boolean distantGenerationBaseEnabled,
            boolean overrideActive,
            String adapter,
            String lastReason) {
    }

    public enum Transition {
        NONE,
        PAUSED,
        PAUSE_SKIPPED,
        RECOVERED_WITHOUT_OVERRIDE,
        RESUMED,
        ADAPTER_FAILED
    }
}
