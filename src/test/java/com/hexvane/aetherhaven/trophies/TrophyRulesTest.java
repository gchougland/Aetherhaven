package com.hexvane.aetherhaven.trophies;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class TrophyRulesTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final String ANNA = "11111111-1111-1111-1111-111111111111";
    private static final String BRAM = "22222222-2222-2222-2222-222222222222";
    private static final long YEAR = 1L;

    private static TrophyRules.Outcome look(TownTrophies state, String festival, long year, String... present) {
        return TrophyRules.observe(state, festival, year, List.of(present), id -> true);
    }

    @Test
    void aMemberWhoAttendedGetsTheTrophyWhenTheFestivalEnds() {
        TownTrophies state = new TownTrophies();
        assertTrue(look(state, "pig_race", YEAR, ANNA).changed());
        assertFalse(look(state, "pig_race", YEAR, ANNA).changed(), "a second look at the same minute saves nothing");
        assertEquals(List.of(ANNA), state.getAttendees());

        TrophyRules.Outcome end = look(state, null, YEAR);
        assertTrue(end.changed());
        assertEquals(1, end.awarded().size());
        TownTrophies.Waiting award = end.awarded().get(0);
        assertEquals(ANNA, award.getPlayerUuid());
        assertEquals("pig_race", award.getFestivalId());
        assertEquals("Aetherhaven_Trophy_Pig_Race", award.getItemId());
        assertEquals(YEAR, award.getYear());
        assertTrue(state.hasAward(ANNA, "pig_race", YEAR));
        assertNull(state.getRunningFestivalId());
        assertTrue(state.getAttendees().isEmpty());
        assertFalse(look(state, null, YEAR).changed(), "nothing more happens once the festival is over");
    }

    @Test
    void aMemberWhoNeverCameGetsNothing() {
        TownTrophies state = new TownTrophies();
        look(state, "carnival", YEAR, ANNA);
        TrophyRules.Outcome end = look(state, null, YEAR);
        assertEquals(1, end.awarded().size());
        assertFalse(state.hasWaiting(BRAM));
        assertFalse(state.hasAward(BRAM, "carnival", YEAR));
        assertEquals(0, state.countAwards(BRAM));
    }

    @Test
    void someoneWhoLeftTheTownBeforeTheEndGetsNothing() {
        TownTrophies state = new TownTrophies();
        look(state, "market", YEAR, ANNA, BRAM);
        TrophyRules.Outcome end = TrophyRules.observe(state, null, YEAR, List.of(), ANNA::equals);
        assertEquals(1, end.awarded().size());
        assertEquals(ANNA, end.awarded().get(0).getPlayerUuid());
        assertFalse(state.hasWaiting(BRAM));
    }

    @Test
    void aTrophyIsGivenOnceAYearAndAgainTheNextYear() {
        TownTrophies state = new TownTrophies();
        look(state, "snowball", YEAR, ANNA);
        assertEquals(1, look(state, null, YEAR).awarded().size());

        // The same festival is started again in the same year (an admin command, or a restart).
        look(state, "snowball", YEAR, ANNA);
        assertTrue(state.getAttendees().isEmpty(), "a holder of this year's trophy is not listed again");
        assertTrue(look(state, null, YEAR).awarded().isEmpty());
        assertEquals(1, state.getWaiting().size());

        look(state, "snowball", YEAR + 1, ANNA);
        assertEquals(1, look(state, null, YEAR + 1).awarded().size());
        assertEquals(2, state.countAwards(ANNA));
    }

    @Test
    void negativeAndFarYearsAreOrdinaryYears() {
        TownTrophies state = new TownTrophies();
        look(state, "new_life", -4L, ANNA);
        assertEquals(1, look(state, null, -4L).awarded().size());
        assertTrue(state.hasAward(ANNA, "new_life", -4L));
        assertFalse(state.hasAward(ANNA, "new_life", 0L));
    }

    @Test
    void aFullPackKeepsTheTrophyWaiting() {
        TownTrophies state = new TownTrophies();
        look(state, "wintertide", YEAR, ANNA);
        look(state, null, YEAR);
        assertTrue(state.hasWaiting(ANNA));

        assertTrue(TrophyRules.handOver(state, ANNA, w -> false).isEmpty(), "pack full");
        assertTrue(state.hasWaiting(ANNA), "still owed");
        assertTrue(TrophyRules.handOver(state, BRAM, w -> true).isEmpty(), "nobody else can collect it");
        assertTrue(state.hasWaiting(ANNA));

        // It survives a save while it waits.
        Gson gson = new Gson();
        TownTrophies loaded = gson.fromJson(gson.toJson(state), TownTrophies.class);
        assertTrue(loaded.hasWaiting(ANNA));
        List<TownTrophies.Waiting> given = TrophyRules.handOver(loaded, ANNA, w -> true);
        assertEquals(1, given.size());
        assertEquals("Aetherhaven_Trophy_Wintertide", given.get(0).getItemId());
        assertFalse(loaded.hasWaiting(ANNA));
        assertTrue(TrophyRules.handOver(loaded, ANNA, w -> true).isEmpty(), "handed over once only");
        assertTrue(loaded.hasAward(ANNA, "wintertide", YEAR));
    }

    @Test
    void aMemberAwayAtTheEndCollectsLaterAndTwoFestivalsCanWaitTogether() {
        TownTrophies state = new TownTrophies();
        look(state, "tree_climbing", YEAR, ANNA);
        look(state, null, YEAR);
        look(state, "carnival", YEAR, ANNA);
        look(state, null, YEAR);
        assertEquals(2, state.getWaiting().size());
        List<String> items = new ArrayList<>();
        // Room for one only: the first is handed over, the second keeps waiting.
        TrophyRules.handOver(state, ANNA, w -> items.isEmpty() && items.add(w.getItemId()));
        assertEquals(List.of("Aetherhaven_Trophy_Tree_Climbing"), items);
        assertEquals(1, state.getWaiting().size());
        assertEquals("Aetherhaven_Trophy_Carnival", state.getWaiting().get(0).getItemId());
    }

    @Test
    void oneFestivalFollowingAnotherEndsTheFirst() {
        TownTrophies state = new TownTrophies();
        look(state, "market", YEAR, ANNA);
        TrophyRules.Outcome swap = look(state, "hallows_eve", YEAR, BRAM);
        assertEquals(1, swap.awarded().size());
        assertEquals("Aetherhaven_Trophy_Market", swap.awarded().get(0).getItemId());
        assertEquals("hallows_eve", state.getRunningFestivalId());
        assertEquals(List.of(BRAM), state.getAttendees());
    }

    @Test
    void aFestivalWithoutATrophyIsLeftAlone() {
        TownTrophies state = new TownTrophies();
        assertFalse(look(state, "someones_custom_fair", YEAR, ANNA).changed());
        assertNull(state.getRunningFestivalId());
        assertNull(TrophyRules.trophyItemId("someones_custom_fair"));
        assertNull(TrophyRules.trophyItemId(null));
    }

    @Test
    void anOldSaveWithoutTrophyStateReadsAsEmpty() {
        Gson gson = new Gson();
        TownTrophies empty = gson.fromJson("{}", TownTrophies.class);
        assertNull(empty.getRunningFestivalId());
        assertTrue(empty.getAttendees().isEmpty());
        assertTrue(empty.getWaiting().isEmpty());
        assertFalse(empty.hasWaiting(ANNA));
        assertFalse(empty.hasAward(ANNA, "carnival", YEAR));
        assertFalse(look(empty, null, YEAR).changed());

        // A damaged save: a running festival with no year or list, and waiting entries that are null or empty.
        TownTrophies damaged = gson.fromJson(
            "{\"runningFestivalId\":\"carnival\",\"waiting\":[null,{},{\"playerUuid\":\"" + ANNA + "\"}]}",
            TownTrophies.class);
        assertEquals(2, damaged.getWaiting().size());
        assertTrue(TrophyRules.handOver(damaged, ANNA, w -> fail("an entry with no item must not be given")).isEmpty());
        assertFalse(damaged.hasWaiting(ANNA));
        assertDoesNotThrow(() -> look(damaged, null, YEAR));
        assertNull(damaged.getRunningFestivalId());
    }

    @Test
    void everyShippedFestivalHasATrophyItemWithANameAndLore() throws IOException {
        TreeSet<String> shipped = new TreeSet<>();
        try (Stream<Path> files = Files.list(RES.resolve("Server/Aetherhaven/Festivals"))) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (file.toString().endsWith(".json")) {
                    shipped.add(readJson(file).get("id").getAsString());
                }
            }
        }
        assertEquals(shipped, new TreeSet<>(TrophyRules.festivalIds()));
        assertEquals(8, TrophyRules.trophyItemIds().size());

        Map<String, String> lang = lang();
        String festivalLang = Files.readString(
            RES.resolve("Server/Languages/en-US/aetherhaven_festivals.lang"), StandardCharsets.UTF_8);
        for (String festival : TrophyRules.festivalIds()) {
            String nameKey = TrophyRules.festivalNameKey(festival);
            assertTrue(nameKey.startsWith("aetherhaven_festivals."));
            String shortKey = nameKey.substring("aetherhaven_festivals.".length());
            assertTrue(festivalLang.lines().anyMatch(line -> line.startsWith(shortKey + "=")),
                "the toast names the festival with a key that must exist: " + nameKey);
            String itemId = TrophyRules.trophyItemId(festival);
            assertNotNull(itemId);
            assertTrue(itemId.startsWith("Aetherhaven_Trophy_"), itemId);
            JsonObject item = readJson(RES.resolve("Server/Item/Items/Aetherhaven/" + itemId + ".json"));
            JsonObject names = item.getAsJsonObject("TranslationProperties");
            assertEquals("aetherhaven_trophies.items." + itemId + ".name", names.get("Name").getAsString());
            assertEquals("aetherhaven_trophies.items." + itemId + ".description", names.get("Description").getAsString());
            assertFalse(lang.getOrDefault("items." + itemId + ".name", "").isBlank(), itemId + " has no name");
            assertFalse(lang.getOrDefault("items." + itemId + ".description", "").isBlank(), itemId + " has no lore");
            assertTrue(item.has("BlockType"), itemId + " must be placeable");
            assertFalse(item.has("Recipe"), itemId + " must be earned, never crafted");
            assertFalse(item.has("Parent"), itemId);
            assertTrue(item.get("Icon").getAsString().endsWith(".png"));
            JsonObject gathering = item.getAsJsonObject("BlockType").getAsJsonObject("Gathering");
            if (gathering != null) {
                for (Map.Entry<String, JsonElement> part : gathering.entrySet()) {
                    assertFalse(part.getValue().getAsJsonObject().has("ItemId"),
                        itemId + " must drop itself when broken");
                }
            }
        }
        assertTrue(lang.get("toast.awarded").contains("{item}"));
        assertTrue(lang.get("toast.awarded").contains("{festival}"));
        assertFalse(lang.get("toast.waiting").isBlank());
    }

    @Test
    void theMuseumWingFollowsTheWingContract() throws IOException {
        JsonObject wing = readJson(RES.resolve("Server/Aetherhaven/Museum/Wings/trophies.json"));
        Map<String, String> lang = lang();
        assertEquals("trophies", wing.get("id").getAsString());
        assertEquals(70, wing.get("order").getAsInt());
        assertTrue(lang.containsKey(langKey(wing.get("nameLangKey").getAsString())));
        assertTrue(lang.containsKey(langKey(wing.get("descriptionLangKey").getAsString())));
        assertTrue(TrophyRules.trophyItemIds().contains(wing.get("iconItemId").getAsString()));

        List<String> exhibits = new ArrayList<>();
        for (JsonElement element : wing.getAsJsonArray("exhibits")) {
            JsonObject exhibit = element.getAsJsonObject();
            exhibits.add(exhibit.get("itemId").getAsString());
            assertTrue(lang.containsKey(langKey(exhibit.get("hintLangKey").getAsString())),
                exhibit.get("hintLangKey").getAsString());
        }
        assertEquals(TrophyRules.trophyItemIds(), exhibits);

        JsonArray rewards = wing.getAsJsonArray("rewards");
        assertFalse(rewards.isEmpty());
        int last = 0;
        for (JsonElement element : rewards) {
            JsonObject reward = element.getAsJsonObject();
            int at = reward.get("atCount").getAsInt();
            assertTrue(at > last && at <= exhibits.size(), "atCount " + at);
            last = at;
            assertEquals(0, reward.get("goldCoins").getAsInt() % 5);
            if (reward.has("items")) {
                for (JsonElement stack : reward.getAsJsonArray("items")) {
                    assertFalse(stack.getAsJsonObject().get("itemId").getAsString().isBlank());
                    assertTrue(stack.getAsJsonObject().get("count").getAsInt() > 0);
                }
            }
        }
        assertEquals(exhibits.size(), last, "the last reward is for the full wing");
    }

    @Test
    void theGuidePageIsWritten() throws IOException {
        String page = Files.readString(
            RES.resolve("Server/Aetherhaven/GuideTopics/en-US/curiosity_trophies.md"), StandardCharsets.UTF_8);
        assertTrue(page.startsWith("---\nname: ") || page.startsWith("---\r\nname: "));
        assertTrue(page.contains("author: Hexvane"));
        assertFalse(page.contains("This page is being written"));
        assertFalse(page.contains("|"), "no tables");
        assertFalse(page.contains("```"), "no code blocks");
    }

    private static String langKey(String fullKey) {
        assertTrue(fullKey.startsWith("aetherhaven_trophies."), fullKey);
        return fullKey.substring("aetherhaven_trophies.".length());
    }

    private static Map<String, String> lang() throws IOException {
        Map<String, String> out = new HashMap<>();
        for (String line : Files.readAllLines(
            RES.resolve("Server/Languages/en-US/aetherhaven_trophies.lang"), StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                String value = line.substring(eq + 1).trim();
                assertNull(out.put(line.substring(0, eq).trim(), value), "duplicate key in " + line);
                assertFalse(value.contains(" - ") || value.contains("—") || value.contains("–"),
                    "no dashes as pauses: " + line);
            }
        }
        return out;
    }

    private static JsonObject readJson(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
