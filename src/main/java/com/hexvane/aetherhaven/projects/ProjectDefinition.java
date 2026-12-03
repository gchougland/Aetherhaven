package com.hexvane.aetherhaven.projects;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One town project as read from {@code Server/Aetherhaven/Projects/*.json} by Gson. */
public final class ProjectDefinition {
    /** What a finished project gives the town. */
    public enum PerkType { FOOD, TITHE, PRODUCTION, REPUTATION }

    /** One thing the project needs: an item by id or any item of a resource type. */
    public static final class Requirement {
        public String itemId;
        public String resourceTypeId;
        /** Item shown for a resource type row. */
        public String iconItemId;
        /** Name shown for a resource type row, such as "Any logs". Item rows use the item's own name. */
        public String labelLangKey;
        public int count;

        public Requirement() {}

        public Requirement(String itemId, String resourceTypeId, String iconItemId, int count) {
            this.itemId = itemId;
            this.resourceTypeId = resourceTypeId;
            this.iconItemId = iconItemId;
            this.count = count;
        }

        /** The key progress is stored under: {@code item:Id} or {@code type:Id}. */
        @Nonnull
        public String key() {
            return isResourceType() ? "type:" + resourceTypeId.trim() : "item:" + (itemId == null ? "" : itemId.trim());
        }

        public boolean isResourceType() {
            return resourceTypeId != null && !resourceTypeId.isBlank();
        }

        @Nonnull
        public String icon() {
            if (isResourceType()) return iconItemId == null ? "" : iconItemId;
            return itemId == null ? "" : itemId;
        }
    }

    public static final class Perk {
        public String type;
        public int amount;

        public Perk() {}

        public Perk(String type, int amount) {
            this.type = type;
            this.amount = amount;
        }

        @Nullable
        public PerkType parsed() {
            if (type == null) return null;
            try {
                return PerkType.valueOf(type.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException unknown) {
                return null;
            }
        }
    }

    public String id;
    public int order;
    public String nameLangKey;
    public String descriptionLangKey;
    public String perkLangKey;
    public String iconItemId;
    /**
     * Optional painted card picture, a Common asset path such as {@code Icons/ItemsGenerated/Aetherhaven_Project_Old_Well.png}.
     * When set, the projects page shows it instead of {@link #iconItemId}'s item icon; the item stays as the fallback.
     */
    public String iconTexture;
    public int minimumTownLevel = 1;
    public List<Requirement> requirements;
    /** Gold coins the project needs, contributed from a player's pack. */
    public int goldCoins;
    public Perk perk;
    /** Gold coins every contributor is thanked with. */
    public int giftGoldCoins = 10;

    public ProjectDefinition() {}

    @Nonnull
    public List<Requirement> requirements() {
        if (requirements == null) requirements = new ArrayList<>();
        return requirements;
    }

    /** The painted card picture to show, or null to fall back to the item icon. */
    @Nullable
    public String cardTexture() {
        return iconTexture == null || iconTexture.isBlank() ? null : iconTexture.trim();
    }

    /** Key of the gold row in a project's progress. */
    public static final String GOLD_KEY = "gold";

    /** Every row's key with what it needs, gold last. */
    @Nonnull
    public java.util.LinkedHashMap<String, Integer> needs() {
        var out = new java.util.LinkedHashMap<String, Integer>();
        for (Requirement r : requirements()) out.merge(r.key(), Math.max(0, r.count), Integer::sum);
        if (goldCoins > 0) out.put(GOLD_KEY, goldCoins);
        return out;
    }

    /** Why this definition cannot be used, or null when it is fine. */
    @Nullable
    public String problem() {
        if (perk == null || perk.parsed() == null) return "unknown perk";
        if (perk.amount <= 0) return "perk amount must be positive";
        return rowsProblem();
    }

    /** Like {@link #problem()} without the perk, for definitions whose perk lives elsewhere (Community Center bundles). */
    @Nullable
    public String rowsProblem() {
        if (id == null || id.isBlank()) return "no id";
        if (id.indexOf('|') >= 0) return "id must not contain |";
        if (nameLangKey == null || nameLangKey.isBlank()) return "no nameLangKey";
        if (requirements().isEmpty() && goldCoins <= 0) return "needs nothing";
        if (goldCoins < 0 || goldCoins % 5 != 0) return "gold must be a multiple of five";
        if (giftGoldCoins < 0 || giftGoldCoins % 5 != 0) return "gift must be a multiple of five";
        for (Requirement r : requirements()) {
            boolean item = r.itemId != null && !r.itemId.isBlank();
            if (item == r.isResourceType()) return "a requirement needs exactly one of itemId and resourceTypeId";
            if (r.count <= 0 || r.count % 5 != 0) return "requirement counts must be positive multiples of five";
        }
        return null;
    }
}
