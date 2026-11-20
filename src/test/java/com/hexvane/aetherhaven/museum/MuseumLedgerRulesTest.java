package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.hexvane.aetherhaven.museum.MuseumLedgerRules.StepState;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MuseumLedgerRulesTest {
    private static final List<Integer> NEEDED = List.of(3, 6, 9, 12);

    @Test
    void emptyWingShowsOnlyTheFirstStepAsNext() {
        assertEquals(List.of(StepState.NEXT, StepState.LATER, StepState.LATER, StepState.LATER),
            MuseumLedgerRules.stepStates(NEEDED, List.of(false, false, false, false), 0));
    }

    @Test
    void halfFilledWingShowsPaidThenNext() {
        assertEquals(List.of(StepState.PAID, StepState.PAID, StepState.NEXT, StepState.LATER),
            MuseumLedgerRules.stepStates(NEEDED, List.of(true, true, false, false), 6));
    }

    @Test
    void reachedButUnpaidStepIsReadyAndTheNextOneStillShows() {
        assertEquals(List.of(StepState.PAID, StepState.READY, StepState.NEXT, StepState.LATER),
            MuseumLedgerRules.stepStates(NEEDED, List.of(true, false, false, false), 7));
    }

    @Test
    void completedWingIsAllPaid() {
        assertEquals(List.of(StepState.PAID, StepState.PAID, StepState.PAID, StepState.PAID),
            MuseumLedgerRules.stepStates(NEEDED, List.of(true, true, true, true), 12));
    }

    @Test
    void everyLedgerTextHasEnglishAndTheBlockHintNamesTheKey() throws java.io.IOException {
        var lang = java.nio.file.Files.readAllLines(java.nio.file.Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_museum_ledger.lang"));
        var keys = new java.util.HashSet<String>();
        for (String line : lang) if (line.indexOf('=') > 0) keys.add(line.substring(0, line.indexOf('=')));
        String page = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/hexvane/aetherhaven/museum/MuseumPage.java"));
        var literal = java.util.regex.Pattern.compile("L \\+ \"([A-Za-z.]+)\"").matcher(page);
        int found = 0;
        while (literal.find()) {
            String key = literal.group(1);
            if (key.endsWith(".")) {
                // step. and tooltip. are completed with a step state's name.
                for (StepState state : StepState.values()) {
                    if (key.equals("step.") && state == StepState.LATER) continue;
                    String full = key + state.name().toLowerCase(java.util.Locale.ROOT);
                    org.junit.jupiter.api.Assertions.assertTrue(keys.contains(full), full);
                }
            } else {
                org.junit.jupiter.api.Assertions.assertTrue(keys.contains(key), key);
            }
            found++;
        }
        org.junit.jupiter.api.Assertions.assertTrue(found >= 15, "only " + found + " ledger keys found");
        org.junit.jupiter.api.Assertions.assertTrue(lang.stream().anyMatch(line -> line.startsWith("block.hint=") && line.contains("{key}")));
        org.junit.jupiter.api.Assertions.assertFalse(page.contains("donate("), "the ledger must not donate");
    }

    @Test
    void interiorWorldNameGivesItsTown() {
        UUID town = UUID.fromString("0f8e2a8c-3c1b-4f7e-9d5a-1b2c3d4e5f60");
        assertEquals(town, MuseumLedgerRules.townIdFromWorldName("instance-aetherhaven_museum-" + town));
        assertNull(MuseumLedgerRules.townIdFromWorldName("default"));
        assertNull(MuseumLedgerRules.townIdFromWorldName("instance-aetherhaven_museum-not-a-town"));
        assertNull(MuseumLedgerRules.townIdFromWorldName(null));
    }

    /** A small room: floor at y 0 for x 0..4, z 0..4; a pillar at 2,1,2; nothing loaded beyond x 6. */
    private static int world(int x, int y, int z) {
        if (x > 6) return -1;
        if (y == 0 && x >= 0 && x <= 4 && z >= 0 && z <= 4) return 1;
        if (x == 2 && z == 2 && (y == 1 || y == 2)) return 1;
        return 0;
    }

    @Test
    void travelLandsOnTheTargetWhenItIsAFreeFloorCell() {
        assertArrayEquals(new int[] {1, 1, 1}, MuseumLedgerRules.landing(new int[] {1, 1, 1}, MuseumLedgerRulesTest::world));
    }

    @Test
    void travelStepsAsideFromAPillarAndNeverIntoTheVoid() {
        assertArrayEquals(new int[] {3, 1, 2}, MuseumLedgerRules.landing(new int[] {2, 1, 2}, MuseumLedgerRulesTest::world));
        // A target one cell too low (inside the floor) is lifted onto it.
        assertArrayEquals(new int[] {1, 1, 1}, MuseumLedgerRules.landing(new int[] {1, 0, 1}, MuseumLedgerRulesTest::world));
        // Over the void, or where nothing is loaded, there is no landing: the button says so instead of dropping the player.
        assertNull(MuseumLedgerRules.landing(new int[] {10, 1, 10}, MuseumLedgerRulesTest::world));
        assertNull(MuseumLedgerRules.landing(new int[] {8, 1, 1}, MuseumLedgerRulesTest::world));
        assertNull(MuseumLedgerRules.landing(null, MuseumLedgerRulesTest::world));
    }

    @Test
    void fractionIsClampedAndEmptyIsZero() {
        assertEquals(0f, MuseumLedgerRules.fraction(0, 0));
        assertEquals(0.5f, MuseumLedgerRules.fraction(4, 8));
        assertEquals(1f, MuseumLedgerRules.fraction(9, 8));
    }

    @Test
    void nextThresholdIsTheSmallestAboveTheCount() {
        assertEquals(5, MuseumLedgerRules.nextThreshold(3, List.of(new int[] {1, 5, 8}, new int[] {6})));
        assertEquals(-1, MuseumLedgerRules.nextThreshold(8, List.of(new int[] {1, 5, 8})));
    }

    @Test
    void newestArrivalsComeFirst() {
        var arrivals = List.of(new MuseumLedgerRules.Arrival(3, "a"), new MuseumLedgerRules.Arrival(9, "b"),
            new MuseumLedgerRules.Arrival(0, "c"), new MuseumLedgerRules.Arrival(9, "d"));
        assertEquals(List.of("b", "d", "a"), MuseumLedgerRules.newest(arrivals, 3));
    }

    private static MuseumPlanGenerator.Room room(String id, String arm, int bay, boolean west, int order) {
        return new MuseumPlanGenerator.Room(id, "w", "", null, order, arm, "Room", bay, west, 0, 0, 0, 0, new int[6], null, List.of());
    }

    @Test
    void directoryDrawsBaysFromTheFarEndDownToTheRotunda() {
        var bays = MuseumDirectoryPage.bays(List.of(room("a", "life", 0, true, 10), room("b", "life", 0, false, 20),
            room("c", "life", 1, true, 30), room("d", "life", 1, true, 40)));
        assertEquals(3, bays.size());
        assertEquals("d", bays.get(0).west().id());
        assertEquals("c", bays.get(1).west().id());
        assertEquals("a", bays.get(2).west().id());
        assertEquals("b", bays.get(2).east().id());
    }

    @Test
    void prepReportGroupsPiecesWithNoKnownRoomByTheirWing() {
        var placed = List.of(new MuseumPrepReportPage.Placed("room_a", "armoury", "a", null),
            new MuseumPrepReportPage.Placed("", "armoury", "b", null),
            new MuseumPrepReportPage.Placed("", "flora", "c", null),
            new MuseumPrepReportPage.Placed("gone", "flora", "d", null),
            new MuseumPrepReportPage.Placed("room_a", "armoury", "e", null));
        var groups = MuseumPrepReportPage.byRoom(placed, id -> id.equals("room_a"));
        assertEquals(List.of("room_a", "wing:armoury", "wing:flora"), List.copyOf(groups.keySet()));
        assertEquals(2, groups.get("room_a").size());
        assertEquals(2, groups.get("wing:flora").size());
    }

    @Test
    void aFractionOnlyStepAsksForTheSmallestCountItsDueTestAccepts() {
        var half = new MuseumWing.Reward(0, 10, 0, List.of(), 0.5);
        assertEquals(7, MuseumLedgerRules.neededFor(half.atCount(), 13, shown -> half.due(shown, 13)));
        assertEquals(5, MuseumLedgerRules.neededFor(5, 13, shown -> false));
        assertEquals(13, MuseumLedgerRules.neededFor(40, 13, shown -> false));
    }
}
