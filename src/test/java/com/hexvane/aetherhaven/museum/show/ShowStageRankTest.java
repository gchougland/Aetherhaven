package com.hexvane.aetherhaven.museum.show;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.museum.MuseumFixtureKind;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * m2-fix-sleep (hunt2_worlds 8): on a placing a fixture's state only goes up, so the rank of its states must order
 * empty, the counts, full and an item's own state.
 */
class ShowStageRankTest {
    private static MuseumFixtureKind kind(Map<String, String> states, Map<String, String> byItem) {
        return new MuseumFixtureKind(1, "test_shelf", "Shelf", null, "stage", null, null, null, null, null, states, byItem, null, null, null);
    }

    @Test
    void countStatesRankByTheirNumberAndFullAboveThem() {
        Map<String, String> states = new LinkedHashMap<>();
        states.put("empty", "Shelf");
        states.put("1", "Shelf_1");
        states.put("2", "Shelf_2");
        states.put("full", "Shelf_Full");
        MuseumFixtureKind shelf = kind(states, Map.of());
        assertEquals(0, ShowStage.rank(shelf, "Shelf"));
        assertEquals(1, ShowStage.rank(shelf, "Shelf_1"));
        assertEquals(2, ShowStage.rank(shelf, "Shelf_2"));
        assertTrue(ShowStage.rank(shelf, "Shelf_Full") > ShowStage.rank(shelf, "Shelf_2"));
        assertEquals(0, ShowStage.rank(shelf, "Something_Else"));
    }

    @Test
    void anItemsOwnStateRanksAboveTheEmptyFrame() {
        MuseumFixtureKind frame = kind(Map.of(), Map.of("Ingredient_Hide_Light", "Frame_Light"));
        assertEquals(0, ShowStage.rank(frame, "Shelf"));
        assertTrue(ShowStage.rank(frame, "Frame_Light") > 0);
    }
}
