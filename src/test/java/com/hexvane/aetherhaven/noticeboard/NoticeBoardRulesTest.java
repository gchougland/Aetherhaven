package com.hexvane.aetherhaven.noticeboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class NoticeBoardRulesTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Path REQUESTS = RESOURCES.resolve("Server/Aetherhaven/NoticeBoard/requests.json");
    private static final Path BLOCK = RESOURCES.resolve("Server/Item/Items/Aetherhaven/Aetherhaven_Notice_Board.json");
    private static final UUID TOWN = UUID.fromString("6a1f3c2e-0000-4000-8000-000000000001");
    private static final long DAY = -719100L;

    private static NoticeBoardCatalog shipped() throws IOException {
        return NoticeBoardCatalog.parse(new StringReader(Files.readString(REQUESTS)));
    }

    private static List<NoticeBoardRules.Resident> residents() {
        return List.of(
            new NoticeBoardRules.Resident("Aetherhaven_Farmer", "farmer"),
            new NoticeBoardRules.Resident("Aetherhaven_Chef", "chef"),
            new NoticeBoardRules.Resident("Aetherhaven_Miner", "miner"),
            new NoticeBoardRules.Resident("Aetherhaven_Logger", "logger"),
            new NoticeBoardRules.Resident("Aetherhaven_Florist", "florist"));
    }

    @Test
    void picksThreeDifferentVillagersStablyForTheSameDayAndTown() throws IOException {
        NoticeBoardCatalog catalog = shipped();
        var first = NoticeBoardRules.pick(residents(), catalog::optionsFor, DAY, TOWN);
        var shuffledInput = new java.util.ArrayList<>(residents());
        java.util.Collections.reverse(shuffledInput);
        var again = NoticeBoardRules.pick(shuffledInput, catalog::optionsFor, DAY, TOWN);
        assertEquals(3, first.size());
        Set<String> villagers = new HashSet<>();
        for (int i = 0; i < first.size(); i++) {
            assertTrue(villagers.add(first.get(i).getVillagerRoleId()), "one request per villager");
            assertEquals(first.get(i).getVillagerRoleId(), again.get(i).getVillagerRoleId());
            assertEquals(first.get(i).getItemId(), again.get(i).getItemId());
            TownNoticeBoard.Request request = first.get(i);
            assertTrue(catalog.optionsFor(request.getKind()).stream()
                .anyMatch(o -> o.itemId().equals(request.getItemId())), "the item comes from the villager's kind");
        }
    }

    @Test
    void differentDaysOrTownsUsuallyGiveDifferentBoards() throws IOException {
        NoticeBoardCatalog catalog = shipped();
        Set<String> boards = new HashSet<>();
        for (long d = DAY; d < DAY + 20; d++) {
            StringBuilder sb = new StringBuilder();
            for (var r : NoticeBoardRules.pick(residents(), catalog::optionsFor, d, TOWN)) {
                sb.append(r.getVillagerRoleId()).append(r.getItemId());
            }
            boards.add(sb.toString());
        }
        assertTrue(boards.size() > 5, "twenty days should not repeat one board");
    }

    @Test
    void smallTownsPostFewerRequestsAndEmptyTownsNone() throws IOException {
        NoticeBoardCatalog catalog = shipped();
        assertEquals(0, NoticeBoardRules.pick(List.of(), catalog::optionsFor, DAY, TOWN).size());
        var two = NoticeBoardRules.pick(residents().subList(0, 2), catalog::optionsFor, DAY, TOWN);
        assertEquals(2, two.size());
        var unknown = NoticeBoardRules.pick(
            List.of(new NoticeBoardRules.Resident("Aetherhaven_Someone", "nobody_kind")), catalog::optionsFor, DAY, TOWN);
        assertEquals(1, unknown.size(), "an unlisted kind uses the default requests");
    }

    @Test
    void handOverRulesAndOneBonusPerDay() {
        TownNoticeBoard board = new TownNoticeBoard();
        assertNull(board.getDay());
        assertEquals(NoticeBoardRules.Refusal.STALE, NoticeBoardRules.canFulfil(board, 0, DAY, 99));
        board.post(DAY, List.of(
            new TownNoticeBoard.Request("A", "farmer", "Plant_Crop_Wheat_Item", 10, 10),
            new TownNoticeBoard.Request("B", "chef", "Food_Egg", 5, 10),
            new TownNoticeBoard.Request("C", "miner", "Ore_Copper", 15, 15)));
        assertEquals(NoticeBoardRules.Refusal.NOT_ENOUGH, NoticeBoardRules.canFulfil(board, 0, DAY, 9));
        assertEquals(NoticeBoardRules.Refusal.OK, NoticeBoardRules.canFulfil(board, 0, DAY, 10));
        assertEquals(NoticeBoardRules.Refusal.UNKNOWN, NoticeBoardRules.canFulfil(board, 3, DAY, 10));
        assertEquals(NoticeBoardRules.Refusal.STALE, NoticeBoardRules.canFulfil(board, 0, DAY + 1, 10), "requests lapse at dawn");
        assertEquals(0, NoticeBoardRules.fulfil(board, 0, "p1"));
        assertEquals(NoticeBoardRules.Refusal.ALREADY_DONE, NoticeBoardRules.canFulfil(board, 0, DAY, 10));
        assertEquals(0, NoticeBoardRules.fulfil(board, 1, "p2"));
        assertEquals(NoticeBoardRules.ALL_DONE_BONUS_GOLD, NoticeBoardRules.fulfil(board, 2, "p1"));
        assertTrue(board.isBonusPaid());
        board.post(DAY + 1, List.of());
        assertFalse(board.isBonusPaid(), "a new day starts without the bonus");
        assertFalse(NoticeBoardRules.allDone(board));
    }

    @Test
    void stateSurvivesASaveAndOldSavesWithoutIt() {
        Gson gson = new GsonBuilder().create();
        TownNoticeBoard board = new TownNoticeBoard();
        board.post(DAY, List.of(new TownNoticeBoard.Request("A", "farmer", "Plant_Crop_Wheat_Item", 10, 10)));
        NoticeBoardRules.fulfil(board, 0, "11111111-1111-1111-1111-111111111111");
        TownNoticeBoard back = gson.fromJson(gson.toJson(board), TownNoticeBoard.class);
        assertNotNull(back.getDay());
        assertEquals(DAY, back.getDay().longValue(), "negative game days survive");
        assertEquals("11111111-1111-1111-1111-111111111111", back.getRequests().get(0).getFulfilledBy());
        assertEquals(10, back.getRequests().get(0).getCount());
        TownNoticeBoard old = gson.fromJson("{}", TownNoticeBoard.class);
        assertNull(old.getDay());
        assertTrue(old.getRequests().isEmpty());
        TownNoticeBoard.Request blank = gson.fromJson("{}", TownNoticeBoard.Request.class);
        assertEquals("", blank.getItemId());
        assertFalse(blank.isDone());
    }

    @Test
    void shippedRequestsAreMultiplesOfFiveAndCoverEveryCoreKind() throws IOException {
        NoticeBoardCatalog catalog = shipped();
        assertFalse(catalog.optionsFor(NoticeBoardCatalog.DEFAULT_KIND).isEmpty());
        for (var entry : catalog.all().entrySet()) {
            assertFalse(entry.getValue().isEmpty(), entry.getKey());
            for (var o : entry.getValue()) {
                assertTrue(o.valid(), entry.getKey() + " " + o);
            }
        }
        for (String kind : List.of("farmer", "chef", "miner", "logger", "blacksmith", "innkeeper", "florist", "priestess",
            "elder_lyren", "merchant", "builder", "rancher")) {
            assertTrue(catalog.all().containsKey(kind), kind);
        }
        var bad = NoticeBoardCatalog.parse(new StringReader(
            "{\"default\":[{\"itemId\":\"Ore_Copper\",\"count\":7,\"gold\":10},{\"itemId\":\"Ore_Iron\",\"count\":5,\"gold\":10}]}"));
        assertEquals(1, bad.optionsFor("x").size(), "counts that are not multiples of five are skipped");
    }

    @Test
    void everyItemAndAssetIsRealInTheReleaseGame() throws IOException {
        String appData = System.getenv("APPDATA");
        Assumptions.assumeTrue(appData != null);
        Path assets = Path.of(appData, "Hytale/install/release/package/game/latest/Assets.zip");
        Assumptions.assumeTrue(Files.isRegularFile(assets));
        JsonObject block = JsonParser.parseString(Files.readString(BLOCK)).getAsJsonObject();
        try (ZipFile zip = new ZipFile(assets.toFile())) {
            Set<String> items = new HashSet<>();
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.startsWith("Server/Item/Items/") && name.endsWith(".json")) {
                    items.add(name.substring(name.lastIndexOf('/') + 1, name.length() - 5));
                }
            }
            for (var options : shipped().all().values()) {
                for (var o : options) {
                    assertTrue(items.contains(o.itemId()), o.itemId());
                }
            }
            for (String icon : List.of(NoticeBoardPage.ICON_FESTIVAL, NoticeBoardPage.ICON_FOOD, NoticeBoardPage.ICON_NEWS)) {
                assertTrue(items.contains(icon), icon);
            }
            var type = block.getAsJsonObject("BlockType");
            for (String path : List.of(
                "Common/" + type.get("CustomModel").getAsString(),
                "Common/" + type.getAsJsonArray("CustomModelTexture").get(0).getAsJsonObject().get("Texture").getAsString(),
                "Common/" + block.get("Icon").getAsString())) {
                // The board has its own model, texture and icon in the mod; none of it is borrowed from the game.
                assertTrue(Files.isRegularFile(RESOURCES.resolve(path)), path);
                assertNull(zip.getEntry(path), path + " should not shadow a game file");
            }
        }
        String hint = type(block).get("InteractionHint").getAsString();
        assertEquals("aetherhaven_noticeboard.hint", hint);
        String lang = Files.readString(RESOURCES.resolve("Server/Languages/en-US/aetherhaven_noticeboard.lang"), StandardCharsets.UTF_8);
        assertTrue(lang.lines().anyMatch(l -> l.startsWith("hint=") && l.contains("{key}")));
    }

    private static JsonObject type(JsonObject block) {
        return block.getAsJsonObject("BlockType");
    }

    @Test
    void thanksOnlyPromisesFriendshipWhenTheVillagerWasThere() {
        String away = NoticeBoardRules.thanks(15, 0, false, false);
        assertTrue(away.contains("15 gold"));
        assertTrue(away.contains("only the gold changed hands"), away);
        String there = NoticeBoardRules.thanks(15, 0, true, false);
        assertTrue(there.contains("15 gold"));
        assertFalse(there.contains("not around"), there);
        String full = NoticeBoardRules.thanks(20, NoticeBoardRules.ALL_DONE_BONUS_GOLD, true, true);
        assertTrue(full.contains("plus " + NoticeBoardRules.ALL_DONE_BONUS_GOLD));
        assertTrue(full.contains("went to the treasury"));
        assertFalse(full.contains("-"), "no dashes in player text");
    }

    @Test
    void lovesShowOnlyOnceTheTownHasFoundThemOutByGiving() {
        List<String> loves = List.of("Food_Bread", "Ore_Topaz", "Plant_Flower_Common_Yellow");
        // Nothing given yet: nothing is shown, however much the villager loves.
        assertTrue(NoticeBoardRules.discoveredLoves(List.of(), loves).isEmpty());
        assertTrue(NoticeBoardRules.discoveredLoves(null, loves).isEmpty());
        var log = new java.util.ArrayList<com.hexvane.aetherhaven.town.VillagerGiftLogEntry>();
        String alice = UUID.randomUUID().toString();
        String bob = UUID.randomUUID().toString();
        log.add(new com.hexvane.aetherhaven.town.VillagerGiftLogEntry(
            "Food_Bread", com.hexvane.aetherhaven.villager.gift.GiftPreference.LIKE, alice, 1));
        // A gift that was only liked reveals no love.
        assertTrue(NoticeBoardRules.discoveredLoves(log, loves).isEmpty());
        log.add(new com.hexvane.aetherhaven.town.VillagerGiftLogEntry(
            "Ore_Topaz", com.hexvane.aetherhaven.villager.gift.GiftPreference.LOVE, alice, 2));
        log.add(new com.hexvane.aetherhaven.town.VillagerGiftLogEntry(
            "Plant_Flower_Common_Yellow", com.hexvane.aetherhaven.villager.gift.GiftPreference.LOVE, bob, 3));
        log.add(new com.hexvane.aetherhaven.town.VillagerGiftLogEntry(
            "Ore_Topaz", com.hexvane.aetherhaven.villager.gift.GiftPreference.LOVE, bob, 4));
        // Any member's discovery counts for the town board, newest first, each item once.
        assertEquals(List.of("Ore_Topaz", "Plant_Flower_Common_Yellow"), NoticeBoardRules.discoveredLoves(log, loves));
        // A love the villager no longer has is not shown.
        assertEquals(List.of("Ore_Topaz"), NoticeBoardRules.discoveredLoves(log, List.of("Ore_Topaz")));
    }
}
