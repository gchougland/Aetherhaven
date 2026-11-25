package com.hexvane.aetherhaven.post;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rules of player mail (design B.4), pure: who may write to whom, what a letter may hold, the spam limits, and the
 * room a claim needs. No postage (decided by the owner, 2026-11-25). Every refusal leaves everything where it was: the
 * caller checks first and moves nothing when a rule says no.
 */
public final class PostRules {
    /** Longest subject (design B.2). */
    public static final int SUBJECT_MAX = 40;
    /** Longest message (design B.2). */
    public static final int BODY_MAX = 400;
    /** Gold is enclosed in steps of this many coins. */
    public static final int GOLD_STEP = 5;
    /** The most gold one letter may carry. */
    public static final int GOLD_MAX = 5000;
    /** One hour and one day, in millis. */
    public static final long HOUR = 3_600_000L;
    public static final long DAY = 86_400_000L;

    /** Item ids that never travel by post: plot tokens and the charter. */
    private static final List<String> NEVER_TRAVEL_PREFIXES = List.of("Aetherhaven_Plot_Token", "Aetherhaven_Charter");
    /** Item tag values (any tag key) that mark a stack that cannot leave its owner. */
    private static final Set<String> NEVER_TRAVEL_TAGS = Set.of("quest", "questitem", "untradeable", "untradable", "soulbound");

    private PostRules() {}

    /** Why a send or a claim was refused. Each has a line in {@code aetherhaven_mail.lang} under {@code refuse.}. */
    public enum Refusal {
        /** Player mail is switched off on this server ({@code PlayerMailEnabled}). */
        DISABLED("disabled"),
        /** The post's files could not be read; nothing can be sent until an admin repairs them. */
        UNAVAILABLE("unavailable"),
        NO_NAME("noName"),
        /** Nobody of that name has ever joined this server. */
        UNKNOWN_NAME("unknownName"),
        SELF("self"),
        /** The recipient blocks the sender. The sender is told only "not taking letters from you". */
        BLOCKED("blocked"),
        EMPTY_SUBJECT("emptySubject"),
        SUBJECT_TOO_LONG("subjectTooLong"),
        BODY_TOO_LONG("bodyTooLong"),
        TOO_MANY_STACKS("tooManyStacks"),
        /** A plot token, the charter or a quest item. */
        CANNOT_TRAVEL("cannotTravel"),
        EMPTY_STACK("emptyStack"),
        /** Gold below zero, above the cap or not in steps of {@link #GOLD_STEP}. */
        BAD_GOLD("badGold"),
        NOT_ENOUGH_GOLD("notEnoughGold"),
        HOURLY_LIMIT("hourlyLimit"),
        DAILY_LIMIT("dailyLimit"),
        /** The recipient already has the most waiting letters a mailbox holds. */
        INBOX_FULL("inboxFull"),
        /** The bag changed between the check and the hand-over (design B.5, step 3). */
        BAG_CHANGED("bagChanged"),
        /** Another page is already sending or claiming this. */
        BUSY("busy"),
        /** Claim: there is no room in the bag for everything (design B.2: "Make room for 3 stacks first"). */
        NO_ROOM("noRoom"),
        /** Claim: not this player's letter, or nothing left to take. */
        NOTHING_TO_TAKE("nothingToTake"),
        /** Claim: the parcel is being opened (a claim left by a hard stop; resolved at the next join). */
        BEING_OPENED("beingOpened");

        private final String key;

        Refusal(@Nonnull String key) {
            this.key = key;
        }

        /** The lang key under {@code aetherhaven_mail.}. */
        @Nonnull
        public String langKey() {
            return "refuse." + key;
        }
    }

    /**
     * The limits, from config.
     *
     * @param maxStacks stacks per letter (design: 4)
     * @param sendsPerHour sends per player per real hour (10)
     * @param sendsPerDay sends per player per real day (30)
     * @param inboxCap waiting player letters per recipient (40)
     */
    public record Limits(int maxStacks, int sendsPerHour, int sendsPerDay, int inboxCap) {
        public static final Limits DEFAULTS = new Limits(4, 10, 30, 40);

        public Limits {
            // The Write tab has four slots.
            maxStacks = clamp(maxStacks, 0, 4);
            sendsPerHour = Math.max(1, sendsPerHour);
            sendsPerDay = Math.max(1, sendsPerDay);
            inboxCap = Math.max(1, inboxCap);
        }
    }

    /**
     * One enclosed stack as the sender chose it.
     *
     * @param itemId the item
     * @param quantity how many of the stack go in the letter
     * @param tags lower-cased item tag values (any key), for {@link #canTravel}
     */
    public record Enclosure(@Nonnull String itemId, int quantity, @Nonnull Set<String> tags) {
        public Enclosure {
            tags = tags == null ? Set.of() : Set.copyOf(tags);
        }
    }

