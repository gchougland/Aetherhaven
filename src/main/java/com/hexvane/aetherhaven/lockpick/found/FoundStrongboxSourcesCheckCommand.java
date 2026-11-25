package com.hexvane.aetherhaven.lockpick.found;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import javax.annotation.Nonnull;

/**
 * {@code /ah test strongboxsources}: rolls every source 10000 times against the loaded sources data, on the server's
 * own tiers and blocks, and compares how often each tier came up with the data's rate and weights.
 */
public final class FoundStrongboxSourcesCheckCommand extends AbstractAsyncCommand {
    static final int ROLLS = 10_000;
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public FoundStrongboxSourcesCheckCommand() {
        super("strongboxsources", "Roll every found strongbox source 10000 times against the data file");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** One case: a source, the key it is rolled with, and whether its tiers must stand in the world or be items. */
    record Case(@Nonnull String source, @Nonnull String key, boolean block) {}

    static final List<Case> CASES = List.of(
        new Case(StrongboxSources.RAID, "C", true), new Case(StrongboxSources.RAID, "B", true), new Case(StrongboxSources.RAID, "S", true),
        new Case(StrongboxSources.WASHED, "*", true), new Case(StrongboxSources.RESCUE, "*", true),
        new Case(StrongboxSources.LOOT_CHEST, "1", false), new Case(StrongboxSources.LOOT_CHEST, "2", false),
        new Case(StrongboxSources.LOOT_CHEST, "3", false), new Case(StrongboxSources.LOOT_CHEST, "4", false),
        new Case(StrongboxSources.HUNT, "void", false), new Case(StrongboxSources.HUNT, "voidspawn", false),
        new Case(StrongboxSources.HUNT, "bone", false)
    );

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String text;
        try {
            text = run(StrongboxSourcesCatalog.get(), FoundStrongboxService::placeable, FoundStrongboxService::itemExists, new Random(20261125L));
            // Every item the found boxes and the picks name, on this server's own assets.
            for (String id : List.of("Aetherhaven_Lockpick_Fine", "Ingredient_Bar_Cobalt", "Ingredient_Leather_Medium",
                    "Ingredient_Fabric_Scrap_Linen", "Ingredient_Bar_Iron", "Wood_Darkwood_Planks",
                    "Aetherhaven_Found_Strongbox_Wooden", "Aetherhaven_Found_Strongbox_Iron", "Aetherhaven_Found_Strongbox_Gilded")) {
                if (!com.hexvane.aetherhaven.lockpick.LockpickService.itemExists(id)) {
                    text = "Found strongbox sources check: FAIL at items: " + id + " does not exist";
                }
            }
        } catch (RuntimeException e) {
            text = "Found strongbox sources check: FAIL at run: " + e;
        }
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }

    /** The whole check, free of the world so a test can run it too. */
    @Nonnull
    static String run(@Nonnull StrongboxSources data, @Nonnull Predicate<String> placeable, @Nonnull Predicate<String> item, @Nonnull Random random) {
        List<String> lines = new ArrayList<>();
        for (Case c : CASES) {
            StrongboxSources.Source source = data.source(c.source());
            if (source == null) {
                return "Found strongbox sources check: FAIL at data: no source " + c.source();
            }
            Predicate<String> known = c.block() ? placeable : item;
            StrongboxSources.Rule rule = FoundStrongboxRules.ruleFor(source, c.key());
            Map<String, Integer> seen = new LinkedHashMap<>();
            int hits = 0;
            for (int i = 0; i < ROLLS; i++) {
                String tier = FoundStrongboxRules.roll(source, c.key(), random, known);
                if (tier != null) {
                    hits++;
                    seen.merge(tier, 1, Integer::sum);
                }
            }
            double expected = rule == null ? 0.0 : rule.chance();
            String failure = compare(c, rule, known, hits, seen);
            if (failure != null) {
                return "Found strongbox sources check: FAIL at " + c.source() + " " + c.key() + ": " + failure;
            }
            lines.add(c.source() + " " + c.key() + " " + pct(hits, ROLLS) + " (data " + pct(expected) + ") " + seen);
        }
        // The named horde always leaves its fixed chests.
        List<String> horde = FoundStrongboxRules.raidChests(data.source(StrongboxSources.RAID), "feastmasters_horde", "SS", random, placeable);
        if (horde.size() != 2 || !horde.contains("gilded") || !horde.contains("iron")) {
            return "Found strongbox sources check: FAIL at raid feastmasters_horde: left " + horde;
        }
        return "Found strongbox sources check: PASS. " + ROLLS + " rolls per case, every rate within 4 standard deviations of the data: "
            + String.join("; ", lines) + "; the Feastmaster's horde leaves " + horde + ".";
    }

    /** Null when the hits and tier shares match the rule within four standard deviations, else what is off. */
    static String compare(@Nonnull Case c, StrongboxSources.Rule rule, @Nonnull Predicate<String> known, int hits, @Nonnull Map<String, Integer> seen) {
        double p = rule == null ? 0.0 : rule.chance();
        int total = 0;
        if (rule != null) {
            for (Map.Entry<String, Integer> e : rule.tiers().entrySet()) {
                if (e.getValue() != null && e.getValue() > 0 && known.test(e.getKey())) {
                    total += e.getValue();
                }
            }
        }
        if (total == 0) {
            p = 0.0;
        }
        if (!within(hits, ROLLS, p)) {
            return "found " + hits + " in " + ROLLS + ", the data says " + pct(p);
        }
        for (Map.Entry<String, Integer> e : seen.entrySet()) {
            Integer w = rule == null ? null : rule.tiers().get(e.getKey());
            if (w == null || w <= 0 || !known.test(e.getKey())) {
                return "rolled tier " + e.getKey() + ", which the data does not give";
            }
        }
        if (rule != null && total > 0) {
            for (Map.Entry<String, Integer> e : rule.tiers().entrySet()) {
                if (e.getValue() == null || e.getValue() <= 0 || !known.test(e.getKey())) {
                    continue;
                }
                int got = seen.getOrDefault(e.getKey(), 0);
                if (!within(got, hits, e.getValue() / (double) total)) {
                    return e.getKey() + " came up " + got + " times in " + hits + ", weight " + e.getValue() + " of " + total;
                }
            }
        }
        return null;
    }

    static boolean within(int got, int n, double p) {
        if (n == 0) {
            return got == 0;
        }
        double sigma = Math.sqrt(n * p * (1 - p));
        return Math.abs(got - n * p) <= 4 * sigma + 1;
    }

    @Nonnull
    static String pct(int a, int b) {
        return pct(b == 0 ? 0 : a / (double) b);
    }

    @Nonnull
    static String pct(double p) {
        return String.format(java.util.Locale.ROOT, "%.1f%%", p * 100);
    }
}
