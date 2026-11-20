package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The Wanted line (DESIGN 5.3): each in-game week one missing piece the town can reach; placing it that week pays
 * double curator reputation, once per piece for ever ({@code TownMuseum.wantedPaid}).
 * OWNER: m2-extras (Wave 3). Callers: m2-screens (the Ledger shows {@link #wanted}); m2-mounts (MuseumDonations calls
 * {@link #claim} when it pays a placing's curator reputation).
 *
 * <p>The pick, derived and stored nowhere: the week is the town's HOME world day divided by seven (a season of 28 days
 * holds four whole weeks). Every exhibit with a seat in this plan, whose item exists on this server, that is missing
 * (or was placed this very week, so the week's pick does not jump when it is placed) and whose bonus was never spent,
 * draws a number from the town, the week and its own key; its weight ({@code wantedWeight}, 0 meaning 1) scales the
 * draw (weighted sampling by {@code log(u) / w}); the largest wins. Placing other pieces does not reshuffle the pick:
 * only a piece taken back joins the pool again, and a piece taken back has its bonus spent ({@link MuseumTakeBack}).
 */
public final class MuseumWanted {
    /** Days in a Wanted week. */
    public static final int WEEK_DAYS = 7;

    private MuseumWanted() {}

    /** The last game day read on each town's HOME world thread (m2-glue; m2-screens' review). */
    private static final java.util.Map<UUID, Long> HOME_DAY = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Home world thread. The Wanted week is counted in the town's HOME world days, whatever world the reader stands
     * in (the interior has a clock of its own). The open, every reconcile and every placing note the day here.
     */
    public static void noteHomeDay(@Nonnull UUID townId, long homeEpochDay) {
        HOME_DAY.put(townId, homeEpochDay);
    }

    /**
     * Any thread. The day to pass to {@link #wanted} and {@link #claim}: the town's home world day as last noted, or
     * {@code ownDay} when this server run never read it (the reader is then in the home world or nothing was opened).
     */
    public static long homeDay(@Nonnull UUID townId, long ownDay) {
        Long noted = HOME_DAY.get(townId);
        return noted == null ? ownDay : noted;
    }

    /** The week a game day falls in. */
    public static long weekOf(long gameEpochDay) {
        return Math.floorDiv(gameEpochDay, WEEK_DAYS);
    }

    /**
     * The piece wanted this week as a slot key {@code wing:itemId}, or null (nothing left to want, or the week's piece
     * was found already: the Ledger then hides the line until next week).
     */
    @Nullable
    public static String wanted(@Nonnull UUID townId, @Nullable TownMuseum museum, long gameEpochDay) {
        String pick = pick(townId, museum, gameEpochDay);
        if (pick == null) {
            return null;
        }
        int colon = pick.indexOf(':');
        if (museum != null && museum.wantedPaid(pick)) {
            // Found this week already (and perhaps taken back since): its bounty is spent, the line rests till next week.
            return null;
        }
        return museum != null && museum.donation(pick.substring(0, colon), pick.substring(colon + 1)) != null ? null : pick;
    }

    /**
     * The week's pick whether or not it was found: {@code wing:itemId}, or null when the pool is empty. Package-private
     * for the check.
     */
    @Nullable
    static String pick(@Nonnull UUID townId, @Nullable TownMuseum museum, long gameEpochDay) {
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        if (plan.isEmpty()) {
            return null;
        }
        long week = weekOf(gameEpochDay);
        // D5 (m2-fix-give, review): a piece claimed this week IS the week's pick, whatever was taken back or placed
        // since, so a take-back never causes a second pick in the same week.
        String claimedNow = museum == null ? null : museum.wantedClaimedIn(week);
        if (claimedNow != null) {
            return claimedNow;
        }
        String best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                String key = wing.id() + ":" + exhibit.itemId();
                if (plan.seatFor(wing.id(), exhibit.itemId()) == null || Item.getAssetMap().getAsset(exhibit.itemId()) == null) {
                    continue;
                }
                TownMuseum.Donation donation = museum == null ? null : museum.donation(wing.id(), exhibit.itemId());
                boolean placedThisWeek = donation != null && donation.day() != null && weekOf(donation.day()) == week;
                if (donation != null && !placedThisWeek) {
                    continue;
                }
                // Review (hunt3 extras 2, way B): a piece whose bonus is spent (claimed in another week, or taken
                // back) never joins the draw again, also when it is placed again this week: it would steal the pick.
                if (museum != null && museum.wantedPaid(key)) {
                    continue;
                }
                double weight = exhibit.wantedWeight() > 0 ? exhibit.wantedWeight() : 1.0;
                double score = Math.log(unit(townId, week, key)) / weight;
                if (score > bestScore || (score == bestScore && best != null && key.compareTo(best) < 0)) {
                    bestScore = score;
                    best = key;
                }
            }
        }
        return best;
    }

    /** A number in (0, 1) fixed by the town, the week and the key: the same on every server run and every machine. */
    static double unit(@Nonnull UUID townId, long week, @Nonnull String key) {
        long h = townId.getMostSignificantBits() * 0x9E3779B97F4A7C15L ^ townId.getLeastSignificantBits();
        h = mix(h ^ week * 0xC2B2AE3D27D4EB4FL);
        h = mix(h ^ key.hashCode() * 0x165667B19E3779F9L);
        return ((h >>> 11) + 0.5) / (double) (1L << 53);
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * Town thread, under the placing's reservation, after the record was written. True when this placing is this
     * week's wanted piece and its bonus was never paid: the bonus is then marked paid in the record and the caller
     * doubles the curator reputation.
     */
    public static boolean claim(@Nonnull UUID townId, @Nonnull TownMuseum museum, @Nonnull String wingId, @Nonnull String itemId, long gameEpochDay) {
        String key = wingId + ":" + itemId;
        if (museum.wantedPaid(key) || !key.equals(pick(townId, museum, gameEpochDay))) {
            return false;
        }
        if (!museum.markWantedPaid(key)) {
            return false;
        }
        museum.noteWantedClaim(key, weekOf(gameEpochDay));
        return true;
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
