package com.hexvane.aetherhaven.landmark.roster;

import com.hexvane.aetherhaven.landmark.LandmarkState;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The cleared decision and the respawn policy (design 7.2, 7.3), as a pure function of what the roster and the world
 * show. Engine free, so every case of design 7.4 is tested without a server.
 *
 * <p>The policy acts on the landmark's state, not on how it got there: a landmark cleared by its guardians dying and
 * one cleared by {@code /ah landmark clear} are treated the same (7.4, the admin row).
 */
public final class RosterRules {
    public static final long SECONDS_PER_GAME_DAY = 86_400L;

    private RosterRules() {}

    /**
     * What the world looks like for one landmark right now.
     *
     * @param complete every footprint column has been scanned (see {@link LandmarkRoster#complete})
     * @param nowGameSeconds the world clock, or null when it cannot be read
     * @param clearedAt the record's game time of clearing, or null
     * @param playerInside a player stands in the landmark's entry box
     * @param canRecreate every removed marker's spot is loaded and ticking with a player near, so a marker put back
     *     now is a live entity
     */
    public record Facts(
        @Nonnull LandmarkState state,
        boolean complete,
        @Nonnull LandmarkRespawnPolicy policy,
        int respawnDays,
        @Nullable Long nowGameSeconds,
        @Nullable Long clearedAt,
        boolean playerInside,
        boolean canRecreate
    ) {}

    /**
     * What to do.
     *
     * @param markCleared call {@code LandmarkRegistry.markCleared} (posts {@code landmark.cleared} once)
     * @param removeMarkers remove every standing roster marker that is loaded (the rest when they load)
     * @param recreate put back every removed marker, start a new cycle and set the landmark wild
     * @param backToWild a refill under {@code Always}: start a new cycle (keeping the new guardians) and set it wild
     */
    public record Decision(boolean markCleared, boolean removeMarkers, boolean recreate, boolean backToWild) {
        static final Decision NOTHING = new Decision(false, false, false, false);
    }

    /** Decides, and updates the roster's own refill timer fields. */
    @Nonnull
    public static Decision decide(@Nonnull LandmarkRoster roster, @Nonnull Facts f) {
        switch (f.state()) {
            case WILD -> {
                roster.setClearedSeenAt(null);
                roster.setLastInsideAt(null);
                return f.complete() && roster.allClear() ? new Decision(true, false, false, false) : Decision.NOTHING;
            }
            case CLAIMED, ABANDONED -> {
                // Claimed outposts never refill and are never attacked, whatever the setting (design 7.3).
                return new Decision(false, !roster.standingSlots().isEmpty(), false, false);
            }
            case CLEARED -> {
                if (roster.clearedSeenAt() == null && f.nowGameSeconds() != null) {
                    roster.setClearedSeenAt(f.nowGameSeconds());
                }
                return switch (f.policy()) {
                    case NEVER -> new Decision(false, !roster.standingSlots().isEmpty(), false, false);
                    case ALWAYS -> roster.refillSeen() ? new Decision(false, false, false, true) : Decision.NOTHING;
                    case AFTER_GAME_DAYS -> afterGameDays(roster, f);
                };
            }
            default -> {
                return Decision.NOTHING;
            }
        }
    }

    @Nonnull
    private static Decision afterGameDays(@Nonnull LandmarkRoster roster, @Nonnull Facts f) {
        boolean remove = !roster.standingSlots().isEmpty();
        Long now = f.nowGameSeconds();
        if (now == null) {
            return new Decision(false, remove, false, false);
        }
        if (f.playerInside()) {
            // Entering before the timer runs out restarts it (design 7.3).
            roster.setLastInsideAt(now);
            return new Decision(false, remove, false, false);
        }
        Long due = respawnDueAt(roster, f.clearedAt(), f.respawnDays());
        boolean recreate = due != null && now >= due && !roster.removedSlots().isEmpty() && f.canRecreate();
        return new Decision(false, remove && !recreate, recreate, false);
    }

    /** Game seconds at which an {@code AfterGameDays} landmark may refill, or null when unknown. */
    @Nullable
    public static Long respawnDueAt(@Nonnull LandmarkRoster roster, @Nullable Long clearedAt, int days) {
        Long base = clearedAt != null ? clearedAt : roster.clearedSeenAt();
        if (base == null) {
            return null;
        }
        Long inside = roster.lastInsideAt();
        if (inside != null && inside > base) {
            base = inside;
        }
        return base + Math.max(1, days) * SECONDS_PER_GAME_DAY;
    }
}
