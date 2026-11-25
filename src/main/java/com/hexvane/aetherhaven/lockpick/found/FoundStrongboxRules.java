package com.hexvane.aetherhaven.lockpick.found;

import com.hexvane.aetherhaven.lockpick.LockPuzzle;
import com.hexvane.aetherhaven.lockpick.StrongboxTier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The rules of found strongboxes, free of the engine: rolls, who may open a box, when it crumbles, and its lock. */
public final class FoundStrongboxRules {
    /** The look of a box from a rescue camp or anything without a look of its own: the plain box. */
    public static final String LOOK_CAMP = "camp";
    public static final String LOOK_WASHED = "washed";
    public static final String LOOK_WAR = "war";
    public static final String STATE_OPEN = "Open";

    private FoundStrongboxRules() {}

    /** Whether a rule key matches: the same text, {@code *}, or {@code N+} for any whole number key of N or more. */
    public static boolean keyMatches(@Nonnull String ruleKey, @Nonnull String key) {
        String rule = ruleKey.trim();
        if (rule.equals("*") || rule.equalsIgnoreCase(key.trim())) {
            return true;
        }
        if (rule.endsWith("+")) {
            try {
                return Integer.parseInt(key.trim()) >= Integer.parseInt(rule.substring(0, rule.length() - 1).trim());
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return false;
    }

    /** The first rule of the source that names this key, or null. */
    @Nullable
    public static StrongboxSources.Rule ruleFor(@Nullable StrongboxSources.Source source, @Nonnull String key) {
        if (source == null) {
            return null;
        }
        for (StrongboxSources.Rule rule : source.rules()) {
            for (String k : rule.keys()) {
                if (k != null && keyMatches(k, key)) {
                    return rule;
                }
            }
        }
        return null;
    }

    /**
     * One event of a source: the tier found, or null when nothing is found. Tiers that do not exist ({@code known}
     * false) are left out of the weighting, so a pack that removes a tier never makes a source hand out nothing.
     */
    @Nullable
    public static String roll(
        @Nullable StrongboxSources.Source source, @Nonnull String key, @Nonnull Random random, @Nonnull Predicate<String> known
    ) {
        StrongboxSources.Rule rule = ruleFor(source, key);
        if (rule == null || rule.chance() <= 0.0) {
            return null;
        }
        if (rule.chance() < 1.0 && random.nextDouble() >= rule.chance()) {
            return null;
        }
        return pickTier(rule.tiers(), random, known);
    }

    /** A weighted pick among tiers; null when none is known or every weight is zero. */
    @Nullable
    public static String pickTier(@Nonnull Map<String, Integer> weights, @Nonnull Random random, @Nonnull Predicate<String> known) {
        int total = 0;
        for (Map.Entry<String, Integer> e : weights.entrySet()) {
            if (e.getValue() != null && e.getValue() > 0 && known.test(e.getKey())) {
                total += e.getValue();
            }
        }
        if (total <= 0) {
            return null;
        }
        int at = random.nextInt(total);
        for (Map.Entry<String, Integer> e : weights.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0 || !known.test(e.getKey())) {
                continue;
            }
            at -= e.getValue();
            if (at < 0) {
                return e.getKey();
            }
        }
        return null;
    }

    /** What a raid leaves: the named entry's fixed boxes when it has them, else one roll by rank. */
    @Nonnull
    public static List<String> raidChests(
        @Nullable StrongboxSources.Source source, @Nullable String entryId, @Nullable String rank, @Nonnull Random random,
        @Nonnull Predicate<String> known
    ) {
        List<String> out = new ArrayList<>();
        StrongboxSources.Entry entry = source == null || entryId == null ? null : source.entries().get(entryId);
        if (entry != null && !entry.fixed().isEmpty()) {
            for (String tier : entry.fixed()) {
                if (known.test(tier)) {
                    out.add(tier);
                }
            }
            return out;
        }
        String tier = roll(source, rank == null || rank.isBlank() ? "E" : rank.trim(), random, known);
        if (tier != null) {
            out.add(tier);
        }
        return out;
    }

    // ------------------------------------------------------------------ who may open it

    /** Why a player may not work a box, or {@link Refusal#NONE}. */
    public enum Refusal { NONE, OPENED, NOT_MEMBER, RESERVED, BUSY }

    /**
     * May this player start or go on picking the box? Checked in this order: an opened box; a box in a protected town
     * (only its members); a box reserved for others while the reservation lasts; and another picker at work.
     *
     * @param inTown whether the box stands in a town that protects its blocks
     * @param member whether the player belongs to that town
     * @param picker who is picking it now, or null
     */
    @Nonnull
    public static Refusal mayPick(
        @Nonnull FoundStrongbox box, @Nonnull UUID player, boolean inTown, boolean member, @Nullable UUID picker, long nowMs
    ) {
        if (box.opened) {
            return Refusal.OPENED;
        }
        if (inTown && !member) {
            return Refusal.NOT_MEMBER;
        }
        if (nowMs < box.reservedUntilMs) {
            List<UUID> reserved = box.reservedPlayers();
            if (!reserved.isEmpty() && !reserved.contains(player)) {
                return Refusal.RESERVED;
            }
        }
        if (picker != null && !picker.equals(player)) {
            return Refusal.BUSY;
        }
        return Refusal.NONE;
    }

    /** May this player pry a box loose (or break it)? The same rules as picking, except an opened box may be broken. */
    @Nonnull
    public static Refusal mayBreak(
        @Nonnull FoundStrongbox box, @Nonnull UUID player, boolean inTown, boolean member, @Nullable UUID picker, long nowMs
    ) {
        if (inTown && !member) {
            return Refusal.NOT_MEMBER;
        }
        if (box.opened) {
            return Refusal.NONE;
        }
        Refusal pick = mayPick(box, player, inTown, member, picker, nowMs);
        return pick == Refusal.BUSY && picker != null ? Refusal.BUSY : pick;
    }

    // ------------------------------------------------------------------ crumbling

    /** An opened box crumbles at the first dawn after the day it was opened. */
    public static boolean crumbles(@Nonnull FoundStrongbox box, long today) {
        return box.opened && today > box.openedDay;
    }

    // ------------------------------------------------------------------ the lock

    /**
     * The box's lock as it stands: cut from its seed with its capacity, then every recorded press played again.
     * {@link LockPuzzle} is seeded, so the same presses give the same pins, the same broken picks and the same slips.
     */
    @Nonnull
    public static LockPuzzle replay(@Nonnull StrongboxTier tier, @Nonnull FoundStrongbox box) {
        LockPuzzle puzzle = new LockPuzzle(tier.pins(), tier.heights(), Math.max(1, box.capacity), box.seed);
        List<Integer> presses = box.pressesOrEmpty();
        for (int i = 0; i + 1 < presses.size(); i += 2) {
            Integer pin = presses.get(i);
            Integer height = presses.get(i + 1);
            if (pin != null && height != null) {
                puzzle.probe(pin, height);
            }
        }
        return puzzle;
    }

    // ------------------------------------------------------------------ looks and states

    /** The look a box from a source wears; the plain camp box when the source names none. */
    @Nonnull
    public static String lookOf(@Nullable StrongboxSources.Source source) {
        String look = source == null ? null : source.look();
        return normalLook(look);
    }

    @Nonnull
    public static String normalLook(@Nullable String look) {
        if (LOOK_WASHED.equalsIgnoreCase(look)) return LOOK_WASHED;
        if (LOOK_WAR.equalsIgnoreCase(look)) return LOOK_WAR;
        return LOOK_CAMP;
    }

    /** The block state of a locked box of this look: none (the block's default) for the camp box. */
    @Nullable
    public static String lockedState(@Nullable String look) {
        return switch (normalLook(look)) {
            case LOOK_WASHED -> "Washed";
            case LOOK_WAR -> "War";
            default -> null;
        };
    }

    /** The block state of an opened box of this look. */
    @Nonnull
    public static String openState(@Nullable String look) {
        return switch (normalLook(look)) {
            case LOOK_WASHED -> "Washed_Open";
            case LOOK_WAR -> "War_Open";
            default -> STATE_OPEN;
        };
    }

    /** The block of a tier: {@code Aetherhaven_Found_Strongbox_Wooden} for the tier whose item is {@code Aetherhaven_Strongbox_Wooden}. */
    @Nonnull
    public static String blockIdFor(@Nonnull String tierItemId) {
        String prefix = "Aetherhaven_Strongbox_";
        return tierItemId.startsWith(prefix)
            ? "Aetherhaven_Found_Strongbox_" + tierItemId.substring(prefix.length())
            : tierItemId + "_Found";
    }
}