    /**
     * Everything a send is judged on, read at step 1.
     *
     * @param enabled {@code PlayerMailEnabled}
     * @param postReady the ledger, the directory and the post store are all open
     * @param sender who writes
     * @param typedName what was typed in the To field
     * @param recipient the player that name means, or null when nobody ever had it
     * @param recipientBlocksSender from the directory (works while the recipient is offline)
     * @param subject cleaned subject
     * @param body cleaned message
     * @param enclosures the stacks, at most {@link Limits#maxStacks}
     * @param gold coins enclosed
     * @param goldInBag coins the sender carries
     * @param sentLastHour this sender's sends in the last hour
     * @param sentLastDay this sender's sends in the last day
     * @param recipientWaiting player letters already waiting for the recipient
     */
    public record SendCheck(
        boolean enabled,
        boolean postReady,
        @Nonnull UUID sender,
        @Nullable String typedName,
        @Nullable UUID recipient,
        boolean recipientBlocksSender,
        @Nonnull String subject,
        @Nonnull String body,
        @Nonnull List<Enclosure> enclosures,
        int gold,
        long goldInBag,
        int sentLastHour,
        int sentLastDay,
        int recipientWaiting
    ) {
        public SendCheck {
            enclosures = enclosures == null ? List.of() : List.copyOf(enclosures);
        }
    }

    /** The first rule a send breaks, in the order a player would want to hear them, or null when it may go. */
    @Nullable
    public static Refusal checkSend(@Nonnull SendCheck c, @Nonnull Limits limits) {
        if (!c.enabled()) {
            return Refusal.DISABLED;
        }
        if (!c.postReady()) {
            return Refusal.UNAVAILABLE;
        }
        if (c.typedName() == null || c.typedName().isBlank()) {
            return Refusal.NO_NAME;
        }
        if (c.recipient() == null) {
            return Refusal.UNKNOWN_NAME;
        }
        if (c.recipient().equals(c.sender())) {
            return Refusal.SELF;
        }
        if (c.subject().isBlank()) {
            return Refusal.EMPTY_SUBJECT;
        }
        if (c.subject().length() > SUBJECT_MAX) {
            return Refusal.SUBJECT_TOO_LONG;
        }
        if (c.body().length() > BODY_MAX) {
            return Refusal.BODY_TOO_LONG;
        }
        if (c.enclosures().size() > limits.maxStacks()) {
            return Refusal.TOO_MANY_STACKS;
        }
        for (Enclosure e : c.enclosures()) {
            if (e.quantity() <= 0 || e.itemId().isBlank()) {
                return Refusal.EMPTY_STACK;
            }
            if (!canTravel(e.itemId(), e.tags())) {
                return Refusal.CANNOT_TRAVEL;
            }
        }
        if (c.gold() < 0 || c.gold() > GOLD_MAX || c.gold() % GOLD_STEP != 0) {
            return Refusal.BAD_GOLD;
        }
        if (c.gold() > c.goldInBag()) {
            return Refusal.NOT_ENOUGH_GOLD;
        }
        if (c.sentLastHour() >= limits.sendsPerHour()) {
            return Refusal.HOURLY_LIMIT;
        }
        if (c.sentLastDay() >= limits.sendsPerDay()) {
            return Refusal.DAILY_LIMIT;
        }
        // Blocked is told after the sender's own mistakes, and as plainly as a full mailbox would be.
        if (c.recipientBlocksSender()) {
            return Refusal.BLOCKED;
        }
        if (c.recipientWaiting() >= limits.inboxCap()) {
            return Refusal.INBOX_FULL;
        }
        return null;
    }

    /** False for plot tokens, the charter, and items tagged as quest or untradeable items. */
    public static boolean canTravel(@Nonnull String itemId, @Nonnull Set<String> tags) {
        for (String prefix : NEVER_TRAVEL_PREFIXES) {
            if (itemId.startsWith(prefix)) {
                return false;
            }
        }
        for (String tag : tags) {
            if (tag != null && NEVER_TRAVEL_TAGS.contains(tag.toLowerCase(Locale.ROOT).replace("_", ""))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Plain text: control characters and markup brackets removed, spaces collapsed at the ends. Line breaks are kept
     * only when {@code multiline}.
     */
    @Nonnull
    public static String clean(@Nullable String raw, boolean multiline) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '\r') {
                continue;
            }
            if (ch == '\n') {
                out.append(multiline ? '\n' : ' ');
            } else if (ch == '\t') {
                out.append(' ');
            } else if (Character.isISOControl(ch) || ch == '<' || ch == '>' || ch == '{' || ch == '}') {
                // Formatting is stripped (design B.4); braces would read as message parameters.
                continue;
            } else {
                out.append(ch);
            }
        }
        return out.toString().strip();
    }

    /** Sends counted against the limits: those at or after {@code now - window}. */
    public static int countSince(@Nonnull List<Long> sentAt, long now, long window) {
        int n = 0;
        for (long t : sentAt) {
            if (t >= now - window) {
                n++;
            }
        }
        return n;
    }

    /** The next gold amount after pressing minus or plus, kept to steps and within what the bag holds. */
    public static int stepGold(int current, int direction, long goldInBag) {
        long cap = Math.min(GOLD_MAX, Math.max(0L, goldInBag));
        long next = (long) current + (long) Integer.signum(direction) * GOLD_STEP;
        next = Math.max(0L, Math.min(cap - cap % GOLD_STEP, next));
        return (int) next;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
