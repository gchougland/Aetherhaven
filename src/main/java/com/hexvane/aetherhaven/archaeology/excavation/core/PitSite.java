package com.hexvane.aetherhaven.archaeology.excavation.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One open pit, saved whole: where it is, the board as it stands, the find rolled for it, and the original block of
 * every cell it replaced. The originals are written before a single block of the pit is, so the ground can always be
 * put back, after a restart or when its chunk comes back into memory. Plain fields for Gson.
 */
public final class PitSite {
    /** One cell as it was before the pit. */
    public static final class Original {
        public int x;
        public int y;
        public int z;
        @Nullable
        public String key;
        public int rotation;

        public Original() {}

        public Original(int x, int y, int z, @Nonnull String key, int rotation) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.key = key;
            this.rotation = rotation;
        }
    }

    @Nullable
    private String id;
    @Nullable
    private String townId;
    @Nullable
    private String owner;
    private int x0;
    private int z0;
    private int topY;
    /** Game minute (since the game epoch) the pit was staked. */
    private long openedMinute;
    @Nullable
    private Board board;
    @Nullable
    private List<Original> originals;
    @Nullable
    private String findItemId;
    private int findCount;
    @Nullable
    private String findTier;
    @Nullable
    private String findRarity;
    private boolean findRelic;
    /** The staker's wait for a relic before this pit's roll moved it; put back if the find is never dug up. */
    private int pityBefore;
    /** True once the find has been lifted; the pit then only waits to be filled in. */
    private boolean lifted;
    /** True for a pit staked on the Curator's practice mound: its find is a stand-in and nothing is ever given. */
    private boolean practice;

    public PitSite() {}

    public PitSite(
        @Nonnull UUID townId, @Nonnull UUID owner, @Nonnull PitLayout layout, long openedMinute, @Nonnull Board board,
        @Nonnull List<Original> originals
    ) {
        this.id = UUID.randomUUID().toString();
        this.townId = townId.toString();
        this.owner = owner.toString();
        this.x0 = layout.x0();
        this.z0 = layout.z0();
        this.topY = layout.topY();
        this.openedMinute = openedMinute;
        this.board = board;
        this.originals = new ArrayList<>(originals);
    }

    @Nonnull
    public String id() {
        return id == null ? "" : id;
    }

    @Nullable
    public UUID townId() {
        return parse(townId);
    }

    @Nullable
    public UUID owner() {
        return parse(owner);
    }

    @Nonnull
    public PitLayout layout() {
        return new PitLayout(x0, z0, topY);
    }

    public long openedMinute() {
        return openedMinute;
    }

    @Nonnull
    public Board board() {
        if (board == null) {
            throw new IllegalStateException("pit " + id + " has no board");
        }
        return board;
    }

    public boolean hasBoard() {
        return board != null;
    }

    @Nonnull
    public List<Original> originals() {
        return originals == null ? List.of() : originals;
    }

    public void setFind(@Nonnull String itemId, int count, @Nonnull String tier, @Nonnull String rarity, boolean relic, int pityBefore) {
        this.findItemId = itemId;
        this.findCount = Math.max(1, count);
        this.findTier = tier;
        this.findRarity = rarity;
        this.findRelic = relic;
        this.pityBefore = Math.max(0, pityBefore);
    }

    @Nullable
    public String findItemId() {
        return findItemId;
    }

    public int findCount() {
        return Math.max(1, findCount);
    }

    @Nonnull
    public String findTier() {
        return findTier == null ? "" : findTier;
    }

    @Nonnull
    public String findRarity() {
        return findRarity == null ? findTier() : findRarity;
    }

    public boolean findRelic() {
        return findRelic;
    }

    public int pityBefore() {
        return pityBefore;
    }

    public boolean lifted() {
        return lifted;
    }

    public boolean practice() {
        return practice;
    }

    public void markPractice() {
        practice = true;
    }

    public void markLifted() {
        lifted = true;
        if (board != null) {
            board.markLifted();
        }
    }

    /** True when the pit has stood its full time and should be filled in. */
    public boolean expired(long nowMinute, long lifetimeMinutes) {
        return nowMinute - openedMinute >= lifetimeMinutes || nowMinute < openedMinute - lifetimeMinutes;
    }

    @Nullable
    private static UUID parse(@Nullable String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
