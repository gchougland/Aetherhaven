package com.hexvane.aetherhaven.lockpick;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One kind of strongbox, read by Gson from {@code Server/Aetherhaven/Lockpicking/Strongboxes}. */
public final class StrongboxTier {
    /** One line of a loot table. */
    public static final class Entry {
        private String itemId;
        private int min = 1;
        private int max = 1;
        private int weight = 1;

        @Nonnull public String itemId() { return itemId == null ? "" : itemId.trim(); }
        public int min() { return Math.max(1, min); }
        public int max() { return Math.max(min(), max); }
        public int weight() { return Math.max(1, weight); }
    }

    /** What a strongbox holds. Gold is always a multiple of five. */
    public static final class Loot {
        private int goldMin;
        private int goldMax;
        private int cleanGold;
        private int rolls = 1;
        private List<Entry> entries;
        private List<Entry> cleanBonus;

        public int goldMin() { return Math.max(0, goldMin); }
        public int goldMax() { return Math.max(goldMin(), goldMax); }
        public int cleanGold() { return Math.max(0, cleanGold); }
        public int rolls() { return Math.max(0, rolls); }
        @Nonnull public List<Entry> entries() { return entries == null ? List.of() : entries; }
        @Nonnull public List<Entry> cleanBonus() { return cleanBonus == null ? List.of() : cleanBonus; }
    }

    /** One stack handed to the player. {@code bonus} marks what a clean open added. */
    public record Drop(@Nonnull String itemId, int count, boolean bonus) {}

    private String id;
    private int order;
    private String itemId;
    private String name;
    private int pins = 3;
    private int heights = 4;
    private int tension = 3;
    private int pickBudget = 3;
    private int experience = 10;
    private int cleanExperience;
    private Loot loot;

    @Nonnull public String id() { return id == null ? "" : id.trim(); }
    public int order() { return order; }
    @Nonnull public String itemId() { return itemId == null ? "" : itemId.trim(); }
    /** Plain English name shown on the lock page. */
    @Nonnull public String name() { return name == null || name.isBlank() ? id() : name.trim(); }
    public int pins() { return pins; }
    public int heights() { return heights; }
    /** Wrong probes that fill the tension bar at lockpicking level 1. */
    public int tension() { return tension; }
    /** Lockpicks a level 1 player needs at most to open this box with sensible play. */
    public int pickBudget() { return pickBudget; }
    public int experience() { return Math.max(0, experience); }
    public int cleanExperience() { return Math.max(0, cleanExperience); }
    @Nonnull public Loot loot() { return loot == null ? new Loot() : loot; }

    public boolean valid() {
        return !id().isEmpty() && !itemId().isEmpty() && pins >= 1 && pins <= 5 && heights >= 2 && heights <= 6
            && tension >= 1 && pickBudget >= 1;
    }

    /** Wrong probes that fill the tension bar for a player of this lockpicking level. */
    public int capacity(int level) {
        return tension + Math.max(0, level - 1);
    }

    @Nonnull
    public LockPuzzle newPuzzle(int level, long seed) {
        return new LockPuzzle(pins, heights, capacity(level), seed);
    }

    /**
     * Rolls what the box holds. Stacks of the same item are merged; an item the game does not know is skipped.
     *
     * @param goldItemId the coin item, or null to leave gold out
     * @param exists whether an item id is real
     */
    @Nonnull
    public List<Drop> rollLoot(
        @Nonnull Random random, boolean clean, @Nullable String goldItemId, @Nonnull Predicate<String> exists
    ) {
        Loot table = loot();
        List<Drop> drops = new ArrayList<>();
        if (goldItemId != null) {
            int steps = (table.goldMax() - table.goldMin()) / 5;
            int gold = table.goldMin() + 5 * (steps <= 0 ? 0 : random.nextInt(steps + 1));
            add(drops, goldItemId, gold, false);
            if (clean) add(drops, goldItemId, table.cleanGold(), true);
        }
        for (int roll = 0; roll < table.rolls(); roll++) {
            pick(random, table.entries(), exists, drops, false);
        }
        if (clean) {
            pick(random, table.cleanBonus(), exists, drops, true);
        }
        return drops;
    }

    private static void pick(
        Random random, List<Entry> entries, Predicate<String> exists, List<Drop> drops, boolean bonus
    ) {
        List<Entry> real = new ArrayList<>();
        int total = 0;
        for (Entry entry : entries) {
            if (entry != null && !entry.itemId().isEmpty() && exists.test(entry.itemId())) {
                real.add(entry);
                total += entry.weight();
            }
        }
        if (real.isEmpty()) return;
        int at = random.nextInt(total);
        for (Entry entry : real) {
            at -= entry.weight();
            if (at < 0) {
                add(drops, entry.itemId(), entry.min() + random.nextInt(entry.max() - entry.min() + 1), bonus);
                return;
            }
        }
    }

    private static void add(List<Drop> drops, String itemId, int count, boolean bonus) {
        if (count <= 0) return;
        for (int i = 0; i < drops.size(); i++) {
            Drop drop = drops.get(i);
            if (drop.itemId().equals(itemId) && drop.bonus() == bonus) {
                drops.set(i, new Drop(itemId, drop.count() + count, bonus));
                return;
            }
        }
        drops.add(new Drop(itemId, count, bonus));
    }
}
