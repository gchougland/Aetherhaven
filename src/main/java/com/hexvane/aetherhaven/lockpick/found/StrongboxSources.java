package com.hexvane.aetherhaven.lockpick.found;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Where found strongboxes come from and how often, read by Gson from {@code Server/Aetherhaven/Lockpicking/Sources}.
 * Every file in that folder, the mod's and any other pack's, is merged by source id: a later file adds sources, and
 * for a source that already exists its rules are tried before the earlier ones and its other fields replace theirs.
 */
public final class StrongboxSources {
    public static final String RAID = "raid";
    public static final String WASHED = "washed";
    public static final String RESCUE = "rescue";
    public static final String LOOT_CHEST = "lootChest";
    public static final String HUNT = "hunt";
    /** Boxes placed by a check or an operator, never rolled. */
    public static final String TEST = "test";

    /** One line of a source: for which keys, how likely, and the weighted tiers. */
    public static final class Rule {
        private List<String> keys;
        private double chance = 1.0;
        private Map<String, Integer> tiers;

        public Rule() {}

        public Rule(@Nonnull List<String> keys, double chance, @Nonnull Map<String, Integer> tiers) {
            this.keys = keys;
            this.chance = chance;
            this.tiers = tiers;
        }

        @Nonnull public List<String> keys() { return keys == null ? List.of("*") : keys; }
        public double chance() { return Math.max(0.0, Math.min(1.0, chance)); }
        @Nonnull public Map<String, Integer> tiers() { return tiers == null ? Map.of() : tiers; }
    }

    /** A named raid (its quest board entry id) that always leaves these tiers, at the fall of its boss. */
    public static final class Entry {
        private List<String> fixed;
        private String bossRole;

        public Entry() {}

        public Entry(@Nonnull List<String> fixed, @Nullable String bossRole) {
            this.fixed = fixed;
            this.bossRole = bossRole;
        }

        @Nonnull public List<String> fixed() { return fixed == null ? List.of() : fixed; }
        @Nullable public String bossRole() { return bossRole == null || bossRole.isBlank() ? null : bossRole.trim(); }
    }

    /** One source. {@code look} names the block state family (camp, washed, war); sources that give the item have none. */
    public static final class Source {
        private String look;
        private int reserveMinutes;
        private int reserveRadius;
        private List<Rule> rules;
        private Map<String, Entry> entries;

        public Source() {}

        public Source(@Nullable String look, @Nonnull List<Rule> rules) {
            this.look = look;
            this.rules = rules;
        }

        @Nullable public String look() { return look == null || look.isBlank() ? null : look.trim(); }
        public int reserveMinutes() { return Math.max(0, reserveMinutes); }
        public int reserveRadius() { return Math.max(0, reserveRadius); }
        @Nonnull public List<Rule> rules() { return rules == null ? List.of() : rules; }
        @Nonnull public Map<String, Entry> entries() { return entries == null ? Map.of() : entries; }

        /** This source with a later file laid over it. */
        @Nonnull
        Source overlaidBy(@Nonnull Source later) {
            Source out = new Source();
            out.look = later.look() != null ? later.look : look;
            out.reserveMinutes = later.reserveMinutes > 0 ? later.reserveMinutes : reserveMinutes;
            out.reserveRadius = later.reserveRadius > 0 ? later.reserveRadius : reserveRadius;
            List<Rule> merged = new ArrayList<>(later.rules());
            merged.addAll(rules());
            out.rules = merged;
            Map<String, Entry> named = new LinkedHashMap<>(entries());
            named.putAll(later.entries());
            out.entries = named;
            return out;
        }
    }

    /** What one file holds. */
    public static final class File {
        Map<String, Source> sources;
    }

    private final Map<String, Source> sources;

    public StrongboxSources(@Nonnull Map<String, Source> sources) {
        this.sources = Map.copyOf(sources);
    }

    @Nonnull
    public static StrongboxSources empty() {
        return new StrongboxSources(Map.of());
    }

    /** Merges files in load order: the mod's first, then the packs'. */
    @Nonnull
    public static StrongboxSources merge(@Nonnull List<File> files) {
        Map<String, Source> merged = new LinkedHashMap<>();
        for (File file : files) {
            if (file == null || file.sources == null) {
                continue;
            }
            for (Map.Entry<String, Source> e : file.sources.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) {
                    continue;
                }
                merged.merge(e.getKey().trim(), e.getValue(), Source::overlaidBy);
            }
        }
        return new StrongboxSources(merged);
    }

    @Nullable
    public Source source(@Nonnull String id) {
        return sources.get(id);
    }

    @Nonnull
    public Map<String, Source> all() {
        return sources;
    }
}
