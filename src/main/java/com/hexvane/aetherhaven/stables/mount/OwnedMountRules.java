package com.hexvane.aetherhaven.stables.mount;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The owned-mount rules, free of the engine so the checks can run them without a server. */
public final class OwnedMountRules {
    /** Minutes in a game day. */
    public static final long DAY_MINUTES = 24L * 60L;

    /** What should happen to an owned-mount entity found in the world. */
    public enum Verdict { KEEP, REMOVE_STALE, REMOVE_RESTING }

    private OwnedMountRules() {}

    /**
     * Decides whether an entity marked as an owned mount may stay. A copy from an older generation, one whose owner
     * has no record any more, or one found while its mount is resting after a death, is removed. Removing is not a
     * death: nothing is recorded and no rest starts.
     */
    @Nonnull
    public static Verdict verdict(@Nullable OwnedMountRecord record, long entityGeneration, long nowMinute) {
        if (record == null || entityGeneration != record.generation()) {
            return Verdict.REMOVE_STALE;
        }
        if (record.isResting(nowMinute)) {
            return Verdict.REMOVE_RESTING;
        }
        return Verdict.KEEP;
    }

    /**
     * The first game minute at or after which a mount that died at {@code deathMinute} may be called again: the next
     * {@code morningHour}:00 strictly after the death. A death at 05:00 rests one hour; at 07:00, nearly a day.
     */
    public static long nextMorningMinute(long deathMinute, int morningHour) {
        long hour = Math.max(0, Math.min(23, morningHour));
        long day = Math.floorDiv(deathMinute, DAY_MINUTES);
        long morning = day * DAY_MINUTES + hour * 60L;
        return morning > deathMinute ? morning : morning + DAY_MINUTES;
    }

    /** The multiplier on the ridden movement profile's speed or jump for a level. */
    public static double multiplier(@Nullable MountType.StatTrack track, int level) {
        if (track == null) {
            return 1.0;
        }
        int clamped = Math.max(0, Math.min(level, track.maxLevel()));
        return 1.0 + track.perLevel() * clamped;
    }

    /** The max health added to the mount for a level. */
    public static double healthBonus(@Nullable MountType.StatTrack track, int level) {
        if (track == null) {
            return 0.0;
        }
        int clamped = Math.max(0, Math.min(level, track.maxLevel()));
        return track.perLevel() * clamped;
    }
}
