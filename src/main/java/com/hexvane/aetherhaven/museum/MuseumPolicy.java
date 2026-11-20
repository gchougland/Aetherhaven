package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The Museum's rules, with no game engine in them: a town shows one of each exhibit, a donation needs the item in
 * hand, and every reward step is paid once.
 */
public final class MuseumPolicy {
    private MuseumPolicy() {}

    /** Why a donation is refused. {@link #NONE} means it may go ahead. */
    public enum Refusal {
        NONE,
        /** The wing does not ask for this item. */
        NOT_AN_EXHIBIT,
        /** The town already shows one. */
        ALREADY_SHOWN,
        /** The player does not carry one. */
        NOT_HELD
    }

    public static boolean shown(@Nullable TownMuseum museum, @Nonnull MuseumWing wing, @Nonnull String itemId) {
        return museum != null && museum.donation(wing.id(), itemId) != null;
    }

    @Nonnull
    public static Refusal check(@Nullable TownMuseum museum, @Nonnull MuseumWing wing, @Nonnull String itemId, int held) {
        if (!wing.has(itemId)) {
            return Refusal.NOT_AN_EXHIBIT;
        }
        if (shown(museum, wing, itemId)) {
            return Refusal.ALREADY_SHOWN;
        }
        return held < 1 ? Refusal.NOT_HELD : Refusal.NONE;
    }

    /** How many of the wing's exhibits are on show. Records of items the wing no longer lists do not count. */
    public static int donatedCount(@Nullable TownMuseum museum, @Nonnull MuseumWing wing) {
        if (museum == null) {
            return 0;
        }
        int count = 0;
        for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
            if (museum.donation(wing.id(), exhibit.itemId()) != null) {
                count++;
            }
        }
        return count;
    }

    public static boolean complete(@Nullable TownMuseum museum, @Nonnull MuseumWing wing) {
        return !wing.exhibits().isEmpty() && donatedCount(museum, wing) >= wing.exhibits().size();
    }

    /** From 0 to 1. */
    public static float progress(@Nullable TownMuseum museum, @Nonnull MuseumWing wing) {
        int total = wing.exhibits().size();
        return total == 0 ? 0f : Math.min(1f, donatedCount(museum, wing) / (float) total);
    }

    /**
     * The count a reward step really needs. A step that asks for more exhibits than the wing can show here (some
     * items are missing on this server) is reached when the wing is full.
     */
    public static int neededFor(@Nonnull MuseumWing wing, @Nonnull MuseumWing.Reward reward) {
        return Math.min(reward.atCount(), wing.exhibits().size());
    }

    /** Reward steps reached and not paid yet, smallest first. */
    @Nonnull
    public static List<MuseumWing.Reward> dueRewards(@Nullable TownMuseum museum, @Nonnull MuseumWing wing) {
        List<MuseumWing.Reward> due = new ArrayList<>();
        int donated = donatedCount(museum, wing);
        TownMuseum.WingState state = museum == null ? null : museum.peekWing(wing.id());
        int total = wing.exhibits().size();
        for (MuseumWing.Reward reward : wing.rewards()) {
            // A step is marked and checked only by its paidStep (its atCount, or minus the per-mille of its
            // atFraction) and reached only by due(): old steps keep their numbers, fraction steps need no migration.
            boolean paid = state != null && state.paid(reward.paidStep());
            // A full wing has reached every step, also one that asks for more than this server can show.
            boolean reached = reward.due(donated, total) || (total > 0 && donated >= total);
            if (!paid && reached) {
                due.add(reward);
            }
        }
        return due;
    }

    /** Puts the exhibit on show. False when the rules refuse it, and then nothing changes. */
    public static boolean record(
        @Nonnull TownMuseum museum,
        @Nonnull MuseumWing wing,
        @Nonnull String itemId,
        @Nullable String donor,
        @Nullable String donorUuid,
        @Nullable Long day
    ) {
        return record(museum, wing, itemId, donor, donorUuid, day, null);
    }

    /**
     * The same, with the given stack as {@code MuseumStacks.encode} wrote it (DESIGN 4.4, 5.4): what take-back hands
     * out again. Null means "given for good".
     */
    public static boolean record(
        @Nonnull TownMuseum museum,
        @Nonnull MuseumWing wing,
        @Nonnull String itemId,
        @Nullable String donor,
        @Nullable String donorUuid,
        @Nullable Long day,
        @Nullable String stack
    ) {
        if (check(museum, wing, itemId, 1) != Refusal.NONE) {
            return false;
        }
        museum.wing(wing.id()).donated().put(itemId, new TownMuseum.Donation(donor, donorUuid, day, stack));
        return true;
    }

    /** The exhibits a player could donate right now: missing from the wing and carried. */
    @Nonnull
    public static List<MuseumWing.Exhibit> donatable(
        @Nullable TownMuseum museum, @Nonnull MuseumWing wing, @Nonnull ToIntFunction<String> held
    ) {
        List<MuseumWing.Exhibit> out = new ArrayList<>();
        for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
            if (!shown(museum, wing, exhibit.itemId()) && held.applyAsInt(exhibit.itemId()) > 0) {
                out.add(exhibit);
            }
        }
        return out;
    }

    /** Exhibits on show across every wing. */
    public static int donatedTotal(@Nullable TownMuseum museum, @Nonnull List<MuseumWing> wings) {
        int total = 0;
        for (MuseumWing wing : wings) {
            total += donatedCount(museum, wing);
        }
        return total;
    }
}
