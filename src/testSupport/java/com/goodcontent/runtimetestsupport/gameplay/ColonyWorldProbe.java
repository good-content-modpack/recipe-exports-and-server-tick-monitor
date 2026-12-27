package com.goodcontent.runtimetestsupport.gameplay;

import com.accbdd.complicated_bees.bees.Species;
import com.accbdd.complicated_bees.bees.GeneticHelper;
import com.accbdd.complicated_bees.bees.gene.enums.EnumTemperature;
import com.accbdd.complicated_bees.bees.gene.enums.EnumHumidity;
import com.accbdd.complicated_bees.block.entity.ApiaryBlockEntity;
import com.accbdd.complicated_bees.block.entity.BeeNestBlockEntity;
import com.accbdd.complicated_bees.registry.BlocksRegistration;
import com.accbdd.complicated_bees.registry.ItemsRegistration;
import com.accbdd.complicated_bees.registry.SpeciesRegistration;
import com.goodcontent.recipeexports.RecipeGraphMod;
import com.goodcontent.runtimetestsupport.fixture.FixtureAsset;
import com.goodcontent.runtimetestsupport.fixture.FixtureCleanup;
import com.goodcontent.runtimetestsupport.fixture.FixtureOwner;
import com.goodcontent.visibleforaging.compat.bees.ColonyActivity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Authored real native colonies, not a replacement activity predicate or pollination test. */
@Mod.EventBusSubscriber(modid = "better_runtime_test_support")
public final class ColonyWorldProbe {
    public static final BlockPos POS = new BlockPos(1_000_008, 316, 1_000_000);
    private static final BlockPos FLOWER = POS.north();
    private static Session active;
    private static final class Session {
        final ServerLevel level;
        final FixtureOwner owner;
        final Map<BlockPos, OwnedCell> cells = new LinkedHashMap<>();
        String state, requestedSpecies;
        Session(ServerPlayer player, String state, String species) {
            level = player.serverLevel();
            owner = new FixtureOwner(player, level, run(), nonce());
            this.state = state;
            requestedSpecies = species;
        }
    }
    private record OwnedCell(FixtureAsset<BlockEntity, BlockState> asset) {
        BlockEntity entity() { return asset.instance(); }
        boolean matches(ServerLevel level, BlockPos pos) {
            return level.hasChunkAt(pos) && asset.matches(level.getBlockEntity(pos), level.getBlockState(pos), (a, b) -> a == b);
        }
    }
    private static String run() { return System.getProperty("bc.pack_test.diagnostics.run_id"); }
    private static String nonce() { return System.getProperty("bc.pack_test.gameplay_world.nonce"); }
    private ColonyWorldProbe() {}
    public static Map<String, Object> setup(ServerPlayer p, String kind) {
        return setup(p, kind, "complicated_bees:forest");
    }
    public static Map<String, Object> setup(ServerPlayer p, String kind, String speciesId) {
        if (!List.of("occupied-nest", "empty-nest", "active-apiary", "inactive-apiary", "clear").contains(kind))
            throw new IllegalStateException("unknown colony fixture");
        Species selected = kind.equals("occupied-nest") || kind.equals("active-apiary") ? selectedSpecies(speciesId) : Species.INVALID;
        var level = p.serverLevel();
        Session previous = active;
        boolean clear = kind.equals("clear");
        if (previous != null) {
            requireOwner(previous, p);
            previous.cells.forEach((pos, cell) -> {
                if (!cell.matches(level, pos)) throw new IllegalStateException("owned colony footprint changed at " + pos);
            });
        }
        if (!clear) {
            if (previous == null || !previous.cells.containsKey(POS)) requireAir(level, POS);
            if (kind.equals("active-apiary") && (previous == null || !previous.cells.containsKey(FLOWER))) requireAir(level, FLOWER);
        }
        if (previous != null) {
            var failure = remove(previous, List.copyOf(previous.cells.keySet()), null);
            if (failure != null) throw failure;
            active = null;
        }
        if (clear) return Map.of("cleared", true);
        var current = new Session(p, kind, selected == Species.INVALID ? "invalid" : speciesId);
        try {
            if (kind.endsWith("nest")) {
                var nest = (BeeNestBlockEntity) place(current, POS, BlocksRegistration.BEE_NEST.get().defaultBlockState());
                nest.setSpecies(selected); nest.setChanged();
                level.sendBlockUpdated(POS, level.getBlockState(POS), level.getBlockState(POS), 3);
            } else {
                var apiary = (ApiaryBlockEntity) place(current, POS, BlocksRegistration.APIARY.get().defaultBlockState());
                if (kind.equals("active-apiary")) {
                    place(current, FLOWER, Blocks.DANDELION.defaultBlockState());
                    var species = selected;
                    apiary.getBeeItems().setStackInSlot(0, species.toStack(ItemsRegistration.QUEEN.get()));
                    apiary.getLogic().setLevel(level); apiary.getLogic().rebuildFlowerCache(); apiary.getLogic().checkConditions();
                }
            }
            active = current;
            p.teleportTo(level, POS.getX() + .5, 316, POS.getZ() + 5.5, 180, 5);
            return observe(p);
        } catch (RuntimeException failure) {
            active = null;
            throw remove(current, List.copyOf(current.cells.keySet()), failure);
        }
    }

