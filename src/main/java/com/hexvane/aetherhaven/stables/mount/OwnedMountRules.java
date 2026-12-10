package com.hexvane.aetherhaven.stables.mount;

import com.hypixel.hytale.server.core.modules.physics.util.PhysicsConstants;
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
     * Decides whether an entity marked as an owned mount may stay. A copy from an older generation, one whose mount
     * was sold, one of a mount waiting at the Stables (not the one the whistle calls), or one found while its mount is
     * resting after a death, is removed. Removing is not a death: nothing is recorded and no rest starts.
     */
    @Nonnull
    public static Verdict verdict(@Nullable OwnedMountRecord record, long entityGeneration, long nowMinute) {
        if (record == null || !record.active() || entityGeneration != record.generation()) {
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

    /** Scale the takeoff speed along the training curve, using v² = 2gh at the configured maximum. */
    public static float jumpForce(float profileForce, @Nullable MountType.StatTrack track, int level) {
        double gain = multiplier(track, level);
        if (track == null || !(track.maxHeightBlocks() > 0.0) || !Double.isFinite(track.maxHeightBlocks())) {
            return (float) (profileForce * gain);
        }
        double topForce = Math.sqrt(2.0 * PhysicsConstants.GRAVITY_ACCELERATION * track.maxHeightBlocks());
        return (float) (topForce * gain / multiplier(track, track.maxLevel()));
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
