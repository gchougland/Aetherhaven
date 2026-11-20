package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What a town remembers of its interior's last build, so a newer layout can clear the old room first. */
class MuseumInteriorBoundsTest {
    private static final Gson GSON = new Gson();

    @Test
    void aSaveFromBeforeBoundsWereRecordedHasNone() {
        TownMuseum old = GSON.fromJson("{\"interiorLayout\":1,\"wings\":{}}", TownMuseum.class);
        assertEquals(1, old.builtInteriorLayout());
        assertTrue(old.builtInteriorBounds().isEmpty());
    }

    @Test
    void aSaveFromBeforeTheInteriorWasNeverBuilt() {
        TownMuseum old = GSON.fromJson("{}", TownMuseum.class);
        assertEquals(-1, old.builtInteriorLayout());
        assertTrue(old.builtInteriorBounds().isEmpty());
    }

    @Test
    void aBuildIsRememberedAcrossASave() {
        TownMuseum museum = new TownMuseum();
        museum.wing("relics").donated().put("Aetherhaven_Artifact_Kweebec_Seed_Urn", new TownMuseum.Donation("Ada", null, 3L));
        museum.markInteriorBuilt(2, List.of(new int[] {-1, 127, -1, 18, 139, 19}, new int[] {4, 127, -13, 13, 137, 0}));
        TownMuseum back = GSON.fromJson(GSON.toJson(museum), TownMuseum.class);
        assertEquals(2, back.builtInteriorLayout());
        assertEquals(2, back.builtInteriorBounds().size());
        assertArrayEquals(new int[] {4, 127, -13, 13, 137, 0}, back.builtInteriorBounds().get(1));
        assertEquals(1, back.wing("relics").donated().size(), "recording a build never touches what was donated");
    }

    @Test
    void aNewerBuildReplacesTheOldBoxes() {
        TownMuseum museum = new TownMuseum();
        museum.markInteriorBuilt(1, List.of(new int[] {0, 0, 0, 1, 1, 1}, new int[] {5, 5, 5, 6, 6, 6}));
        museum.markInteriorBuilt(2, List.of(new int[] {9, 9, 9, 10, 10, 10}));
        assertEquals(1, museum.builtInteriorBounds().size());
        assertArrayEquals(new int[] {9, 9, 9, 10, 10, 10}, museum.builtInteriorBounds().get(0));
    }

    @Test
    void brokenBoxesAreLeftOutAndTheRecordCannotBeChangedFromOutside() {
        TownMuseum broken = GSON.fromJson("{\"interiorLayout\":2,\"interiorBounds\":[[1,2,3],null,[1,2,3,4,5,6]]}", TownMuseum.class);
        assertEquals(1, broken.builtInteriorBounds().size());
        broken.builtInteriorBounds().get(0)[0] = 99;
        assertEquals(1, broken.builtInteriorBounds().get(0)[0]);
        List<int[]> mine = new ArrayList<>();
        mine.add(new int[] {1, 1, 1, 2, 2, 2});
        broken.markInteriorBuilt(3, mine);
        mine.get(0)[0] = 50;
        assertEquals(1, broken.builtInteriorBounds().get(0)[0]);
    }

    @Test
    void theOldWayOfMarkingABuildStillWorks() {
        TownMuseum museum = new TownMuseum();
        museum.markInteriorBuilt(1);
        assertEquals(1, museum.builtInteriorLayout());
        assertTrue(museum.builtInteriorBounds().isEmpty());
    }
}
