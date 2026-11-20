package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The pure parts of the walk-in Museum: reading the layout, finding a slot, and the make-it-match rules. */
class MuseumInteriorTest {
    private static final String INTERIOR = """
        { "layoutVersion": 3, "template": "Aetherhaven_Museum", "origin": [0, 128, 0],
          "modules": [ { "id": "rotunda", "prefab": "Museum/Gallery_Rotunda.prefab.json", "at": [0, 0, 0] },
                       { "id": "wing_relics", "prefab": "Museum/Gallery_Wing_Relics.prefab.json", "at": [10, 0, 40], "wingId": "relics" } ],
          "arrival": { "cell": [4, 1, 6], "yawDegrees": 180 },
          "exitDoor": [4, 1, 2], "ledger": [6, 1, 6], "donationCrate": [2, 1, 6], "fossilDais": [4, 1, 10] }
        """;
    private static final String SLOTS = """
        { "wingId": "relics", "slots": [
          { "itemId": "Relic_A", "cell": [12, 1, 42], "kind": "plinth", "facing": "south" },
          { "itemId": "Relic_B", "cell": [14, 1, 42], "kind": "case", "facing": "west" },
          { "itemId": "Relic_C", "cell": [12, 4, 42], "kind": "plinth", "facing": "north" } ] }
        """;

    private static MuseumInteriorLayout layout() throws Exception {
        Map<String, String> files = Map.of("relics", SLOTS);
        return MuseumInteriorLayout.parse(new StringReader(INTERIOR), List.of("flora"),
            wingId -> files.containsKey(wingId) ? (Reader) new StringReader(files.get(wingId)) : null);
    }

    private static MuseumDisplayPlan.Found on(MuseumInteriorLayout.Slot slot, String itemId) {
        return new MuseumDisplayPlan.Found(UUID.randomUUID(), itemId, slot.pointX(), slot.pointY(), slot.pointZ());
    }

    @Test
    void theContractFilesAreReadAndOnlyTheOriginIsAdded() throws Exception {
        MuseumInteriorLayout layout = layout();
        assertEquals(3, layout.layoutVersion());
        assertFalse(layout.standIn());
        assertEquals(2, layout.modules().size());
        assertEquals(128, layout.modules().get(1).y());
        assertEquals(40, layout.modules().get(1).z());
        assertEquals("relics", layout.modules().get(1).wingId());
        assertEquals(3, layout.slots().size());
        MuseumInteriorLayout.Slot first = layout.slots().getFirst();
        assertEquals(12, first.x());
        assertEquals(129, first.y());
        assertEquals(42, first.z());
        assertEquals(List.of(4, 129, 6), List.of(layout.arrival()[0], layout.arrival()[1], layout.arrival()[2]));
        assertEquals(180f, layout.arrivalYawDegrees());
        assertEquals(130 - 1, layout.donationCrate()[1]);
        assertEquals(Set.of("relics"), layout.wingIds());
    }

    @Test
    void anExhibitStandsOnItsFurniture() throws Exception {
        MuseumInteriorLayout layout = layout();
        MuseumInteriorLayout.Slot plinth = layout.slotFor("relics", "Relic_A");
        MuseumInteriorLayout.Slot glassCase = layout.slotFor("relics", "Relic_B");
        assertNotNull(plinth);
        assertNotNull(glassCase);
        assertEquals(12.5, plinth.pointX());
        assertEquals(129.875, plinth.pointY());
        assertEquals(42.5, plinth.pointZ());
        assertEquals(130.0, glassCase.pointY());
        assertNull(layout.slotFor("relics", "Relic_Z"));
    }

    @Test
    void aUsedBlockFindsItsSlot() throws Exception {
        MuseumInteriorLayout layout = layout();
        assertEquals("Relic_A", layout.slotAt(12, 129, 42).itemId());
        // The upper cell of tall furniture means the display standing under it.
        assertEquals("Relic_A", layout.slotAt(12, 130, 42).itemId());
        assertEquals("Relic_A", layout.slotAt(12, 131, 42).itemId());
        // A display of its own higher in the same column wins on its own cell and above it.
        assertEquals("Relic_C", layout.slotAt(12, 132, 42).itemId());
        assertEquals("Relic_C", layout.slotAt(12, 133, 42).itemId());
        assertNull(layout.slotAt(12, 128, 42));
        assertNull(layout.slotAt(13, 129, 42));
        assertNull(layout.slotAt(12, 135, 42));
    }

