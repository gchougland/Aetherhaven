package com.hexvane.aetherhaven.placement.keys;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GhostNudgeTest {
    @Test
    void aTapMovesOneBlock() {
        assertEquals(1, GhostNudge.blocksDue(0));
        assertEquals(1, GhostNudge.blocksDue(120));
        assertEquals(1, GhostNudge.blocksDue(GhostNudge.REPEAT_DELAY_MS - 1));
    }

    @Test
    void holdingRepeatsEightTimesASecondThenFaster() {
        assertEquals(2, GhostNudge.blocksDue(250));
        assertEquals(3, GhostNudge.blocksDue(375));
        assertEquals(10, GhostNudge.blocksDue(1250));
        assertEquals(12, GhostNudge.blocksDue(1500));
        assertEquals(14, GhostNudge.blocksDue(1625));
        assertEquals(16, GhostNudge.blocksDue(1750));
    }

    @Test
    void neverGoesBackwardsAndStopsAtTheHoldCap() {
        int last = 0;
        for (long ms = 0; ms <= GhostNudge.MAX_HOLD_MS + 5000; ms += 10) {
            int due = GhostNudge.blocksDue(ms);
            assertTrue(due >= last, "blocks went down at " + ms + " ms");
            last = due;
        }
        assertEquals(GhostNudge.blocksDue(GhostNudge.MAX_HOLD_MS), GhostNudge.blocksDue(GhostNudge.MAX_HOLD_MS * 10));
        assertEquals(1, GhostNudge.blocksDue(-50));
    }

    @Test
    void overheadNudgesFollowTheMapNotTheLook() {
        float anyYaw = 1.3f;
        assertArrayEquals(new int[] {0, -1}, GhostNudge.step(GhostNudge.Direction.FORWARD, true, anyYaw));
        assertArrayEquals(new int[] {0, 1}, GhostNudge.step(GhostNudge.Direction.BACK, true, anyYaw));
        assertArrayEquals(new int[] {-1, 0}, GhostNudge.step(GhostNudge.Direction.LEFT, true, anyYaw));
        assertArrayEquals(new int[] {1, 0}, GhostNudge.step(GhostNudge.Direction.RIGHT, true, anyYaw));
    }

    @Test
    void moveNudgesFollowTheLookAndOpposeEachOther() {
        for (float yaw = -3.1f; yaw < 3.2f; yaw += 0.35f) {
            int[] f = GhostNudge.step(GhostNudge.Direction.FORWARD, false, yaw);
            int[] b = GhostNudge.step(GhostNudge.Direction.BACK, false, yaw);
            int[] l = GhostNudge.step(GhostNudge.Direction.LEFT, false, yaw);
            int[] r = GhostNudge.step(GhostNudge.Direction.RIGHT, false, yaw);
            assertEquals(1, Math.abs(f[0]) + Math.abs(f[1]), "forward is one block at yaw " + yaw);
            assertArrayEquals(new int[] {-f[0], -f[1]}, b, "back opposes forward at yaw " + yaw);
            assertArrayEquals(new int[] {-l[0], -l[1]}, r, "right opposes left at yaw " + yaw);
            assertEquals(0, f[0] * l[0] + f[1] * l[1], "left is square to forward at yaw " + yaw);
        }
    }

    @Test
    void movingABuildingTakesTwoConfirms() {
        assertTrue(ConfirmGate.needsSecondPress(true, false));
        assertFalse(ConfirmGate.needsSecondPress(true, true));
        assertFalse(ConfirmGate.needsSecondPress(false, false));
    }
}
