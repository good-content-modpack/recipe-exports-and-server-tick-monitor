package com.bettercontent.betterruntimediagnostics;

import com.bettercontent.betterruntimediagnostics.config.GovernorConfig;
import com.bettercontent.betterruntimediagnostics.performance.DistantHorizonsGenerationControl;
import com.bettercontent.betterruntimediagnostics.performance.PerformanceGovernorService;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

@Mod(RecipeGraphMod.MOD_ID)
public final class RecipeGraphMod {
    public static final String MOD_ID = "better_runtime_diagnostics";
    public static final Logger LOGGER = LogUtils.getLogger();

    public RecipeGraphMod() {
        MinecraftForge.EVENT_BUS.register(RecipeGraphCommands.class);
        // Preserve existing monitoring settings and the operator command after retiring Load Control.
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, GovernorConfig.SPEC,
                "better_exploration_load_control-common.toml");
        PerformanceGovernorService.configure(GovernorConfig::configuration, DistantHorizonsGenerationControl::create);
        MinecraftForge.EVENT_BUS.register(PerformanceGovernorService.class);
    }
}
