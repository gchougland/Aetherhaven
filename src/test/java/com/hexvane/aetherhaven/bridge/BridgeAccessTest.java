package com.hexvane.aetherhaven.bridge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class BridgeAccessTest {
    @Test
    void aStrangerNeverBuildsInATownEvenWhenThePermissionLookupSaysYes() {
        // A town answers "may place plots" for a player it does not know, so membership has to come first.
        assertFalse(BridgeAccess.mayBuildInTown(false, true));
        assertFalse(BridgeAccess.mayBuildInTown(false, false));
    }

    @Test
    void aMemberNeedsTheRightToPlacePlots() {
        assertTrue(BridgeAccess.mayBuildInTown(true, true));
        assertFalse(BridgeAccess.mayBuildInTown(true, false));
    }

    @Test
    void anEndCanOnlyBeMarkedWithinTheToolsReach() {
        // The far bank of the longest bridge, pressed from the near bank, is within reach.
        assertTrue(BridgeAccess.withinMarkDistance(0.5, 65.0, 0.5, 97, 64, 0));
        assertTrue(BridgeAccess.withinMarkDistance(0.5, 65.0, 0.5, 110, 64, 0));
        // A block the client claims to have pressed from far away is not.
        assertFalse(BridgeAccess.withinMarkDistance(0.5, 65.0, 0.5, 130, 64, 0));
        assertFalse(BridgeAccess.withinMarkDistance(0.5, 65.0, 0.5, 0, 64, 5000));
        assertFalse(BridgeAccess.withinMarkDistance(0.5, 65.0, 0.5, 0, 200, 0));
    }
}