    @Test
    void theStandInHasOneSlotPerRelicAndIsOlderThanAnyRealLayout() {
        List<String> relics = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            relics.add("Relic_" + index);
        }
        MuseumInteriorLayout standIn = MuseumInteriorLayout.standIn(relics);
        assertTrue(standIn.standIn());
        assertEquals(0, standIn.layoutVersion());
        assertEquals(12, standIn.slots().size());
        Set<String> cells = new java.util.HashSet<>();
        for (MuseumInteriorLayout.Slot slot : standIn.slots()) {
            assertTrue(cells.add(slot.x() + "," + slot.y() + "," + slot.z()), "two slots share a cell");
        }
        assertTrue(new TownMuseum().builtInteriorLayout() < standIn.layoutVersion());
    }

    @Test
    void aRoomThatIsRightIsLeftAlone() throws Exception {
        MuseumInteriorLayout layout = layout();
        MuseumInteriorLayout.Slot a = layout.slotFor("relics", "Relic_A");
        List<MuseumDisplayPlan.Found> found = List.of(on(a, "Relic_A"));
        MuseumDisplayPlan.Plan plan = MuseumDisplayPlan.plan(layout.slots(), slot -> slot == a, found, true);
        assertTrue(plan.nothingToDo());
        assertEquals(1, plan.kept());
        assertNull(MuseumDisplayPlan.mismatch(layout.slots(), slot -> slot == a, found));
    }

    @Test
    void whatIsMissingIsSpawnedOnce() throws Exception {
        MuseumInteriorLayout layout = layout();
        MuseumDisplayPlan.Plan plan = MuseumDisplayPlan.plan(layout.slots(), slot -> !slot.itemId().equals("Relic_C"), List.of(), true);
        assertEquals(2, plan.spawn().size());
        assertTrue(plan.remove().isEmpty());
        assertNotNull(MuseumDisplayPlan.mismatch(layout.slots(), slot -> !slot.itemId().equals("Relic_C"), List.of()));
    }

    @Test
    void twinsWrongItemsUnshownAndStraysAreRemoved() throws Exception {
        MuseumInteriorLayout layout = layout();
        MuseumInteriorLayout.Slot a = layout.slotFor("relics", "Relic_A");
        MuseumInteriorLayout.Slot b = layout.slotFor("relics", "Relic_B");
        MuseumInteriorLayout.Slot c = layout.slotFor("relics", "Relic_C");
        MuseumDisplayPlan.Found keptA = on(a, "Relic_A");
        MuseumDisplayPlan.Found twinA = on(a, "Relic_A");
        MuseumDisplayPlan.Found wrongB = on(b, "Relic_A");
        MuseumDisplayPlan.Found unshownC = on(c, "Relic_C");
        MuseumDisplayPlan.Found stray = new MuseumDisplayPlan.Found(UUID.randomUUID(), "Relic_A", 50.5, 129.0, 50.5);
        List<MuseumDisplayPlan.Found> found = List.of(keptA, twinA, wrongB, unshownC, stray);
        MuseumDisplayPlan.Plan plan = MuseumDisplayPlan.plan(layout.slots(), slot -> slot == a || slot == b, found, true);
        assertEquals(List.of(twinA.id(), wrongB.id(), unshownC.id(), stray.id()), plan.remove());
        // The slot whose display held the wrong item gets the right one.
        assertEquals(List.of(b), plan.spawn());
        assertEquals(1, plan.kept());
        // In a world shared with other item displays a stray is somebody else's and stays.
        assertFalse(MuseumDisplayPlan.plan(layout.slots(), slot -> slot == a || slot == b, found, false).remove().contains(stray.id()));
    }

    @Test
    void aDisplayIsRecognisedByItsPlaceNotByAnId() throws Exception {
        MuseumInteriorLayout layout = layout();
        MuseumInteriorLayout.Slot a = layout.slotFor("relics", "Relic_A");
        assertEquals(a, MuseumDisplayPlan.slotOf(layout.slots(), a.pointX() + 0.1, a.pointY(), a.pointZ() - 0.1));
        assertNull(MuseumDisplayPlan.slotOf(layout.slots(), a.pointX() + 0.5, a.pointY(), a.pointZ()));
        // A display nudged off its point is still its slot's display for matching, but the count check reports it.
        MuseumDisplayPlan.Found nudged = new MuseumDisplayPlan.Found(UUID.randomUUID(), "Relic_A", a.pointX() + 0.1, a.pointY(), a.pointZ());
        assertTrue(MuseumDisplayPlan.plan(layout.slots(), slot -> slot == a, List.of(nudged), true).nothingToDo());
        assertNotNull(MuseumDisplayPlan.mismatch(layout.slots(), slot -> slot == a, List.of(nudged)));
    }

    @Test
    void anOldSaveHasNoInteriorYet() {
        TownMuseum loaded = new com.google.gson.Gson().fromJson("{}", TownMuseum.class);
        assertEquals(-1, loaded.builtInteriorLayout());
        loaded.markInteriorBuilt(2);
        TownMuseum again = new com.google.gson.Gson().fromJson(new com.google.gson.Gson().toJson(loaded), TownMuseum.class);
        assertEquals(2, again.builtInteriorLayout());
    }

    private static final String KINDS = """
        { "wingId": "relics", "slots": [
          { "itemId": "On_Plinth", "cell": [2, 1, 2], "kind": "plinth", "facing": "south" },
          { "itemId": "In_Case", "cell": [4, 1, 2], "kind": "case", "facing": "east" },
          { "itemId": "On_Wall_S", "cell": [6, 2, 2], "kind": "wall", "facing": "south" },
          { "itemId": "On_Wall_N", "cell": [8, 2, 2], "kind": "wall", "facing": "north" },
          { "itemId": "On_Wall_E", "cell": [10, 2, 2], "kind": "wall", "facing": "east" },
          { "itemId": "On_Wall_W", "cell": [12, 2, 2], "kind": "wall", "facing": "west" },
          { "itemId": "In_Tank", "cell": [14, 2, 2], "kind": "tank", "facing": "south" },
          { "itemId": "Shelf_S", "cell": [20, 2, 2], "kind": "shelf", "facing": "south" },
          { "itemId": "Shelf_N", "cell": [30, 2, 2], "kind": "shelf", "facing": "north" },
          { "itemId": "Tuned", "cell": [40, 1, 2], "kind": "case", "facing": "south", "scale": 0.4, "turn": 90, "lift": 0.25 },
          "not a slot at all",
          { "itemId": "Bad_Cell", "cell": ["a", "b", "c"], "kind": "plinth" },
          { "itemId": "Same_Cell", "cell": [2, 1, 2], "kind": "plinth" },
          { "itemId": "On_The_Case_Top", "cell": [4, 2, 2], "kind": "plinth" },
          { "itemId": "Into_The_Shelf_Side", "cell": [20, 1, 2], "kind": "case", "facing": "south" },
          { "itemId": "After_The_Bad_Ones", "cell": [44, 1, 2], "kind": "plinth", "facing": "south" } ] }
        """;

    private static MuseumInteriorLayout kinds() throws Exception {
        return MuseumInteriorLayout.parse(new StringReader(INTERIOR), List.of(),
            wingId -> "relics".equals(wingId) ? (Reader) new StringReader(KINDS) : null);
    }

    private static void assertPoint(MuseumInteriorLayout.Slot slot, double x, double y, double z) {
        assertEquals(x, slot.pointX(), 1e-9, slot.itemId() + " x");
        assertEquals(y, slot.pointY(), 1e-9, slot.itemId() + " y");
        assertEquals(z, slot.pointZ(), 1e-9, slot.itemId() + " z");
        assertTrue(slot.holds(slot.pointX(), slot.pointY(), slot.pointZ()), slot.itemId() + " stands inside its own furniture");
    }

    @Test
    void everyKindOfDisplayHasItsOwnExhibitPointTurnedWithItsFacing() throws Exception {
        MuseumInteriorLayout layout = kinds();
        assertPoint(layout.slotFor("relics", "On_Plinth"), 2.5, 129.875, 2.5);
        // Inside the case, on its deck one cell up.
        assertPoint(layout.slotFor("relics", "In_Case"), 4.5, 130.0, 2.5);
        // A wall mount hangs on the wall BEHIND it: the exhibit is pushed back, away from the way it faces.
        assertPoint(layout.slotFor("relics", "On_Wall_S"), 6.5, 130.65, 2.5 - 0.33);
        assertPoint(layout.slotFor("relics", "On_Wall_N"), 8.5, 130.65, 2.5 + 0.33);
        assertPoint(layout.slotFor("relics", "On_Wall_E"), 10.5 - 0.33, 130.65, 2.5);
        assertPoint(layout.slotFor("relics", "On_Wall_W"), 12.5 + 0.33, 130.65, 2.5);
        assertPoint(layout.slotFor("relics", "In_Tank"), 14.5, 130.28, 2.5);
        // The middle of the shelf's middle tier: half a block to the right of someone looking at it, back at the wall.
        assertPoint(layout.slotFor("relics", "Shelf_S"), 21.0, 130.844, 2.5 - 0.31);
        assertPoint(layout.slotFor("relics", "Shelf_N"), 30.0, 130.844, 2.5 + 0.31);
        // The exhibit looks out into the room: an entity at yaw 0 looks north.
        assertEquals(Math.PI, layout.slotFor("relics", "On_Wall_S").yawRadians(), 1e-6);
        assertEquals(0.0, layout.slotFor("relics", "On_Wall_N").yawRadians(), 1e-6);
        assertEquals(Math.PI * 1.5, layout.slotFor("relics", "On_Wall_E").yawRadians(), 1e-6);
        assertEquals(Math.PI / 2, layout.slotFor("relics", "On_Wall_W").yawRadians(), 1e-6);
    }

    @Test
    void anyCellOfADisplayMeansThatDisplay() throws Exception {
        MuseumInteriorLayout layout = kinds();
        assertEquals("In_Case", layout.slotAt(4, 130, 2).itemId());
        // A shelf fills the cell to the right of someone looking at it, and the two above.
        for (int[] cell : new int[][] {{20, 130, 2}, {21, 130, 2}, {20, 131, 2}, {21, 131, 2}}) {
            assertEquals("Shelf_S", layout.slotAt(cell[0], cell[1], cell[2]).itemId());
        }
        for (int[] cell : new int[][] {{30, 130, 2}, {29, 130, 2}, {30, 131, 2}, {29, 131, 2}}) {
            assertEquals("Shelf_N", layout.slotAt(cell[0], cell[1], cell[2]).itemId());
        }
        assertNull(layout.slotAt(19, 130, 2));
        assertNull(layout.slotAt(31, 130, 2));
        assertEquals(4, layout.slotFor("relics", "Shelf_S").cells().size());
        assertEquals(2, layout.slotFor("relics", "In_Case").cells().size());
        assertEquals(1, layout.slotFor("relics", "In_Tank").cells().size());
    }

    @Test
    void aSlotMayCarryItsOwnScaleTurnAndLiftAndNeedsNone() throws Exception {
        MuseumInteriorLayout layout = kinds();
        MuseumInteriorLayout.Slot tuned = layout.slotFor("relics", "Tuned");
        assertEquals(0.4f, tuned.displayScale(), 1e-6);
        assertEquals(130.25, tuned.pointY(), 1e-9);
        assertEquals(Math.PI + Math.PI / 2, tuned.yawRadians(), 1e-6);
        // Without them: the default of the kind. A case shows its exhibit smaller than a plinth does.
        assertEquals(1f, layout.slotFor("relics", "On_Plinth").displayScale(), 1e-6);
        assertTrue(layout.slotFor("relics", "In_Case").displayScale() < 1f);
        assertTrue(layout.slotFor("relics", "In_Tank").displayScale() < 1f);
        assertTrue(layout.slotFor("relics", "Shelf_S").displayScale() < 1f);
    }

    @Test
    void oneBadLineCostsOnlyThatLine() throws Exception {
        MuseumInteriorLayout layout = kinds();
        assertFalse(layout.standIn());
        assertNull(layout.slotFor("relics", "Bad_Cell"));
        // A second slot on a cell that is taken is left out: two exhibits never fight over one display.
        assertNull(layout.slotFor("relics", "Same_Cell"));
        // So is one whose cells cross another display's: the top of a case, or a case reaching up into a shelf.
        assertNull(layout.slotFor("relics", "On_The_Case_Top"));
        assertNull(layout.slotFor("relics", "Into_The_Shelf_Side"));
        assertNotNull(layout.slotFor("relics", "After_The_Bad_Ones"));
        assertEquals(11, layout.slots().size());
        // A slot file that is not JSON at all costs that wing only.
        MuseumInteriorLayout broken = MuseumInteriorLayout.parse(new StringReader(INTERIOR), List.of("flora"),
            wingId -> (Reader) new StringReader("relics".equals(wingId) ? "{ this is not json" : SLOTS.replace("relics", "flora")));
        assertFalse(broken.standIn());
        assertEquals(Set.of("flora"), broken.wingIds());
    }
}
