package com.hexvane.aetherhaven.archaeology;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class ArchaeologyLootPolicyTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Path LOOT = RES.resolve("Server/Aetherhaven/Archaeology/loot.json");
    private static final Path ITEMS = RES.resolve("Server/Item/Items/Aetherhaven");
    private static final Predicate<String> ALL = id -> true;
    private static final Predicate<String> NO_STRONGBOXES = id -> !id.startsWith("Aetherhaven_Strongbox_");

    private static ArchaeologyCatalog shipped() throws Exception {
        try (Reader reader = Files.newBufferedReader(LOOT)) {
            return ArchaeologyCatalog.merge(List.of(ArchaeologyCatalog.read(reader)));
        }
    }

    private static List<ArchaeologyLootTable.Tier> twoTiers() {
        return List.of(
            new ArchaeologyLootTable.Tier("common", "Common", 99, false,
                List.of(new ArchaeologyLootTable.Entry("Dirt", 1, 2, 4))),
            new ArchaeologyLootTable.Tier("rare", "Rare", 1, true,
                List.of(new ArchaeologyLootTable.Entry("Relic", 1, 1, 1))));
    }

    @Test void aRelicIsDueOnTheSixthDigWithoutOne() {
        assertFalse(ArchaeologyLootPolicy.relicIsDue(0, 6));
        assertFalse(ArchaeologyLootPolicy.relicIsDue(4, 6));
        assertTrue(ArchaeologyLootPolicy.relicIsDue(5, 6));
        assertTrue(ArchaeologyLootPolicy.relicIsDue(9, 6));
        // A file that sets no rule falls back to six.
        assertTrue(ArchaeologyLootPolicy.relicIsDue(5, 0));
        assertFalse(ArchaeologyLootPolicy.relicIsDue(4, 0));
    }

    @Test void theSixthDigAlwaysGivesARelicHoweverUnlikelyTheTier() {
        for (long seed = 0; seed < 200; seed++) {
            var drop = ArchaeologyLootPolicy.roll(twoTiers(), new Random(seed), 5, 6, ALL);
            assertNotNull(drop);
            assertTrue(drop.relic(), "seed " + seed);
            assertEquals("Relic", drop.itemId());
            assertEquals("Rare", drop.rarity());
        }
    }

    @Test void countsStayInsideTheEntryRange() {
        for (long seed = 0; seed < 200; seed++) {
            var drop = ArchaeologyLootPolicy.roll(twoTiers(), new Random(seed), 0, 6, ALL);
            assertNotNull(drop);
            if (!drop.relic()) {
                assertTrue(drop.count() >= 2 && drop.count() <= 4, "count " + drop.count());
            } else {
                assertEquals(1, drop.count());
            }
        }
    }

    @Test void findsTheServerDoesNotKnowAreLeftOut() {
        var tiers = List.of(
            new ArchaeologyLootTable.Tier("common", "Common", 10, false, List.of(
                new ArchaeologyLootTable.Entry("Known", 1, 1, 1),
                new ArchaeologyLootTable.Entry("Other_Feature_Item", 1000, 1, 1))),
            new ArchaeologyLootTable.Tier("ghost", "Uncommon", 1000, false, List.of(
                new ArchaeologyLootTable.Entry("Other_Feature_Item", 1, 1, 1))));
        for (long seed = 0; seed < 100; seed++) {
            var drop = ArchaeologyLootPolicy.roll(tiers, new Random(seed), 0, 6, id -> id.equals("Known"));
            assertNotNull(drop);
            assertEquals("Known", drop.itemId());
        }
        assertNull(ArchaeologyLootPolicy.roll(tiers, new Random(1), 0, 6, id -> false));
        // With no relic to give, the pity rule gives an ordinary find instead of nothing.
        assertNotNull(ArchaeologyLootPolicy.roll(tiers, new Random(1), 5, 6, id -> id.equals("Known")));
    }

    @Test void theShippedLootHasThreeTiersTwelveRelicsAndTheSixDigPromise() throws Exception {
        ArchaeologyCatalog catalog = shipped();
        assertEquals(List.of("common", "uncommon", "rare"), catalog.tiers().stream().map(ArchaeologyLootTable.Tier::id).toList());
        assertEquals(6, catalog.pityDigs());
        assertEquals(12, catalog.relicItemIds().size());
        assertEquals(1, catalog.tiers().stream().filter(ArchaeologyLootTable.Tier::relic).count());
        int total = catalog.tiers().stream().mapToInt(ArchaeologyLootTable.Tier::weight).sum();
        assertEquals(100, total);
    }

    @Test void threeHundredSeededDigsGiveEveryTierAndNeverMakeAPlayerWaitPastSix() throws Exception {
        ArchaeologyCatalog catalog = shipped();
        for (Predicate<String> exists : List.of(ALL, NO_STRONGBOXES)) {
            var spread = ArchaeologyLootPolicy.simulate(
                catalog.tiers(), new Random(ArchaeologyCheckCommand.SEED), ArchaeologyCheckCommand.DIGS, catalog.pityDigs(), exists);
            assertEquals(300, spread.digs());
            assertEquals(Set.of("common", "uncommon", "rare"), spread.byTier().keySet());
            assertTrue(spread.longestWait() <= 6, "longest wait " + spread.longestWait());
            assertTrue(spread.relicFinds() >= 50, "relics " + spread.relicFinds());
            assertTrue(spread.relics().size() >= 6, "different relics " + spread.relics().size());
            assertTrue(spread.byTier().get("common") > spread.byTier().get("uncommon"));
            assertEquals(spread.relicFinds(), spread.byTier().get("rare"));
        }
    }

    @Test void strongboxesAreTheOnlyFindsFromAnotherFeatureAndNeverRelics() throws Exception {
        ArchaeologyCatalog catalog = shipped();
        for (String id : catalog.allItemIds()) {
            if (id.startsWith("Aetherhaven_") && !id.startsWith("Aetherhaven_Artifact_") && !id.equals("Aetherhaven_Gold_Coin")) {
                assertTrue(id.startsWith("Aetherhaven_Strongbox_"), id);
                assertFalse(catalog.relicItemIds().contains(id));
            }
        }
        assertEquals(0, catalog.reportUnknownOnce(ALL));
        assertEquals(2, catalog.reportUnknownOnce(NO_STRONGBOXES));
        assertEquals(2, catalog.reportUnknownOnce(NO_STRONGBOXES), "the count stays right after the one log line");
        // Without them the uncommon tier still has plenty to give.
        var spread = ArchaeologyLootPolicy.simulate(catalog.tiers(), new Random(7), 200, 6, NO_STRONGBOXES);
        assertEquals(200, spread.digs());
    }

    @Test void mergingAddsAnotherPacksFindsToTheSameTierAndIgnoresARepeatedFile() throws Exception {
        ArchaeologyLootTable shipped;
        try (Reader reader = Files.newBufferedReader(LOOT)) {
            shipped = ArchaeologyCatalog.read(reader);
        }
        ArchaeologyLootTable extra = ArchaeologyCatalog.read(new java.io.StringReader(
            "{\"id\":\"other_pack\",\"tiers\":[{\"id\":\"rare\",\"weight\":999,\"relic\":false,"
                + "\"entries\":[{\"itemId\":\"Other_Relic\",\"weight\":5}]}]}"));
        ArchaeologyCatalog merged = ArchaeologyCatalog.merge(List.of(shipped, shipped, extra));
        assertEquals(3, merged.tiers().size());
        assertEquals(13, merged.relicItemIds().size());
        assertEquals(12, merged.tiers().get(2).weight());
        assertTrue(merged.tiers().get(2).relic());
        assertEquals(6, merged.pityDigs());
    }

    /** The item files, the loot, the museum wing and the names must all speak of the same twelve relics. */
    @Test void theTwelveRelicsAreTheSameEverywhere() throws Exception {
        Set<String> items = new TreeSet<>();
        try (var files = Files.list(ITEMS)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (name.startsWith("Aetherhaven_Artifact_") && name.endsWith(".json")) {
                    items.add(name.substring(0, name.length() - 5));
                }
            }
        }
        assertEquals(12, items.size());
        assertEquals(items, new TreeSet<>(shipped().relicItemIds()));

        JsonObject wing = JsonParser.parseString(
            Files.readString(RES.resolve("Server/Aetherhaven/Museum/Wings/relics.json"))).getAsJsonObject();
        assertEquals("relics", wing.get("id").getAsString());
        assertEquals(40, wing.get("order").getAsInt());
        List<String> lang = Files.readAllLines(RES.resolve("Server/Languages/en-US/aetherhaven_archaeology.lang"));
        Set<String> keys = new TreeSet<>();
        for (String line : lang) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                assertFalse(line.substring(eq + 1).isBlank(), line);
                assertTrue(keys.add("aetherhaven_archaeology." + line.substring(0, eq).trim()), "repeated key " + line);
            }
        }
        Set<String> exhibits = new TreeSet<>();
        for (var element : wing.getAsJsonArray("exhibits")) {
            JsonObject exhibit = element.getAsJsonObject();
            assertTrue(exhibits.add(exhibit.get("itemId").getAsString()));
            assertTrue(keys.contains(exhibit.get("hintLangKey").getAsString()), exhibit.get("hintLangKey").getAsString());
        }
        assertEquals(items, exhibits);
        assertTrue(items.contains(wing.get("iconItemId").getAsString()));
        assertTrue(keys.contains(wing.get("nameLangKey").getAsString()));
        assertTrue(keys.contains(wing.get("descriptionLangKey").getAsString()));
        int last = 0;
        for (var element : wing.getAsJsonArray("rewards")) {
            JsonObject reward = element.getAsJsonObject();
            int at = reward.get("atCount").getAsInt();
            assertTrue(at > last && at <= 12, "reward step " + at);
            last = at;
            assertEquals(0, reward.get("goldCoins").getAsInt() % 5);
        }
        assertEquals(12, last);

        List<String> unnamed = new ArrayList<>();
        for (String id : items) {
            JsonObject item = JsonParser.parseString(Files.readString(ITEMS.resolve(id + ".json"))).getAsJsonObject();
            JsonObject names = item.getAsJsonObject("TranslationProperties");
            for (String field : List.of("Name", "Description")) {
                if (!keys.contains(names.get(field).getAsString())) {
                    unnamed.add(names.get(field).getAsString());
                }
            }
            String quality = item.get("Quality").getAsString();
            assertTrue(quality.equals("Rare") || quality.equals("Epic"), id + " is " + quality);
            assertTrue(item.has("BlockType"), id + " cannot be placed");
        }
        assertTrue(unnamed.isEmpty(), "missing names: " + unnamed);
        for (String id : List.of("Aetherhaven_Trowel", "Aetherhaven_Dig_Spot")) {
            assertTrue(keys.contains("aetherhaven_archaeology.items." + id + ".name"), id);
        }
    }

    @Test void theDigSpotRunsTheDigAndShowsAKeyPromptAndTheTrowelCostsFiveAndFive() throws Exception {
        JsonObject spot = JsonParser.parseString(Files.readString(ITEMS.resolve("Aetherhaven_Dig_Spot.json"))).getAsJsonObject();
        JsonObject block = spot.getAsJsonObject("BlockType");
        assertTrue(block.getAsJsonObject("Interactions").getAsJsonObject("Use").toString()
            .contains("\"" + ArchaeologyBootstrap.DIG_INTERACTION_ID + "\""));
        String hintKey = block.get("InteractionHint").getAsString();
        // The hint lives in the dig's own lang file since the mound became an excavation ("Press [{key}] to stake out a dig").
        String langFile = hintKey.substring(0, hintKey.indexOf('.'));
        String hint = Files.readAllLines(RES.resolve("Server/Languages/en-US/" + langFile + ".lang")).stream()
            .filter(line -> hintKey.equals(langFile + "." + line.split("=", 2)[0].trim()))
            .findFirst().orElseThrow();
        assertTrue(hint.contains("{key}"), hint);
        assertEquals(DigSpotService.DIG_SPOT_BLOCK, "Aetherhaven_Dig_Spot");

        JsonObject trowel = JsonParser.parseString(Files.readString(ITEMS.resolve(DigSpotService.TROWEL_ITEM + ".json"))).getAsJsonObject();
        JsonObject recipe = trowel.getAsJsonObject("Recipe");
        assertFalse(recipe.has("KnowledgeRequired"));
        assertEquals("Aetherhaven_TownPlanningDesk",
            recipe.getAsJsonArray("BenchRequirement").get(0).getAsJsonObject().get("Id").getAsString());
        Set<String> inputs = new TreeSet<>();
        for (var input : recipe.getAsJsonArray("Input")) {
            inputs.add(input.getAsJsonObject().get("ItemId").getAsString() + "x" + input.getAsJsonObject().get("Quantity").getAsInt());
        }
        assertEquals(Set.of("Ingredient_Bar_Ironx5", "Ingredient_Stickx5"), inputs);
        assertFalse(trowel.has("Interactions"));
    }
}
