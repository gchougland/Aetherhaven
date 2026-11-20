package com.hexvane.aetherhaven.trophies;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a town remembers about Festival Trophies. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 *
 * <p>Three things are kept: who has attended the festival that is running now, which trophies each player has already
 * earned (by festival and game year), and trophies that are earned but not yet in a pack.
 */
public final class TownTrophies {
    /** The festival the trophy listener last saw running in this town, or null when none was. */
    @Nullable
    private String runningFestivalId;
    /** The game year of that festival. Null together with {@link #runningFestivalId}. */
    @Nullable
    private Long runningYear;
    /** Player UUIDs (as text) of members seen inside the territory while that festival ran. */
    @Nullable
    private List<String> attendees;
    /** Player UUID (as text) to the awards that player already has, each written {@code festivalId@year}. */
    @Nullable
    private Map<String, List<String>> awards;
    /** Trophies earned and not handed over yet (the player was away, or the pack was full). */
    @Nullable
    private List<Waiting> waiting;

    public TownTrophies() {}

    /** One trophy that is owed to a player. */
    public static final class Waiting {
        @Nullable
        private String playerUuid;
        @Nullable
        private String festivalId;
        @Nullable
        private String itemId;
        @Nullable
        private Long year;

        public Waiting() {}

        public Waiting(@Nonnull String playerUuid, @Nonnull String festivalId, @Nonnull String itemId, long year) {
            this.playerUuid = playerUuid;
            this.festivalId = festivalId;
            this.itemId = itemId;
            this.year = year;
        }

        @Nonnull
        public String getPlayerUuid() {
            return playerUuid == null ? "" : playerUuid;
        }

        @Nonnull
        public String getFestivalId() {
            return festivalId == null ? "" : festivalId;
        }

        @Nonnull
        public String getItemId() {
            return itemId == null ? "" : itemId;
        }

        public long getYear() {
            return year == null ? 1L : year;
        }
    }

    @Nullable
    public String getRunningFestivalId() {
        return runningFestivalId == null || runningFestivalId.isBlank() ? null : runningFestivalId;
    }

    public long getRunningYear() {
        return runningYear == null ? 1L : runningYear;
    }

    void setRunning(@Nullable String festivalId, long year) {
        if (festivalId == null) {
            runningFestivalId = null;
            runningYear = null;
            attendees = null;
        } else {
            runningFestivalId = festivalId;
            runningYear = year;
        }
    }

    @Nonnull
    public List<String> getAttendees() {
        return attendees == null ? List.of() : List.copyOf(attendees);
    }

    /** Returns true when the player was not on the list yet. */
    boolean addAttendee(@Nonnull String playerUuid) {
        if (attendees == null) {
            attendees = new ArrayList<>();
        }
        if (attendees.contains(playerUuid)) {
            return false;
        }
        attendees.add(playerUuid);
        return true;
    }

    public boolean hasAward(@Nonnull String playerUuid, @Nonnull String festivalId, long year) {
        List<String> list = awards == null ? null : awards.get(playerUuid);
        return list != null && list.contains(awardKey(festivalId, year));
    }

    void recordAward(@Nonnull String playerUuid, @Nonnull String festivalId, long year) {
        if (awards == null) {
            awards = new LinkedHashMap<>();
        }
        List<String> list = awards.computeIfAbsent(playerUuid, ignored -> new ArrayList<>());
        String key = awardKey(festivalId, year);
        if (!list.contains(key)) {
            list.add(key);
        }
    }

    /** How many trophies this player has earned in this town, over every year. */
    public int countAwards(@Nonnull String playerUuid) {
        List<String> list = awards == null ? null : awards.get(playerUuid);
        return list == null ? 0 : list.size();
    }

    @Nonnull
    public List<Waiting> getWaiting() {
        if (waiting == null) {
            return List.of();
        }
        List<Waiting> out = new ArrayList<>(waiting.size());
        for (Waiting w : waiting) {
            if (w != null) {
                out.add(w);
            }
        }
        return out;
    }

    public boolean hasWaiting(@Nonnull String playerUuid) {
        if (waiting == null) {
            return false;
        }
        for (Waiting w : waiting) {
            if (w != null && playerUuid.equals(w.getPlayerUuid())) {
                return true;
            }
        }
        return false;
    }

    void addWaiting(@Nonnull Waiting entry) {
        if (waiting == null) {
            waiting = new ArrayList<>();
        }
        waiting.add(entry);
    }

    void removeWaiting(@Nonnull Waiting entry) {
        if (waiting != null) {
            waiting.remove(entry);
            if (waiting.isEmpty()) {
                waiting = null;
            }
        }
    }

    @Nonnull
    private static String awardKey(@Nonnull String festivalId, long year) {
        return festivalId + "@" + year;
    }
}
