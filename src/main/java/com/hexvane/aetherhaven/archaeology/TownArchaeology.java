package com.hexvane.aetherhaven.archaeology;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a town remembers about Archaeology. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 */
public final class TownArchaeology {
    /** One dig spot standing in the world. Game days are negative in year 1, so the day is never used as "unset". */
    public static final class DigSpot {
        private int x;
        private int y;
        private int z;
        private long spawnDay;
        /**
         * The find already rolled for this spot when it could not be handed over (full pack), or null. Kept so that
         * trying again gives the same find instead of a fresh roll.
         */
        @Nullable
        private String heldItemId;
        @Nullable
        private Integer heldCount;
        @Nullable
        private String heldTierId;
        @Nullable
        private String heldRarity;
        @Nullable
        private Boolean heldRelic;

        public DigSpot() {}

        /** The find held back for this spot, or null when none was rolled yet. */
        @Nullable
        public ArchaeologyLootPolicy.Drop heldDrop() {
            if (heldItemId == null || heldItemId.isBlank()) {
                return null;
            }
            int count = heldCount == null ? 1 : Math.max(1, heldCount);
            String tier = heldTierId == null ? "" : heldTierId;
            String rarity = heldRarity == null ? tier : heldRarity;
            return new ArchaeologyLootPolicy.Drop(heldItemId, count, tier, rarity, Boolean.TRUE.equals(heldRelic));
        }

        public void holdDrop(@Nullable ArchaeologyLootPolicy.Drop drop) {
            heldItemId = drop == null ? null : drop.itemId();
            heldCount = drop == null ? null : drop.count();
            heldTierId = drop == null ? null : drop.tierId();
            heldRarity = drop == null ? null : drop.rarity();
            heldRelic = drop == null ? null : drop.relic();
        }

        public DigSpot(int x, int y, int z, long spawnDay) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.spawnDay = spawnDay;
        }

        public int getX() {
            return x;
        }

        public int getY() {
            return y;
        }

        public int getZ() {
            return z;
        }

        public long getSpawnDay() {
            return spawnDay;
        }

