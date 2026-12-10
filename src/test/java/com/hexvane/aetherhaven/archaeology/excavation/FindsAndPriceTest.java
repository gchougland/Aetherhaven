package com.hexvane.aetherhaven.archaeology.excavation;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.archaeology.ArchaeologyCatalog;
import com.hexvane.aetherhaven.archaeology.ArchaeologyLootPolicy;
import com.hexvane.aetherhaven.archaeology.ArchaeologyLootTable;
import com.hexvane.aetherhaven.archaeology.TownArchaeology;
import com.hexvane.aetherhaven.archaeology.excavation.core.Condition;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** What comes out of a dig, what it is worth by condition, and what never comes out. */
@Tag("curiosities")
class FindsAndPriceTest {
    static final Path RES = Path.of("src/main/resources");
    static final Path LOOT = RES.resolve("Server/Aetherhaven/Archaeology/loot.json");

    static ArchaeologyCatalog shipped() throws Exception {
        try (Reader reader = Files.newBufferedReader(LOOT)) {
            return ArchaeologyCatalog.merge(List.of(ArchaeologyCatalog.read(reader)));
        }
    }

    @Test void strongboxesTurnUpInDigs() throws Exception {
        ArchaeologyCatalog catalog = shipped();
        Set<String> seen = new HashSet<>();
        Random random = new Random(5);
        int since = 0;
        for (int i = 0; i < 3000; i++) {
            ArchaeologyLootPolicy.Drop drop = ArchaeologyLootPolicy.roll(catalog.tiers(), random, since, catalog.pityDigs(), id -> true);
            assertNotNull(drop);
            seen.add(drop.itemId());
            since = drop.relic() ? 0 : since + 1;
        }
        assertTrue(seen.contains("Aetherhaven_Strongbox_Wooden"), "wooden strongboxes are dug up");
        assertTrue(seen.contains("Aetherhaven_Strongbox_Iron"), "iron strongboxes are dug up");
        // Old pottery, coins and shells at worst; the gear of the old peoples among the better finds.
        for (String find : List.of("Deco_Pot_Clay_Broken", "Furniture_Feran_Pot", "Aetherhaven_Gold_Coin", "Deco_Coral_Shell",
            "Armor_Trork_Chest", "Armor_Kweebec_Head", "Weapon_Sword_Bone")) {
            assertTrue(seen.contains(find), find);
        }
        // Earth and stone only ever come from a failed dig, and plain metal or crude gear never comes up at all.
        for (String id : catalog.allItemIds()) {
            boolean failedOnly = catalog.failedDig().stream().anyMatch(e -> e.itemId().equals(id));
            assertFalse(seen.contains(id) && failedOnly, id + " is dug up by a successful dig");
            assertFalse(id.startsWith("Ore_") || id.contains("_Crude") || id.startsWith("Tool_"), id);
        }
    }

    @Test void aFailedDigGivesEarthOrStoneAndKeepsTheRelicPromise() throws Exception {
        ArchaeologyCatalog catalog = shipped();
        Set<String> seen = new HashSet<>();
        Random random = new Random(11);
        for (int i = 0; i < 200; i++) {
            ArchaeologyLootPolicy.Drop drop = ArchaeologyLootPolicy.rollFailed(catalog.failedDig(), random, id -> true);
            assertNotNull(drop);
            assertFalse(drop.relic());
            assertTrue(drop.count() >= 2 && drop.count() <= 4);
            seen.add(drop.itemId());
        }
        assertEquals(Set.of("Soil_Clay", "Rubble_Stone"), seen);
        assertNull(ArchaeologyLootPolicy.rollFailed(catalog.failedDig(), random, id -> false));

        TownArchaeology state = new TownArchaeology();
        UUID ada = UUID.randomUUID();
        state.setDigsSinceRelic(ada, 5);
        state.countPity(ada, true); // the relic was rolled when the pit was staked
        state.loseFind(ada, true, 5);
        assertTrue(ArchaeologyLootPolicy.relicIsDue(state.getDigsSinceRelic(ada), catalog.pityDigs()), "the lost relic is still due");
        UUID bo = UUID.randomUUID();
        state.countPity(bo, false);
        state.loseFind(bo, false, 0);
        assertEquals(1, state.getDigsSinceRelic(bo), "a lost ordinary find counts once, as the dig it was");
        assertEquals(2, state.getTotalDigs());
    }

