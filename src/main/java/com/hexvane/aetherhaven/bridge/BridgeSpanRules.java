package com.hexvane.aetherhaven.bridge;

import javax.annotation.Nonnull;

/**
 * Which two marked ends make a bridge. The ends are the blocks the player pressed on, one on each bank; the bridge
 * fills the gap between them, so the length is the number of open blocks from one end to the other.
 */
public final class BridgeSpanRules {
    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 48;
    public static final int MAX_RISE = 3;

    public enum Verdict {
        OK,
        /** The ends are not in one straight line along a single axis. */
        NOT_STRAIGHT,
        TOO_SHORT,
        TOO_LONG,
        /** One end is more than {@link #MAX_RISE} blocks above the other. */
        TOO_STEEP
    }

    private BridgeSpanRules() {}

    /** Open blocks between the two ends, measured along the longer axis. */
    public static int length(int ax, int az, int bx, int bz) {
        return Math.max(Math.abs(bx - ax), Math.abs(bz - az)) - 1;
    }

    @Nonnull
    public static Verdict check(int ax, int ay, int az, int bx, int by, int bz) {
        boolean alongX = az == bz && ax != bx;
        boolean alongZ = ax == bx && az != bz;
        if (!alongX && !alongZ) {
            return Verdict.NOT_STRAIGHT;
        }
        int length = length(ax, az, bx, bz);
        if (length < MIN_LENGTH) {
            return Verdict.TOO_SHORT;
        }
        if (length > MAX_LENGTH) {
            return Verdict.TOO_LONG;
        }
        if (Math.abs(by - ay) > MAX_RISE) {
            return Verdict.TOO_STEEP;
        }
        return Verdict.OK;
    }
}
