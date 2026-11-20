package com.hexvane.aetherhaven.charterring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every rule of the Charter Ring, free of the engine so it can be tested without a server. */
public final class CharterRingPolicy {
    private CharterRingPolicy() {}

    /** Why a use is refused, or {@link #OK}. Checked in this order. */
    public enum Verdict {
        OK,
        DEAD,
        PAGE_OPEN,
        BUSY,
        NO_TOWN,
        WRONG_WORLD,
        COOLDOWN,
        DAMAGED
    }

    /** A verdict and, for a waiting refusal, the whole seconds left (rounded up). */
    public record Decision(@Nonnull Verdict verdict, long secondsLeft) {
        public boolean allowed() {
            return verdict == Verdict.OK;
        }
    }

    /**
     * Whether the ring may start warming now.
     *
     * @param readyAtMs wall-clock time the cooldown ends, or null when the ring has never been used
     * @param lastDamageMs wall-clock time the player was last hurt, or null
     * @param hasTownHere whether the player has an active town in the world they stand in
     * @param hasTownElsewhere whether the player belongs to a town in some other loaded world
     */
    @Nonnull
    public static Decision decide(
        long nowMs,
        @Nullable Long readyAtMs,
        @Nullable Long lastDamageMs,
        boolean dead,
        boolean pageOpen,
        boolean busy,
        boolean hasTownHere,
        boolean hasTownElsewhere,
        @Nonnull CharterRingTuning tuning
    ) {
        if (dead) {
            return new Decision(Verdict.DEAD, 0);
        }
        if (pageOpen) {
            return new Decision(Verdict.PAGE_OPEN, 0);
        }
        if (busy) {
            return new Decision(Verdict.BUSY, 0);
        }
        if (!hasTownHere) {
            return new Decision(hasTownElsewhere ? Verdict.WRONG_WORLD : Verdict.NO_TOWN, 0);
        }
        long cooldownLeft = secondsUntil(nowMs, readyAtMs);
        if (cooldownLeft > 0) {
            return new Decision(Verdict.COOLDOWN, cooldownLeft);
        }
        if (lastDamageMs != null && tuning.damageLockoutSeconds() > 0) {
            long damageLeft = secondsUntil(nowMs, lastDamageMs + tuning.damageLockoutSeconds() * 1000L);
            if (damageLeft > 0) {
                return new Decision(Verdict.DAMAGED, damageLeft);
            }
        }
        return new Decision(Verdict.OK, 0);
    }

    /** Whole seconds from now until a moment, rounded up; zero when it has passed or is unknown. */
    public static long secondsUntil(long nowMs, @Nullable Long atMs) {
        if (atMs == null || atMs <= nowMs) {
            return 0;
        }
        return (atMs - nowMs + 999L) / 1000L;
    }

    /** When the ring may be used again after a trip that finished now. */
    public static long readyAt(long nowMs, @Nonnull CharterRingTuning tuning) {
        return nowMs + Math.max(0, tuning.cooldownSeconds()) * 1000L;
    }

    /** Minutes and the remaining seconds of a wait, for the cooldown message. */
    @Nonnull
    public static long[] minutesAndSeconds(long seconds) {
        long s = Math.max(0, seconds);
        return new long[] {s / 60, s % 60};
    }

    /**
     * Whether a warming ring must cool again: the player walked away from where they started, or was hurt after it
     * began.
     */
    public static boolean windUpBroken(
        double startX,
        double startY,
        double startZ,
        double nowX,
        double nowY,
        double nowZ,
        long startedMs,
        @Nullable Long lastDamageMs,
        @Nonnull CharterRingTuning tuning
    ) {
        if (lastDamageMs != null && lastDamageMs >= startedMs) {
            return true;
        }
        double dx = nowX - startX;
        double dy = nowY - startY;
        double dz = nowZ - startZ;
        double max = tuning.cancelMoveDistance();
        return dx * dx + dy * dy + dz * dz > max * max;
    }

    /**
     * Whether a wind-up should have finished long ago, so its finishing step was lost (the world stopped mid-warm).
     * Such a wind-up no longer counts as busy.
     */
    public static boolean windUpStale(long nowMs, long startedMs, @Nonnull CharterRingTuning tuning) {
        return nowMs - startedMs > (tuning.windUpSeconds() + 10L) * 1000L;
    }

    /** One column beside the charter to try as a landing spot, as an offset from the charter block. */
    public record Offset(int dx, int dz) {}

    /**
     * Columns around the charter to try, nearest first, never the charter's own column. Ties keep a fixed order (the
     * +X side first) so the same town always lands players in the same place.
     */
    @Nonnull
    public static List<Offset> standCandidates(int radius) {
        int r = Math.max(1, radius);
        List<Offset> out = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                out.add(new Offset(dx, dz));
            }
        }
        out.sort(Comparator
            .comparingInt((Offset o) -> o.dx() * o.dx() + o.dz() * o.dz())
            .thenComparingInt(o -> -o.dx())
            .thenComparingInt(Offset::dz));
        return List.copyOf(out);
    }

    /**
     * Where to stand when no column nearby could be read (its chunk is not loaded): beside the charter at its own
     * height, the same spot the Elder is placed at when a town is founded.
     */
    @Nonnull
    public static double[] fallbackStand(int charterX, int charterY, int charterZ) {
        return new double[] {charterX + 2.5, charterY, charterZ + 0.5};
    }

    /** Whether a stand height found in a column is close enough to the charter to count as beside it. */
    public static boolean standNearCharter(int standY, int charterY, int maxRise) {
        return standY != Integer.MIN_VALUE && Math.abs(standY - charterY) <= maxRise;
    }

    /** How long a cancelled wind-up rests before the ring can be tried again, so its sound cannot be repeated freely. */
    public static final long CANCEL_REST_MS = 10_000L;

    /** When the ring may be tried again after a wind-up was cancelled now; never shortens a longer wait. */
    public static long readyAfterCancel(long nowMs, @Nullable Long currentReadyAtMs) {
        long rest = nowMs + CANCEL_REST_MS;
        return currentReadyAtMs != null && currentReadyAtMs > rest ? currentReadyAtMs : rest;
    }

    /**
     * Whether a trip that had to land on the unchecked fallback spot should look again for a clear spot once the
     * player has arrived: only while they still stand where the ring put them, and only when the fallback column is
     * not itself a clear stand at the charter's height (unreadable counts as not clear).
     *
     * @param distanceSqFromLanding squared distance between the player and the fallback spot
     * @param fallbackStandY stand height found in the fallback column, or {@link Integer#MIN_VALUE} when unreadable
     */
    public static boolean recheckFallbackLanding(double distanceSqFromLanding, int fallbackStandY, int charterY) {
        return distanceSqFromLanding < 4.0 && fallbackStandY != charterY;
    }
}
