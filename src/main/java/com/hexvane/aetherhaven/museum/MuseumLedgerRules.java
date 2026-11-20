package com.hexvane.aetherhaven.museum;

import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Plain rules behind the Curator's ledger, kept apart from the page so they can be tested without a server. */
public final class MuseumLedgerRules {
    /** Page id the Ledger block's {@code OpenCustomUI} interaction names. */
    public static final String PAGE_ID = "AetherhavenMuseumLedger";
    /** A town's galleries live in a world of this name followed by the town id. */
    public static final String INTERIOR_WORLD_PREFIX = "instance-aetherhaven_museum-";

    /** Where one reward step of a wing stands. */
    public enum StepState {
        /** Already given. */
        PAID,
        /** Reached but not given yet, because the pack was full: the player may collect it. */
        READY,
        /** The first step still to earn. */
        NEXT,
        /** Further off. */
        LATER
    }

    /** What stands at a cell: 1 solid, 0 air, anything else unknown (not loaded). */
    @FunctionalInterface
    public interface SolidAt {
        int at(int x, int y, int z);
    }

    /** Cells looked at, in order, when the travel target itself is not a free floor cell (same level, then up, then down). */
    private static final int[][] NEAR = {
        {0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {1, 0, 1}, {-1, 0, -1}, {1, 0, -1}, {-1, 0, 1},
        {0, 1, 0}, {0, -1, 0}
    };

    private MuseumLedgerRules() {}

    /**
     * P15: the cell a player is sent to for a room's travel target, or null when there is none. A free floor cell
     * has solid ground under it and air at the feet and the head. The target itself is preferred, then its eight
     * neighbours, then one up and one down; never a cell whose blocks are not loaded.
     */
    @Nullable
    public static int[] landing(@Nullable int[] target, @Nonnull SolidAt solidAt) {
        if (target == null || target.length != 3) {
            return null;
        }
        for (int[] step : NEAR) {
            int x = target[0] + step[0];
            int y = target[1] + step[1];
            int z = target[2] + step[2];
            if (solidAt.at(x, y - 1, z) == 1 && solidAt.at(x, y, z) == 0 && solidAt.at(x, y + 1, z) == 0) {
                return new int[] {x, y, z};
            }
        }
        return null;
    }

    /**
     * How many pieces on show a reward step asks for: an {@code atCount} step its count (never more than the wing
     * holds); a fraction step the smallest count its {@code due} test accepts (the wing's size when none does).
     */
    public static int neededFor(int atCount, int total, @Nonnull java.util.function.IntPredicate due) {
        if (atCount > 0) {
            return Math.min(atCount, Math.max(total, 0));
        }
        for (int shown = 1; shown <= total; shown++) {
            if (due.test(shown)) {
                return shown;
            }
        }
        return Math.max(total, 1);
    }

    /** One record on show: the game day it was given (0 when unknown) and its item. */
    public record Arrival(long day, @Nonnull String itemId) {}

    /** The item ids of the {@code limit} newest arrivals, newest first; equal days keep their order. */
    @Nonnull
    public static List<String> newest(@Nonnull List<Arrival> arrivals, int limit) {
        List<Arrival> sorted = new java.util.ArrayList<>(arrivals);
        sorted.sort(java.util.Comparator.comparingLong(Arrival::day).reversed());
        List<String> out = new java.util.ArrayList<>();
        for (Arrival arrival : sorted) {
            if (out.size() >= limit) {
                break;
            }
            out.add(arrival.itemId());
        }
        return out;
    }

    /** {@code shown / total} between 0 and 1; 0 when there is nothing to show. */
    public static float fraction(int shown, int total) {
        return total <= 0 ? 0f : Math.max(0f, Math.min(1f, shown / (float) total));
    }

    /**
     * The next resident count at which a habitat's dressing changes: the smallest threshold above {@code count},
     * or -1 when every threshold is already reached.
     */
    public static int nextThreshold(int count, @Nonnull List<int[]> thresholds) {
        int best = -1;
        for (int[] list : thresholds) {
            if (list == null) {
                continue;
            }
            for (int at : list) {
                if (at > count && (best < 0 || at < best)) {
                    best = at;
                }
            }
        }
        return best;
    }

    /** The town whose galleries this world is, or null when the world is not a museum interior. */
    @Nullable
    public static UUID townIdFromWorldName(@Nullable String worldName) {
        if (worldName == null || !worldName.startsWith(INTERIOR_WORLD_PREFIX)) {
            return null;
        }
        try {
            return UUID.fromString(worldName.substring(INTERIOR_WORLD_PREFIX.length()));
        } catch (IllegalArgumentException notATown) {
            return null;
        }
    }

    /**
     * The state of every step, in order. {@code needed} is how many exhibits each step asks for, {@code paid} whether
     * each was given. Only the first unpaid step not yet reached is NEXT.
     */
    @Nonnull
    public static List<StepState> stepStates(@Nonnull List<Integer> needed, @Nonnull List<Boolean> paid, int donated) {
        StepState[] out = new StepState[needed.size()];
        boolean nextShown = false;
        for (int index = 0; index < out.length; index++) {
            if (paid.get(index)) {
                out[index] = StepState.PAID;
            } else if (donated >= needed.get(index)) {
                out[index] = StepState.READY;
            } else if (!nextShown) {
                out[index] = StepState.NEXT;
                nextShown = true;
            } else {
                out[index] = StepState.LATER;
            }
        }
        return List.of(out);
    }
}
