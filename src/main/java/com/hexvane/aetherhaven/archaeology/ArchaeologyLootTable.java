package com.hexvane.aetherhaven.archaeology;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * One loot file under Server/Aetherhaven/Archaeology, read by Gson. A pack may ship its own file: a tier with an id
 * that already exists adds its entries to that tier.
 */
public final class ArchaeologyLootTable {
    /** One thing a dig can give. */
    public static final class Entry {
        private String itemId;
        private int weight;
        private int min;
        private int max;

        public Entry() {}

        public Entry(@Nonnull String itemId, int weight, int min, int max) {
            this.itemId = itemId;
            this.weight = weight;
            this.min = min;
            this.max = max;
        }

        @Nonnull
        public String itemId() {
            return itemId == null ? "" : itemId.trim();
        }

        public int weight() {
            return Math.max(0, weight);
        }

        public int min() {
            return Math.max(1, min);
        }

        public int max() {
            return Math.max(min(), max);
        }

        public boolean valid() {
            return !itemId().isEmpty() && weight() > 0;
        }
    }

    /** A group of finds that share a rarity. */
    public static final class Tier {
        private String id;
        private String rarity;
        private int weight;
        private boolean relic;
        private List<Entry> entries;

        public Tier() {}

        public Tier(@Nonnull String id, @Nonnull String rarity, int weight, boolean relic, @Nonnull List<Entry> entries) {
            this.id = id;
            this.rarity = rarity;
            this.weight = weight;
            this.relic = relic;
            this.entries = new ArrayList<>(entries);
        }

        @Nonnull
        public String id() {
            return id == null ? "" : id.trim();
        }

        /** The rarity name sent with the unearthed event: Common, Uncommon or Rare. */
        @Nonnull
        public String rarity() {
            return rarity == null || rarity.isBlank() ? id() : rarity.trim();
        }

        public int weight() {
            return Math.max(0, weight);
        }

        /** True for the tier the pity rule falls back on. */
        public boolean relic() {
            return relic;
        }

        @Nonnull
        public List<Entry> entries() {
            if (entries == null) {
                entries = new ArrayList<>();
            }
            return entries;
        }

        public boolean valid() {
            return !id().isEmpty();
        }
    }

    private String id;
    private int pityDigs;
    private List<Tier> tiers;
    private List<Entry> failedDig;

    public ArchaeologyLootTable() {}

    @Nonnull
    public String id() {
        return id == null ? "" : id.trim();
    }

    /** A relic is certain on this dig at the latest. Zero leaves the rule to another file. */
    public int pityDigs() {
        return Math.max(0, pityDigs);
    }

    @Nonnull
    public List<Tier> tiers() {
        if (tiers == null) {
            tiers = new ArrayList<>();
        }
        return tiers;
    }

    /** What a pit gives instead of its find when the player runs out of Patience: plain earth and stone. */
    @Nonnull
    public List<Entry> failedDig() {
        if (failedDig == null) {
            failedDig = new ArrayList<>();
        }
        return failedDig;
    }

    public boolean valid() {
        return !id().isEmpty();
    }
}
