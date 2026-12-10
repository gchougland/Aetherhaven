package com.hexvane.aetherhaven.museum;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MuseumHabitatInteractionTest {
    private static MuseumHabitat habitat(String kind, String facing) {
        return new MuseumHabitat("room", "pond", "wing", "pond", MuseumHabitat.LEASH, 1, List.of(), 0,
            new MuseumHabitat.Use(5, 2, 8, kind, facing), new MuseumHabitat.Board(7, 2, 8, "south"), Map.of(), List.of());
    }

    @Test void oneCellFixtureAndTwoCellGateHonorTheirFootprints() {
        var fixture = habitat("figure_dais", "south");
        assertTrue(fixture.usedAt(5, 2, 8));
        assertFalse(fixture.usedAt(5, 3, 8));
        assertTrue(fixture.usedAt(7, 3, 8), "upper resident board");
        assertFalse(fixture.usedAt(7, 4, 8));
        assertTrue(habitat("keepers_hatch", "south").usedAt(5, 3, 8), "legacy upper use cell");
        assertTrue(habitat("release_gate", "south").usedAt(5, 3, 8));
        assertTrue(habitat("missing_fixture", "south").usedAt(5, 3, 8), "older unregistered fixture");
    }

    @Test void horizontalFixtureCellsTurnWithTheFrontOfTheFixture() {
        var east = habitat("strand_tray", "east");
        assertTrue(east.usedAt(5, 2, 7));
        assertFalse(east.usedAt(6, 2, 8));
        assertTrue(habitat("strand_tray", "south").usedAt(6, 2, 8));
    }
}
