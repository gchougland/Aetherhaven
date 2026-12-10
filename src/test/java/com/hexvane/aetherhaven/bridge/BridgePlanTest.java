package com.hexvane.aetherhaven.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.bridge.BridgePlan.Cell;
import com.hexvane.aetherhaven.bridge.BridgePlan.Part;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class BridgePlanTest {
    /** Banks at height 64 with the ground four blocks lower. */
    private static final BridgePlan.Terrain RIVER = (x, y, z) -> y > 60;
    private static final BridgePlan.Terrain VOID = (x, y, z) -> true;

    @Test
    void hologramUsesEveryPlannedBlockAtItsWorldPositionAndTheSelectedStyle() {
        var start = new BridgeSessions.End(50, 64, -27);
        BridgePlan plan = BridgePlan.plan(start.x(), start.y(), start.z(), 50, 65, -14, 6, RIVER);
        for (int palette : List.of(100, 200, 300)) {
            var end = new BridgeSessions.End(50, 65, -14);
            var preview = BridgeBuildService.preview(plan, start, end, part -> palette + part.ordinal(), 999);
            assertEquals(plan.cells().size() + 2, preview.blocksChange.length, "every block and a flag on each end");
            var firstFlag = preview.blocksChange[plan.cells().size()];
            var secondFlag = preview.blocksChange[plan.cells().size() + 1];
            assertEquals(999, firstFlag.block);
            assertEquals(1, firstFlag.y, "the flag stands on the marked block");
            assertEquals(end.z() - start.z(), secondFlag.z);
            assertEquals(end.y() + 1 - start.y(), secondFlag.y);
            for (int i = 0; i < plan.cells().size(); i++) {
                var block = preview.blocksChange[i];
                Cell cell = plan.cells().get(i);
                assertEquals(cell.x(), (int) preview.position.x() + block.x);
                assertEquals(cell.y(), (int) preview.position.y() + block.y);
                assertEquals(cell.z(), (int) preview.position.z() + block.z);
                assertEquals(palette + cell.part().ordinal(), block.block);
            }
        }
    }

    @Test
    void everyWidthFillsTheDeckAndKeepsRailsAndPiersOnItsEdgesInBothDirections() {
        for (int width = BridgePlan.DECK_WIDTH; width <= BridgePlan.MAX_WIDTH; width++) {
            for (boolean alongZ : List.of(false, true)) {
                int x = alongZ ? 0 : 13;
                int z = alongZ ? -13 : 0;
                BridgePlan plan = BridgePlan.plan(0, 64, 0, x, 64, z, width, RIVER);
                assertEquals(width * 12, plan.count(Part.DECK));
                assertEquals(24, plan.count(Part.RAIL));
                assertEquals(8, plan.count(Part.POST));
                assertEquals(alongZ, plan.alongZ());
                int lower = -(width / 2);
                for (Cell cell : plan.cells()) {
                    int side = alongZ ? cell.x() : cell.z();
                    assertTrue(side >= lower && side < lower + width);
                    if (cell.part() != Part.DECK) {
                        assertTrue(side == lower || side == lower + width - 1);
                    }
                }
            }
        }
    }

    @Test
    void theSpanIsTheGapBetweenTheEndsAndHasLimits() {
        assertEquals(12, BridgeSpanRules.length(0, 0, 13, 0));
        assertEquals(BridgeSpanRules.Verdict.OK, BridgeSpanRules.check(0, 64, 0, 4, 64, 0));
        assertEquals(BridgeSpanRules.Verdict.OK, BridgeSpanRules.check(5, 64, 9, 5, 67, -40));
        assertEquals(BridgeSpanRules.Verdict.TOO_SHORT, BridgeSpanRules.check(0, 64, 0, 3, 64, 0));
        assertEquals(BridgeSpanRules.Verdict.OK, BridgeSpanRules.check(0, 64, 0, 97, 64, 0));
        assertEquals(BridgeSpanRules.Verdict.TOO_LONG, BridgeSpanRules.check(0, 64, 0, 98, 64, 0));
        assertEquals(BridgeSpanRules.Verdict.TOO_STEEP, BridgeSpanRules.check(0, 64, 0, 10, 68, 0));
        assertEquals(BridgeSpanRules.Verdict.NOT_STRAIGHT, BridgeSpanRules.check(0, 64, 0, 10, 64, 1));
        assertEquals(BridgeSpanRules.Verdict.NOT_STRAIGHT, BridgeSpanRules.check(0, 64, 0, 0, 70, 0));
        assertThrows(IllegalArgumentException.class, () -> BridgePlan.plan(0, 64, 0, 10, 64, 1, VOID));
    }

    @Test
    void aTwelveBlockSpanHasADeckARailingOneRowOfPostsAndAnArch() {
        BridgePlan plan = BridgePlan.plan(0, 64, 0, 13, 64, 0, RIVER);
        assertEquals(12, plan.length());
        assertEquals(36, plan.count(Part.DECK));
        assertEquals(24, plan.count(Part.RAIL));
        // One posted row (the sixth deck block), two posts, each from under the lifted deck down to the river bed.
        assertEquals(8, plan.count(Part.POST));
        assertEquals(68, plan.cells().size());
        for (Cell cell : plan.cells()) {
            int index = cell.x() - 1;
            boolean lifted = BridgePlan.arched(index, 12);
            if (cell.part() == Part.DECK) {
                assertEquals(lifted ? 65 : 64, cell.y(), "deck at " + cell.x());
                assertTrue(cell.z() >= -1 && cell.z() <= 1);
            } else if (cell.part() == Part.RAIL) {
                assertEquals(lifted ? 66 : 65, cell.y(), "rail at " + cell.x());
                assertEquals(1, Math.abs(cell.z()), "the railing stands on the outer rows");
            } else {
                assertEquals(6, cell.x());
                assertEquals(1, Math.abs(cell.z()));
                assertTrue(cell.y() >= 61 && cell.y() <= 64, "post at height " + cell.y());
            }
        }
    }

    @Test
    void theBanksThePlayerPressedOnAreNeverPartOfTheBridgeAndNoCellIsUsedTwice() {
        BridgePlan plan = BridgePlan.plan(0, 64, 0, 13, 64, 0, RIVER);
        Set<String> seen = new HashSet<>();
        for (Cell cell : plan.cells()) {
            assertTrue(cell.x() >= 1 && cell.x() <= 12, "cell outside the gap at x " + cell.x());
            assertTrue(seen.add(cell.x() + "," + cell.y() + "," + cell.z()), "cell planned twice: " + cell);
        }
    }

    @Test
    void whatHoldsABlockUpIsPlacedBeforeIt() {
        List<Cell> cells = BridgePlan.plan(0, 64, 0, 13, 64, 0, RIVER).cells();
        int lastPost = -1;
        int firstDeck = Integer.MAX_VALUE;
        int lastDeck = -1;
        int firstRail = Integer.MAX_VALUE;
        int previousPostY = Integer.MIN_VALUE;
        for (int i = 0; i < cells.size(); i++) {
            Cell cell = cells.get(i);
            switch (cell.part()) {
                case POST -> {
                    lastPost = i;
                    assertTrue(cell.y() >= previousPostY, "posts go up from the ground");
                    previousPostY = cell.y();
                }
                case DECK -> {
                    firstDeck = Math.min(firstDeck, i);
                    lastDeck = i;
                }
                case RAIL -> firstRail = Math.min(firstRail, i);
            }
        }
        assertTrue(lastPost < firstDeck && lastDeck < firstRail);
    }

    @Test
    void aShortSpanIsFlatAndASpanBesideTheBankNeedsNoPosts() {
        BridgePlan eleven = BridgePlan.plan(0, 64, 0, 12, 64, 0, RIVER);
        assertEquals(11, eleven.length());
        for (Cell cell : eleven.cells()) {
            if (cell.part() == Part.DECK) {
                assertEquals(64, cell.y());
            }
        }
        assertEquals(0, BridgePlan.plan(0, 64, 0, 6, 64, 0, VOID).count(Part.POST), "five blocks need no post");
        assertEquals(0, BridgePlan.plan(0, 64, 0, 7, 64, 0, VOID).count(Part.POST), "the sixth block rests on the bank");
        assertFalse(BridgePlan.posted(11, 12));
        assertTrue(BridgePlan.posted(5, 12));
    }

    @Test
    void postsStopAtTheGroundAndNeverGoDeeperThanTwelveBlocks() {
        assertEquals(2 * BridgePlan.MAX_POST_DEPTH, BridgePlan.plan(0, 64, 0, 8, 64, 0, VOID).count(Part.POST));
        // Solid ground right under the deck: nothing to hold up.
        assertEquals(0, BridgePlan.plan(0, 64, 0, 8, 64, 0, (x, y, z) -> y >= 64).count(Part.POST));
        // Forty eight blocks: posted rows at the 6th, 12th ... 42nd deck block, two posts each, two blocks to the bed.
        assertEquals(7 * 2 * 2, BridgePlan.plan(0, 64, 0, 49, 64, 0, (x, y, z) -> y > 61).count(Part.POST)
            - countArchExtra());
    }

    /** On a 48 block span the arch makes each post under it as many blocks longer as the deck is lifted there. */
    private static int countArchExtra() {
        int extra = 0;
        for (int i = 0; i < 48; i++) {
            if (BridgePlan.posted(i, 48)) {
                extra += 2 * (BridgePlan.deckY(i, 48, 64, 64) - 64);
            }
        }
        return extra;
    }

    @Test
    void theDeckIsOneArcThatNeverDipsAndNeverStepsMoreThanOneBlock() {
        for (int length = BridgeSpanRules.MIN_LENGTH; length <= BridgeSpanRules.MAX_LENGTH; length++) {
            for (int rise = -BridgeSpanRules.MAX_RISE; rise <= BridgeSpanRules.MAX_RISE; rise++) {
                boolean falling = false;
                int previous = 64;
                for (int i = 0; i <= length; i++) {
                    int y = i == length ? 64 + rise : BridgePlan.deckY(i, length, 64, 64 + rise);
                    int step = y - previous;
                    assertTrue(Math.abs(step) <= 1, "length " + length + " rise " + rise + " steps " + step + " at " + i);
                    if (step < 0) {
                        falling = true;
                    }
                    assertFalse(falling && step > 0, "length " + length + " rise " + rise + " dips and climbs again at " + i);
                    previous = y;
                }
            }
        }
        assertEquals(0, BridgePlan.archRise(BridgePlan.ARCH_MIN_LENGTH - 1));
        assertTrue(BridgePlan.archRise(BridgeSpanRules.MAX_LENGTH) > BridgePlan.archRise(24), "a longer bridge arches higher");
    }

    @Test
    void aBridgeAlongTheOtherAxisWidensAcrossItAndClimbsSteadilyBetweenUnevenBanks() {
        BridgePlan plan = BridgePlan.plan(10, 70, 20, 10, 73, 10, VOID);
        assertEquals(9, plan.length());
        int previous = 70;
        for (Cell cell : plan.cells()) {
            if (cell.part() != Part.DECK) {
                continue;
            }
            assertTrue(cell.x() >= 9 && cell.x() <= 11, "widens along x");
            assertTrue(cell.z() >= 11 && cell.z() <= 19, "stays in the gap");
            assertTrue(cell.y() >= 70 && cell.y() <= 73);
            assertTrue(cell.y() - previous >= 0 && cell.y() - previous <= 1, "never more than one block up at a time");
            previous = cell.y();
        }
        assertEquals(70, BridgePlan.deckY(0, 9, 70, 73));
        assertEquals(73, BridgePlan.deckY(8, 9, 70, 73));
    }

    @Test
    void materialsAreOneItemPerBlockAndPartsSharingABlockAreAddedUp() {
        BridgePlan plan = BridgePlan.plan(0, 64, 0, 13, 64, 0, RIVER);
        BridgeStyle wood = new BridgeStyle("wood", 10, "k", "Planks", "Fence", "Trunk");
        assertEquals(Map.of("Planks", 36, "Fence", 24, "Trunk", 8), plan.materials(wood));
        assertEquals(List.of("Planks", "Fence", "Trunk"), List.copyOf(plan.materials(wood).keySet()));
        BridgeStyle dark = new BridgeStyle("dark", 30, "k", "Planks", "Fence", "Planks");
        assertEquals(Map.of("Planks", 44, "Fence", 24), plan.materials(dark));
    }

    @Test
    void postsGoDownThroughAirWaterAndWildPlantsAndStopOnTheGround() {
        assertTrue(BridgeObstacles.passable(null, false));
        assertTrue(BridgeObstacles.passable("Empty", false));
        assertTrue(BridgeObstacles.passable("Plant_Grass_Lush_Short", false));
        assertTrue(BridgeObstacles.passable("Plant_Flower_Common_Red", false));
        assertFalse(BridgeObstacles.passable("Plant_Crop_Wheat_Block", false));
        assertFalse(BridgeObstacles.passable("Plant_Sapling_Oak", false));
        assertFalse(BridgeObstacles.passable("Soil_Grass", true));
        assertFalse(BridgeObstacles.passable("Plant_Cactus_1", true));
        assertFalse(BridgeObstacles.passable("Furniture_Crude_Torch", false));
    }

    @Test
    void theBridgeBuildsThroughTerrainPlantsAndLooseBlocks() {
        for (String id : new String[] {null, "Empty", "Soil_Grass", "Rock_Stone", "Soil_Sand", "Wood_Oak_Trunk",
            "Plant_Leaves_Oak", "Plant_Grass_Lush_Short", "Plant_Crop_Wheat_Block", "Plant_Sapling_Oak",
            "Plant_Cactus_1", "Furniture_Crude_Torch"}) {
            assertEquals(BridgeObstacles.Refusal.NONE, BridgeObstacles.refusal(id, true, false, false), String.valueOf(id));
        }
    }

    @Test
    void onlyTownBlocksPlotsInventoriesAndUnbreakableBlocksStopIt() {
        assertEquals(BridgeObstacles.Refusal.TOWN_BLOCK, BridgeObstacles.refusal("Aetherhaven_Charter", true, false, false));
        assertEquals(BridgeObstacles.Refusal.TOWN_BLOCK, BridgeObstacles.refusal("Aetherhaven_Management_Block", true, true, false));
        assertEquals(BridgeObstacles.Refusal.HOLDS_ITEMS, BridgeObstacles.refusal("Furniture_Crude_Chest_Small", true, true, false));
        assertEquals(BridgeObstacles.Refusal.UNBREAKABLE, BridgeObstacles.refusal("Rock_Bedrock", false, false, false));
        // A dig spot is put in the wild by the world itself and has no way to be gathered: still terrain.
        assertEquals(BridgeObstacles.Refusal.NONE, BridgeObstacles.refusal("Aetherhaven_Dig_Spot", false, false, false));
        assertEquals(BridgeObstacles.Refusal.PLOT, BridgeObstacles.refusal(null, true, false, true));
        assertEquals(BridgeObstacles.Refusal.PLOT, BridgeObstacles.refusal("Soil_Grass", true, false, true));
        for (BridgeObstacles.Refusal refusal : BridgeObstacles.Refusal.values()) {
            if (refusal != BridgeObstacles.Refusal.NONE) {
                assertTrue(BridgeObstacles.messageKey(refusal).startsWith("blocked"), refusal.name());
            }
        }
    }
}
