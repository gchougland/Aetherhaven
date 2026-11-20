package com.hexvane.aetherhaven.museum;

/**
 * The four server settings of Museum 2 (DESIGN 4.1, 4.4, 4.6), read through this class and nowhere else.
 * OWNER: the coordinator; frozen with the B0 seams. B0 returns the design's defaults: the plugin's config file
 * ({@code AetherhavenPluginConfig}) is shared with the whole mod and is not edited by a museum role; wiring these
 * four to it is one coordinator change inside this class, and no caller changes.
 */
public final class MuseumSettings {
    /** {@code museum.posedFixtures}: off switches every {@code posed} kind to its fallbackShow and fallbackSeats. */
    public static final String POSED_FIXTURES = "museum.posedFixtures";
    /** {@code museum.interiorEnabled}: the kill switch. Off: the Door answers that the galleries are closed for works. */
    public static final String INTERIOR_ENABLED = "museum.interiorEnabled";
    /** {@code museum.maxRooms}: rooms past this soft cap are left out of the plan with a log line. */
    public static final String MAX_ROOMS = "museum.maxRooms";
    /** {@code museum.maxLiveCreatures}: past this, a living exhibit is shown as a specimen or as its item. */
    public static final String MAX_LIVE_CREATURES = "museum.maxLiveCreatures";

    private MuseumSettings() {}

    public static boolean posedFixtures() {
        return true;
    }

    public static boolean interiorEnabled() {
        return true;
    }

    public static int maxRooms() {
        return 30;
    }

    public static int maxLiveCreatures() {
        return 48;
    }

    /**
     * {@code museum.wantedBountyGold} (m2-fix-give, decision D5): gold coins paid once for placing the week's Wanted
     * piece. Change the number here; 0 pays no coins.
     */
    public static final String WANTED_BOUNTY_GOLD = "museum.wantedBountyGold";
    /**
     * {@code museum.wantedBountyFriendship} (decision D5): the Curator's friendship paid once for the Wanted piece.
     * -1 (the default) means "the friendship of that wing's first reward step"; any other number is used as it is.
     */
    public static final String WANTED_BOUNTY_FRIENDSHIP = "museum.wantedBountyFriendship";
    static final int DEFAULT_WANTED_BOUNTY_GOLD = 10;
    static final int DEFAULT_WANTED_BOUNTY_FRIENDSHIP = -1;

    public static int wantedBountyGold() {
        return Math.max(0, DEFAULT_WANTED_BOUNTY_GOLD);
    }

    /** The Wanted bounty's friendship for a piece of this wing (see {@link #WANTED_BOUNTY_FRIENDSHIP}). */
    public static int wantedBountyFriendship(@javax.annotation.Nonnull MuseumWing wing) {
        int set = DEFAULT_WANTED_BOUNTY_FRIENDSHIP;
        if (set >= 0) {
            return set;
        }
        MuseumWing.Reward first = null;
        for (MuseumWing.Reward reward : wing.rewards()) {
            if (first == null || reward.paidStep() < first.paidStep()) {
                first = reward;
            }
        }
        return first == null ? 0 : Math.max(0, first.curatorReputation());
    }
}
