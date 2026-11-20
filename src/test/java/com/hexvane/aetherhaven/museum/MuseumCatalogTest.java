package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.hexvane.aetherhaven.testsupport.GameItems;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class MuseumCatalogTest {
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_museum.lang");
    private static final Map<String, Integer> OWN = Map.of("minerals", 10, "flora", 20, "bestiary", 30, "treasures", 60);

    /** Festival prizes the mod hands out from code (SnowballIds, MarketIds), which no data file lists as a source. */
    private static final Set<String> GRANTED_BY_CODE = Set.of("Aetherhaven_Snowball", "Aetherhaven_Corin_Plushie");

    private static MuseumCatalog shipped() {
        return new MuseumCatalog(MuseumCatalog.readAll(MuseumCatalogTest.class.getClassLoader()), id -> true);
    }

    private static Set<String> langKeys() throws IOException {
        var keys = new HashSet<String>();
        for (String line : Files.readAllLines(LANG)) {
            int at = line.indexOf('=');
            if (at > 0 && !line.startsWith("#")) keys.add("aetherhaven_museum." + line.substring(0, at));
        }
        return keys;
    }

    @Test
    void theFourWingsLoadInOrderWithAtLeastTenExhibitsEach() {
        var catalog = shipped();
        var own = catalog.wings().stream().filter(wing -> OWN.containsKey(wing.id())).toList();
        assertEquals(List.of("minerals", "flora", "bestiary", "treasures"), own.stream().map(MuseumWing::id).toList());
        for (var wing : own) {
            assertEquals(OWN.get(wing.id()), wing.order(), wing.id());
            assertTrue(wing.exhibits().size() >= 10, wing.id() + " shows " + wing.exhibits().size());
            assertTrue(wing.has(wing.iconItemId()) || !wing.iconItemId().isEmpty(), wing.id() + " has no icon");
        }
        assertEquals(catalog.wings().stream().mapToInt(wing -> wing.exhibits().size()).sum(), catalog.totalExhibits());
        assertTrue(catalog.skipped().isEmpty());
    }

    @Test
    void noItemSitsInTwoOfTheMuseumsOwnWings() {
        var seen = new HashMap<String, String>();
        for (var wing : shipped().wings()) {
            if (!OWN.containsKey(wing.id())) continue;
            for (var exhibit : wing.exhibits()) {
                String before = seen.put(exhibit.itemId(), wing.id());
                assertNull(before, exhibit.itemId() + " is in " + before + " and " + wing.id());
            }
        }
    }

    @Test
    void rewardsComeAtSensibleStepsInMultiplesOfFiveAndFinishingPaysMost() {
        for (var wing : shipped().wings()) {
            if (!OWN.containsKey(wing.id())) continue;
            assertFalse(wing.rewards().isEmpty(), wing.id());
            int gold = 0;
            for (var reward : wing.rewards()) {
                assertTrue(reward.atCount() <= wing.exhibits().size(), wing.id() + " step " + reward.atCount());
                assertTrue(reward.goldCoins() > 0 && reward.goldCoins() % 5 == 0, wing.id() + " gold " + reward.goldCoins());
                assertTrue(reward.goldCoins() > gold, wing.id() + " rewards must grow");
                gold = reward.goldCoins();
                for (var item : reward.items()) assertEquals(0, item.count() % 5, wing.id() + " " + item.itemId());
            }
            assertEquals(wing.exhibits().size(), wing.rewards().getLast().atCount(), wing.id() + " has no reward for finishing");
        }
    }

    @Test
    void everyNameDescriptionAndHintHasEnglishText() throws IOException {
        var keys = langKeys();
        for (var wing : shipped().wings()) {
            if (!OWN.containsKey(wing.id())) continue;
            assertTrue(keys.contains(wing.nameLangKey()), wing.nameLangKey());
            assertTrue(keys.contains(wing.descriptionLangKey()), wing.descriptionLangKey());
            for (var exhibit : wing.exhibits()) {
                assertNotNull(exhibit.hintLangKey(), wing.id() + " " + exhibit.itemId() + " has no hint");
                assertTrue(keys.contains(exhibit.hintLangKey()), exhibit.hintLangKey());
            }
        }
        assertTrue(keys.contains(MuseumService.KEY_WING_LOG));
        for (String line : Files.readAllLines(LANG)) {
            assertFalse(line.contains("—") || line.contains(" - "), "No dashes as pauses: " + line);
        }
    }

    @Test
    void everyMessageTheMuseumSendsHasEnglishText() throws IOException {
        var keys = langKeys();
        for (String line : Files.readAllLines(LANG.resolveSibling("aetherhaven_museum_ledger.lang"))) {
            int at = line.indexOf('=');
            if (at > 0 && !line.startsWith("#")) keys.add("aetherhaven_museum_ledger." + line.substring(0, at));
        }
        // The service writes keys from the bundle root; the page writes them from "page.".
        var quoted = java.util.regex.Pattern.compile("\"((?:chat|log|note|tooltip|step)\\.[A-Za-z.]+|summary)\"");
        int found = 0;
        try (var files = Files.list(Path.of("src/main/java/com/hexvane/aetherhaven/museum"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                var matcher = quoted.matcher(Files.readString(file));
                while (matcher.find()) {
                    found++;
                    String key = matcher.group(1);
                    boolean root = key.startsWith("chat.") || key.startsWith("log.");
                    // The Curator's ledger (MuseumPage) keeps its text in its own bundle.
                    String bundle = root ? "aetherhaven_museum."
                        : file.getFileName().toString().equals("MuseumPage.java") ? "aetherhaven_museum_ledger." : "aetherhaven_museum.page.";
                    assertTrue(keys.contains(bundle + key), file.getFileName() + " sends " + key);
                }
            }
        }
        assertTrue(found >= 10, "Only " + found + " message keys were found in the Museum's code");
        assertTrue(keys.contains("aetherhaven_museum.commands.museum.desc"));
    }

    @Test
    void everyExhibitIconAndRewardOfTheMuseumsOwnWingsIsARealItem() throws IOException {
        var items = GameItems.loadOrNull();
        assumeTrue(items != null, "The game is not installed here");
        for (var wing : shipped().wings()) {
            if (!OWN.containsKey(wing.id())) continue;
            assertTrue(items.exists(wing.iconItemId()), wing.id() + " icon " + wing.iconItemId());
            for (var exhibit : wing.exhibits()) assertTrue(items.exists(exhibit.itemId()), wing.id() + " exhibit " + exhibit.itemId());
            for (var reward : wing.rewards())
                for (var item : reward.items()) assertTrue(items.exists(item.itemId()), wing.id() + " reward " + item.itemId());
            if (wing.id().equals("treasures"))
                for (var exhibit : wing.exhibits()) assertTrue(items.fromThisMod(exhibit.itemId()), exhibit.itemId() + " is not Aetherhaven's own");
        }
    }

    /** A wing nobody can finish would hold its last reward for ever, so every exhibit needs a way to get it. */
    @Test
    void everyExhibitOfTheMuseumsOwnWingsCanBeObtained() throws IOException {
        var items = GameItems.loadOrNull();
        assumeTrue(items != null, "The game is not installed here");
        var unobtainable = new java.util.ArrayList<String>();
        for (var wing : shipped().wings()) {
            if (!OWN.containsKey(wing.id())) continue;
            for (var exhibit : wing.exhibits())
                if (!items.obtainable(exhibit.itemId()) && !GRANTED_BY_CODE.contains(exhibit.itemId())
                    && !MuseumSourcesOutsideTheIndex.REASONS.containsKey(exhibit.itemId())) unobtainable.add(wing.id() + ":" + exhibit.itemId());
        }
        assertTrue(unobtainable.isEmpty(), "No recipe, drop, gathering, trader, shop or production gives " + unobtainable);
    }

    @Test
    void anExhibitWhoseItemDoesNotExistIsLeftOutAndAWingWithNoneLeftIsDropped() {
        var relics = MuseumCatalog.parse(new StringReader("""
            {"id":"relics","order":40,"nameLangKey":"n","descriptionLangKey":"d","iconItemId":"Idol",
             "exhibits":[{"itemId":"Idol","hintLangKey":"h"},{"itemId":"Vase"},{"itemId":"Idol"},{"itemId":" "}],
             "rewards":[{"atCount":2,"goldCoins":25,"curatorReputation":5,"items":[{"itemId":"Ingredient_Bar_Iron","count":5}]},{"atCount":0}]}"""));
        var later = MuseumCatalog.parse(new StringReader("{\"id\":\"vivarium\",\"order\":50,\"exhibits\":[{\"itemId\":\"Moth\"}]}"));
        var first = MuseumCatalog.parse(new StringReader("{\"id\":\"minerals\",\"order\":10,\"exhibits\":[{\"itemId\":\"Ore\"}]}"));
        var twin = MuseumCatalog.parse(new StringReader("{\"id\":\"minerals\",\"order\":99,\"exhibits\":[{\"itemId\":\"Other\"}]}"));
        assertNotNull(relics);
        assertEquals(2, relics.exhibits().size());
        assertEquals(1, relics.rewards().size());
        assertEquals(5, relics.rewards().getFirst().items().getFirst().count());
        assertTrue(later.rewards().isEmpty());
        assertNull(later.exhibits().getFirst().hintLangKey());

        var catalog = new MuseumCatalog(List.of(later, relics, first, twin), id -> !id.equals("Vase") && !id.equals("Moth"));
        assertEquals(List.of("minerals", "relics"), catalog.wings().stream().map(MuseumWing::id).toList());
        assertEquals(List.of("Idol"), catalog.wing("relics").exhibits().stream().map(MuseumWing.Exhibit::itemId).toList());
        assertEquals("Ore", catalog.wing("minerals").exhibits().getFirst().itemId());
        assertEquals(Set.of("vivarium:Moth", "relics:Vase"), Set.copyOf(catalog.skipped()));
        assertNull(catalog.wing("vivarium"));
        assertNull(catalog.wing(null));
        assertTrue(MuseumCatalog.empty().wings().isEmpty());
        assertFalse(MuseumCatalog.parse(new StringReader("{\"order\":1}")).valid());
    }
}
