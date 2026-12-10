package com.hexvane.aetherhaven.stables.mount;

import com.google.gson.annotations.SerializedName;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One kind of owned mount, read from {@code Server/Aetherhaven/Mounts/*.json}. A player owns at most one mount of each
 * type. Only the horse exists today; another mount is another file with its own role and whistle.
 */
public final class MountType {
    @SerializedName("Id")
    private String id;
    @SerializedName("Role")
    private String role;
    @SerializedName("WhistleItem")
    private String whistleItem;
    @SerializedName("PriceGold")
    private long priceGold;
    @SerializedName("NameKey")
    private String nameKey;
    /** The model asset the role spawns with; every model asset drawing the same model is a design for it. */
    @SerializedName("Appearance")
    private String appearance;
    @SerializedName("Stats")
    private Map<String, StatTrack> stats;
    /** How many of this kind one rider may own at once; missing means {@link #DEFAULT_MAX_OWNED}. */
    @SerializedName("MaxOwned")
    private Integer maxOwned;

    public static final int DEFAULT_MAX_OWNED = 6;

    /** How one stat grows: the gain per level and the price of each training session. */
    public static final class StatTrack {
        @SerializedName("PerLevel")
        private double perLevel;
        @SerializedName("MaxHeightBlocks")
        private double maxHeightBlocks;
        @SerializedName("TrainingGold")
        private List<Long> trainingGold;

        public double perLevel() {
            return perLevel;
        }

        public double maxHeightBlocks() {
            return maxHeightBlocks;
        }

        /** The highest level this stat can be trained to. */
        public int maxLevel() {
            return trainingGold == null ? 0 : trainingGold.size();
        }

        /** Gold for the session that raises the stat from {@code level} to {@code level + 1}, or -1 at the top. */
        public long trainingGold(int level) {
            if (trainingGold == null || level < 0 || level >= trainingGold.size()) {
                return -1L;
            }
            Long gold = trainingGold.get(level);
            return gold == null ? -1L : Math.max(0L, gold);
        }
    }

    public MountType() {}

    /** For tests. */
    public MountType(@Nonnull String id, @Nonnull String role, @Nonnull String whistleItem, long priceGold) {
        this.id = id;
        this.role = role;
        this.whistleItem = whistleItem;
        this.priceGold = priceGold;
        this.stats = new LinkedHashMap<>();
    }

    @Nonnull
    public String id() {
        return id == null ? "" : id.trim();
    }

    @Nonnull
    public String role() {
        return role == null ? "" : role.trim();
    }

    @Nonnull
    public String whistleItem() {
        return whistleItem == null ? "" : whistleItem.trim();
    }

    public long priceGold() {
        return Math.max(0L, priceGold);
    }

    @Nonnull
    public String nameKey() {
        return nameKey == null ? "aetherhaven_stables.mount." + id() : nameKey;
    }

    /** The model asset its designs are found from, or empty when it cannot be designed. */
    @Nonnull
    public String appearance() {
        return appearance == null ? "" : appearance.trim();
    }

    @Nullable
    public StatTrack stat(@Nonnull MountStat stat) {
        return stats == null ? null : stats.get(stat.jsonKey());
    }

    /** How many of this kind one rider may own at once (at least one). */
    public int maxOwned() {
        return maxOwned == null ? DEFAULT_MAX_OWNED : Math.max(1, maxOwned);
    }

    /** True when the file names everything a mount needs. */
    public boolean isComplete() {
        return !id().isEmpty() && !role().isEmpty() && !whistleItem().isEmpty();
    }
}
