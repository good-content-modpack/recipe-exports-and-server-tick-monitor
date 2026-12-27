package com.goodcontent.runtimetestsupport.fixture;

/** A completed action is evidence only on the live connection where it was submitted. */
public final class OnboardingAttempt {
    private Object connection;
    private Object binding;
    private boolean complete;

    public boolean submittedOn(Object connection, Object binding) {
        return this.connection != null && this.connection == connection && this.binding.equals(binding);
    }

    public boolean completeOn(Object connection, Object binding) {
        return complete && submittedOn(connection, binding);
    }

    public void submitted(Object connection, Object binding) {
        this.connection = java.util.Objects.requireNonNull(connection);
        this.binding = java.util.Objects.requireNonNull(binding);
        complete = false;
    }

    public boolean confirm(Object connection, Object binding, boolean observedSurvival, boolean selectionRequired) {
        if (!submittedOn(connection, binding) || complete || !observedSurvival || selectionRequired) return false;
        complete = true;
        return true;
    }

    public void logout(Object connection) {
        if (this.connection != connection) return;
        this.connection = null;
        binding = null;
        complete = false;
    }
}
