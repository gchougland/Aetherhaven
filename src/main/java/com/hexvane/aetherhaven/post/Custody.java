package com.hexvane.aetherhaven.post;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The custody rules, pure (no game engine): what a custody entry is and every move it may make. The store is
 * {@link CustodyLedger}; this class only answers "is this allowed, and what does the entry become".
 *
 * <p>An entry holds goods owed to one player ({@link Entry#owner}): encoded stacks ({@code MuseumStacks.encode}), gold,
 * and the postage that was taken for it. The ledger says what should happen; the player's own file
 * ({@code PlayerPostState}) says whether it did.
 *
 * <p><b>The state machines</b> (design 1.3 and B.5), exactly:
 * <pre>
 *   Send:        PREPARED -> POSTED            PREPARED -> CANCELLED
 *   Claim:       POSTED or WAITING -> CLAIMING -> CLAIMED
 *                                    CLAIMING -> WAITING      (the claim did not land)
 *   Return:      POSTED or WAITING -> RETURNED, and a new WAITING entry for the sender, in one write
 *   Shop return: HELD -> WAITING (once the shop is cleared and saved), then the claim path
 * </pre>
 * The send machine ends at POSTED and the claim machine starts at WAITING; a POSTED entry is a WAITING entry that came by
 * post, so a claim or a return may start from either, and a claim that does not land always goes back to WAITING.
 * CANCELLED, CLAIMED and RETURNED are final. An entry may be created PREPARED (a send), HELD (shop goods while the shop
 * is cleared) or WAITING (anything that never was in a player's bag: an admin gift, a returned letter).
 *
 * <p><b>Where the goods are.</b> In PREPARED they are still in the sender's bag (the entry is only a plan). In POSTED,
 * WAITING, CLAIMING and HELD the ledger holds them. In CANCELLED, CLAIMED and RETURNED it no longer does
 * ({@link #holdsGoods}).
 */
public final class Custody {
    /** What an entry is for. */
    public enum Kind {
        /** Goods in player mail. */
        PARCEL,
        /** Goods from a shop whose lease ended (design A.6). */
        SHOP_RETURN,
        /** A parcel sent back to its sender. Never returned again. */
        MAIL_RETURN,
        /** Put in custody by an admin or the server. */
        ADMIN
    }

    /** Where an entry is in its machine. */
    public enum State {
        PREPARED,
        POSTED,
        CANCELLED,
        HELD,
        WAITING,
        CLAIMING,
        CLAIMED,
        RETURNED
    }

    /** Thrown for a move the machines do not allow. Nothing was changed. */
    public static final class IllegalTransition extends IllegalStateException {
        public IllegalTransition(@Nonnull String message) {
            super(message);
        }
    }

    /**
     * One entry. Immutable; every move returns a new one.
     *
     * @param id unique id (a UUID string)
     * @param kind what it is for
     * @param owner the player the goods are owed to (the recipient of a parcel, the tenant of a shop)
     * @param from the player who sent it, or null (shop goods, the server)
     * @param fromName the sender's name as shown, or null
     * @param stacks the goods, each the text {@code MuseumStacks.encode} wrote; never null
     * @param gold gold coins held, 0 or more
     * @param postage postage taken from the sender with this entry (informational; it is never refunded by the ledger)
     * @param state where it is in its machine
     * @param createdAt when it was created (epoch millis); the 14 day return clock uses this
     * @param stateAt when the state last changed (epoch millis)
     * @param claimId the id of the claim in progress (CLAIMING), or of the claim that landed (CLAIMED); else null
     * @param letterRef the post store letter this belongs to, or null
     * @param note free text for admins and the page ("Returned: Pip did not collect this"), or null
     * @param refs where the goods came from, for the feature that made the entry ({@code worldName}, {@code townId},
     *     {@code plotId} for shop goods; {@code returnOf} for a returned parcel); never null
     */
    public record Entry(
        @Nonnull String id,
        @Nonnull Kind kind,
        @Nonnull UUID owner,
        @Nullable UUID from,
        @Nullable String fromName,
        @Nonnull List<String> stacks,
        int gold,
        int postage,
        @Nonnull State state,
        long createdAt,
        long stateAt,
        @Nullable String claimId,
        @Nullable String letterRef,
        @Nullable String note,
        @Nonnull Map<String, String> refs
    ) {
        public Entry {
            stacks = stacks == null ? List.of() : List.copyOf(stacks);
            refs = refs == null ? Map.of() : Map.copyOf(refs);
            gold = Math.max(0, gold);
            postage = Math.max(0, postage);
        }

        /** True when the ledger holds the goods now ({@link Custody#holdsGoods}). */
        public boolean holdsGoods() {
            return Custody.holdsGoods(state);
        }

        /** True when the owner may start a claim now. */
        public boolean isClaimable() {
            return Custody.isClaimable(state);
        }

        @Nonnull
        Entry with(@Nonnull State next, long now, @Nullable String nextClaimId) {
            return new Entry(id, kind, owner, from, fromName, stacks, gold, postage, next, createdAt, now, nextClaimId,
                letterRef, note, refs);
        }
    }

    /**
     * What a new entry holds. {@code stacks} and {@code refs} may be null (empty).
     */
    public record Draft(
        @Nonnull Kind kind,
        @Nonnull UUID owner,
        @Nullable UUID from,
        @Nullable String fromName,
        @Nullable List<String> stacks,
        int gold,
        int postage,
        @Nullable String letterRef,
        @Nullable String note,
        @Nullable Map<String, String> refs
    ) {}

    /** A return to sender: the original, now RETURNED, and the new WAITING entry owned by the sender. */
    public record Returned(@Nonnull Entry original, @Nonnull Entry back) {}

    /**
     * What join recovery decided for one player.
     *
     * @param changed entries whose state was resolved (PREPARED to POSTED or CANCELLED, CLAIMING to CLAIMED or WAITING)
     * @param pruneOutbox ids to drop from the player's {@code outbox}: their send is settled
     * @param pruneReceived claim ids to drop from the player's {@code received}: their claim is settled
     */
    public record Recovery(@Nonnull List<Entry> changed, @Nonnull Set<String> pruneOutbox, @Nonnull Set<String> pruneReceived) {
        public Recovery {
            changed = List.copyOf(changed);
            pruneOutbox = Set.copyOf(pruneOutbox);
            pruneReceived = Set.copyOf(pruneReceived);
        }

        public boolean isEmpty() {
            return changed.isEmpty() && pruneOutbox.isEmpty() && pruneReceived.isEmpty();
        }
    }

    private static final Map<State, Set<State>> MOVES = new LinkedHashMap<>();

    static {
        MOVES.put(State.PREPARED, EnumSet.of(State.POSTED, State.CANCELLED));
        MOVES.put(State.POSTED, EnumSet.of(State.CLAIMING, State.RETURNED));
        MOVES.put(State.CANCELLED, EnumSet.noneOf(State.class));
        MOVES.put(State.HELD, EnumSet.of(State.WAITING));
        MOVES.put(State.WAITING, EnumSet.of(State.CLAIMING, State.RETURNED));
        MOVES.put(State.CLAIMING, EnumSet.of(State.CLAIMED, State.WAITING));
        MOVES.put(State.CLAIMED, EnumSet.noneOf(State.class));
        MOVES.put(State.RETURNED, EnumSet.noneOf(State.class));
    }

    private static final Set<State> CREATABLE = EnumSet.of(State.PREPARED, State.HELD, State.WAITING);

    private Custody() {}

    /** True when the machines allow {@code from -> to}. */
    public static boolean canMove(@Nonnull State from, @Nonnull State to) {
        return MOVES.get(from).contains(to);
    }

    /** True when the ledger holds the goods in this state. */
    public static boolean holdsGoods(@Nonnull State state) {
        return state == State.POSTED || state == State.WAITING || state == State.CLAIMING || state == State.HELD;
    }

    /** True when a claim (or a return) may start from this state. */
    public static boolean isClaimable(@Nonnull State state) {
        return state == State.POSTED || state == State.WAITING;
    }

    /** True for CANCELLED, CLAIMED and RETURNED. */
    public static boolean isFinal(@Nonnull State state) {
        return MOVES.get(state).isEmpty();
    }

    /** A new entry. {@code initial} must be PREPARED, HELD or WAITING. */
    @Nonnull
    public static Entry create(@Nonnull String id, @Nonnull Draft draft, @Nonnull State initial, long now) {
        if (!CREATABLE.contains(initial)) {
            throw new IllegalTransition("An entry cannot start " + initial);
        }
        if (initial == State.PREPARED && draft.from() == null) {
            throw new IllegalTransition("A send needs a sender");
        }
        return new Entry(id, draft.kind(), draft.owner(), draft.from(), draft.fromName(), draft.stacks(), draft.gold(),
            draft.postage(), initial, now, now, null, draft.letterRef(), draft.note(), draft.refs());
    }

    /**
     * A plain move: PREPARED to POSTED or CANCELLED, HELD to WAITING. Claims use {@link #beginClaim},
     * {@link #finishClaim} and {@link #abortClaim}; returns use {@link #returnToSender}.
     */
    @Nonnull
    public static Entry move(@Nonnull Entry entry, @Nonnull State to, long now) {
        if (to == State.CLAIMING || to == State.CLAIMED || to == State.RETURNED || entry.state() == State.CLAIMING) {
            throw new IllegalTransition("Use the claim or return rules for " + entry.state() + " -> " + to);
        }
        require(entry, to);
        return entry.with(to, now, null);
    }

    /** POSTED or WAITING to CLAIMING, under a new claim id. */
    @Nonnull
    public static Entry beginClaim(@Nonnull Entry entry, @Nonnull String claimId, long now) {
        require(entry, State.CLAIMING);
        return entry.with(State.CLAIMING, now, claimId);
    }

    /** CLAIMING to CLAIMED, only for the claim in progress. The claim id is kept. */
    @Nonnull
    public static Entry finishClaim(@Nonnull Entry entry, @Nonnull String claimId, long now) {
        requireClaim(entry, claimId);
        return entry.with(State.CLAIMED, now, claimId);
    }

    /** CLAIMING back to WAITING, only for the claim in progress: nothing reached the bag. */
    @Nonnull
    public static Entry abortClaim(@Nonnull Entry entry, @Nonnull String claimId, long now) {
        requireClaim(entry, claimId);
        return entry.with(State.WAITING, now, null);
    }

    /**
     * Sends a parcel back: the original becomes RETURNED and a new WAITING entry of kind MAIL_RETURN, with the same
     * goods and no postage, is owed to the sender. Refused for an entry with no sender and for a return (no ping-pong).
     */
    @Nonnull
    public static Returned returnToSender(@Nonnull Entry entry, @Nonnull String newId, long now, @Nullable String note) {
        require(entry, State.RETURNED);
        if (entry.from() == null) {
            throw new IllegalTransition("Entry " + entry.id() + " has no sender to return to");
        }
        if (entry.kind() == Kind.MAIL_RETURN) {
            throw new IllegalTransition("Entry " + entry.id() + " is already a return");
        }
        Map<String, String> refs = new LinkedHashMap<>(entry.refs());
        refs.put("returnOf", entry.id());
        Entry back = new Entry(newId, Kind.MAIL_RETURN, entry.from(), entry.owner(), null, entry.stacks(), entry.gold(), 0,
            State.WAITING, now, now, null, entry.letterRef(), note, refs);
        return new Returned(entry.with(State.RETURNED, now, null), back);
    }

    /**
     * Join recovery for one player, from the ids their own file holds. Run it only when the player's components were
     * just read from their file (the first ready of a connection), never mid-session.
     *
     * <ul>
     *   <li>A PREPARED entry this player sent: its id in {@code outbox} means the stacks left the bag (POSTED); absent
     *       means they are still there (CANCELLED).</li>
     *   <li>A CLAIMING entry owned by this player: its claim id in {@code received} means the goods reached the bag
     *       (CLAIMED); absent means they did not (WAITING).</li>
     *   <li>Entries in {@code reserved} (a flow of this server session is still working on them) are left alone.</li>
     *   <li>Outbox ids whose entry exists and is no longer PREPARED, and received ids whose entry exists and is no
     *       longer CLAIMING under that claim id, are pruned. An id with no entry is kept: it is never guessed away.</li>
     * </ul>
     */
    @Nonnull
    public static Recovery recover(
        @Nonnull Collection<Entry> entries,
        @Nonnull UUID player,
        @Nonnull Set<String> outbox,
        @Nonnull Set<String> received,
        @Nonnull Set<String> reserved,
        long now
    ) {
        List<Entry> changed = new ArrayList<>();
        Map<String, Entry> after = new LinkedHashMap<>();
        for (Entry e : entries) {
            Entry next = e;
            if (!reserved.contains(e.id())) {
                if (e.state() == State.PREPARED && player.equals(e.from())) {
                    next = move(e, outbox.contains(e.id()) ? State.POSTED : State.CANCELLED, now);
                } else if (e.state() == State.CLAIMING && player.equals(e.owner()) && e.claimId() != null) {
                    next = received.contains(e.claimId()) ? finishClaim(e, e.claimId(), now) : abortClaim(e, e.claimId(), now);
                }
            }
            if (next != e) {
                changed.add(next);
            }
            after.put(next.id(), next);
        }
        Set<String> pruneOutbox = new LinkedHashSet<>();
        for (String id : outbox) {
            Entry e = after.get(id);
            if (e != null && e.state() != State.PREPARED) {
                pruneOutbox.add(id);
            }
        }
        Map<String, Entry> byClaim = new LinkedHashMap<>();
        for (Entry e : after.values()) {
            if (e.claimId() != null) {
                byClaim.put(e.claimId(), e);
            }
        }
        Set<String> pruneReceived = new LinkedHashSet<>();
        for (String c : received) {
            Entry e = byClaim.get(c);
            if (e != null && e.state() != State.CLAIMING) {
                pruneReceived.add(c);
            }
        }
        return new Recovery(changed, pruneOutbox, pruneReceived);
    }

    private static void require(@Nonnull Entry entry, @Nonnull State to) {
        if (!canMove(entry.state(), to)) {
            throw new IllegalTransition("Entry " + entry.id() + " cannot go " + entry.state() + " -> " + to);
        }
    }

    private static void requireClaim(@Nonnull Entry entry, @Nonnull String claimId) {
        if (entry.state() != State.CLAIMING) {
            throw new IllegalTransition("Entry " + entry.id() + " is " + entry.state() + ", not CLAIMING");
        }
        if (!claimId.equals(entry.claimId())) {
            throw new IllegalTransition("Entry " + entry.id() + " is being claimed under another claim id");
        }
    }
}
