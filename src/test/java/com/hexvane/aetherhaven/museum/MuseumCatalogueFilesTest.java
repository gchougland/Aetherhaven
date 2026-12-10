package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.testsupport.GameItems;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The whole Museum 2 catalogue as files: every wing, the core Exhibits files and their pending lines. Pending lines live
 * only in Exhibits files, which the wing loader of this version does not read, so nothing unsourced is ever loaded.
 */
@Tag("curiosities")
class MuseumCatalogueFilesTest {
    private static final Path MUSEUM = Path.of("src/main/resources/Server/Aetherhaven/Museum");
    private static final Path LANGS = Path.of("src/main/resources/Server/Languages/en-US");
    private static final Set<String> ARMS = Set.of("life", "arms", "town");

    /** Firm and pending exhibits per wing, recomputed from the sourcing pass (DESIGN 2.4, notes museum2/sources.md). */
    private static final Map<String, int[]> COUNTS = Map.ofEntries(
        Map.entry("vivarium", new int[] {13, 0}), Map.entry("angler", new int[] {36, 0}), Map.entry("flora", new int[] {20, 0}),
        Map.entry("bestiary", new int[] {19, 1}), Map.entry("minerals", new int[] {25, 0}), Map.entry("armoury", new int[] {56, 7}),
        Map.entry("arms", new int[] {35, 0}), Map.entry("wardrobe", new int[] {5, 40}), Map.entry("relics", new int[] {12, 0}),
        Map.entry("smithing", new int[] {20, 0}), Map.entry("culinary", new int[] {17, 0}), Map.entry("trophies", new int[] {10, 0}),
        Map.entry("treasures", new int[] {12, 0}), Map.entry("library", new int[] {12, 5}), Map.entry("gallery", new int[] {0, 6}),
        Map.entry("alchemy", new int[] {31, 2}), Map.entry("breach", new int[] {20, 0}));