        public boolean isAt(int blockX, int blockY, int blockZ) {
            return x == blockX && y == blockY && z == blockZ;
        }
    }

    private List<DigSpot> spots;
    /** The dawn-aligned game day that last got its morning spots, or null when no morning has been seen yet. */
    private Long lastSpawnDay;
    /** Spots of the current morning that still wait for a loaded place. */
    private int pendingSpots;
    /** Digs in a row without a relic, by player id. */
    private Map<String, Integer> digsSinceRelicByPlayer;
    private int totalDigs;
    private int relicsFound;
    /**
     * A find that went back into the ground when its pit filled in before it was lifted, by player id. The next mound
     * that player stakes holds that same find, in the condition it had reached, so nothing rolled is ever lost and
     * nothing comes out without a dig.
     */
    private Map<String, List<ReturnedFind>> returnedFinds;
    /** Players the Curator has taught to dig and given their first brush and sounding rod, by player id. */
    private List<String> taughtPlayers;

    public TownArchaeology() {}

    /** A find waiting in the ground for its finder's next dig. Plain fields for Gson. */
    public static final class ReturnedFind {
        @Nullable
        public String itemId;
        public int count;
        @Nullable
        public String tierId;
        @Nullable
        public String rarity;
        public boolean relic;
        public int condition;

        public ReturnedFind() {}

        public ReturnedFind(@Nonnull ArchaeologyLootPolicy.Drop drop, int condition) {
            this.itemId = drop.itemId();
            this.count = drop.count();
            this.tierId = drop.tierId();
            this.rarity = drop.rarity();
            this.relic = drop.relic();
            this.condition = condition;
        }

        @Nullable
        public ArchaeologyLootPolicy.Drop drop() {
            if (itemId == null || itemId.isBlank()) {
                return null;
            }
            String tier = tierId == null ? "" : tierId;
            return new ArchaeologyLootPolicy.Drop(itemId, Math.max(1, count), tier, rarity == null ? tier : rarity, relic);
        }
    }

    /** Puts a find back in the ground for this player's next dig. */
    public void returnFind(@Nonnull UUID player, @Nonnull ReturnedFind find) {
        if (returnedFinds == null) {
            returnedFinds = new HashMap<>();
        }
        returnedFinds.computeIfAbsent(player.toString(), k -> new ArrayList<>()).add(find);
    }

    /** Takes the find waiting for this player's next dig, or null. */
    @Nullable
    public ReturnedFind takeReturnedFind(@Nonnull UUID player) {
        List<ReturnedFind> list = returnedFinds == null ? null : returnedFinds.get(player.toString());
        if (list == null || list.isEmpty()) {
            return null;
        }
        ReturnedFind first = list.remove(0);
        if (list.isEmpty()) {
            returnedFinds.remove(player.toString());
        }
        return first;
    }

    @Nullable
    public ReturnedFind peekReturnedFind(@Nonnull UUID player) {
        List<ReturnedFind> list = returnedFinds == null ? null : returnedFinds.get(player.toString());
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    @Nonnull
    public List<DigSpot> getSpots() {
        if (spots == null) {
            spots = new ArrayList<>();
        }
        return spots;
    }

    @Nullable
    public DigSpot findSpot(int x, int y, int z) {
        for (DigSpot spot : getSpots()) {
            if (spot != null && spot.isAt(x, y, z)) {
                return spot;
            }
        }
        return null;
    }

    public void addSpot(@Nonnull DigSpot spot) {
        getSpots().add(spot);
    }

    public boolean removeSpot(int x, int y, int z) {
        return getSpots().removeIf(spot -> spot == null || spot.isAt(x, y, z));
    }

    @Nullable
    public Long getLastSpawnDay() {
        return lastSpawnDay;
    }

    public void setLastSpawnDay(@Nullable Long lastSpawnDay) {
        this.lastSpawnDay = lastSpawnDay;
    }

    public int getPendingSpots() {
        return Math.max(0, pendingSpots);
    }

    public void setPendingSpots(int pendingSpots) {
        this.pendingSpots = Math.max(0, pendingSpots);
    }

    public int getDigsSinceRelic(@Nonnull UUID player) {
        if (digsSinceRelicByPlayer == null) {
            return 0;
        }
        Integer value = digsSinceRelicByPlayer.get(player.toString());
        return value == null ? 0 : Math.max(0, value);
    }

    public void setDigsSinceRelic(@Nonnull UUID player, int digs) {
        if (digsSinceRelicByPlayer == null) {
            digsSinceRelicByPlayer = new HashMap<>();
        }
        if (digs <= 0) {
            digsSinceRelicByPlayer.remove(player.toString());
        } else {
            digsSinceRelicByPlayer.put(player.toString(), digs);
        }
    }

    public int getTotalDigs() {
        return Math.max(0, totalDigs);
    }

    public int getRelicsFound() {
        return Math.max(0, relicsFound);
    }

    /** Counts one finished dig. Returns true when it was this town's first relic. */
    public boolean recordDig(@Nonnull UUID player, boolean relic) {
        return recordDig(player, relic, false);
    }

    /**
     * Counts one finished dig. {@code pityAlreadyCounted} is true when the find was rolled earlier and held on the spot,
     * since the roll already moved the roller's wait. Returns true when it was this town's first relic.
     */
    public boolean recordDig(@Nonnull UUID player, boolean relic, boolean pityAlreadyCounted) {
        totalDigs = getTotalDigs() + 1;
        if (!pityAlreadyCounted) {
            countPity(player, relic);
        }
        if (!relic) {
            return false;
        }
        relicsFound = getRelicsFound() + 1;
        return relicsFound == 1;
    }

    /** True when the Curator has already taught this player and handed over their first tools. */
    public boolean wasTaught(@Nonnull UUID player) {
        return taughtPlayers != null && taughtPlayers.contains(player.toString());
    }

    public void markTaught(@Nonnull UUID player) {
        if (taughtPlayers == null) {
            taughtPlayers = new ArrayList<>();
        }
        if (!taughtPlayers.contains(player.toString())) {
            taughtPlayers.add(player.toString());
        }
    }

    /** Moves one player's wait for a relic: back to zero on a relic, one further on anything else. */
    public void countPity(@Nonnull UUID player, boolean relic) {
        setDigsSinceRelic(player, relic ? 0 : getDigsSinceRelic(player) + 1);
    }

    /**
     * A dig failed and its find crumbled. It counts as a dig without a relic. If the find was a relic, the wait the
     * player had before staking it comes back (plus this dig), so a relic that was due is still due next time.
     */
    public void loseFind(@Nonnull UUID player, boolean relic, int pityBefore) {
        totalDigs = getTotalDigs() + 1;
        if (relic) {
            setDigsSinceRelic(player, Math.max(getDigsSinceRelic(player), Math.max(0, pityBefore) + 1));
        }
    }
}