    private static void requireOwner(Session session, ServerPlayer p) {
        if (session == null || !session.owner.matches(p, p.serverLevel(), run(), nonce()))
            throw new IllegalStateException("no owned colony fixture for this actor, level and run");
    }

    private static BlockEntity requireColony(Session s, ServerPlayer p) {
        requireOwner(s, p);
        var cell = s.cells.get(POS);
        if (cell == null || cell.entity() == null || !cell.matches(s.level, POS))
            throw new IllegalStateException("original colony block entity no longer present");
        return cell.entity();
    }

    private static void requireAir(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos) || !level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
            throw new IllegalStateException("colony fixture would replace a foreign or unloaded cell at " + pos);
    }

    private static BlockEntity place(Session s, BlockPos pos, BlockState state) {
        requireAir(s.level, pos);
        if (!s.level.setBlock(pos, state, 3) || s.level.getBlockState(pos) != state)
            throw new IllegalStateException("colony fixture placement failed at " + pos);
        var entity = s.level.getBlockEntity(pos);
        s.cells.put(pos, new OwnedCell(new FixtureAsset<>(entity, state)));
        return entity;
    }

    private static RuntimeException remove(Session s, List<BlockPos> positions, RuntimeException failure) {
        return FixtureCleanup.restoreReverse(failure, positions, pos -> {
            var cell = s.cells.get(pos);
            if (!cell.matches(s.level, pos)) throw new IllegalStateException("refusing to remove replaced colony fixture cell " + pos);
            if (!s.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)) throw new IllegalStateException("colony fixture cleanup failed at " + pos);
            s.cells.remove(pos);
        });
    }

    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        Session current = active;
        if (current == null || current.level.getServer() != event.getServer()) return;
        active = null;
        var failure = remove(current, List.copyOf(current.cells.keySet()), null);
        if (failure != null) RecipeGraphMod.LOGGER.error("Owned colony could not be fully restored before save; preserving unproven cells", failure);
    }
    private static Species selectedSpecies(String id) {
        if (!List.of("complicated_bees:forest", "complicated_bees:plains").contains(id))
            throw new IllegalStateException("Only the two approved native species are fixture inputs");
        Species species = SpeciesRegistration.getFromResourceLocation(ResourceLocation.tryParse(id));
        if (species == null || species == Species.INVALID) throw new IllegalStateException("Requested native species missing: " + id);
        return species;
    }
    /** Existing native block entity, native setter/factory only; never edits genes or eligibility. */
    public static Map<String, Object> changeSpecies(ServerPlayer p, String id) {
        Session current = active;
        var entity = requireColony(current, p);
        if (current.cells.keySet().stream().anyMatch(pos -> !POS.equals(pos) && !FLOWER.equals(pos)))
            throw new IllegalStateException("Species change requires a single authored colony");
        Species species = id.equals("invalid") ? Species.INVALID : selectedSpecies(id);
        var level = current.level;
        if (entity instanceof BeeNestBlockEntity nest) {
            nest.setSpecies(species);
            current.state = species == Species.INVALID ? "empty-nest" : "occupied-nest";
        } else if (entity instanceof ApiaryBlockEntity apiary) {
            apiary.getBeeItems().setStackInSlot(0, species == Species.INVALID ? net.minecraft.world.item.ItemStack.EMPTY
                    : species.toStack(ItemsRegistration.QUEEN.get()));
            current.state = species == Species.INVALID ? "inactive-apiary" : "active-apiary";
            // Native notifications handle condition invalidation; do not force activity, climate or genes.
        } else throw new IllegalStateException("Authored native colony absent");
        current.requestedSpecies = id;
        entity.setChanged();
        level.sendBlockUpdated(POS, level.getBlockState(POS), level.getBlockState(POS), 3);
        if (level.getBlockEntity(POS) != entity) throw new IllegalStateException("Species change replaced native block entity");
        var result = new java.util.LinkedHashMap<String, Object>(observe(p));
        result.put("same_native_block_entity", true);
        return result;
    }
    public static Map<String, Object> dense(ServerPlayer p) {
        Session current = active;
        requireColony(current, p);
        if (!"occupied-nest".equals(current.state) || current.cells.size() != 1)
            throw new IllegalStateException("dense native workload needs one fresh occupied nest");
        var level = current.level;
        var species = selectedSpecies("complicated_bees:forest");
        var footprint = new ArrayList<BlockPos>();
        for (int dx = -7; dx <= 7; dx++) for (int dz = -7; dz <= 7; dz++) for (int dy = 0; dy < 3; dy++) {
            var pos = POS.offset(dx, dy, dz);
            if (pos.equals(POS)) continue;
            requireAir(level, pos);
            footprint.add(pos);
        }
        try {
            for (var pos : footprint) {
                ((BeeNestBlockEntity) place(current, pos, BlocksRegistration.BEE_NEST.get().defaultBlockState())).setSpecies(species);
                level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), 3);
            }
            p.teleportTo(level, POS.getX() + .5, 316, POS.getZ() + 20.5, 180, 5);
        } catch (RuntimeException failure) {
            throw remove(current, footprint.stream().filter(current.cells::containsKey).toList(), failure);
        }
        return Map.of("native_occupied_nests", current.cells.size(), "origin", "675 real native colony block entities; more than production scan limit512", "scan_limit", 512);
    }
    public static Map<String, Object> observe(ServerPlayer p) {
        Session current = active;
        var entity = requireColony(current, p);
        String state = current.state, requestedSpecies = current.requestedSpecies;
        boolean occupied;
        if (entity instanceof BeeNestBlockEntity nest) occupied = nest.getSpecies() != Species.INVALID;
        else if (entity instanceof ApiaryBlockEntity apiary) {
            apiary.getLogic().checkConditions();
            occupied = apiary.getBeeItems().getStackInSlot(0).is(ItemsRegistration.QUEEN.get())
                && apiary.getLogic().isQueenSatisfied() && apiary.getOutputBuffer().isEmpty();
            if (!(entity instanceof ColonyActivity activity) || activity.betterCompat$colonyActive() != occupied)
                throw new IllegalStateException("native colony activity mixin differs from independent queen/conditions/buffer predicate");
        } else throw new IllegalStateException("native colony block entity absent");
        boolean expected = state.equals("occupied-nest") || state.equals("active-apiary");
        var result = new java.util.LinkedHashMap<String, Object>(Map.of("state", state, "ready", occupied == expected, "native_occupied", occupied,
            "native_entity", entity.getClass().getName(), "native_day", p.serverLevel().isDay(),
            "native_rain", p.serverLevel().isRainingAt(POS.above()), "native_biome", p.serverLevel().getBiome(POS).unwrapKey().orElseThrow().location().toString(),
            "position", List.of(POS.getX(), POS.getY(), POS.getZ())));
        Species species = Species.INVALID;
        boolean queenPresent = false, satisfied = false, outputEmpty = true, genomeChecked = false;
        if (entity instanceof BeeNestBlockEntity nest) species = nest.getSpecies();
        if (entity instanceof ApiaryBlockEntity apiary) {
            var queen = apiary.getBeeItems().getStackInSlot(0);
            queenPresent = queen.is(ItemsRegistration.QUEEN.get());
            satisfied = apiary.getLogic().isQueenSatisfied(); outputEmpty = apiary.getOutputBuffer().isEmpty();
            // Independent NONSHIPPING native oracle only. Never introduce this decode into production.
            if (queenPresent && queen.getTag() != null) {
                var before = queen.getTag().copy();
                species = GeneticHelper.getSpecies(queen, true);
                if (!before.equals(queen.getTag())) throw new IllegalStateException("Native appearance oracle mutated authored queen tags");
                genomeChecked = true;
            }
        }
        boolean speciesKnown = species != null && species != Species.INVALID;
        String nativeId = speciesKnown ? SpeciesRegistration.getResourceLocation(species).toString() : "invalid";
        int nativeRgb = speciesKnown ? species.getColor() : -1;
        if (speciesKnown && (nativeRgb < 0 || nativeRgb > 0xffffff)) throw new IllegalStateException("Native body color not RGB24");
        boolean cosmeticActive = entity instanceof BeeNestBlockEntity ? occupied
                : entity instanceof ColonyActivity activity && activity.betterCompat$colonyActive();
        boolean known = entity instanceof BeeNestBlockEntity ? speciesKnown
                : entity instanceof ColonyActivity activity && activity.betterCompat$colonyColorKnown();
        int cosmeticRgb = entity instanceof BeeNestBlockEntity ? (speciesKnown ? nativeRgb : 0)
                : entity instanceof ColonyActivity activity ? activity.betterCompat$colonyColor() : 0;
        var temperature = EnumTemperature.getFromPosition(p.serverLevel(), POS);
        var humidity = EnumHumidity.getFromPosition(p.serverLevel(), POS);
        result.put("requested_species_id", requestedSpecies); result.put("native_species_id", nativeId);
        result.put("native_body_rgb", nativeRgb); result.put("native_nest_rgb", speciesKnown ? species.getNestColor() : -1);
        result.put("native_queen_present", queenPresent); result.put("native_queen_satisfied", satisfied);
        result.put("native_output_empty", outputEmpty); result.put("native_genome_oracle_checked", genomeChecked); result.put("native_genome_oracle_unchanged", genomeChecked);
        result.put("native_temperature", temperature.name()); result.put("native_humidity", humidity.name());
        result.put("shared_species_climate", temperature == EnumTemperature.NORMAL && humidity == EnumHumidity.NORMAL);
        result.put("native_dandelion_present", p.serverLevel().getBlockState(POS.north()).is(Blocks.DANDELION));
        result.put("cosmetic_active", cosmeticActive); result.put("cosmetic_color_known", known); result.put("cosmetic_body_rgb", cosmeticRgb);
        result.put("appearance_ready", occupied == expected && nativeId.equals(requestedSpecies)
                && (expected ? known && cosmeticRgb == nativeRgb : !known && cosmeticRgb == 0));
        return result;
    }
}
