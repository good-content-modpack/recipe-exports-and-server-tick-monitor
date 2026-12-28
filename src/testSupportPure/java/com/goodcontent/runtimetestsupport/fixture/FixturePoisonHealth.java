package com.goodcontent.runtimetestsupport.fixture;

/** Never overwrite health drift the authored poison window cannot account for. */
public final class FixturePoisonHealth {
    private final float baseline;
    private float ownedDamage;
    private boolean foreignChange;

    public FixturePoisonHealth(float baseline) { this.baseline = baseline; }

    public void damage(float amount, boolean owned) {
        if (owned && Float.isFinite(amount) && amount >= 0) ownedDamage += amount;
        else foreignChange = true;
    }

    public boolean needsRestore(float current, float maximum, boolean eligibleActor) {
        if (ownedDamage == 0) return false;
        if (!eligibleActor || foreignChange || baseline > maximum || !Float.isFinite(current)
                || Math.abs((baseline - ownedDamage) - current) > 0.001f)
            throw new IllegalStateException("refusing health restoration after unowned fixture drift");
        return true;
    }

    public float baseline() { return baseline; }
}
