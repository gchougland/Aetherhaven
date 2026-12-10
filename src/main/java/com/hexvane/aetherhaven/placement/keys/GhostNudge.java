package com.hexvane.aetherhaven.placement.keys;

import com.hexvane.aetherhaven.placement.PlotPlacementNudgeUtil;
import javax.annotation.Nonnull;

/**
 * The maths of moving a ghost with held keys, apart from any game state so it can be tested on its own.
 *
 * <p>A press moves one block at once. Held, the key repeats after {@link #REPEAT_DELAY_MS} every
 * {@link #REPEAT_EVERY_MS} (8 blocks a second), and after {@link #FAST_AFTER_MS} each repeat moves
 * {@link #FAST_STEP} blocks. Holds longer than {@link #MAX_HOLD_MS} stop adding blocks, so a lost key release can never
 * send a building across the map.
 */
public final class GhostNudge {
    public static final long REPEAT_DELAY_MS = 250;
    public static final long REPEAT_EVERY_MS = 125;
    public static final long FAST_AFTER_MS = 1500;
    public static final int FAST_STEP = 2;
    public static final long MAX_HOLD_MS = 15_000;

    private GhostNudge() {}

    /** Blocks a key held for {@code heldMs} should have moved in total, counting the first press. */
    public static int blocksDue(long heldMs) {
        long held = Math.max(0, Math.min(heldMs, MAX_HOLD_MS));
        if (held < REPEAT_DELAY_MS) {
            return 1;
        }
        long slow = Math.min(held, FAST_AFTER_MS);
        int blocks = 1 + 1 + (int) ((slow - REPEAT_DELAY_MS) / REPEAT_EVERY_MS);
        if (held > FAST_AFTER_MS) {
            // Repeats are counted from the repeat start, so the fast ones carry on the same 125 ms beat.
            long fastRepeats = (held - REPEAT_DELAY_MS) / REPEAT_EVERY_MS - (FAST_AFTER_MS - REPEAT_DELAY_MS) / REPEAT_EVERY_MS;
            blocks += (int) fastRepeats * FAST_STEP;
        }
        return blocks;
    }

    /** Which way a nudge key moves the ghost. */
    public enum Direction {
        FORWARD(PlotPlacementNudgeUtil.Horizontal.NEG_Z),
        BACK(PlotPlacementNudgeUtil.Horizontal.POS_Z),
        LEFT(PlotPlacementNudgeUtil.Horizontal.NEG_X),
        RIGHT(PlotPlacementNudgeUtil.Horizontal.POS_X);

        final PlotPlacementNudgeUtil.Horizontal horizontal;

        Direction(PlotPlacementNudgeUtil.Horizontal horizontal) {
            this.horizontal = horizontal;
        }
    }

    /**
     * One block's {@code {dx, dz}} for a nudge: relative to where the player looks, or on the map's axes under the
     * overhead camera (north up).
     */
    @Nonnull
    public static int[] step(@Nonnull Direction direction, boolean overhead, float yawRadians) {
        return PlotPlacementNudgeUtil.horizontalStep(overhead, yawRadians, direction.horizontal);
    }
}
