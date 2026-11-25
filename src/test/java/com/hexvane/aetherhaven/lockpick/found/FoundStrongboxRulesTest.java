package com.hexvane.aetherhaven.lockpick.found;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.lockpick.LockPuzzle;
import com.hexvane.aetherhaven.lockpick.StrongboxTier;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The rules of found strongboxes: rolls, the raid's chests, who may pick or pry, crumbling and the kept lock. */
@Tag("curiosities")
class FoundStrongboxRulesTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Predicate<String> ALL = id -> true;
    private static final UUID ALICE = new UUID(0, 1);
    private static final UUID BRAM = new UUID(0, 2);

    static StrongboxSources shipped() throws IOException {
        StrongboxSources.File file = new Gson().fromJson(
            Files.readString(RES.resolve("Server/Aetherhaven/Lockpicking/Sources/aetherhaven.json"), StandardCharsets.UTF_8),
            StrongboxSources.File.class);
        return StrongboxSources.merge(List.of(file));
    }

    static StrongboxTier tier(String name) throws IOException {
        return new Gson().fromJson(Files.readString(RES.resolve("Server/Aetherhaven/Lockpicking/Strongboxes/strongbox_" + name + ".json")),
            StrongboxTier.class);
    }

    @Test
    void ruleKeysMatchExactlyByStarAndByAtLeast() {
        assertTrue(FoundStrongboxRules.keyMatches("*", "anything"));
        assertTrue(FoundStrongboxRules.keyMatches("b", "B"));
        assertTrue(FoundStrongboxRules.keyMatches("3+", "3"));
        assertTrue(FoundStrongboxRules.keyMatches("3+", "4"));
        assertFalse(FoundStrongboxRules.keyMatches("3+", "2"));
        assertFalse(FoundStrongboxRules.keyMatches("3+", "void"));
        assertFalse(FoundStrongboxRules.keyMatches("S", "SS"));
    }

    @Test
    void theShippedRatesAreTheDesignTable() throws IOException {
        StrongboxSources data = shipped();
        assertEquals(1.0, FoundStrongboxRules.ruleFor(data.source("raid"), "C").chance());
        assertEquals(Map.of("wooden", 100), FoundStrongboxRules.ruleFor(data.source("raid"), "E").tiers());
        assertEquals(Map.of("wooden", 30, "iron", 70), FoundStrongboxRules.ruleFor(data.source("raid"), "A").tiers());
        assertEquals(Map.of("iron", 40, "gilded", 60), FoundStrongboxRules.ruleFor(data.source("raid"), "SSS").tiers());
        assertEquals(0.35, FoundStrongboxRules.ruleFor(data.source("washed"), "*").chance());
        assertEquals(0.6, FoundStrongboxRules.ruleFor(data.source("rescue"), "B").chance());
        assertEquals(0.06, FoundStrongboxRules.ruleFor(data.source("lootChest"), "1").chance());
        assertEquals(0.07, FoundStrongboxRules.ruleFor(data.source("lootChest"), "2").chance());
        assertEquals(0.08, FoundStrongboxRules.ruleFor(data.source("lootChest"), "4").chance());
        assertEquals(0.15, FoundStrongboxRules.ruleFor(data.source("hunt"), "voidspawn").chance());
        assertEquals(0.25, FoundStrongboxRules.ruleFor(data.source("hunt"), "void").chance());
        assertNull(FoundStrongboxRules.ruleFor(data.source("hunt"), "bone"), "an easy hunt pays no box");
        assertEquals("war", data.source("raid").look());
        assertEquals("washed", data.source("washed").look());
        assertEquals(5, data.source("raid").reserveMinutes());
        assertEquals(48, data.source("raid").reserveRadius());
    }

    @Test
    void aPackAddsRulesThatComeFirstAndNewSources() throws IOException {
        StrongboxSources.File extra = new Gson().fromJson("""
            {"sources": {"washed": {"rules": [{"keys": ["*"], "chance": 1.0, "tiers": {"gilded": 1}}]},
                         "fishing": {"look": "washed", "rules": [{"keys": ["*"], "chance": 0.02, "tiers": {"wooden": 1}}]}}}
            """, StrongboxSources.File.class);
        StrongboxSources.File base = new Gson().fromJson(
            Files.readString(RES.resolve("Server/Aetherhaven/Lockpicking/Sources/aetherhaven.json")), StrongboxSources.File.class);
        StrongboxSources merged = StrongboxSources.merge(List.of(base, extra));
        assertEquals(1.0, FoundStrongboxRules.ruleFor(merged.source("washed"), "*").chance());
        assertEquals("washed", merged.source("washed").look(), "a pack that names no look keeps the mod's");
        assertEquals(2, merged.source("washed").rules().size());
        assertNotNull(merged.source("fishing"));
        assertEquals(6, merged.all().size());
    }

    @Test
    void rollsFollowTheChanceAndTheWeights() throws IOException {
        StrongboxSources.Source washed = shipped().source("washed");
        Random random = new Random(1);
        int hits = 0;
        int wooden = 0;
        for (int i = 0; i < 20_000; i++) {
            String t = FoundStrongboxRules.roll(washed, "*", random, ALL);
            if (t != null) {
                hits++;
                if (t.equals("wooden")) wooden++;
            }
        }
        assertEquals(0.35, hits / 20_000.0, 0.015);
        assertEquals(0.80, wooden / (double) hits, 0.02);
    }

    @Test
    void aTierThatCannotBeFoundIsLeftOutOfTheWeights() throws IOException {
        StrongboxSources.Source raid = shipped().source("raid");
        Random random = new Random(2);
        for (int i = 0; i < 500; i++) {
            assertEquals("iron", FoundStrongboxRules.roll(raid, "S", random, id -> !id.equals("gilded")));
        }
        assertNull(FoundStrongboxRules.roll(raid, "E", random, id -> !id.equals("wooden")), "nothing left to give");
    }

    @Test
    void theFeastmastersHordeLeavesAGildedAndAnIronChest() throws IOException {
        StrongboxSources.Source raid = shipped().source("raid");
        assertEquals(List.of("gilded", "iron"), FoundStrongboxRules.raidChests(raid, "feastmasters_horde", "SS", new Random(3), ALL));
        assertEquals("Goblin_Feastmaster", raid.entries().get("feastmasters_horde").bossRole());
        assertEquals(List.of("wooden"), FoundStrongboxRules.raidChests(raid, "goblin_scouts", "D", new Random(3), ALL));
        assertEquals(1, FoundStrongboxRules.raidChests(raid, null, null, new Random(3), ALL).size(), "an unranked raid rolls as E");
    }

    @Test
    void aWarChestIsKeptForTheFightersUntilItsTimeRunsOut() {
        FoundStrongbox box = new FoundStrongbox(0, 64, 0, "iron", "war", "raid", 9L, 1L);
        box.reservedFor = new ArrayList<>(List.of(ALICE.toString()));
        box.reservedUntilMs = 1_000L;
        assertEquals(FoundStrongboxRules.Refusal.RESERVED, FoundStrongboxRules.mayPick(box, BRAM, false, true, null, 500L));
        assertEquals(FoundStrongboxRules.Refusal.NONE, FoundStrongboxRules.mayPick(box, ALICE, false, true, null, 500L));
        assertEquals(FoundStrongboxRules.Refusal.NONE, FoundStrongboxRules.mayPick(box, BRAM, false, true, null, 1_000L));
        assertEquals(FoundStrongboxRules.Refusal.RESERVED, FoundStrongboxRules.mayBreak(box, BRAM, false, true, null, 500L),
            "nobody pries a reserved chest loose either");
    }

    @Test
    void oneAtATimeAndOnlyMembersInAProtectedTown() {
        FoundStrongbox box = new FoundStrongbox(0, 64, 0, "wooden", "camp", "rescue", 9L, 1L);
        assertEquals(FoundStrongboxRules.Refusal.BUSY, FoundStrongboxRules.mayPick(box, BRAM, false, true, ALICE, 0L));
        assertEquals(FoundStrongboxRules.Refusal.NONE, FoundStrongboxRules.mayPick(box, ALICE, false, true, ALICE, 0L));
        assertEquals(FoundStrongboxRules.Refusal.NOT_MEMBER, FoundStrongboxRules.mayPick(box, BRAM, true, false, null, 0L));
        assertEquals(FoundStrongboxRules.Refusal.BUSY, FoundStrongboxRules.mayBreak(box, BRAM, false, true, ALICE, 0L),
            "nobody pries a box from under its picker");
        box.opened = true;
        assertEquals(FoundStrongboxRules.Refusal.OPENED, FoundStrongboxRules.mayPick(box, ALICE, false, true, null, 0L));
        assertEquals(FoundStrongboxRules.Refusal.NONE, FoundStrongboxRules.mayBreak(box, BRAM, false, true, null, 0L));
        assertEquals(FoundStrongboxRules.Refusal.NOT_MEMBER, FoundStrongboxRules.mayBreak(box, BRAM, true, false, null, 0L));
    }

    @Test
    void anOpenBoxCrumblesAtTheNextDawnAndALockedOneNever() {
        FoundStrongbox box = new FoundStrongbox(0, 64, 0, "wooden", "camp", "rescue", 9L, 1L);
        assertFalse(FoundStrongboxRules.crumbles(box, 100L));
        box.opened = true;
        box.openedDay = 10L;
        assertFalse(FoundStrongboxRules.crumbles(box, 10L));
        assertTrue(FoundStrongboxRules.crumbles(box, 11L));
    }

    @Test
    void aHalfPickedLockIsRebuiltExactlyFromItsPresses() throws IOException {
        StrongboxTier gilded = tier("gilded");
        FoundStrongbox box = new FoundStrongbox(0, 64, 0, "gilded", "war", "raid", 20261125L, 1L);
        box.capacity = gilded.capacity(1);
        LockPuzzle live = gilded.newPuzzle(1, box.seed);
        int presses = 0;
        // Press low to high on every pin until two are set or a pick breaks twice: wrong presses, a break and a slip.
        for (int pin = 0; pin < live.pins() && live.setCount() < 2; pin++) {
            for (int h = 1; h <= live.heights() && !live.isSet(pin); h++) {
                if (live.canProbe(pin, h)) {
                    live.probe(pin, h);
                    box.press(pin, h);
                    presses++;
                }
            }
        }
        // Round trip through the file format.
        FoundStrongbox read = new Gson().fromJson(new Gson().toJson(box), FoundStrongbox.class);
        LockPuzzle kept = FoundStrongboxRules.replay(gilded, read);
        assertEquals(presses, kept.beats());
        assertEquals(live.tension(), kept.tension());
        assertEquals(live.brokenPicks(), kept.brokenPicks());
        for (int pin = 0; pin < live.pins(); pin++) {
            assertEquals(live.isSet(pin), kept.isSet(pin), "pin " + pin);
            assertEquals(live.isFound(pin), kept.isFound(pin), "pin " + pin);
        }
        assertTrue(kept.setCount() > 0);
    }

    @Test
    void looksMapToTheBlockStatesAndTiersToTheirBlocks() {
        assertNull(FoundStrongboxRules.lockedState("camp"));
        assertEquals("Washed", FoundStrongboxRules.lockedState("washed"));
        assertEquals("War_Open", FoundStrongboxRules.openState("WAR"));
        assertEquals("Open", FoundStrongboxRules.openState(null));
        assertEquals("Aetherhaven_Found_Strongbox_Gilded", FoundStrongboxRules.blockIdFor("Aetherhaven_Strongbox_Gilded"));
    }

    @Test
    void everyTierHasItsBlockWithAllStatesAndOnlyLockedStatesPryLooseAsTheHeldBox() throws IOException {
        for (String t : List.of("Wooden", "Iron", "Gilded")) {
            var item = com.google.gson.JsonParser.parseString(Files.readString(
                RES.resolve("Server/Item/Items/Aetherhaven/Aetherhaven_Found_Strongbox_" + t + ".json"))).getAsJsonObject();
            var block = item.getAsJsonObject("BlockType");
            assertEquals("Aetherhaven_Strongbox_" + t, block.getAsJsonObject("Gathering").getAsJsonObject("Breaking").get("ItemId").getAsString());
            assertTrue(block.get("InteractionHint").getAsString().startsWith("aetherhaven_found_strongbox."));
            var states = block.getAsJsonObject("State").getAsJsonObject("Definitions");
            assertEquals(java.util.Set.of("Open", "Washed", "Washed_Open", "War", "War_Open"), states.keySet());
            for (String open : List.of("Open", "Washed_Open", "War_Open")) {
                String drop = states.getAsJsonObject(open).getAsJsonObject("Gathering").getAsJsonObject("Breaking").get("ItemId").getAsString();
                assertFalse(drop.startsWith("Aetherhaven_Strongbox_"), open + " of " + t + " must not break into a fresh strongbox");
                assertTrue(states.getAsJsonObject(open).has("CustomModelAnimation"), open + " swings its lid");
            }
            for (String locked : List.of("Washed", "War")) {
                assertFalse(states.getAsJsonObject(locked).has("Gathering"), locked + " keeps the locked drop");
            }
        }
        String lang = Files.readString(RES.resolve("Server/Languages/en-US/aetherhaven_found_strongbox.lang"));
        assertTrue(lang.contains("hint.pick=") && lang.contains("{key}"));
    }
}