    /**
     * Today's 124 exhibits before Museum 2, less the Hunt Beacon (m2-game2: removed on Gibson's word, it cannot be
     * obtained). Saved donations name them by wing, so none may move or go.
     */
    private static final Map<String, String> BEFORE = Map.of(
        "angler", "Fish_Minnow_Item Fish_Bluegill_Item Fish_Pike_Item Fish_Catfish_Item Fish_Salmon_Item Fish_Trout_Rainbow_Item Fish_Crab_Item "
            + "Fish_Lobster_Item Fish_Eel_Moray_Item Fish_Pufferfish_Item Fish_Clownfish_Item Fish_Jellyfish_Blue_Item Deco_Starfish Deco_Coral_Shell_Sanddollar",
        "bestiary", "Ingredient_Hide_Light Ingredient_Hide_Medium Ingredient_Hide_Heavy Ingredient_Hide_Soft Ingredient_Hide_Scaled Ingredient_Feathers_Light "
            + "Ingredient_Feathers_Dark Ingredient_Feathers_Red Ingredient_Bone_Fragment Ingredient_Sac_Venom Ingredient_Chitin_Sturdy Food_Egg",
        "culinary", "Food_Bread Food_Cheese Food_Popcorn Food_Vegetable_Cooked Food_Wildmeat_Cooked Food_Kebab_Meat Food_Kebab_Vegetable Food_Kebab_Mushroom "
            + "Food_Salad_Berry Food_Salad_Mushroom Food_Salad_Caesar Food_Pie_Apple Food_Pie_Pumpkin Food_Pie_Meat",
        "flora", "Plant_Flower_Common_Red Plant_Flower_Common_Blue Plant_Flower_Common_Yellow Plant_Flower_Tall_Pink Plant_Flower_Orchid_Purple "
            + "Plant_Flower_Flax_Blue Plant_Cactus_Flower Plant_Crop_Mushroom_Cap_Red Plant_Flower_Water_White Plant_Fruit_Windwillow Plant_Fruit_Apple Plant_Fruit_Berries_Red",
        "minerals", "Ore_Copper Ore_Iron Ore_Silver Ore_Gold Ore_Cobalt Ore_Thorium Ore_Adamantite Rock_Gem_Emerald Rock_Gem_Ruby Rock_Gem_Sapphire Rock_Gem_Topaz Rock_Gem_Diamond",
        "relics", "Aetherhaven_Artifact_Kweebec_Seed_Urn Aetherhaven_Artifact_Kweebec_Elder_Carving Aetherhaven_Artifact_Trork_War_Tally Aetherhaven_Artifact_Feran_Moon_Mask "
            + "Aetherhaven_Artifact_Tidecaller_Shell Aetherhaven_Artifact_Scribes_Inkwell Aetherhaven_Artifact_Lost_Charter Aetherhaven_Artifact_Old_Road_Watcher "
            + "Aetherhaven_Artifact_Founders_Chart Aetherhaven_Artifact_Petrified_Heartberry Aetherhaven_Artifact_Outlander_Hoard Aetherhaven_Artifact_Sunstone_Idol",
        "smithing", "Ingredient_Bar_Copper Tool_Pickaxe_Copper Ingredient_Bar_Iron Tool_Pickaxe_Iron Ingredient_Bar_Silver Ingredient_Bar_Gold Ingredient_Bar_Thorium "
            + "Tool_Hatchet_Thorium Ingredient_Bar_Cobalt Weapon_Sword_Cobalt Ingredient_Bar_Adamantite Tool_Pickaxe_Adamantite Ingredient_Bar_Mithril Tool_Pickaxe_Mithril",
        "treasures", "Aetherhaven_Gold_Coin Aetherhaven_Calendar Aetherhaven_Scarecrow Aetherhaven_Rootstone Aetherhaven_Festival_Firework "
            + "Aetherhaven_Festival_Ticket_Spring Aetherhaven_Festival_Ticket_Summer Aetherhaven_Festival_Ticket_Autumn Aetherhaven_Festival_Ticket_Winter "
            + "Aetherhaven_Snowball Aetherhaven_Spooky_Candy Aetherhaven_Corin_Plushie",
        "trophies", "Aetherhaven_Trophy_Carnival Aetherhaven_Trophy_Hallows_Eve Aetherhaven_Trophy_Market Aetherhaven_Trophy_New_Life Aetherhaven_Trophy_Pig_Race "
            + "Aetherhaven_Trophy_Snowball Aetherhaven_Trophy_Tree_Climbing Aetherhaven_Trophy_Wintertide",
        "vivarium", "Aetherhaven_Critter_Frog_Blue Aetherhaven_Critter_Frog_Green Aetherhaven_Critter_Frog_Orange Aetherhaven_Critter_Gecko Aetherhaven_Critter_Meerkat "
            + "Aetherhaven_Critter_Mouse Aetherhaven_Critter_Squirrel Aetherhaven_Critter_Sparrow Aetherhaven_Critter_Finch_Green Aetherhaven_Critter_Bluebird "
            + "Aetherhaven_Critter_Crab Aetherhaven_Critter_Rabbit Aetherhaven_Critter_Snail_Frost");

    private record Line(String wing, String file, JsonObject exhibit, boolean pending) {
        String itemId() { return exhibit.get("itemId").getAsString(); }
    }

    private static JsonObject read(Path file) throws IOException {
        JsonElement element = JsonParser.parseString(Files.readString(file));
        assertTrue(element.isJsonObject(), file + " is not a JSON object");
        return element.getAsJsonObject();
    }

