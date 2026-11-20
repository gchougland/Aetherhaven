package com.hexvane.aetherhaven.mail;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The rules of the post: which letters are due, and which old ones make room. No game engine needed. */
public final class MailPolicy {
    public static final String WELCOME = "welcome";
    public static final String REPUTATION = "reputation";
    public static final String TOWN_LEVEL = "townLevel";
    public static final String SEASON_DAY = "seasonDay";
    public static final String VILLAGER_BIRTHDAY = "villagerBirthday";
    public static final String EVENT = "event";

    /** A mailbox never holds more letters than this. */
    public static final int MAX_LETTERS = 50;
    public static final int DAYS_PER_SEASON = 28;
    private static final List<String> SEASONS = List.of("spring", "summer", "autumn", "winter");

    /**
     * The town level from which letters may enclose something. A town below it has too few residents to be worth
     * anything, so it can be founded and dissolved for nothing, and what it remembers about letters already sent
     * goes with it: a gift sent to such a town could be collected again and again.
     */
    public static final int GIFT_TOWN_LEVEL = 2;

    private MailPolicy() {}

    /**
     * Whether this letter may be delivered to a town of this level. A letter with something enclosed waits until
     * the town reaches {@link #GIFT_TOWN_LEVEL}; it is not remembered as sent, so a letter that comes once still
     * comes later. A letter with nothing enclosed always may.
     */
    public static boolean mayDeliver(@Nonnull MailLetter letter, int townLevel) {
        return !letter.hasAttachments() || townLevel >= GIFT_TOWN_LEVEL;
    }

    /** A core villager's birthday and one thing they love. */
    public record Birthday(@Nonnull String roleId, @Nonnull String season, int day, @Nonnull String lovedItemId) {}

    /** What the morning round knows about one member of one town. */
    public record Morning(
        @Nonnull String season,
        int day,
        long year,
        int townLevel,
        @Nonnull Map<String, Integer> reputationByRole,
        @Nonnull List<Birthday> birthdays
    ) {}

    /**
     * A letter to put in a mailbox. {@code key} is what the mailbox remembers so the letter is not sent twice, or
     * null when it may come again. {@code params} fill the placeholders of the text.
     */
    public record Delivery(@Nonnull MailLetter letter, @Nullable String key, @Nonnull Map<String, String> params) {}

