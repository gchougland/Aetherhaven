package com.hexvane.aetherhaven.noticeboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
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
    private static final Path BLOCK = RESOURCES.resolve("Server/Item/Items/Aetherhaven/Aetherhaven_Notice_Board.json");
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