    private static Map<String, JsonObject> wings() throws IOException {
        var wings = new TreeMap<String, JsonObject>();
        try (var files = Files.list(MUSEUM.resolve("Wings"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject wing = read(file);
                assertNull(wings.put(wing.get("id").getAsString(), wing), "two wing files for " + wing.get("id"));
            }
        }
        return wings;
    }

    private static List<Line> lines() throws IOException {
        var lines = new ArrayList<Line>();
        for (var wing : wings().entrySet())
            for (JsonElement e : wing.getValue().getAsJsonArray("exhibits"))
                lines.add(new Line(wing.getKey(), "Wings/" + wing.getKey() + ".json", e.getAsJsonObject(), e.getAsJsonObject().has("pending")));
        try (var files = Files.list(MUSEUM.resolve("Exhibits"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                JsonObject extra = read(file);
                assertEquals(1, extra.get("schema").getAsInt(), file.toString());
                String wing = extra.get("wingId").getAsString();
                for (JsonElement e : extra.getAsJsonArray("exhibits")) {
                    JsonObject exhibit = e.getAsJsonObject();
                    lines.add(new Line(wing, "Exhibits/" + file.getFileName(), exhibit, exhibit.has("pending") && exhibit.get("pending").getAsBoolean()));
                }
            }
        }
        return lines;
    }

    private static Map<String, Set<String>> langKeys() throws IOException {
        var bundles = new HashMap<String, Set<String>>();
        try (var files = Files.list(LANGS)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".lang")).toList()) {
                var keys = new HashSet<String>();
                for (String line : Files.readAllLines(file)) {
                    int at = line.indexOf('=');
                    if (at > 0 && !line.startsWith("#") && !line.substring(at + 1).isBlank()) keys.add(line.substring(0, at).trim());
                }
                String name = file.getFileName().toString();
                bundles.put(name.substring(0, name.length() - ".lang".length()), keys);
            }
        }
        return bundles;
    }

    private static boolean hasText(Map<String, Set<String>> bundles, String key) {
        int dot = key.indexOf('.');
        return dot > 0 && bundles.getOrDefault(key.substring(0, dot), Set.of()).contains(key.substring(dot + 1));
    }

    @Test
    void everyWingIsSchemaOneWithAUniqueOrderAnArmAndNoPendingLine() throws IOException {
        var orders = new HashMap<Integer, String>();
        var wings = wings();
        assertEquals(COUNTS.keySet(), wings.keySet(), "the seventeen wings of the roster");
        for (var entry : wings.entrySet()) {
            JsonObject wing = entry.getValue();
            assertEquals(1, wing.get("schema").getAsInt(), entry.getKey());
            assertNull(orders.put(wing.get("order").getAsInt(), entry.getKey()), "order used twice: " + wing.get("order"));
            assertTrue(ARMS.contains(wing.get("arm").getAsString()), entry.getKey() + " arm");
            for (JsonElement e : wing.getAsJsonArray("exhibits"))
                assertFalse(e.getAsJsonObject().has("pending"), entry.getKey() + ": a pending line belongs in an Exhibits file, " + e);
        }
    }

    /** p3-rooms: the Atelier is held back whole by one flag in its wing file, its lines kept for the day it returns. */
    @Test
    void theAtelierIsSwitchedOffByOneFlagAndKeepsItsLines() throws IOException {
        var wings = wings();
        for (var entry : wings.entrySet()) {
            boolean off = entry.getValue().has("disabled") && entry.getValue().get("disabled").getAsBoolean();
            assertEquals(entry.getKey().equals("wardrobe"), off, entry.getKey() + " disabled flag");
        }
        assertEquals(5, wings.get("wardrobe").getAsJsonArray("exhibits").size(), "the five bolts stay written");
    }

    @Test
    void theCountsOfEveryWingAreTheSourcedOnes() throws IOException {
        var firm = new TreeMap<String, Integer>();
        var pending = new TreeMap<String, Integer>();
        for (Line line : lines()) (line.pending() ? pending : firm).merge(line.wing(), 1, Integer::sum);
        int totalFirm = 0;
        int totalPending = 0;
        for (var entry : COUNTS.entrySet()) {
            assertEquals(entry.getValue()[0], firm.getOrDefault(entry.getKey(), 0), entry.getKey() + " firm");
            assertEquals(entry.getValue()[1], pending.getOrDefault(entry.getKey(), 0), entry.getKey() + " pending");
            totalFirm += entry.getValue()[0];
            totalPending += entry.getValue()[1];
        }
        assertEquals(343, totalFirm);
        assertEquals(61, totalPending);
    }

    @Test
    void todaysExhibitsStayInTheirWingsInTheirOldOrder() throws IOException {
        var wings = wings();
        for (var entry : BEFORE.entrySet()) {
            List<String> before = List.of(entry.getValue().split(" "));
            List<String> now = new ArrayList<>();
            for (JsonElement e : wings.get(entry.getKey()).getAsJsonArray("exhibits")) now.add(e.getAsJsonObject().get("itemId").getAsString());
            assertEquals(before, now.subList(0, before.size()), entry.getKey());
        }
        assertEquals(123, BEFORE.values().stream().mapToInt(ids -> ids.split(" ").length).sum());
    }

    @Test
    void noItemIsShownTwiceAnywhereInTheMuseum() throws IOException {
        var seen = new HashMap<String, String>();
        for (Line line : lines()) {
            var ids = new ArrayList<String>();
            ids.add(line.itemId());
            if (line.exhibit().has("alsoAccepts")) for (JsonElement e : line.exhibit().getAsJsonArray("alsoAccepts")) ids.add(e.getAsString());
            for (String id : ids) {
                String before = seen.put(id, line.wing() + " (" + line.file() + ")");
                assertNull(before, id + " is in " + before + " and " + line.wing() + " (" + line.file() + ")");
            }
        }
    }

    @Test
    void everyExhibitHasTheGamesNameAHintWithEnglishTextAndAFixture() throws IOException {
        var bundles = langKeys();
        var wings = wings();
        for (Line line : lines()) {
            JsonObject e = line.exhibit();
            String where = line.wing() + " " + line.itemId();
            assertTrue(wings.containsKey(line.wing()), where + ": no such wing");
            String name = e.get("nameLangKey").getAsString();
            // The item's own name: the game's key (server.items / server.npcRoles) or the mod's own bundle, which must have the text.
            assertTrue(name.startsWith("server.items.") || name.startsWith("server.npcRoles.") || hasText(bundles, name), where + " name " + name);
            String hint = e.get("hintLangKey").getAsString();
            assertTrue(hasText(bundles, hint), where + " hint " + hint);
            assertFalse(e.get("fixture").getAsString().isBlank(), where);
            if (line.pending()) assertFalse(e.get("pendingWhy").getAsString().isBlank(), where + " says why it is pending");
        }
        for (var wing : wings.entrySet()) {
            assertTrue(hasText(bundles, wing.getValue().get("nameLangKey").getAsString()), wing.getKey());
            assertTrue(hasText(bundles, wing.getValue().get("descriptionLangKey").getAsString()), wing.getKey());
        }
    }

    @Test
    void everySetHasAtLeastTwoMembersAndANameAndEveryIconIsOnShow() throws IOException {
        var bundles = langKeys();
        var members = new HashMap<String, Integer>();
        for (Line line : lines())
            if (!line.pending() && line.exhibit().has("set")) members.merge(line.wing() + ":" + line.exhibit().get("set").getAsString(), 1, Integer::sum);
        var firmIds = new HashSet<String>();
        for (Line line : lines()) if (!line.pending()) firmIds.add(line.itemId());
        for (var wing : wings().entrySet()) {
            if (wing.getValue().getAsJsonArray("exhibits").size() > 0)
                assertTrue(firmIds.contains(wing.getValue().get("iconItemId").getAsString()), wing.getKey() + " icon is not a firm exhibit");
            if (!wing.getValue().has("sets")) continue;
            for (JsonElement e : wing.getValue().getAsJsonArray("sets")) {
                JsonObject set = e.getAsJsonObject();
                String id = wing.getKey() + ":" + set.get("id").getAsString();
                assertTrue(members.getOrDefault(id, 0) >= 2, id + " has fewer than two members");
                assertTrue(hasText(bundles, set.get("nameLangKey").getAsString()), id);
            }
        }
    }

    /** A piece nobody can get would leave its wing unfinished for ever, so every firm line needs a survival source. */
    @Test
    void everyFirmExhibitIsARealItemWithASurvivalSourceAndEveryPendingOneIsReal() throws IOException {
        var items = GameItems.loadOrNull();
        assumeTrue(items != null, "The game is not installed here");
        var missing = new ArrayList<String>();
        var unsourced = new ArrayList<String>();
        for (Line line : lines()) {
            if (!items.exists(line.itemId())) missing.add(line.wing() + ":" + line.itemId());
            else if (!line.pending() && !items.obtainable(line.itemId()) && !MuseumSourcesOutsideTheIndex.REASONS.containsKey(line.itemId()))
                unsourced.add(line.wing() + ":" + line.itemId());
        }
        assertTrue(missing.isEmpty(), "Not items in the game: " + missing);
        assertTrue(unsourced.isEmpty(), "No recipe, drop, gathering, trader, shop or production gives " + unsourced);
    }
}
