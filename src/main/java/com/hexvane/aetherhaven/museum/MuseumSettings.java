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
}
