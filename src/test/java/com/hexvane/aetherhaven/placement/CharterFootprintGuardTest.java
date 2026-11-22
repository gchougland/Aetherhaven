package com.hexvane.aetherhaven.placement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import org.junit.jupiter.api.Test;

/** A building may not touch any cell of the tall charter, nor the block it stands on. */
class CharterFootprintGuardTest {
    private static final int X = 0, Y = 81, Z = 0;

    private static boolean covers(int minY, int maxY) {
        return CharterFootprintGuard.boxCoversCharter(new PlotFootprintRecord(-4, minY, -4, 4, maxY, 4), X, Y, Z);
    }

    @Test
    void aBoxOverTheCharterBlockIsRefused() {
        assertTrue(covers(80, 90));
    }

    @Test
    void aBoxStartingAboveTheCharterBlockButOverItsModelIsRefused() {
        // The hole he hit: the old check looked at the charter's own cell only, so a building whose lowest layer sat
        // one to three blocks higher was allowed and its paste broke the charter.
        assertTrue(covers(82, 90));
        assertTrue(covers(83, 90));
        assertTrue(covers(84, 90));
    }

    @Test
    void aBoxThatWouldReplaceTheGroundUnderTheCharterIsRefused() {
        assertTrue(covers(70, 80));
    }

    @Test
    void boxesClearOfTheCharterAreAllowed() {
        assertFalse(covers(85, 95), "above the top of the model");
        assertFalse(covers(60, 79), "under the ground block");
        assertFalse(CharterFootprintGuard.boxCoversCharter(new PlotFootprintRecord(1, 70, -4, 9, 95, 4), X, Y, Z),
            "next to the charter's column");
    }
}