    /** 0 to 3 for Spring to Winter, or -1. */
    public static int seasonIndex(@Nullable String season) {
        return season == null ? -1 : SEASONS.indexOf(season.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** The calendar day after this one, as season index and day of season. */
    @Nonnull
    public static int[] tomorrow(int seasonIndex, int day) {
        if (day >= DAYS_PER_SEASON) {
            return new int[] {Math.floorMod(seasonIndex + 1, SEASONS.size()), 1};
        }
        return new int[] {seasonIndex, day + 1};
    }

    /** Every letter the morning round should deliver now, the welcome first. */
    @Nonnull
    public static List<Delivery> dueInTheMorning(
        @Nonnull Collection<MailLetter> letters, @Nonnull Morning morning, @Nonnull Predicate<String> alreadySent
    ) {
        List<Delivery> welcome = new ArrayList<>();
        List<Delivery> rest = new ArrayList<>();
        int season = seasonIndex(morning.season());
        for (MailLetter letter : letters) {
            if (letter.problem() != null || !mayDeliver(letter, morning.townLevel())) {
                continue;
            }
            MailLetter.Trigger t = letter.trigger();
            switch (t.type()) {
                case WELCOME -> offer(welcome, letter, letter.id(), Map.of(), alreadySent);
                case REPUTATION -> {
                    if (morning.reputationByRole().getOrDefault(t.villager(), 0) >= t.reputation()) {
                        offer(rest, letter, letter.id(), Map.of(), alreadySent);
                    }
                }
                case TOWN_LEVEL -> {
                    if (morning.townLevel() >= t.townLevel()) {
                        offer(rest, letter, letter.id(), Map.of(), alreadySent);
                    }
                }
                case SEASON_DAY -> {
                    if (season >= 0 && seasonIndex(t.season()) == season && t.day() == morning.day()) {
                        String key = letter.once() ? letter.id() : letter.id() + "@" + morning.year();
                        offer(rest, letter, key, Map.of(), alreadySent);
                    }
                }
                default -> {}
            }
        }
        if (season >= 0) {
            int[] next = tomorrow(season, morning.day());
            for (Birthday birthday : morning.birthdays()) {
                if (seasonIndex(birthday.season()) != next[0] || birthday.day() != next[1]) {
                    continue;
                }
                MailLetter letter = birthdayLetter(letters, birthday.roleId());
                if (letter == null || !mayDeliver(letter, morning.townLevel())) {
                    continue;
                }
                String key = letter.id() + "@" + birthday.roleId() + (letter.once() ? "" : "@" + morning.year());
                Map<String, String> params = new LinkedHashMap<>();
                params.put("villager", birthday.roleId());
                if (!birthday.lovedItemId().isEmpty()) {
                    params.put("gift", birthday.lovedItemId());
                }
                offer(rest, letter, key, params, alreadySent);
            }
        }
        welcome.addAll(rest);
        return welcome;
    }

    /** The reminder written for this villager, or the one written for anybody. */
    @Nullable
    static MailLetter birthdayLetter(@Nonnull Collection<MailLetter> letters, @Nonnull String roleId) {
        MailLetter general = null;
        for (MailLetter letter : letters) {
            if (letter.problem() != null || !VILLAGER_BIRTHDAY.equals(letter.trigger().type())) {
                continue;
            }
            String villager = letter.trigger().villager();
            if (villager.equals(roleId)) {
                return letter;
            }
            if (villager.isEmpty() && general == null) {
                general = letter;
            }
        }
        return general;
    }

    /** Whether this letter answers this event: the type is the same and every value it asks for is there. */
    public static boolean eventMatches(@Nonnull MailLetter letter, @Nonnull String type, @Nonnull Map<String, String> data) {
        MailLetter.Trigger t = letter.trigger();
        if (letter.problem() != null || !EVENT.equals(t.type()) || !t.event().equals(type)) {
            return false;
        }
        for (Map.Entry<String, String> wanted : t.match().entrySet()) {
            if (wanted.getValue() == null || !wanted.getValue().equals(data.get(wanted.getKey()))) {
                return false;
            }
        }
        return true;
    }

    /** Every letter this event sends at once to a member of a town of this level. */
    @Nonnull
    public static List<Delivery> dueForEvent(
        @Nonnull Collection<MailLetter> letters,
        @Nonnull String type,
        @Nonnull Map<String, String> data,
        int townLevel,
        @Nonnull Predicate<String> alreadySent
    ) {
        List<Delivery> out = new ArrayList<>();
        for (MailLetter letter : letters) {
            if (eventMatches(letter, type, data) && mayDeliver(letter, townLevel)) {
                offer(out, letter, letter.once() ? letter.id() : null, new LinkedHashMap<>(data), alreadySent);
            }
        }
        return out;
    }

    private static void offer(
        @Nonnull List<Delivery> out,
        @Nonnull MailLetter letter,
        @Nullable String key,
        @Nonnull Map<String, String> params,
        @Nonnull Predicate<String> alreadySent
    ) {
        if (key != null && alreadySent.test(key)) {
            return;
        }
        for (Delivery delivery : out) {
            if (key != null && key.equals(delivery.key())) {
                return;
            }
        }
        out.add(new Delivery(letter, key, params));
    }

    /**
     * Makes room so at most {@code max} letters stay. Letters that were read and have nothing left to take go first,
     * oldest first; then unread ones with nothing to take; a letter still holding a gift goes only when nothing else
     * is left. The list is oldest first. Returns how many were dropped.
     */
    public static int trim(@Nonnull List<TownMail.Entry> letters, int max) {
        int dropped = 0;
        for (int pass = 0; pass < 3 && letters.size() > max; pass++) {
            for (int i = 0; i < letters.size() && letters.size() > max; ) {
                TownMail.Entry entry = letters.get(i);
                boolean drop = pass == 0 ? entry.isRead() && entry.isClaimed() : pass == 1 ? entry.isClaimed() : true;
                if (drop) {
                    letters.remove(i);
                    dropped++;
                } else {
                    i++;
                }
            }
        }
        return dropped;
    }
}
