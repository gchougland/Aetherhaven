package com.hexvane.aetherhaven.mail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a town remembers about Mail. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 */
public final class TownMail {
    /** One mailbox per member, by player uuid string. */
    private Map<String, Box> boxes;

    public TownMail() {}

    @Nonnull
    public Map<String, Box> boxes() {
        if (boxes == null) {
            boxes = new LinkedHashMap<>();
        }
        return boxes;
    }

    /** The member's mailbox, made when missing. */
    @Nonnull
    public Box box(@Nonnull String playerUuid) {
        return boxes().computeIfAbsent(playerUuid, ignored -> new Box());
    }

    /** The member's mailbox, or null when nothing was ever delivered. */
    @Nullable
    public Box peekBox(@Nonnull String playerUuid) {
        return boxes == null ? null : boxes.get(playerUuid);
    }

    /** One member's letters, oldest first, and what was already sent to them. */
    public static final class Box {
        private List<Entry> letters;
        /** Letter key to the game day it was sent, so a letter that comes once never comes twice. */
        private Map<String, Long> sent;
        /** The game day of the last morning round. Days are negative in year one, so null means never. */
        private Long lastRoundDay;
        private Integer nextNumber;

        public Box() {}

        @Nonnull
        public List<Entry> letters() {
            if (letters == null) {
                letters = new ArrayList<>();
            }
            letters.removeIf(entry -> entry == null);
            return letters;
        }

        @Nonnull
        public Map<String, Long> sent() {
            if (sent == null) {
                sent = new LinkedHashMap<>();
            }
            return sent;
        }

        public boolean wasSent(@Nonnull String key) {
            return sent != null && sent.containsKey(key);
        }

        @Nullable
        public Long lastRoundDay() {
            return lastRoundDay;
        }

        public void setLastRoundDay(long day) {
            lastRoundDay = day;
        }

        public int unread() {
            int count = 0;
            for (Entry entry : letters()) {
                if (!entry.isRead()) {
                    count++;
                }
            }
            return count;
        }

        @Nullable
        public Entry find(int number) {
            for (Entry entry : letters()) {
                if (entry.number() == number) {
                    return entry;
                }
            }
            return null;
        }

        /**
         * Puts a letter in the box and remembers its key. A letter with nothing enclosed starts as claimed, so only
         * letters still holding a gift count as unclaimed. Older letters make room past {@link MailPolicy#MAX_LETTERS}.
         */
        @Nonnull
        public Entry deliver(@Nonnull MailPolicy.Delivery delivery, long day) {
            int number = nextNumber == null ? 1 : nextNumber;
            nextNumber = number + 1;
            Entry entry = new Entry();
            entry.number = number;
            entry.letterId = delivery.letter().id();
            entry.day = day;
            entry.read = false;
            entry.claimed = !delivery.letter().hasAttachments();
            entry.params = delivery.params().isEmpty() ? null : new LinkedHashMap<>(delivery.params());
            letters().add(entry);
            if (delivery.key() != null) {
                sent().put(delivery.key(), day);
            }
            MailPolicy.trim(letters(), MailPolicy.MAX_LETTERS);
            return entry;
        }
    }

    /** One delivered letter. */
    public static final class Entry {
        private int number;
        private String letterId;
        private long day;
        private boolean read;
        private boolean claimed;
        private Map<String, String> params;

        public Entry() {}

        /** For tests. */
        @Nonnull
        public static Entry of(int number, @Nonnull String letterId, long day, boolean read, boolean claimed) {
            Entry entry = new Entry();
            entry.number = number;
            entry.letterId = letterId;
            entry.day = day;
            entry.read = read;
            entry.claimed = claimed;
            return entry;
        }

        /** Unique inside one mailbox. */
        public int number() {
            return number;
        }

        @Nonnull
        public String letterId() {
            return letterId == null ? "" : letterId;
        }

        /** The game day it arrived. */
        public long day() {
            return day;
        }

        public boolean isRead() {
            return read;
        }

        public void setRead(boolean value) {
            read = value;
        }

        /** True when there is nothing left to take from the letter. */
        public boolean isClaimed() {
            return claimed;
        }

        public void setClaimed(boolean value) {
            claimed = value;
        }

        @Nonnull
        public Map<String, String> params() {
            return params == null ? Map.of() : params;
        }
    }
}
