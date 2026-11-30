package com.hexvane.aetherhaven.noticeboard;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The Notice Board's calendar and birthday rules, free of the engine so they can be tested without a server. */
public final class NoticeBoardRules {
    private NoticeBoardRules() {}

    /**
     * The loved gifts this town has found out by giving: items that any member gave this villager and that the
     * villager loved, newest first, kept only while the villager still loves them. The board never shows a love the
     * town has not discovered.
     */
    @Nonnull
    public static List<String> discoveredLoves(
        @Nullable List<com.hexvane.aetherhaven.town.VillagerGiftLogEntry> townGiftLog, @Nullable List<String> lovesNow
    ) {
        List<String> out = new ArrayList<>();
        if (townGiftLog == null || lovesNow == null || lovesNow.isEmpty()) {
            return out;
        }
        for (int i = townGiftLog.size() - 1; i >= 0; i--) {
            var entry = townGiftLog.get(i);
            if (entry == null || entry.getTier() != com.hexvane.aetherhaven.villager.gift.GiftPreference.LOVE) {
                continue;
            }
            String item = entry.getItemId().trim();
            if (!item.isEmpty() && lovesNow.contains(item) && !out.contains(item)) {
                out.add(item);
            }
        }
        return out;
    }

    /** Whole days from {@code today} until the first of the next {@code limit} days that matches, or -1. */
    public static int daysUntil(int limit, @Nonnull java.util.function.IntPredicate matchesDaysAhead) {
        for (int d = 0; d <= limit; d++) {
            if (matchesDaysAhead.test(d)) {
                return d;
            }
        }
        return -1;
    }
}
