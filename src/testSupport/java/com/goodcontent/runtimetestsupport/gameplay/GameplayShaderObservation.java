package com.goodcontent.runtimetestsupport.gameplay;

import com.goodcontent.runtimetestsupport.fixture.FixtureShaderFile;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraftforge.fml.ModList;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Exact Oculus 1.8.0 public typed API observations only. Never toggles/reloads or patches rendering. */
public final class GameplayShaderObservation {
    public static final String EXPECTED_PACK = "ComplementaryReimagined_r5.8.1.zip";
    private GameplayShaderObservation() {}
    public static Map<String, Object> observe(boolean required) throws Exception {
        Map<String, Object> result = new LinkedHashMap<>();
        boolean loaded = ModList.get().isLoaded("oculus");
        result.put("oculus_loaded", loaded);
        if (!loaded) {
            if (required) throw new IllegalStateException("required pinned Oculus is not loaded");
            result.put("verdict", "UNAVAILABLE"); return result;
        }
        String version = ModList.get().getModContainerById("oculus").map(mod -> mod.getModInfo().getVersion().toString()).orElse(null);
        result.put("oculus_version", version == null ? "unknown" : version);
        if (!FixtureShaderFile.admitsOculusVersion(version, required)) {
            result.put("verdict", "UNAVAILABLE");
            return result;
        }
        var api = IrisApi.getInstance();
        boolean enabled = api.getConfig().areShadersEnabled();
        boolean inUse = api.isShaderPackInUse();
        boolean fallback = Iris.isFallback();
        boolean error = Iris.getStoredError().isPresent();
        String name = Iris.getCurrentPackName();
        result.put("iris_version", Iris.getVersion()); result.put("api_minor_revision", api.getMinorApiRevision());
        result.put("enabled", enabled); result.put("in_use", inUse); result.put("fallback", fallback);
        result.put("native_pack_present", Iris.getCurrentPack().isPresent()); result.put("native_pack_name", name);
        result.put("shadow_pass", api.isRenderingShadowPass()); result.put("stored_error", error);
        if (error) result.put("error_message", String.valueOf(Iris.getStoredError().orElseThrow().getMessage()));
        if (inUse && EXPECTED_PACK.equals(name)) {
            Path directory = Iris.getShaderpacksDirectory().toAbsolutePath().normalize();
            Path pack = directory.resolve(name).normalize();
            Path expected = net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().toAbsolutePath().normalize().resolve("shaderpacks");
            if (!directory.equals(expected) || !pack.getParent().equals(directory))
                throw new IllegalStateException("active shaderpack is outside the candidate's native shader directory");
            // Only the launch controller may supply this candidate digest, never
            // the mutable capture request or the file being checked.
            String pinned = System.getProperty("bc.pack_test.diagnostics.shaderpack_sha256", "");
            String actual = FixtureShaderFile.observe(pack, pinned, required);
            result.put("pack_sha256", actual);
            result.put("pack_sha256_origin", "on-disk ZIP immediately before capture; loaded bytes not verified at shader load time");
            result.put("matches_trusted_launch_digest", actual.equals(pinned));
            if (actual.equals(pinned)) {
                result.put("pack_version", "5.8.1");
                result.put("version_origin", "trusted candidate digest and selected native filename; loaded program identity unproven");
            }
        }
        if (required && (!enabled || !inUse || fallback || error || !Iris.getCurrentPack().isPresent()
                || !EXPECTED_PACK.equals(name) || api.isRenderingShadowPass()))
            throw new IllegalStateException("required native shaderpack failed/disabled/fallback: " + result);
        result.put("verdict", inUse && !fallback && !error ? "ACTIVE_NATIVE_SHADERPACK" : "NOT_ACTIVE");
        return result;
    }
}
