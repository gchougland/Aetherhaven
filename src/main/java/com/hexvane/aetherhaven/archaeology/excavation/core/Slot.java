package com.hexvane.aetherhaven.archaeology.excavation.core;

import javax.annotation.Nullable;

/** What stands in one cell of a pit. The world side maps each to a block id. */
public enum Slot {
    AIR,
    LOAM,
    CLAY,
    ROOTS,
    CRUST,
    ENCRUSTED,
    /** The floor under every column. Nothing to dig. */
    BED,
    /** The find itself, standing on the bed once every one of its cells is uncovered. */
    FIND,
    /** Probe pennants, by reading: on the find, one step, two steps, three or more. */
    PENNANT_EMBER,
    PENNANT_BRICK,
    PENNANT_RUST,
    PENNANT_SLATE;

    public static Slot of(@Nullable Material material) {
        if (material == null) {
            return AIR;
        }
        return switch (material) {
            case LOAM -> LOAM;
            case CLAY -> CLAY;
            case ROOTS -> ROOTS;
            case CRUST -> CRUST;
            case ENCRUSTED -> ENCRUSTED;
        };
    }

    /** The pennant for a probe reading (distance in steps to the nearest find cell). */
    public static Slot pennant(int distance) {
        return switch (Math.max(0, distance)) {
            case 0 -> PENNANT_EMBER;
            case 1 -> PENNANT_BRICK;
            case 2 -> PENNANT_RUST;
            default -> PENNANT_SLATE;
        };
    }

    public boolean isPennant() {
        return this == PENNANT_EMBER || this == PENNANT_BRICK || this == PENNANT_RUST || this == PENNANT_SLATE;
    }
}
