package com.goodcontent.recipeexports;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FixtureMutationBoundaryTest {
    private static final Path GAMEPLAY = Path.of("src/testSupport/java/com/goodcontent/runtimetestsupport/gameplay");

    private static void inOrder(String source, String... required) {
        int from = 0;
        for (var step : required) {
            int position = source.indexOf(step, from);
            assertTrue(position >= 0, "missing or out of order: " + step);
            from = position + step.length();
        }
    }

    @Test void denseColonyPreflightsTheFootprintAndCleansOnlyTheOwnedJournal() throws Exception {
        String colony = Files.readString(GAMEPLAY.resolve("ColonyWorldProbe.java"));
        inOrder(colony, "dense(ServerPlayer p)", "requireColony(current, p);", "requireAir(level, pos);", "footprint.add(pos);",
                "for (var pos : footprint)", "place(current, pos", "catch (RuntimeException failure)", "filter(current.cells::containsKey)");
        inOrder(colony, "private static RuntimeException remove(", "FixtureCleanup.restoreReverse(", "if (!cell.matches(s.level, pos))",
                "s.level.setBlock(pos, Blocks.AIR.defaultBlockState()", "s.cells.remove(pos);");
        inOrder(colony, "stopping(ServerStoppingEvent event)", "current.level.getServer() != event.getServer()", "remove(current, List.copyOf(current.cells.keySet()), null)");
    }

    @Test void observingAnUnboundColonyCannotReachNativeBlockEntityState() throws Exception {
        String colony = Files.readString(GAMEPLAY.resolve("ColonyWorldProbe.java"));
        inOrder(colony, "private static void requireOwner", "session == null || !session.owner.matches(", "throw new IllegalStateException",
                "private static BlockEntity requireColony", "requireOwner(s, p);", "s.cells.get(POS)", "cell.matches(s.level, POS)");
        inOrder(colony, "observe(ServerPlayer p)", "requireColony(current, p)", "current.state", "nest.getSpecies()");
    }

    @Test void failedPlantCatalogueValidationCannotPublishSessionOrWriteSlot() throws Exception {
        String plant = Files.readString(GAMEPLAY.resolve("PlantStockProbe.java"));
        inOrder(plant, "Session current = active;", "if (current == null) {", "getModFileById(\"water_collection\")",
                "version", "ForgeRegistries.ITEMS.containsKey(id)", "if (catalogue.size() < 4 || catalogue.size() > 144)",
                "current = new Session", "display[slot] = stack;", "active = current;", "inventory.setItem(i, display[i]);");
        assertEquals(1, plant.split("active = current;", -1).length - 1);
        assertFalse(plant.substring(plant.indexOf("Session current = active;"), plant.indexOf("active = current;")).contains("inventory.setItem("));
    }
}
