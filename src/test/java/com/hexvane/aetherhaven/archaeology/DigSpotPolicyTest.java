package com.hexvane.aetherhaven.archaeology;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class DigSpotPolicyTest {
    @Test void aTownGainsAboutOneMoundADayWhateverItsLevel() {
        // His ruling (2026-11-24): every mound is now a whole excavation, so about one a day.
        for (int level : new int[] {-3, 0, 1, 2, 4, 6, 40}) {
            assertEquals(1, DigSpotPolicy.morningTarget(level), "level " + level);
        }
        assertEquals(2, DigSpotPolicy.MAX_ACTIVE, "at most two standing, so a missed day is not lost");
    }

    @Test void aMoundADayOverAWeekNeverPilesUp() {
        // Seven mornings with nobody digging: one new mound a day, each lasting two days, never more than two standing.
        int standing = 0;
        java.util.List<Integer> ages = new java.util.ArrayList<>();
        int placed = 0;
        for (int day = 0; day < 7; day++) {
            ages.replaceAll(a -> a + 1);
            ages.removeIf(a -> DigSpotPolicy.expired(0, a));
            int room = DigSpotPolicy.roomFor(DigSpotPolicy.morningTarget(3), ages.size());
            for (int i = 0; i < room; i++) {
                ages.add(0);
                placed++;
            }
            assertTrue(ages.size() <= DigSpotPolicy.MAX_ACTIVE);
            standing = ages.size();
        }
        assertEquals(7, placed, "one a day");
        assertEquals(2, standing);
    }

    @Test void spotsStillOwedOnlyFillTheRoomUnderTheLimit() {
        assertEquals(1, DigSpotPolicy.roomFor(1, 0));
        assertEquals(1, DigSpotPolicy.roomFor(3, 1));
        assertEquals(0, DigSpotPolicy.roomFor(5, 2));
        assertEquals(0, DigSpotPolicy.roomFor(5, 9));
        assertEquals(0, DigSpotPolicy.roomFor(0, 0));
    }

    @Test void daysAreNegativeSoNeverIsANullAndNotAZero() {
        long today = -719_100L;
        assertTrue(DigSpotPolicy.isNewDay(null, today));
        assertFalse(DigSpotPolicy.isNewDay(today, today));
        assertTrue(DigSpotPolicy.isNewDay(today - 1, today));
        assertTrue(DigSpotPolicy.isNewDay(0L, today));
        // The clock was set back: the town is not locked out until the old day comes round again.
        assertTrue(DigSpotPolicy.isNewDay(today + 5, today));
    }

    @Test void aSpotLastsTwoGameDays() {
        long made = -719_100L;
        assertFalse(DigSpotPolicy.expired(made, made));
        assertFalse(DigSpotPolicy.expired(made, made + 1));
        assertTrue(DigSpotPolicy.expired(made, made + 2));
        assertTrue(DigSpotPolicy.expired(made, made + 30));
        assertTrue(DigSpotPolicy.expired(made, made - 1));
    }

    @Test void onlyNaturalEarthCanBeDug() {
        assertTrue(DigSpotPolicy.diggableGround("Soil_Dirt"));
        assertTrue(DigSpotPolicy.diggableGround("Soil_Grass"));
        assertTrue(DigSpotPolicy.diggableGround("Soil_Clay"));
        assertFalse(DigSpotPolicy.diggableGround("Soil_Clay_Brick"));
        assertFalse(DigSpotPolicy.diggableGround("Soil_Clay_Smooth_Red_Half"));
        assertFalse(DigSpotPolicy.diggableGround("Soil_Clay_Ocean_Brick_Roof"));
        assertFalse(DigSpotPolicy.diggableGround("Rock_Stone_Cobble"));
        assertFalse(DigSpotPolicy.diggableGround("Wood_Oak_Planks"));
        assertFalse(DigSpotPolicy.diggableGround("Plant_Leaves_Oak"));
        assertFalse(DigSpotPolicy.diggableGround(null));
    }

    @Test void aSpotStaysOutsideEveryPlotAndItsEdge() {
        var plots = List.of(new DigSpotPolicy.Box(10, 10, 20, 20), new DigSpotPolicy.Box(-40, -8, -30, 2));
        assertFalse(DigSpotPolicy.clearOfPlots(15, 15, plots));
        assertFalse(DigSpotPolicy.clearOfPlots(10, 20, plots));
        assertFalse(DigSpotPolicy.clearOfPlots(9, 21, plots));
        assertTrue(DigSpotPolicy.clearOfPlots(8, 15, plots));
        assertTrue(DigSpotPolicy.clearOfPlots(22, 22, plots));
        assertFalse(DigSpotPolicy.clearOfPlots(-35, 0, plots));
        assertFalse(DigSpotPolicy.clearOfPlots(-41, 3, plots));
        assertTrue(DigSpotPolicy.clearOfPlots(0, 0, plots));
        assertTrue(DigSpotPolicy.clearOfPlots(0, 0, List.of()));
    }

    @Test void spotsDoNotClump() {
        var spots = List.of(new DigSpotPolicy.Cell(0, 0));
        assertFalse(DigSpotPolicy.clearOfSpots(0, 0, spots));
        assertFalse(DigSpotPolicy.clearOfSpots(5, -5, spots));
        assertTrue(DigSpotPolicy.clearOfSpots(6, 0, spots));
        assertTrue(DigSpotPolicy.clearOfSpots(0, -6, spots));
    }

    @Test void aCellNeedsTerritoryNoPlotAndNoNeighbour() {
        var plots = List.of(new DigSpotPolicy.Box(10, 10, 20, 20));
        var spots = List.of(new DigSpotPolicy.Cell(40, 40));
        assertTrue(DigSpotPolicy.cellAllowed(0, 0, true, plots, spots));
        assertFalse(DigSpotPolicy.cellAllowed(0, 0, false, plots, spots));
        assertFalse(DigSpotPolicy.cellAllowed(12, 12, true, plots, spots));
        assertFalse(DigSpotPolicy.cellAllowed(42, 38, true, plots, spots));
    }

    @Test void randomCellsStayInTheSquareAroundTheCharterAndReachItsEdges() {
        Random random = new Random(11);
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        for (int i = 0; i < 4000; i++) {
            var cell = DigSpotPolicy.randomCell(random, -100, 250, 48);
            assertTrue(cell.x() >= -148 && cell.x() <= -52, "x " + cell.x());
            assertTrue(cell.z() >= 202 && cell.z() <= 298, "z " + cell.z());
            minX = Math.min(minX, cell.x());
            maxX = Math.max(maxX, cell.x());
        }
        assertEquals(-148, minX);
        assertEquals(-52, maxX);
        assertNotNull(DigSpotPolicy.randomCell(random, 0, 0, 0));
    }

    @Test void theTownRemembersSpotsDaysAndEachPlayersWaitAcrossASave() {
        UUID ana = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        UUID ben = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
        TownArchaeology state = new TownArchaeology();
        state.addSpot(new TownArchaeology.DigSpot(12, 70, -9, -719_100L));
        state.addSpot(new TownArchaeology.DigSpot(-30, 64, 44, -719_099L));
        state.setLastSpawnDay(-719_099L);
        state.setPendingSpots(2);
        for (int i = 0; i < 4; i++) {
            assertFalse(state.recordDig(ana, false));
        }
        assertTrue(state.recordDig(ben, true), "the town's first relic");
        assertFalse(state.recordDig(ben, true), "only the first one is the first");

        Gson gson = new Gson();
        TownArchaeology back = gson.fromJson(gson.toJson(state), TownArchaeology.class);
        assertEquals(2, back.getSpots().size());
        assertNotNull(back.findSpot(12, 70, -9));
        assertEquals(-719_100L, back.findSpot(12, 70, -9).getSpawnDay());
        assertNull(back.findSpot(12, 71, -9));
        assertEquals(Long.valueOf(-719_099L), back.getLastSpawnDay());
        assertEquals(2, back.getPendingSpots());
        assertEquals(4, back.getDigsSinceRelic(ana));
        assertEquals(0, back.getDigsSinceRelic(ben));
        assertEquals(6, back.getTotalDigs());
        assertEquals(2, back.getRelicsFound());
        assertTrue(back.removeSpot(12, 70, -9));
        assertEquals(1, back.getSpots().size());
    }

    @Test void aHeldFindMovesTheWaitWhenRolledAndNotAgainWhenCollected() {
        UUID ana = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        TownArchaeology state = new TownArchaeology();
        for (int i = 0; i < 5; i++) {
            state.recordDig(ana, false);
        }
        assertEquals(5, state.getDigsSinceRelic(ana));
        state.countPity(ana, true);
        assertEquals(0, state.getDigsSinceRelic(ana), "a relic rolled into a full pack still uses up the wait");
        assertTrue(state.recordDig(ana, true, true), "collecting it later is still the town's first relic");
        assertEquals(0, state.getDigsSinceRelic(ana));
        assertFalse(state.recordDig(ana, false, true));
        assertEquals(0, state.getDigsSinceRelic(ana), "a held find does not move the wait a second time");
        assertEquals(7, state.getTotalDigs());
    }

    @Test void aFindThatDidNotFitStaysWithItsSpotAcrossASave() {
        TownArchaeology state = new TownArchaeology();
        TownArchaeology.DigSpot spot = new TownArchaeology.DigSpot(5, 66, 5, -719_100L);
        state.addSpot(spot);
        assertNull(spot.heldDrop(), "a fresh spot holds nothing");
        spot.holdDrop(new ArchaeologyLootPolicy.Drop("Aetherhaven_Artifact_Lost_Charter", 1, "rare", "Rare", true));

        Gson gson = new Gson();
        TownArchaeology back = gson.fromJson(gson.toJson(state), TownArchaeology.class);
        ArchaeologyLootPolicy.Drop held = back.findSpot(5, 66, 5).heldDrop();
        assertNotNull(held);
        assertEquals("Aetherhaven_Artifact_Lost_Charter", held.itemId());
        assertEquals(1, held.count());
        assertEquals("Rare", held.rarity());
        assertTrue(held.relic());

        TownArchaeology old = gson.fromJson("{\"spots\":[{\"x\":1,\"y\":2,\"z\":3,\"spawnDay\":-5}]}", TownArchaeology.class);
        assertNull(old.findSpot(1, 2, 3).heldDrop(), "a spot saved before this field holds nothing");
    }

    @Test void anOldSaveWithNoArchaeologyReadsAsEmpty() {
        TownArchaeology empty = new Gson().fromJson("{}", TownArchaeology.class);
        assertTrue(empty.getSpots().isEmpty());
        assertNull(empty.getLastSpawnDay());
        assertEquals(0, empty.getPendingSpots());
        assertEquals(0, empty.getDigsSinceRelic(UUID.randomUUID()));
        assertTrue(DigSpotPolicy.isNewDay(empty.getLastSpawnDay(), -719_100L));
    }

    @Test void aPlayerWhoKeepsMissingGetsARelicOnTheSixthDigAndTheCountStartsOver() {
        UUID ana = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        TownArchaeology state = new TownArchaeology();
        for (int dig = 1; dig <= 5; dig++) {
            assertFalse(ArchaeologyLootPolicy.relicIsDue(state.getDigsSinceRelic(ana), 6), "dig " + dig);
            state.recordDig(ana, false);
        }
        assertTrue(ArchaeologyLootPolicy.relicIsDue(state.getDigsSinceRelic(ana), 6));
        state.recordDig(ana, true);
        assertEquals(0, state.getDigsSinceRelic(ana));
        assertFalse(ArchaeologyLootPolicy.relicIsDue(state.getDigsSinceRelic(ana), 6));
    }
}
