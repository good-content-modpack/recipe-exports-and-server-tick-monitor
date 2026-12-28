package com.goodcontent.recipeexports.performance;

import java.util.Objects;

/** Owns only the API override it installs; a user's base value and other API overrides are preserved. */
public final class ApiOverrideDistantGenerationControl implements DistantGenerationControl {
    private final BooleanSetting setting;
    private final String description;
    private boolean ownedOverride;

    public ApiOverrideDistantGenerationControl(final BooleanSetting setting, final String description) {
        this.setting = Objects.requireNonNull(setting);
        this.description = Objects.requireNonNull(description);
    }

    @Override public boolean isAvailable() { return true; }

    @Override public boolean baseEnabled() { return Boolean.TRUE.equals(setting.trueValue()); }

    @Override public boolean overrideActive() {
        return stillOwns(setting.apiValue());
    }

    private boolean stillOwns(Boolean current) {
        // The API exposes only the value, so only a detectable replacement can revoke ownership.
        if (!Boolean.FALSE.equals(current)) ownedOverride = false;
        return ownedOverride;
    }

    @Override
    public boolean pause() {
        boolean canInstall = baseEnabled() && setting.canBeOverridden();
        Boolean current = setting.apiValue();
        boolean owned = stillOwns(current);
        if (!canInstall) return false;
        if (owned) return true;
        if (current != null) return false;
        if (!setting.set(false)) return false;
        ownedOverride = true;
        return true;
    }

    @Override
    public void resume() {
        if (!stillOwns(setting.apiValue())) return;
        if (setting.clear()) ownedOverride = false;
        else stillOwns(setting.apiValue());
    }

    @Override public String description() { return description; }

    public interface BooleanSetting {
        Boolean trueValue();
        Boolean apiValue();
        boolean canBeOverridden();
        boolean set(boolean value);
        boolean clear();
    }
}
