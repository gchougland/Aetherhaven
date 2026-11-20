package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One wing of the Museum, read from {@code Server/Aetherhaven/Museum/Wings/<id>.json}. Any pack may add a wing. Every
 * optional part of the file may be missing: the constructors below turn a missing list into an empty one.
 */
public record MuseumWing(
    String id,
    int order,
    String nameLangKey,
    String descriptionLangKey,
    String iconItemId,
    List<Exhibit> exhibits,
    List<Reward> rewards
) {
    /** One thing the wing wants on show. The hint is shown while the exhibit is still missing. */
    public record Exhibit(String itemId, @Nullable String hintLangKey) {
        public Exhibit {
            itemId = itemId == null ? "" : itemId.trim();
            hintLangKey = hintLangKey == null || hintLangKey.isBlank() ? null : hintLangKey.trim();
        }
    }

    public record RewardItem(String itemId, int count) {
        public RewardItem {
            itemId = itemId == null ? "" : itemId.trim();
            count = Math.max(1, count);
        }
    }

    /** Paid once to the donor whose gift brings the wing to {@code atCount} exhibits. */
    public record Reward(int atCount, int goldCoins, int curatorReputation, List<RewardItem> items) {
        public Reward {
            goldCoins = Math.max(0, goldCoins);
            curatorReputation = Math.max(0, curatorReputation);
            List<RewardItem> kept = new ArrayList<>();
            if (items != null) {
                for (RewardItem item : items) {
                    if (item != null && !item.itemId().isEmpty()) {
                        kept.add(item);
                    }
                }
            }
            items = List.copyOf(kept);
        }
    }

    public MuseumWing {
        id = id == null ? "" : id.trim();
        nameLangKey = nameLangKey == null ? "" : nameLangKey.trim();
        descriptionLangKey = descriptionLangKey == null ? "" : descriptionLangKey.trim();
        iconItemId = iconItemId == null ? "" : iconItemId.trim();
        Map<String, Exhibit> byItem = new LinkedHashMap<>();
        if (exhibits != null) {
            for (Exhibit exhibit : exhibits) {
                if (exhibit != null && !exhibit.itemId().isEmpty()) {
                    byItem.putIfAbsent(exhibit.itemId(), exhibit);
                }
            }
        }
        exhibits = List.copyOf(byItem.values());
        Map<Integer, Reward> byStep = new LinkedHashMap<>();
        if (rewards != null) {
            for (Reward reward : rewards) {
                if (reward != null && reward.atCount() > 0) {
                    byStep.putIfAbsent(reward.atCount(), reward);
                }
            }
        }
        List<Reward> sorted = new ArrayList<>(byStep.values());
        sorted.sort(java.util.Comparator.comparingInt(Reward::atCount));
        rewards = List.copyOf(sorted);
    }

    public boolean valid() {
        return !id.isEmpty() && !exhibits.isEmpty();
    }

    public boolean has(@Nonnull String itemId) {
        for (Exhibit exhibit : exhibits) {
            if (exhibit.itemId().equals(itemId)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public Exhibit exhibit(@Nonnull String itemId) {
        for (Exhibit exhibit : exhibits) {
            if (exhibit.itemId().equals(itemId)) {
                return exhibit;
            }
        }
        return null;
    }

    /** The same wing showing only the given exhibits. */
    @Nonnull
    MuseumWing withExhibits(@Nonnull List<Exhibit> kept) {
        return new MuseumWing(id, order, nameLangKey, descriptionLangKey, iconItemId, kept, rewards);
    }
}
