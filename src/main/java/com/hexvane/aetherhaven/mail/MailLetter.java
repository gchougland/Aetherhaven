package com.hexvane.aetherhaven.mail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One letter a villager can send, read by Gson from {@code Server/Aetherhaven/Mail/Letters/<id>.json}.
 *
 * <p>The text lives in the lang files. The letter only says who writes, what is enclosed and when it is sent.
 */
public final class MailLetter {
    private String id;
    private String sender;
    private String subjectLangKey;
    private String bodyLangKey;
    private List<Attachment> items;
    private Integer goldCoins;
    private Trigger trigger;
    private Boolean once;

    public MailLetter() {}

    /** For tests and fixtures. */
    @Nonnull
    public static MailLetter of(@Nonnull String id, @Nonnull String sender, @Nonnull Trigger trigger) {
        MailLetter letter = new MailLetter();
        letter.id = id;
        letter.sender = sender;
        letter.subjectLangKey = "aetherhaven_mail.letter." + id + ".subject";
        letter.bodyLangKey = "aetherhaven_mail.letter." + id + ".body";
        letter.trigger = trigger;
        return letter;
    }

    @Nonnull
    public MailLetter withOnce(boolean value) {
        once = value;
        return this;
    }

    @Nonnull
    public MailLetter withGift(@Nonnull String itemId, int count, int gold) {
        items = new ArrayList<>(List.of(new Attachment(itemId, count)));
        goldCoins = gold;
        return this;
    }

    @Nonnull
    public String id() {
        return id == null ? "" : id.trim();
    }

    /** The core villager's role id, for the portrait and the name. */
    @Nonnull
    public String sender() {
        return sender == null ? "" : sender.trim();
    }

    @Nonnull
    public String subjectLangKey() {
        return subjectLangKey == null ? "" : subjectLangKey.trim();
    }

    @Nonnull
    public String bodyLangKey() {
        return bodyLangKey == null ? "" : bodyLangKey.trim();
    }

    @Nonnull
    public List<Attachment> items() {
        if (items == null) {
            return List.of();
        }
        List<Attachment> out = new ArrayList<>(items.size());
        for (Attachment attachment : items) {
            if (attachment != null && !attachment.itemId().isEmpty() && attachment.count() > 0) {
                out.add(attachment);
            }
        }
        return out;
    }

    public int goldCoins() {
        return goldCoins == null ? 0 : Math.max(0, goldCoins);
    }

    public boolean hasAttachments() {
        return goldCoins() > 0 || !items().isEmpty();
    }

    @Nonnull
    public Trigger trigger() {
        return trigger == null ? new Trigger() : trigger;
    }

    /**
     * Whether the letter is sent a single time. Calendar and birthday letters come back every year unless they say
     * otherwise; everything else is sent once unless it says otherwise.
     */
    public boolean once() {
        if (once != null) {
            return once;
        }
        String type = trigger().type();
        return !MailPolicy.SEASON_DAY.equals(type) && !MailPolicy.VILLAGER_BIRTHDAY.equals(type);
    }

    /** Null when the letter can be used, otherwise what is wrong with it. */
    @Nullable
    public String problem() {
        if (id().isEmpty()) {
            return "no id";
        }
        if (sender().isEmpty()) {
            return "no sender";
        }
        if (subjectLangKey().isEmpty() || bodyLangKey().isEmpty()) {
            return "no subject or body";
        }
        Trigger t = trigger();
        switch (t.type()) {
            case MailPolicy.WELCOME:
                return null;
            case MailPolicy.REPUTATION:
                return t.villager().isEmpty() || t.reputation() <= 0 ? "reputation needs villager and reputation" : null;
            case MailPolicy.TOWN_LEVEL:
                return t.townLevel() <= 0 ? "townLevel needs townLevel" : null;
            case MailPolicy.SEASON_DAY:
                return MailPolicy.seasonIndex(t.season()) < 0 || t.day() < 1 || t.day() > MailPolicy.DAYS_PER_SEASON
                    ? "seasonDay needs season and day"
                    : null;
            case MailPolicy.VILLAGER_BIRTHDAY:
                return null;
            case MailPolicy.EVENT:
                return t.event().isEmpty() ? "event needs event" : null;
            default:
                return "unknown trigger " + t.type();
        }
    }

    /** An item enclosed with a letter. */
    public static final class Attachment {
        private String itemId;
        private Integer count;

        public Attachment() {}

        public Attachment(@Nonnull String itemId, int count) {
            this.itemId = itemId;
            this.count = count;
        }

        @Nonnull
        public String itemId() {
            return itemId == null ? "" : itemId.trim();
        }

        public int count() {
            return count == null ? 1 : count;
        }
    }

    /** When a letter is sent. Only the fields its type uses are read. */
    public static final class Trigger {
        private String type;
        private String villager;
        private Integer reputation;
        private Integer townLevel;
        private String season;
        private Integer day;
        private String event;
        private Map<String, String> match;

        public Trigger() {}

        @Nonnull
        public static Trigger welcome() {
            Trigger t = new Trigger();
            t.type = MailPolicy.WELCOME;
            return t;
        }

        @Nonnull
        public static Trigger reputation(@Nonnull String villager, int value) {
            Trigger t = new Trigger();
            t.type = MailPolicy.REPUTATION;
            t.villager = villager;
            t.reputation = value;
            return t;
        }

        @Nonnull
        public static Trigger townLevel(int level) {
            Trigger t = new Trigger();
            t.type = MailPolicy.TOWN_LEVEL;
            t.townLevel = level;
            return t;
        }

        @Nonnull
        public static Trigger seasonDay(@Nonnull String season, int day) {
            Trigger t = new Trigger();
            t.type = MailPolicy.SEASON_DAY;
            t.season = season;
            t.day = day;
            return t;
        }

        @Nonnull
        public static Trigger villagerBirthday(@Nullable String villager) {
            Trigger t = new Trigger();
            t.type = MailPolicy.VILLAGER_BIRTHDAY;
            t.villager = villager;
            return t;
        }

        @Nonnull
        public static Trigger event(@Nonnull String event, @Nonnull Map<String, String> match) {
            Trigger t = new Trigger();
            t.type = MailPolicy.EVENT;
            t.event = event;
            t.match = new LinkedHashMap<>(match);
            return t;
        }

        @Nonnull
        public String type() {
            return type == null ? "" : type.trim();
        }

        @Nonnull
        public String villager() {
            return villager == null ? "" : villager.trim();
        }

        public int reputation() {
            return reputation == null ? 0 : reputation;
        }

        public int townLevel() {
            return townLevel == null ? 0 : townLevel;
        }

        @Nonnull
        public String season() {
            return season == null ? "" : season.trim();
        }

        public int day() {
            return day == null ? 0 : day;
        }

        @Nonnull
        public String event() {
            return event == null ? "" : event.trim();
        }

        @Nonnull
        public Map<String, String> match() {
            return match == null ? Map.of() : match;
        }
    }
}
