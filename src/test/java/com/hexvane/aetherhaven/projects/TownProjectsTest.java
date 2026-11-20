package com.hexvane.aetherhaven.projects;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class TownProjectsTest {
    private static final Path DATA = Path.of("src/main/resources/Server/Aetherhaven/Projects");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_projects.lang");

    private static ProjectDefinition project(String id, String perk, int amount) {
        ProjectDefinition def = new ProjectDefinition();
        def.id = id;
        def.nameLangKey = "aetherhaven_projects.projects." + id + ".name";
        def.requirements = new ArrayList<>(List.of(
            new ProjectDefinition.Requirement("Rock_Stone_Cobble", null, null, 20),
            new ProjectDefinition.Requirement(null, "Wood_All", "Wood_Oak_Trunk", 10)));
        def.goldCoins = 25;
        def.perk = new ProjectDefinition.Perk(perk, amount);
        return def;
    }

    private static void finish(TownProjects state, ProjectDefinition def) {
        for (var need : def.needs().entrySet()) TownProjectRules.record(state, def, need.getKey(), "p", need.getValue());
        assertTrue(TownProjectRules.completeIfReady(state, def));
    }

    @Test
    void aContributionNeverTakesMoreThanTheRowStillNeeds() {
        ProjectDefinition def = project("old_well", "food", 5);
        TownProjects state = new TownProjects();
        assertEquals(20, TownProjectRules.acceptable(state, def, "item:Rock_Stone_Cobble", 64));
        assertEquals(15, TownProjectRules.record(state, def, "item:Rock_Stone_Cobble", "alice", 15));
        assertEquals(5, TownProjectRules.record(state, def, "item:Rock_Stone_Cobble", "bob", 40));
        assertEquals(0, TownProjectRules.record(state, def, "item:Rock_Stone_Cobble", "bob", 10));
        assertEquals(20, state.peek("old_well").delivered().get("item:Rock_Stone_Cobble"));
        assertEquals(0, TownProjectRules.acceptable(state, def, "item:Unknown", 10), "rows the project does not list take nothing");
        assertEquals(0, TownProjectRules.acceptable(state, def, ProjectDefinition.GOLD_KEY, -5));
    }

    @Test
    void contributionsAreRememberedPerPlayer() {
        ProjectDefinition def = project("old_well", "food", 5);
        TownProjects state = new TownProjects();
        TownProjectRules.record(state, def, "item:Rock_Stone_Cobble", "alice", 10);
        TownProjectRules.record(state, def, "type:Wood_All", "alice", 5);
        TownProjectRules.record(state, def, ProjectDefinition.GOLD_KEY, "bob", 25);
        assertEquals(15, state.peek("old_well").contributors().get("alice"));
        assertEquals(25, state.peek("old_well").contributors().get("bob"));
        assertEquals((10 + 5 + 25) / 55f, TownProjectRules.fraction(state, def), 1e-6);
    }

    @Test
    void aProjectCompletesExactlyOnceAndThenTakesNothing() {
        ProjectDefinition def = project("old_well", "food", 5);
        TownProjects state = new TownProjects();
        TownProjectRules.record(state, def, "item:Rock_Stone_Cobble", "a", 20);
        TownProjectRules.record(state, def, "type:Wood_All", "a", 10);
        assertFalse(TownProjectRules.isReady(state, def), "the gold row is still open");
        assertFalse(TownProjectRules.completeIfReady(state, def));
        TownProjectRules.record(state, def, ProjectDefinition.GOLD_KEY, "a", 25);
        assertTrue(TownProjectRules.completeIfReady(state, def));
        assertFalse(TownProjectRules.completeIfReady(state, def), "rewards are given only once");
        assertTrue(state.isCompleted("old_well"));
        assertEquals(0, TownProjectRules.remaining(state, def, "item:Rock_Stone_Cobble"));
        assertEquals(0, TownProjectRules.record(state, def, ProjectDefinition.GOLD_KEY, "a", 25));
        assertEquals(1f, TownProjectRules.fraction(state, def));
    }

    @Test
    void definitionsMustUseMultiplesOfFiveAndAKnownPerk() {
        assertNull(project("ok", "tithe", 10).problem());
        ProjectDefinition odd = project("odd", "food", 5);
        odd.requirements().getFirst().count = 7;
        assertNotNull(odd.problem());
        ProjectDefinition gold = project("gold", "food", 5);
        gold.goldCoins = 12;
        assertNotNull(gold.problem());
        assertNotNull(project("perk", "flying", 5).problem());
        assertNotNull(project("a|b", "food", 5).problem(), "the page splits Give keys at |");
        assertEquals("Opens at town level 3", TownProjectRules.lockedReason(withLevel(3), 2));
        assertNull(TownProjectRules.lockedReason(withLevel(3), 3));
    }

    private static ProjectDefinition withLevel(int level) {
        ProjectDefinition def = project("lvl", "food", 5);
        def.minimumTownLevel = level;
        return def;
    }

    @Test
    void perksSumFinishedProjectsOnlyAndAreCapped() {
        TownProjects state = new TownProjects();
        assertEquals(0, TownPerks.foodBonus(state));
        finish(state, project("granary", "food", 10));
        finish(state, project("well", "food", 5));
        finish(state, project("bell", "tithe", 10));
        finish(state, project("wheel", "production", 5));
        finish(state, project("lanterns", "reputation", 5));
        TownProjectRules.record(state, project("hearth", "food", 10), "item:Rock_Stone_Cobble", "p", 20);
        assertEquals(15, TownPerks.foodBonus(state), "an unfinished project gives nothing");
        assertEquals(10, TownPerks.tithePercent(state));
        assertEquals(5, TownPerks.productionPercent(state));
        for (int i = 0; i < 10; i++) finish(state, project("extra" + i, "food", 10));
        assertEquals(TownPerks.MAX_FOOD, TownPerks.foodBonus(state));
    }

    @Test
    void finishedPerksSurviveTheDataChanging() {
        TownProjects state = new TownProjects();
        ProjectDefinition def = project("granary", "food", 10);
        finish(state, def);
        def.perk.amount = 50;
        assertEquals(10, TownPerks.foodBonus(state), "the perk is kept as it was when the project was finished");
    }

    // Hook 1: TownPopulation food.
    @Test
    void foodHookAddsTheProjectFoodAndLeavesOldSavesAlone() {
        TownRecord oldSave = new TownRecord();
        assertNull(oldSave.peekProjects());
        int base = TownPopulation.snapshot(oldSave, ConstructionCatalog.empty()).foodPoints();
        assertNull(oldSave.peekProjects(), "reading food never creates project state");

        TownRecord noPerk = new TownRecord();
        noPerk.getProjects();
        assertEquals(base, TownPopulation.snapshot(noPerk, ConstructionCatalog.empty()).foodPoints());

        TownRecord withPerk = new TownRecord();
        finish(withPerk.getProjects(), project("granary", "food", 10));
        var snapshot = TownPopulation.snapshot(withPerk, ConstructionCatalog.empty());
        assertEquals(base + 10, snapshot.foodPoints());
        assertEquals((base + 10) / TownPopulation.FOOD_PER_RESIDENT, snapshot.capacity());
    }

    // Hook 2: TownTaxService morning tithe.
    @Test
    void titheHookRaisesTheTitheOnlyWithThePerk() throws IOException {
        assertEquals(37L, TownPerks.tithe(null, 37L), "old save: state is null");
        assertEquals(37L, TownPerks.tithe(new TownProjects(), 37L), "no finished projects");
        TownProjects state = new TownProjects();
        finish(state, project("bell", "tithe", 10));
        assertEquals(110L, TownPerks.tithe(state, 100L));
        assertEquals(40L, TownPerks.tithe(state, 37L), "rounded down");
        assertEquals(0L, TownPerks.tithe(state, 0L));
        String source = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/economy/TownTaxService.java"));
        assertTrue(source.contains("finalTotal = com.hexvane.aetherhaven.projects.TownPerks.tithe(town.peekProjects(), finalTotal);"));
    }

    // Hook 3: ProductionAccrualEngine speed.
    @Test
    void productionHookIsExactlyOneWithoutThePerk() throws IOException {
        assertEquals(1.0, TownPerks.productionSpeed(null), 0.0);
        assertEquals(1.0, TownPerks.productionSpeed(new TownProjects()), 0.0);
        TownProjects state = new TownProjects();
        finish(state, project("wheel", "production", 5));
        assertEquals(1.05, TownPerks.productionSpeed(state), 1e-9);
        finish(state, project("clock", "production", 5));
        assertEquals(1.10, TownPerks.productionSpeed(state), 1e-9);
        double upgrade = 1.2;
        assertEquals(upgrade, upgrade * TownPerks.productionSpeed(null), 0.0, "an old save multiplies by exactly one");
        String source = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/production/ProductionAccrualEngine.java"));
        assertTrue(source.contains("WorkplaceProductionUpgrades.speedMultiplier(state) * com.hexvane.aetherhaven.projects.TownPerks.productionSpeed(town.peekProjects())"));
    }

    @Test
    void stateSurvivesASaveAndLoad() {
        TownProjects state = new TownProjects();
        ProjectDefinition def = project("granary", "food", 10);
        TownProjectRules.record(state, def, "item:Rock_Stone_Cobble", "alice", 10);
        state.progress("granary").names().put("alice", "Alice");
        finish(state, project("well", "food", 5));
        state.unclaimedGifts().put("alice", 10);
        Gson gson = new Gson();
        TownProjects back = gson.fromJson(gson.toJson(state), TownProjects.class);
        assertEquals(10, back.peek("granary").delivered().get("item:Rock_Stone_Cobble"));
        assertEquals("Alice", back.peek("granary").names().get("alice"));
        assertTrue(back.isCompleted("well"));
        assertEquals(5, TownPerks.foodBonus(back));
        assertEquals(10, back.unclaimedGifts().get("alice"));
        TownProjects empty = gson.fromJson("{}", TownProjects.class);
        assertTrue(empty.byProject().isEmpty());
        assertTrue(empty.unclaimedGifts().isEmpty());
        assertNull(gson.fromJson("{\"byProject\":{\"x\":{}}}", TownProjects.class).peek("x").getPerkType());
    }

    @Test
    void shippedProjectsAreValidAndTheirTextExists() throws IOException {
        Properties lang = new Properties();
        try (InputStream in = Files.newInputStream(LANG)) {
            lang.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        }
        List<ProjectDefinition> all = new ArrayList<>();
        try (Stream<Path> files = Files.list(DATA)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                byte[] bytes = Files.readAllBytes(file);
                assertFalse(bytes.length > 2 && (bytes[0] & 0xFF) == 0xEF, file + " has a BOM");
                TownProjectCatalog.read(new ByteArrayInputStream(bytes), all, file.toString());
            }
        }
        assertEquals(8, all.size(), "every shipped project loads");
        var catalog = new TownProjectCatalog(all);
        assertEquals(8, catalog.all().size());
        for (ProjectDefinition def : catalog.all()) {
            for (String key : new String[]{def.nameLangKey, def.descriptionLangKey, def.perkLangKey, "aetherhaven_projects.log." + def.id}) {
                assertTrue(key.startsWith("aetherhaven_projects."), key);
                assertNotNull(lang.getProperty(key.substring("aetherhaven_projects.".length())), "missing text " + key);
            }
            for (ProjectDefinition.Requirement r : def.requirements()) {
                if (r.labelLangKey != null) assertNotNull(lang.getProperty(r.labelLangKey.substring("aetherhaven_projects.".length())));
                assertFalse(r.icon().isBlank(), def.id + " " + r.key());
            }
            assertTrue(def.minimumTownLevel >= 1 && def.minimumTownLevel <= 6, def.id);
        }
        assertNotNull(catalog.byId("town_granary"));
        assertEquals("food", catalog.byId("town_granary").perk.type);
        assertEquals("reputation", catalog.byId("lantern_row").perk.type);
        assertTrue(lang.getProperty("board.hint").contains("{key}"));
    }
}
