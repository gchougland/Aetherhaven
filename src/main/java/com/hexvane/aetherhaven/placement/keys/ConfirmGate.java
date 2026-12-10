package com.hexvane.aetherhaven.placement.keys;

/** Moving an existing building cannot be undone, so its Confirm takes two presses; a new plot takes one. */
final class ConfirmGate {
    private ConfirmGate() {}

    /** Whether this Confirm only arms the move (the next Confirm commits). */
    static boolean needsSecondPress(boolean movingExistingBuilding, boolean alreadyArmed) {
        return movingExistingBuilding && !alreadyArmed;
    }
}
