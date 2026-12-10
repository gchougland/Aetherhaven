package com.hexvane.aetherhaven.floatinggift;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hypixel.hytale.math.shape.Box;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

class FloatingGiftProjectileHitsTest {
    /** The gift's server box (1 x 1.5 x 1, feet at the origin) at (0, 100, 0) with the default 1.25 block pad. */
    private static final Box GIFT = FloatingGiftProjectileHits.worldBox(
        new Vector3d(0, 100, 0), Box.horizontallyCentered(1.0, 1.5, 1.0), 1.25
    );
    /** Thrown rubble's box is about a quarter block. */
    private static final Box RUBBLE = Box.horizontallyCentered(0.25, 0.25, 0.25);

    @Test
    void fastShotThatCrossesTheGiftBetweenTicksHits() {
        // An arrow at 60 blocks per second covers 2 blocks a tick; neither end of this tick touches the padded gift.
        Vector3d from = new Vector3d(0, 100.75, -2.5);
        Vector3d to = new Vector3d(0, 100.75, 2.5);
        assertFalse(FloatingGiftProjectileHits.sweptBoxHits(from, from, RUBBLE, GIFT));
        assertFalse(FloatingGiftProjectileHits.sweptBoxHits(to, to, RUBBLE, GIFT));
        assertTrue(FloatingGiftProjectileHits.sweptBoxHits(from, to, RUBBLE, GIFT));
    }

    @Test
    void shotStoppedAgainstTheGiftHits() {
        Vector3d resting = new Vector3d(0, 100.5, -0.6);
        assertTrue(FloatingGiftProjectileHits.sweptBoxHits(resting, resting, RUBBLE, GIFT));
    }

    @Test
    void shotPassingWellBesideOrUnderTheGiftMisses() {
        assertFalse(FloatingGiftProjectileHits.sweptBoxHits(new Vector3d(3, 100.75, -5), new Vector3d(3, 100.75, 5), RUBBLE, GIFT));
        assertFalse(FloatingGiftProjectileHits.sweptBoxHits(new Vector3d(0, 97, -5), new Vector3d(0, 97, 5), RUBBLE, GIFT));
    }

    @Test
    void projectileSizeCountsTowardsAGrazingHit() {
        // The padded gift ends at x = 1.75; a rubble centred 0.1 past that still overlaps with its 0.125 half width.
        Vector3d from = new Vector3d(1.85, 100.75, -5);
        Vector3d to = new Vector3d(1.85, 100.75, 5);
        assertTrue(FloatingGiftProjectileHits.sweptBoxHits(from, to, RUBBLE, GIFT));
        assertFalse(FloatingGiftProjectileHits.sweptBoxHits(from, to, Box.horizontallyCentered(0.05, 0.05, 0.05), GIFT));
    }

    @Test
    void diagonalShotFallingThroughTheGiftHits() {
        assertTrue(FloatingGiftProjectileHits.sweptBoxHits(new Vector3d(-3, 104, -3), new Vector3d(3, 98, 3), RUBBLE, GIFT));
    }

    @Test
    void negativePadLeavesNothingToHit() {
        Box none = FloatingGiftProjectileHits.worldBox(new Vector3d(0, 100, 0), Box.horizontallyCentered(1.0, 1.5, 1.0), -100);
        Vector3d from = new Vector3d(1.0e-9, 100.75, -5);
        Vector3d to = new Vector3d(-1.0e-9, 100.75, 5);
        assertFalse(FloatingGiftProjectileHits.sweptBoxHits(from, to, RUBBLE, none));
    }
}
