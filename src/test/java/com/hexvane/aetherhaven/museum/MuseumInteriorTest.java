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
}
