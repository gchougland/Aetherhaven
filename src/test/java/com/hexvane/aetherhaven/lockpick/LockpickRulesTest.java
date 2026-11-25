package com.hexvane.aetherhaven.lockpick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The lock rules, the shipped strongbox tiers and the files a player meets them through. */
@Tag("curiosities")
class LockpickRulesTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Path TIERS = RES.resolve("Server/Aetherhaven/Lockpicking/Strongboxes");
    private static final Path ITEMS = RES.resolve("Server/Item/Items/Aetherhaven");

    private static List<StrongboxTier> tiers() throws IOException {
        List<StrongboxTier> out = new ArrayList<>();
        Gson gson = new Gson();
        try (Stream<Path> files = Files.list(TIERS)) {
            for (Path file : files.sorted().toList()) {
                out.add(gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), StrongboxTier.class));
            }
        }
        return new LockpickCatalog(out, LockpickSkill.defaults()).tiers();
    }

    @Test
    void theThreeTiersShipWithThePinsAndHeightsOfTheDesign() throws IOException {
        List<StrongboxTier> tiers = tiers();
        assertEquals(3, tiers.size());
        assertEquals(List.of("wooden", "iron", "gilded"), tiers.stream().map(StrongboxTier::id).toList());
        assertEquals(List.of(3, 4, 5), tiers.stream().map(StrongboxTier::pins).toList());
        assertEquals(List.of(4, 5, 6), tiers.stream().map(StrongboxTier::heights).toList());
        for (StrongboxTier tier : tiers) {
            assertTrue(tier.valid(), tier.id());
            assertTrue(Files.isRegularFile(ITEMS.resolve(tier.itemId() + ".json")), tier.itemId() + " has no item file");
        }
    }

    @Test
    void sensiblePlayOpensEveryLockWithinThePickBudgetAtEveryLevel() throws IOException {
        for (StrongboxTier tier : tiers()) {
            for (int level = 1; level <= LockpickSkill.MAX_LEVEL; level++) {
                for (long seed = 0; seed < 1000; seed++) {
                    LockSolver.Result result = LockSolver.solve(tier.newPuzzle(level, seed));
                    String where = tier.id() + " level " + level + " seed " + seed;
                    assertTrue(result.opened(), where + " was not opened");
                    // A pick breaks on a wrong probe and a wrong probe never opens the lock, so the player needs
                    // one more pick than the number that broke.
                    assertTrue(result.brokenPicks() < tier.pickBudget(), where + " broke " + result.brokenPicks());
                }
            }
        }
    }

    @Test
    void aHigherLevelNeverBreaksMorePicks() throws IOException {
        for (StrongboxTier tier : tiers()) {
            for (long seed = 0; seed < 200; seed++) {
                int before = Integer.MAX_VALUE;
                for (int level = 1; level <= LockpickSkill.MAX_LEVEL; level++) {
                    int broken = LockSolver.solve(tier.newPuzzle(level, seed)).brokenPicks();
                    assertTrue(broken <= before, tier.id() + " seed " + seed + " level " + level);
                    before = broken;
                }
                assertEquals(tier.tension() + LockpickSkill.MAX_LEVEL - 1, tier.capacity(LockpickSkill.MAX_LEVEL));
            }
        }
    }

    @Test
    void aPinAnswersTooLowTooHighOrSetAndRuledOutCellsCostNothing() {
        LockPuzzle puzzle = new LockPuzzle(3, 4, 3, 7L);
        int secret = 0;
        for (int height = 1; height <= 4 && secret == 0; height++) {
            LockPuzzle probe = new LockPuzzle(3, 4, 3, 7L);
            if (probe.probe(0, height).answer() == LockPuzzle.Answer.SET) secret = height;
        }
        assertTrue(secret >= 1);
        for (int height = 1; height <= 4; height++) {
            if (height == secret) continue;
            LockPuzzle.Beat beat = new LockPuzzle(3, 4, 3, 7L).probe(0, height);
            assertEquals(height < secret ? LockPuzzle.Answer.TOO_LOW : LockPuzzle.Answer.TOO_HIGH, beat.answer());
        }
        int wrong = secret == 1 ? 2 : 1;
        assertFalse(puzzle.probe(0, wrong).answer() == LockPuzzle.Answer.SET);
        assertEquals(1, puzzle.tension());
        // The same cell again is ruled out: nothing happens and no tension is added.
        assertEquals(LockPuzzle.Answer.IGNORED, puzzle.probe(0, wrong).answer());
        assertEquals(1, puzzle.tension());
        assertEquals(1, puzzle.beats());
    }

    @Test
    void fullTensionBreaksAPickResetsTensionAndSlipsOneSetPin() {
        // Find a lock whose first pin can be set at once and whose second pin can take three wrong probes.
        for (long seed = 0; seed < 50; seed++) {
            LockPuzzle puzzle = new LockPuzzle(2, 6, 3, seed);
            int[] move = null;
            for (int height = 1; height <= 6; height++) {
                LockPuzzle copy = new LockPuzzle(2, 6, 3, seed);
                if (copy.probe(0, height).answer() == LockPuzzle.Answer.SET) move = new int[] {0, height};
            }
            assertNotNull(move);
            assertEquals(LockPuzzle.Answer.SET, puzzle.probe(move[0], move[1]).answer());
            int wrong = 0;
            LockPuzzle.Beat last = null;
            for (int height = 1; height <= 6 && wrong < 3; height++) {
                if (!puzzle.canProbe(1, height)) continue;
                LockPuzzle.Beat beat = puzzle.probe(1, height);
                if (beat.answer() == LockPuzzle.Answer.SET) break;
                wrong++;
                last = beat;
            }
            if (wrong < 3) continue;
            assertTrue(last.pickBroke());
            assertEquals(0, last.slippedPin());
            assertEquals(0, puzzle.tension());
            assertEquals(1, puzzle.brokenPicks());
            assertFalse(puzzle.isSet(0));
            assertTrue(puzzle.isFound(0));
            // The slipped pin still shows where it sits, and pressing it again costs nothing.
            assertEquals(LockPuzzle.Cell.KNOWN, puzzle.cell(0, move[1]));
            assertEquals(LockPuzzle.Answer.SET, puzzle.probe(0, move[1]).answer());
            assertEquals(0, puzzle.tension());
            assertFalse(puzzle.clean());
            return;
        }
        throw new AssertionError("no seed gave three wrong probes on the second pin");
    }

    @Test
    void theSameSeedGivesTheSameLock() {
        for (long seed = 0; seed < 20; seed++) {
            LockSolver.Result first = LockSolver.solve(new LockPuzzle(5, 6, 3, seed));
            LockSolver.Result second = LockSolver.solve(new LockPuzzle(5, 6, 3, seed));
            assertEquals(first, second);
        }
    }

    @Test
    void lootIsGoldInFivesAndACleanOpenAddsABonus() throws IOException {
        for (StrongboxTier tier : tiers()) {
            StrongboxTier.Loot loot = tier.loot();
            assertEquals(0, loot.goldMin() % 5, tier.id());
            assertEquals(0, loot.goldMax() % 5, tier.id());
            assertEquals(0, loot.cleanGold() % 5, tier.id());
            assertTrue(loot.cleanGold() > 0 && !loot.cleanBonus().isEmpty(), tier.id() + " has no clean bonus");
            assertFalse(loot.entries().isEmpty(), tier.id());
            for (long seed = 0; seed < 100; seed++) {
                List<StrongboxTier.Drop> plain = tier.rollLoot(new Random(seed), false, "Gold", id -> true);
                List<StrongboxTier.Drop> clean = tier.rollLoot(new Random(seed), true, "Gold", id -> true);
                assertTrue(plain.stream().noneMatch(StrongboxTier.Drop::bonus));
                assertTrue(clean.stream().anyMatch(StrongboxTier.Drop::bonus));
                int gold = plain.stream().filter(d -> d.itemId().equals("Gold")).mapToInt(StrongboxTier.Drop::count).sum();
                assertTrue(gold >= loot.goldMin() && gold <= loot.goldMax() && gold % 5 == 0, tier.id() + " gold " + gold);
                int cleanGold = clean.stream().filter(d -> d.itemId().equals("Gold")).mapToInt(StrongboxTier.Drop::count).sum();
                assertEquals(gold + loot.cleanGold(), cleanGold);
                assertTrue(plain.stream().allMatch(d -> d.count() > 0));
            }
            // An item the game does not know (another feature's, say) is left out without failing.
            assertTrue(tier.rollLoot(new Random(1), true, null, id -> false).isEmpty());
        }
    }

    @Test
    void theSkillHasFiveLevelsAndEachForgivesOneMoreWrongProbe() throws IOException {
        LockpickSkill skill = new Gson().fromJson(
            Files.readString(RES.resolve(LockpickCatalog.SKILL_PATH), StandardCharsets.UTF_8), LockpickSkill.class);
        assertEquals(5, skill.levelExperience().size());
        assertEquals(1, skill.level(0));
        assertEquals(5, skill.level(Integer.MAX_VALUE));
        int before = 0;
        for (int level = 1; level <= 5; level++) {
            int at = skill.levelExperience().get(level - 1);
            assertEquals(level, skill.level(at));
            if (level > 1) assertEquals(level - 1, skill.level(at - 1));
            assertTrue(at >= before);
            before = at;
        }
        assertEquals(-1, skill.nextLevelAt(5));
        assertEquals(1f, skill.progress(100000));
        StrongboxTier wooden = tiers().getFirst();
        for (int level = 1; level < 5; level++) {
            assertEquals(wooden.capacity(level) + 1, wooden.capacity(level + 1));
        }
    }

    @Test
    void townMemoryToleratesOldSavesAndNeverLosesExperience() {
        TownLockpicking memory = new Gson().fromJson("{}", TownLockpicking.class);
        java.util.UUID player = java.util.UUID.randomUUID();
        assertEquals(0, memory.experienceOf(player));
        assertEquals(0, memory.openedBy(player));
        memory.setExperience(player, 40);
        memory.setExperience(player, 10);
        memory.countOpened(player);
        TownLockpicking again = new Gson().fromJson(new Gson().toJson(memory), TownLockpicking.class);
        assertEquals(40, again.experienceOf(player));
        assertEquals(1, again.openedBy(player));
    }

    @Test
    void strongboxesOpenThePageFromTheSecondaryInputWithAKeyPromptAndPicksAreCraftedInFives() throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(
            RES.resolve("Server/Item/RootInteractions/Aetherhaven/Aetherhaven_Strongbox_Secondary_Root.json"))).getAsJsonObject();
        assertEquals("aetherhaven_tool_keys.aetherhaven.toolKeys.strongbox.secondary", root.get("HudInputBindingEntry").getAsString());
        assertTrue(root.toString().contains("\"" + LockpickPage.PAGE_ID + "\""));
        for (StrongboxTier tier : tiers()) {
            JsonObject item = JsonParser.parseString(Files.readString(ITEMS.resolve(tier.itemId() + ".json"))).getAsJsonObject();
            JsonObject interactions = item.getAsJsonObject("Interactions");
            assertEquals(Set.of("Secondary"), interactions.keySet(), tier.itemId());
            assertEquals("Aetherhaven_Strongbox_Secondary_Root", interactions.get("Secondary").getAsString());
            // The box is drawn by its block type, and its own secondary input replaces placing it.
            assertTrue(item.has("BlockType"), tier.itemId());
            assertFalse(item.has("Parent"), tier.itemId() + " must not inherit a chest's recipe or block");
        }
        JsonObject pick = JsonParser.parseString(Files.readString(ITEMS.resolve(LockpickCatalog.LOCKPICK_ITEM + ".json"))).getAsJsonObject();
        JsonObject recipe = pick.getAsJsonObject("Recipe");
        // The owner's ruling of 2026-11-25: one iron bar and one linen scraps make three picks.
        assertEquals(3, recipe.get("OutputQuantity").getAsInt());
        JsonObject input = recipe.getAsJsonArray("Input").get(0).getAsJsonObject();
        assertEquals("Ingredient_Bar_Iron", input.get("ItemId").getAsString());
        assertEquals(1, input.get("Quantity").getAsInt());
        JsonObject wrap = recipe.getAsJsonArray("Input").get(1).getAsJsonObject();
        assertEquals("Ingredient_Fabric_Scrap_Linen", wrap.get("ItemId").getAsString());
        assertEquals(1, wrap.get("Quantity").getAsInt());
        assertEquals("Aetherhaven_TownPlanningDesk", recipe.getAsJsonArray("BenchRequirement").get(0).getAsJsonObject().get("Id").getAsString());
    }

    @Test
    void theMerchantSellsOnlyPicksForGoldInFives() throws IOException {
        JsonObject shop = JsonParser.parseString(Files.readString(
            RES.resolve("Server/BarterShops/" + LockpickCatalog.SHOP_ID + ".json"))).getAsJsonObject();
        java.util.Map<String, Integer> prices = new java.util.LinkedHashMap<>();
        for (JsonElement slot : shop.getAsJsonArray("TradeSlots")) {
            JsonObject trade = slot.getAsJsonObject().getAsJsonObject("Trade");
            JsonObject input = trade.getAsJsonArray("Input").get(0).getAsJsonObject();
            assertEquals("Aetherhaven_Gold_Coin", input.get("ItemId").getAsString());
            assertEquals(0, input.get("Quantity").getAsInt() % 5);
            prices.put(trade.getAsJsonObject("Output").get("ItemId").getAsString(), input.get("Quantity").getAsInt());
        }
        // The owner's ruling of 2026-11-25: boxes are found in the world, no longer bought.
        assertEquals(java.util.Map.of("Aetherhaven_Lockpick", 5), prices);
        String dialogue = Files.readString(RES.resolve("Server/Aetherhaven/Dialogue/aetherhaven_merchant.json"));
        assertTrue(dialogue.contains("\"shop\": \"" + LockpickCatalog.SHOP_ID + "\""));
        String lang = Files.readString(RES.resolve("Server/Languages/en-US/aetherhaven_dialogue_merchant.lang"));
        assertTrue(lang.contains("aetherhaven.dialogue.aetherhaven_merchant.main_hub.c_strongboxes="));
    }
}
