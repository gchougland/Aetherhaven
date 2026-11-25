package com.hexvane.aetherhaven.noticeboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The Notice Board's daily request rules, free of the engine so they can be tested without a server. */
public final class NoticeBoardRules {
    public static final int REQUESTS_PER_DAY = 3;
    public static final int REPUTATION_PER_REQUEST = 3;
    public static final int ALL_DONE_BONUS_GOLD = 15;

    /** One thing a villager kind may ask for. Counts and gold are multiples of five. */
    public record Option(@Nonnull String itemId, int count, int gold) {
        public boolean valid() {
            return !itemId.isBlank() && count > 0 && count % 5 == 0 && gold > 0 && gold % 5 == 0;
        }
    }

    /** A core villager who lives in the town. */
    public record Resident(@Nonnull String roleId, @Nonnull String kind) {}

    /** Why a hand-over cannot happen, or {@link #OK}. */
    public enum Refusal { OK, STALE, UNKNOWN, ALREADY_DONE, NOT_ENOUGH }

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

    /** A seed that depends only on the day and the town, so the pick survives restarts. */
    public static long seed(long day, @Nonnull UUID townId) {
        long h = day * 0x9E3779B97F4A7C15L;
        h ^= townId.getMostSignificantBits();
        h = Long.rotateLeft(h, 29) * 0xBF58476D1CE4E5B9L;
        h ^= townId.getLeastSignificantBits();
        return h ^ (h >>> 31);
    }

    /**
     * Picks up to three residents (one request each) and an item for each from their kind's options. Residents without
     * any valid option are skipped. The result is the same for the same day, town and residents.
     */
    @Nonnull
    public static List<TownNoticeBoard.Request> pick(
        @Nonnull List<Resident> residents,
        @Nonnull Function<String, List<Option>> optionsForKind,
        long day,
        @Nonnull UUID townId
    ) {
        Map<String, Resident> byRole = new LinkedHashMap<>();
        for (Resident r : residents) {
            if (r != null && !r.roleId().isBlank()) {
                byRole.putIfAbsent(r.roleId(), r);
            }
        }
        List<Resident> pool = new ArrayList<>(byRole.values());
        pool.sort(Comparator.comparing(Resident::roleId));
        Random rng = new Random(seed(day, townId));
        List<TownNoticeBoard.Request> out = new ArrayList<>(REQUESTS_PER_DAY);
        while (!pool.isEmpty() && out.size() < REQUESTS_PER_DAY) {
            Resident r = pool.remove(rng.nextInt(pool.size()));
            List<Option> options = validOptions(optionsForKind.apply(r.kind()));
            if (options.isEmpty()) {
                continue;
            }
            Option o = options.get(rng.nextInt(options.size()));
            out.add(new TownNoticeBoard.Request(r.roleId(), r.kind(), o.itemId(), o.count(), o.gold()));
        }
        return out;
    }

    @Nonnull
    private static List<Option> validOptions(@Nullable List<Option> options) {
        if (options == null) {
            return List.of();
        }
        List<Option> out = new ArrayList<>(options.size());
        for (Option o : options) {
            if (o != null && o.valid()) {
                out.add(o);
            }
        }
        return out;
    }

    /** True when the board already holds the posting for {@code today}. */
    public static boolean isCurrent(@Nonnull TownNoticeBoard board, long today) {
        Long day = board.getDay();
        return day != null && day == today;
    }

    @Nonnull
    public static Refusal canFulfil(@Nonnull TownNoticeBoard board, int index, long today, int carried) {
        if (!isCurrent(board, today)) {
            return Refusal.STALE;
        }
        List<TownNoticeBoard.Request> requests = board.getRequests();
        if (index < 0 || index >= requests.size()) {
            return Refusal.UNKNOWN;
        }
        TownNoticeBoard.Request r = requests.get(index);
        if (r.isDone()) {
            return Refusal.ALREADY_DONE;
        }
        return carried >= r.getCount() ? Refusal.OK : Refusal.NOT_ENOUGH;
    }

    /** Marks a request done. Returns the bonus to pay now: {@link #ALL_DONE_BONUS_GOLD} once, when the last one closes. */
    public static int fulfil(@Nonnull TownNoticeBoard board, int index, @Nonnull String playerUuid) {
        board.getRequests().get(index).setFulfilledBy(playerUuid);
        if (!board.isBonusPaid() && allDone(board)) {
            board.setBonusPaid(true);
            return ALL_DONE_BONUS_GOLD;
        }
        return 0;
    }

    public static boolean allDone(@Nonnull TownNoticeBoard board) {
        List<TownNoticeBoard.Request> requests = board.getRequests();
        if (requests.size() < REQUESTS_PER_DAY) {
            return false;
        }
        for (TownNoticeBoard.Request r : requests) {
            if (!r.isDone()) {
                return false;
            }
        }
        return true;
    }

    /**
     * The thank-you note after a hand-over. Friendship is only promised when the villager was there to receive it
     * ({@code villagerPresent}); otherwise the note says only the gold changed hands.
     */
    @Nonnull
    public static String thanks(int gold, int bonus, boolean villagerPresent, boolean goldToTreasury) {
        StringBuilder sb = new StringBuilder("Thank you! You earned ").append(gold).append(" gold");
        if (bonus > 0) {
            sb.append(", plus ").append(bonus).append(" for finishing every request today");
        }
        sb.append('.');
        if (!villagerPresent) {
            sb.append(" They were not around to thank you in person, so only the gold changed hands.");
        }
        if (goldToTreasury) {
            sb.append(" Your pack was full, so the gold went to the treasury.");
        }
        return sb.toString();
    }

    /**
     * The lines of the thank-you note, as keys under {@code aetherhaven_noticeboard.page.}: the same choices as
     * {@link #thanks}, which is the English wording kept for tests. Each line takes {@code {gold}} and {@code {bonus}}.
     */
    @Nonnull
    public static List<String> thanksLines(int bonus, boolean villagerPresent, boolean goldToTreasury) {
        List<String> out = new ArrayList<>(3);
        out.add(bonus > 0 ? "thanks.withBonus" : "thanks.plain");
        if (!villagerPresent) {
            out.add("thanks.away");
        }
        if (goldToTreasury) {
            out.add("thanks.treasury");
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
