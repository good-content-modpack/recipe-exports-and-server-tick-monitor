package com.goodcontent.recipeexports;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.item.crafting.Ingredient;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReflectiveFamilyEvidenceUnitTest {
    interface DefaultDisplay { default String display() { return "interface"; } }
    static class DefaultRecipe implements DefaultDisplay {}
    static class BrokenOverride implements DefaultDisplay {
        @Override public String display() { throw new IllegalStateException("native failure"); }
    }

    @Test void inheritedDefaultsAreReadableButThrowingOverridesRemainUnavailable() {
        assertEquals("interface", ReflectiveRecipeFamilyAdapter.invokeNoArg(new DefaultRecipe(), "display"));
        assertFalse(ReflectiveRecipeFamilyAdapter.readAccessor(new BrokenOverride(), "display").read());
        assertFalse(ReflectiveRecipeFamilyAdapter.readAccessor(new DefaultRecipe(), "missing").read());
    }

    @Test void probabilityCannotSilentlyBecomeCertaintyOrEscapeItsRange() {
        for (double chance : List.of(Double.NaN, Double.POSITIVE_INFINITY, -0.001, 1.001)) {
            var edge = new JsonObject();
            assertFalse(ReflectiveRecipeFamilyAdapter.addChance(edge, chance));
            assertFalse(edge.has("chance"));
        }
        for (double value : List.of(0.0, 0.25, 1.0)) {
            var edge = new JsonObject();
            assertTrue(ReflectiveRecipeFamilyAdapter.addChance(edge, value));
            if (value == 1.0) assertFalse(edge.has("chance"));
            else assertEquals(value, edge.get("chance").getAsDouble());
        }
    }

    static class TagSelector extends Ingredient {
        private final JsonElement json;
        TagSelector(String tag) {
            super(Stream.empty());
            json = JsonParser.parseString("{\"tag\":\"test:" + tag + "\",\"count\":1}");
        }
        @Override public JsonElement toJson() { return json.deepCopy(); }
        @Override public boolean isEmpty() { return false; }
    }
    static class ToolRecipe {
        public List<?> getRollableResults() { return List.of(); }
        public Ingredient getTool() { return new TagSelector("knife"); }
    }
    static class BrokenToolRecipe extends ToolRecipe {
        @Override public Ingredient getTool() { throw new IllegalStateException("provider unavailable"); }
    }

    @Test void provenReusableToolIsNotABilledSlotAndMissingToolIsDiagnosed() {
        for (Object recipe : List.of(new ToolRecipe(), new BrokenToolRecipe(), new Object(),
                new ToolRecipe() { @Override public Ingredient getTool() { return Ingredient.EMPTY; } })) {
            var adapter = new ReflectiveRecipeFamilyAdapter.Collector();
            adapter.rollableToolRecipe(recipe, "native_cutting", "test", "getStack", "getChance");
            var result = adapter.result();
            assertTrue(result.inputGroups().isEmpty());
            assertTrue(result.inputs().isEmpty());
            if (recipe.getClass() == ToolRecipe.class) {
                assertEquals(1, result.catalysts().size());
                assertFalse(result.evidence().toString().contains("required tool unavailable"));
            } else {
                assertTrue(result.catalysts().isEmpty());
                assertTrue(result.evidence().toString().contains("getTool(): required tool unavailable"));
            }
        }
    }

    static class GoetyLike {
        public Ingredient getInput() { return new TagSelector("reagent"); }
        public Object getEntityType() { return null; }
        public Object getEntityTypeTag() { return null; }
        public int getSoulCost() { return 2; }
        public int getDuration() { return 3; }
        public int getCapacityExtra() { return 4; }
    }

    @Test void exactAccessorsOwnReagentGroupAndOnlyConfirmedAbsenceIsUnrestricted() {
        for (String type : List.of("com.Polarice3.Goety.common.crafting.BrewingRecipe",
                "com.Polarice3.Goety.common.crafting.SoulAbsorberRecipes",
                "io.redspace.ironsspellbooks.recipe_types.alchemist_cauldron.BrewAlchemistCauldronRecipe")) {
            assertTrue(ReflectiveRecipeFamilyAdapter.ownsHandledAccessors(type));
        }
        assertFalse(ReflectiveRecipeFamilyAdapter.ownsHandledAccessors("test.ForeignRecipe"));
        for (GoetyLike recipe : List.of(new GoetyLike(),
                new GoetyLike() { @Override public Object getEntityTypeTag() { throw new IllegalStateException("provider failure"); } },
                new GoetyLike() { @Override public Object getEntityType() { return "not-an-entity"; } })) {
            var adapter = new ReflectiveRecipeFamilyAdapter.Collector();
            adapter.goetyBrewing(recipe);
            var result = adapter.result();
            assertEquals(1, result.inputGroups().size());
            assertEquals(1, result.inputs().size());
            JsonObject effect = result.effects().get(0).getAsJsonObject();
            if (recipe.getClass() == GoetyLike.class) {
                assertEquals("unrestricted", effect.get("entity_selector").getAsString());
            } else {
                assertFalse(effect.has("entity_selector"));
                assertTrue(result.evidence().toString().contains("selector unavailable"));
            }
        }
    }

    @Test void repeatedIngredientIdentitiesStillHaveDistinctAuthoredSlotPaths() {
        var adapter = new ReflectiveRecipeFamilyAdapter.Collector();
        var ingredient = new TagSelector("reagent");
        adapter.collect(List.of(ingredient, ingredient), ReflectiveRecipeFamilyAdapter.Direction.INPUT, "exact_inputs", 0);
        var groups = adapter.result().inputGroups();
        assertEquals(2, groups.size());
        for (int slot = 0; slot < groups.size(); slot++) {
            assertEquals(slot, groups.get(slot).getAsJsonObject().get("slot").getAsInt());
            assertEquals("exact_inputs[" + slot + "]", groups.get(slot).getAsJsonObject().get("semantic_path").getAsString());
        }
    }

    @Test void missingAndNullRepairMaterialLeaveIndexedIncompleteEvidence() {
        for (Object value : List.of(new Object(), new Object() { Object repairMaterial = null; })) {
            var adapter = new ReflectiveRecipeFamilyAdapter.Collector();
            adapter.malumSpiritRepair(value);
            assertFalse(adapter.result().contextualComplete());
            assertTrue(adapter.result().evidence().toString().contains("repairMaterial.ingredient+count"));
            assertEquals("repair_item_durability_fraction", adapter.result().effects().get(0).getAsJsonObject().get("kind").getAsString());
        }
    }

    static class FluidDisplay {
        public Object getInput() { return null; }
        public List<?> getInputs() { return List.of(); }
        public int getDuration() { return 3; }
        public int getRate() { return 10; }
        public int getTemperature() { return 100; }
    }

    @Test void smelteryFuelRequiresKnownSelectorOrProvedEvidence() {
        var known = new FluidDisplay() { @Override public Object getInput() { return new Object() {
            public JsonElement serialize() { return JsonParser.parseString("{\"fluid\":\"test:lava\",\"amount\":3}"); }
        }; } };
        for (FluidDisplay row : List.of(new FluidDisplay(),
                new FluidDisplay() { @Override public Object getInput() { return new Object() {
                    public JsonElement serialize() { throw new IllegalStateException("provider failure"); }
                }; } }, known)) {
            var adapter = new ReflectiveRecipeFamilyAdapter.Collector();
            adapter.tconstructMeltingFuel(row);
            boolean selector = adapter.result().effects().get(0).getAsJsonObject().has("fluid_ingredient");
            assertEquals(row == known, selector);
            assertEquals(selector, adapter.result().contextualComplete());
            if (!selector) assertTrue(adapter.result().evidence().toString().contains("fluid selector unavailable"));
        }
    }

    static class WashingLike {
        public List<?> getRollableResults() { return List.of(); }
        public List<?> getFluidIngredients() { return List.of(); }
        public List<?> getFluidResults() { return List.of(); }
        public int getProcessingDuration() { return 8; }
        public void writeAdditional(JsonObject target) { target.addProperty("contextual_consumption", true); }
    }

    @Test void createSplashRetainsContextEvenWithoutFlatOutputs() {
        for (boolean splash : List.of(false, true)) {
            var adapter = new ReflectiveRecipeFamilyAdapter.Collector();
            adapter.describeCreateProcessing(new WashingLike(), splash);
            assertEquals(splash ? 1 : 0, adapter.result().effects().size());
            assertTrue(adapter.result().outputs().isEmpty());
            assertTrue(adapter.result().contextualComplete());
            if (splash) {
                var effect = adapter.result().effects().get(0).getAsJsonObject();
                assertEquals("perform_create_fan_splashing", effect.get("kind").getAsString());
                assertTrue(effect.getAsJsonObject("processing_definition").get("contextual_consumption").getAsBoolean());
            }
        }
    }
}
