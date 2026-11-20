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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The Kitchen, Angler's Hall and Forge wings: pure data read by the Museum's wing loader. */
@Tag("curiosities")
class ExtraMuseumWingsTest {
    private static final Path WINGS = Path.of("src/main/resources/Server/Aetherhaven/Museum/Wings");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_wings.lang");
    private static final String BUNDLE = "aetherhaven_wings.";
    /** Museum 2 added exhibits to these wings; their hints live in the Museum's own bundle. */
    private static final String MUSEUM_BUNDLE = "aetherhaven_museum.";
    private static final Map<String, Integer> OURS = Map.of("culinary", 80, "angler", 90, "smithing", 100);

    private static JsonObject read(Path file) throws IOException {
        JsonElement element = JsonParser.parseString(Files.readString(file));
        assertTrue(element.isJsonObject(), file + " is not a JSON object");
        return element.getAsJsonObject();
    }

    private static Map<String, JsonObject> ours() throws IOException {
        var wings = new LinkedHashMap<String, JsonObject>();
        for (String id : List.of("culinary", "angler", "smithing")) wings.put(id, read(WINGS.resolve(id + ".json")));
        return wings;
    }

    /** Every wing file in the folder, including the Museum's own and other roles' when they are present. */
    private static Map<String, JsonObject> everyWing() throws IOException {
        var wings = new LinkedHashMap<String, JsonObject>();
        try (var files = Files.list(WINGS)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".json")).sorted().toList()) wings.put(file.getFileName().toString(), read(file));
        }
        return wings;
    }

    private static Set<String> langKeys() throws IOException {
        var keys = new HashSet<String>();
        for (String line : Files.readAllLines(LANG)) {
            int at = line.indexOf('=');
            if (at > 0 && !line.startsWith("#")) {
                assertFalse(line.substring(at + 1).isBlank(), "Empty text: " + line);
                keys.add(BUNDLE + line.substring(0, at));
            }
        }
        return keys;
    }

    private static String text(JsonObject object, String field) {
        assertTrue(object.has(field) && object.get(field).isJsonPrimitive(), "missing " + field + " in " + object);
        String value = object.get(field).getAsString();
        assertFalse(value.isBlank(), "blank " + field);
        return value;
    }

    private static List<String> allItemIds(JsonObject wing) {
        var ids = new ArrayList<String>();
        ids.add(text(wing, "iconItemId"));
        for (var exhibit : wing.getAsJsonArray("exhibits")) ids.add(text(exhibit.getAsJsonObject(), "itemId"));
        for (var reward : wing.getAsJsonArray("rewards")) {
            var step = reward.getAsJsonObject();
            if (step.has("items")) for (var item : step.getAsJsonArray("items")) ids.add(text(item.getAsJsonObject(), "itemId"));
        }
        return ids;
    }

    @Test
    void eachWingHasTheSchemaShapeTheMuseumReads() throws IOException {
        for (var entry : ours().entrySet()) {
            String id = entry.getKey();
            JsonObject wing = entry.getValue();
            assertEquals(id, text(wing, "id"));
            assertEquals(OURS.get(id), wing.get("order").getAsInt(), id);
            assertTrue(text(wing, "nameLangKey").startsWith(BUNDLE), id);
            assertTrue(text(wing, "descriptionLangKey").startsWith(BUNDLE), id);
            var exhibits = wing.getAsJsonArray("exhibits");
            assertTrue(exhibits.size() >= 14, id + " shows " + exhibits.size());
            var seen = new HashSet<String>();
            for (var element : exhibits) {
                var exhibit = element.getAsJsonObject();
                assertTrue(seen.add(text(exhibit, "itemId")), id + " lists " + exhibit + " twice");
                String hint = text(exhibit, "hintLangKey");
                assertTrue(hint.startsWith(BUNDLE) || hint.startsWith(MUSEUM_BUNDLE), id + " " + exhibit);
            }
            assertTrue(seen.contains(text(wing, "iconItemId")), id + " icon is not one of its exhibits");
        }
    }

    @Test
    void rewardsGrowInMultiplesOfFiveAndFinishingPaysMost() throws IOException {
        for (var entry : ours().entrySet()) {
            String id = entry.getKey();
            JsonObject wing = entry.getValue();
            int exhibits = wing.getAsJsonArray("exhibits").size();
            var rewards = wing.getAsJsonArray("rewards");
            assertFalse(rewards.isEmpty(), id);
            int lastCount = 0;
            int lastGold = 0;
            for (var element : rewards) {
                var step = element.getAsJsonObject();
                int at = step.get("atCount").getAsInt();
                int gold = step.get("goldCoins").getAsInt();
                assertTrue(at > lastCount && at <= exhibits, id + " step " + at);
                assertTrue(gold > 0 && gold % 5 == 0, id + " gold " + gold);
                assertTrue(gold > lastGold, id + " rewards must grow");
                assertTrue(step.get("curatorReputation").getAsInt() > 0, id + " reputation");
                if (step.has("items")) for (var item : step.getAsJsonArray("items")) {
                    int count = item.getAsJsonObject().get("count").getAsInt();
                    assertTrue(count > 0 && count % 5 == 0, id + " " + item);
                }
                lastCount = at;
                lastGold = gold;
            }
            assertEquals(exhibits, lastCount, id + " has no reward for finishing");
        }
    }

    @Test
    void ordersAndExhibitsAreUniqueAcrossEveryWingInTheFolder() throws IOException {
        var orders = new HashMap<Integer, String>();
        var ids = new HashMap<String, String>();
        var exhibits = new HashMap<String, String>();
        for (var entry : everyWing().entrySet()) {
            JsonObject wing = entry.getValue();
            String id = text(wing, "id");
            assertNull(ids.put(id, entry.getKey()), "wing id " + id + " is used twice");
            String before = orders.put(wing.get("order").getAsInt(), id);
            assertNull(before, "order " + wing.get("order") + " is used by " + before + " and " + id);
            for (var element : wing.getAsJsonArray("exhibits")) {
                String item = text(element.getAsJsonObject(), "itemId");
                String other = exhibits.put(item, id);
                assertNull(other, item + " is shown in " + other + " and " + id);
            }
        }
        assertTrue(ids.keySet().containsAll(OURS.keySet()));
    }

    @Test
    void everyNameDescriptionAndHintHasEnglishText() throws IOException {
        var keys = langKeys();
        int hints = 0;
        for (var wing : ours().values()) {
            assertTrue(keys.contains(text(wing, "nameLangKey")), text(wing, "nameLangKey"));
            assertTrue(keys.contains(text(wing, "descriptionLangKey")), text(wing, "descriptionLangKey"));
            for (var element : wing.getAsJsonArray("exhibits")) {
                String key = text(element.getAsJsonObject(), "hintLangKey");
                if (!key.startsWith(BUNDLE)) continue; // a Museum 2 exhibit: MuseumCatalogTest checks its text
                assertTrue(keys.contains(key), key);
                hints++;
            }
        }
        assertEquals(hints + 6, keys.size(), "The bundle holds a line nobody reads, or is missing one");
        for (String line : Files.readAllLines(LANG)) {
            assertFalse(line.contains("—") || line.contains(" - "), "No dashes as pauses: " + line);
        }
    }

    @Test
    void everyItemIsRealAndEveryExhibitCanBeObtained() throws IOException {
        var items = GameItems.loadOrNull();
        assumeTrue(items != null, "The game is not installed here");
        var missing = new ArrayList<String>();
        var unobtainable = new ArrayList<String>();
        for (var entry : ours().entrySet()) {
            for (String item : allItemIds(entry.getValue())) if (!items.exists(item)) missing.add(entry.getKey() + ":" + item);
            for (var element : entry.getValue().getAsJsonArray("exhibits")) {
                String item = text(element.getAsJsonObject(), "itemId");
                if (items.exists(item) && !items.obtainable(item) && !MuseumSourcesOutsideTheIndex.REASONS.containsKey(item)) unobtainable.add(entry.getKey() + ":" + item);
            }
        }
        assertTrue(missing.isEmpty(), "Not items in the game: " + missing);
        assertTrue(unobtainable.isEmpty(), "No recipe, drop, gathering, trader, shop or production gives " + unobtainable);
    }
}
