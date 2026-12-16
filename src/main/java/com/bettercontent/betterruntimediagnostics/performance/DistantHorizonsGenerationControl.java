package com.bettercontent.betterruntimediagnostics.performance;

import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue;
import com.seibel.distanthorizons.core.api.external.methods.config.common.DhApiWorldGenerationConfig;
import net.minecraftforge.fml.ModList;

public final class DistantHorizonsGenerationControl {
    private DistantHorizonsGenerationControl() {
    }

    public static DistantGenerationControl create() {
        if (!ModList.get().isLoaded("distanthorizons")) {
            return new UnavailableDistantGenerationControl("Distant Horizons not loaded");
        }
        final DhApiWorldGenerationConfig config = DhApiWorldGenerationConfig.INSTANCE;
        if (config == null) {
            return new UnavailableDistantGenerationControl("Distant Horizons config API not initialized");
        }
        final IDhApiConfigValue<Boolean> value = config.enableDistantWorldGeneration();
        return new Monitor(value::getTrueValue);
    }

    // DH owns throttling. Pass only a reader so even recovery and shutdown cannot clear an override.
    record Monitor(java.util.function.Supplier<Boolean> setting) implements DistantGenerationControl {
        @Override public boolean isAvailable() { return true; }
        @Override public boolean baseEnabled() { return Boolean.TRUE.equals(setting.get()); }
        @Override public boolean overrideActive() { return false; }
        @Override public boolean pause() { return false; }
        @Override public void resume() { }
        @Override public String description() { return "Distant Horizons 3.4.1 (read-only)"; }
    }
}
