package com.hexvane.aetherhaven.museum;

import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.IntPredicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * hkmuseum: the {@code accepts} of one seat of a fixture kind ({@code seats: [{ point, accepts, acceptsTag }]} in a
 * Fixtures file). A seat with neither takes any exhibit, as every seat did before. The planner asks this before it
 * gives a seat to an exhibit, so a reserved seat is never handed an exhibit it does not take, and the donation press
 * explains the refusal with a plain line.
 */
public final class MuseumSeatAccepts {
    /**
     * Whether an item carries a tag. The engine stores an item's {@code Tags} so that {@code {"Family": ["CozyBugs"]}}
     * answers to {@code Family}, {@code CozyBugs} and {@code Family=CozyBugs} ({@code AssetExtraInfo.Data.putTags}).
     * Replaced by tests; the default reads the loaded item and answers false for an item that is not loaded.
     */
    static volatile BiPredicate<String, String> hasTag = MuseumSeatAccepts::itemHasTag;

    private MuseumSeatAccepts() {}

    /** Pure, apart from the tag lookup: whether this seat takes this exhibit item id. A null seat takes anything. */
    public static boolean takes(@Nullable MuseumFixtureKind.Seat seat, @Nullable String itemId) {
        if (seat == null || !seat.reserved()) {
            return true;
        }
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        for (String pattern : seat.accepts()) {
            if (matches(pattern, itemId)) {
                return true;
            }
        }
        for (String tag : seat.acceptsTags()) {
            if (hasTag.test(itemId, tag)) {
                return true;
            }
        }
        return false;
    }

    /** Whether seat {@code number} of this kind takes the item. A kind that is unknown, or a seat past its list, takes anything. */
    public static boolean takes(@Nullable MuseumFixtureKind kind, int number, @Nullable String itemId) {
        return kind == null || takes(kind.seat(number), itemId);
    }

    /** Whether any seat of this kind is reserved. */
    public static boolean anyReserved(@Nullable MuseumFixtureKind kind) {
        if (kind != null) {
            for (MuseumFixtureKind.Seat seat : kind.seats()) {
                if (seat.reserved()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** An item id pattern with {@code *} standing for any run of characters (none included). */
    public static boolean matches(@Nonnull String pattern, @Nonnull String itemId) {
        if (!pattern.contains("*")) {
            return pattern.equals(itemId);
        }
        StringBuilder regex = new StringBuilder();
        for (String part : pattern.split("\\*", -1)) {
            if (!regex.isEmpty()) {
                regex.append(".*");
            }
            regex.append(java.util.regex.Pattern.quote(part));
        }
        return itemId.matches(regex.toString());
    }

    /**
     * Pure. The first seat number from {@code first} (counting {@code count} seats) that is not in {@code used} and that
     * {@code takes} the exhibit, or -1. With no reserved seat this is {@code first + used.size()} as the planner counted
     * spares before, as long as {@code used} is filled from the front.
     */
    public static int firstFree(int first, int count, @Nonnull Set<Integer> used, @Nonnull IntPredicate takes) {
        for (int number = first; number < first + count; number++) {
            if (!used.contains(number) && takes.test(number)) {
                return number;
            }
        }
        return -1;
    }

    private static boolean itemHasTag(@Nonnull String itemId, @Nonnull String tag) {
        try {
            var item = com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(itemId);
            var data = item == null ? null : item.getData();
            Map<String, String[]> tags = data == null ? null : data.getRawTags();
            return tags != null && tags.containsKey(tag);
        } catch (RuntimeException | LinkageError notLoaded) {
            return false;
        }
    }
}