    @Test void everyFindIsAnItemTheGameHas() throws Exception {
        var items = com.hexvane.aetherhaven.testsupport.GameItems.loadOrNull();
        org.junit.jupiter.api.Assumptions.assumeTrue(items != null, "the installed game is not on this machine");
        for (String id : shipped().allItemIds()) {
            assertTrue(items.exists(id), id);
        }
    }

    @Test void noFindTellsOfAnOlderTown() throws Exception {
        String loot = Files.readString(LOOT, StandardCharsets.UTF_8);
        String lang = Files.readString(RES.resolve("Server/Languages/en-US/aetherhaven_dig.lang"), StandardCharsets.UTF_8);
        for (String text : List.of(loot, lang)) {
            String lower = text.toLowerCase(java.util.Locale.ROOT);
            assertFalse(lower.contains("hearthmere"));
            assertFalse(lower.contains("old town"));
            assertFalse(lower.contains("settlement"));
        }
        for (ArchaeologyLootTable.Tier tier : shipped().tiers()) {
            for (ArchaeologyLootTable.Entry entry : tier.entries()) {
                assertFalse(entry.itemId().contains("Fragment_Town"), entry.itemId());
            }
        }
    }

    @Test void conditionSetsTheSellPrice() {
        assertEquals(Condition.Grade.PRISTINE, Condition.grade(100));
        assertEquals(Condition.Grade.PRISTINE, Condition.grade(90));
        assertEquals(Condition.Grade.FINE, Condition.grade(89));
        assertEquals(Condition.Grade.FINE, Condition.grade(70));
        assertEquals(Condition.Grade.WORN, Condition.grade(69));
        assertEquals(Condition.Grade.WORN, Condition.grade(40));
        assertEquals(Condition.Grade.CHIPPED, Condition.grade(39));
        assertEquals(120, Condition.scalePrice(120, 95));
        assertEquals(96, Condition.scalePrice(120, 85));
        assertEquals(72, Condition.scalePrice(120, 50));
        assertEquals(48, Condition.scalePrice(120, 10));
        assertEquals(1, Condition.scalePrice(1, 10), "never below one coin");
        assertEquals(0, Condition.scalePrice(0, 10));
        // Better excavation, better price, at every step.
        long last = Long.MAX_VALUE;
        for (int c = 100; c >= 0; c -= 10) {
            long price = Condition.scalePrice(200, c);
            assertTrue(price <= last);
            last = price;
        }
    }

    @Test void stackableFindsComeOutInGreaterNumbersWhenDugCarefully() {
        assertEquals(10, Condition.scaleCount(10, 100));
        assertEquals(8, Condition.scaleCount(10, 75));
        assertEquals(4, Condition.scaleCount(10, 20));
        assertEquals(1, Condition.scaleCount(2, 5));
        assertEquals(1, Condition.scaleCount(1, 5));
    }

    @Test void relicsAndStrongboxesHaveAShopPrice() throws Exception {
        JsonObject prices = JsonParser.parseString(Files.readString(RES.resolve("Server/Aetherhaven/ShopPrices/archaeology_finds.json")))
            .getAsJsonObject().getAsJsonObject("prices");
        for (String relic : shipped().relicItemIds()) {
            assertTrue(prices.has(relic) && prices.get(relic).getAsLong() > 5, relic);
        }
        assertTrue(prices.has("Aetherhaven_Strongbox_Wooden"));
        assertTrue(prices.has("Aetherhaven_Strongbox_Iron"));
    }

    @Test void aFindLeftInTheGroundWaitsForItsFinderAndSurvivesASave() {
        TownArchaeology state = new TownArchaeology();
        UUID ada = UUID.randomUUID();
        ArchaeologyLootPolicy.Drop relic = new ArchaeologyLootPolicy.Drop("Aetherhaven_Artifact_Lost_Charter", 1, "rare", "Rare", true);
        state.returnFind(ada, new TownArchaeology.ReturnedFind(relic, 62));
        state.markTaught(ada);
        Gson gson = new Gson();
        TownArchaeology back = gson.fromJson(gson.toJson(state), TownArchaeology.class);
        assertTrue(back.wasTaught(ada));
        assertNull(back.peekReturnedFind(UUID.randomUUID()));
        TownArchaeology.ReturnedFind find = back.takeReturnedFind(ada);
        assertNotNull(find);
        assertEquals(relic, find.drop());
        assertEquals(62, find.condition);
        assertNull(back.takeReturnedFind(ada), "taken once");
    }
}
