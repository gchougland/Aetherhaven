package com.hexvane.aetherhaven.archaeology;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The rules of what a dig gives. No engine types, so the tests need no server. */
public final class ArchaeologyLootPolicy {
    /** Used when no loot file sets the rule. */
    public static final int DEFAULT_PITY_DIGS = 6;

    /** What came out of the ground. */
    public record Drop(@Nonnull String itemId, int count, @Nonnull String tierId, @Nonnull String rarity, boolean relic) {}

    /** What a run of digs by one player gave: finds per tier id, the different relics, and the longest wait for one. */
    public record Spread(
        int digs, @Nonnull Map<String, Integer> byTier, @Nonnull Set<String> relics, int relicFinds, int longestWait
    ) {}

    private ArchaeologyLootPolicy() {}

    /**
     * Plays {@code digs} digs by one player and keeps the pity count the way a town does. {@code longestWait} is the
     * most digs it ever took to see a relic, counting the dig that gave it.
     */
    @Nonnull
    public static Spread simulate(
        @Nonnull List<ArchaeologyLootTable.Tier> tiers,
        @Nonnull Random random,
        int digs,
        int pityDigs,
        @Nonnull Predicate<String> itemExists
    ) {
        Map<String, Integer> byTier = new LinkedHashMap<>();
        Set<String> relics = new TreeSet<>();
        int sinceRelic = 0;
        int relicFinds = 0;
        int longestWait = 0;
        int done = 0;
        for (int i = 0; i < digs; i++) {
            Drop drop = roll(tiers, random, sinceRelic, pityDigs, itemExists);
            if (drop == null) {
                break;
            }
            done++;
            byTier.merge(drop.tierId(), 1, Integer::sum);
            if (drop.relic()) {
                relics.add(drop.itemId());
                relicFinds++;
                longestWait = Math.max(longestWait, sinceRelic + 1);
                sinceRelic = 0;
            } else {
                sinceRelic++;
            }
        }
        return new Spread(done, byTier, relics, relicFinds, Math.max(longestWait, sinceRelic));
    }

    /** True when this dig must give a relic: the player has already made {@code pityDigs - 1} digs without one. */
    public static boolean relicIsDue(int digsSinceRelic, int pityDigs) {
        int pity = pityDigs <= 0 ? DEFAULT_PITY_DIGS : pityDigs;
        return digsSinceRelic >= pity - 1;
    }

    /**
     * Picks one find. Entries whose item the game does not know are left out, so a file may name another feature's
     * item. Returns null only when nothing at all can drop.
     */
    @Nullable
    public static Drop roll(
        @Nonnull List<ArchaeologyLootTable.Tier> tiers,
        @Nonnull Random random,
        int digsSinceRelic,
        int pityDigs,
        @Nonnull Predicate<String> itemExists
    ) {
        List<ArchaeologyLootTable.Tier> usable = new ArrayList<>();
        List<List<ArchaeologyLootTable.Entry>> usableEntries = new ArrayList<>();
        for (ArchaeologyLootTable.Tier tier : tiers) {
            if (tier == null || !tier.valid()) {
                continue;
            }
            List<ArchaeologyLootTable.Entry> entries = new ArrayList<>();
            for (ArchaeologyLootTable.Entry entry : tier.entries()) {
                if (entry != null && entry.valid() && itemExists.test(entry.itemId())) {
                    entries.add(entry);
                }
            }
            if (!entries.isEmpty()) {
                usable.add(tier);
                usableEntries.add(entries);
            }
        }
        if (usable.isEmpty()) {
            return null;
        }
        int chosen = -1;
        if (relicIsDue(digsSinceRelic, pityDigs)) {
            int total = 0;
            for (ArchaeologyLootTable.Tier tier : usable) {
                total += tier.relic() ? Math.max(1, tier.weight()) : 0;
            }
            if (total > 0) {
                int pick = random.nextInt(total);
                for (int i = 0; i < usable.size(); i++) {
                    if (!usable.get(i).relic()) {
                        continue;
                    }
                    pick -= Math.max(1, usable.get(i).weight());
                    if (pick < 0) {
                        chosen = i;
                        break;
                    }
                }
            }
        }
        if (chosen < 0) {
            int total = 0;
            for (ArchaeologyLootTable.Tier tier : usable) {
                total += tier.weight();
            }
            if (total <= 0) {
                chosen = 0;
            } else {
                int pick = random.nextInt(total);
                for (int i = 0; i < usable.size(); i++) {
                    pick -= usable.get(i).weight();
                    if (pick < 0) {
                        chosen = i;
                        break;
                    }
                }
            }
        }
        ArchaeologyLootTable.Tier tier = usable.get(chosen);
        List<ArchaeologyLootTable.Entry> entries = usableEntries.get(chosen);
        int total = 0;
        for (ArchaeologyLootTable.Entry entry : entries) {
            total += entry.weight();
        }
        int pick = random.nextInt(total);
        ArchaeologyLootTable.Entry found = entries.getFirst();
        for (ArchaeologyLootTable.Entry entry : entries) {
            pick -= entry.weight();
            if (pick < 0) {
                found = entry;
                break;
            }
        }
        int count = found.min() + (found.max() > found.min() ? random.nextInt(found.max() - found.min() + 1) : 0);
        return new Drop(found.itemId(), count, tier.id(), tier.rarity(), tier.relic());
    }

    /** The tier id a failed dig's earth and stone is reported under. */
    public static final String FAILED_TIER = "failed";

    /**
     * What a pit gives instead of its find when the player ran out of Patience: one of the failed-dig entries the game
     * knows. Null when there is none, and the player then gets nothing.
     */
    @Nullable
    public static Drop rollFailed(
        @Nonnull List<ArchaeologyLootTable.Entry> failedDig, @Nonnull Random random, @Nonnull Predicate<String> itemExists
    ) {
        List<ArchaeologyLootTable.Entry> usable = new ArrayList<>();
        int total = 0;
        for (ArchaeologyLootTable.Entry entry : failedDig) {
            if (entry != null && entry.valid() && itemExists.test(entry.itemId())) {
                usable.add(entry);
                total += entry.weight();
            }
        }
        if (usable.isEmpty()) {
            return null;
        }
        int pick = random.nextInt(total);
        ArchaeologyLootTable.Entry found = usable.getFirst();
        for (ArchaeologyLootTable.Entry entry : usable) {
            pick -= entry.weight();
            if (pick < 0) {
                found = entry;
                break;
            }
        }
        int count = found.min() + (found.max() > found.min() ? random.nextInt(found.max() - found.min() + 1) : 0);
        return new Drop(found.itemId(), count, FAILED_TIER, "Common", false);
    }
}
