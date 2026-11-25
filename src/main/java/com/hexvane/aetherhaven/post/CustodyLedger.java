package com.hexvane.aetherhaven.post;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import java.util.function.UnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The custody ledger: every {@link Custody.Entry} on the server, saved in {@code <pluginData>/post/custody.json}.
 * Server-wide and keyed by player, because players move between worlds and towns are saved per world. Free of the game
 * engine. Get the live one from {@link PostBootstrap#ledger()}.
 *
 * <p><b>Reads</b> ({@link #get}, {@link #ownedBy}, ...) are safe from any thread and return the state as last written to
 * disk.
 *
 * <p><b>Writes</b> run one at a time on the post's own IO thread. Each applies the {@link Custody} rules, writes the
 * whole ledger with {@link CustodyFile#writeAtomic} (fsync, {@code .bak}) and only then publishes the new state. The
 * returned future completes after the write is on disk, or exceptionally ({@link Custody.IllegalTransition} for a
 * refused move, an {@link IOException} when the disk refused; in both cases nothing changed). A change that changes
 * nothing writes nothing. Never debounced. Never
 * wait on these futures on a world thread with {@code join()}: continue with {@code thenAccept} and hop back with
 * {@code world.execute}.
 *
 * <p><b>Reservations.</b> A flow (a claim, a return, a shop handing goods back) calls {@link #tryReserve} on an entry
 * before it starts and {@link #unreserve} in a {@code finally} when it ends ({@link #create} of a PREPARED or HELD entry
 * reserves it for the caller), so two pages cannot claim one parcel and
 * join recovery leaves a running flow alone. Reservations live in memory only; a restart clears them, which is right,
 * because no flow survives a restart.
 *
 * <p><b>The send order</b> (B.5) with this API: check everything; {@link #create} PREPARED; on the world thread remove
 * the stacks and add the id to {@code PlayerPostState.outbox} in one task; {@code PlayerFileCommit.writeNow}; when it
 * reports true, {@link #post}; when step 3 removed nothing, {@link #cancel}; when the player write failed, leave it
 * PREPARED for recovery. <b>The claim order:</b> check room; {@link #beginClaim}; add the goods and
 * {@code PlayerPostState.received} the claim id in one task; {@code PlayerFileCommit.writeNow}; then
 * {@link #finishClaim}, or {@link #abortClaim} when nothing was added.
 */
public final class CustodyLedger {
    private final Path file;
    private final Executor io;
    private final LongSupplier clock;
    /** The state on disk. Replaced whole after each successful write. */
    private volatile Map<String, Custody.Entry> entries;
    private volatile long revision;
    private final Set<String> reserved = ConcurrentHashMap.newKeySet();

    private CustodyLedger(@Nonnull Path file, @Nonnull Executor io, @Nonnull LongSupplier clock, @Nonnull CustodyFile.Ledger saved) {
        this.file = file;
        this.io = io;
        this.clock = clock;
        Map<String, Custody.Entry> map = new LinkedHashMap<>();
        for (Custody.Entry e : saved.entries()) {
            map.put(e.id(), e);
        }
        this.entries = Collections.unmodifiableMap(map);
        this.revision = saved.revision();
    }

    /**
     * Loads the ledger (falling back to its {@code .bak}). Throws when a file exists and neither copy can be read: the
     * post must then stay off rather than start empty and forget what is owed.
     *
     * @param io the single thread every write runs on
     * @param clock epoch millis
     */
    @Nonnull
    public static CustodyLedger open(@Nonnull Path file, @Nonnull Executor io, @Nonnull LongSupplier clock) throws IOException {
        return new CustodyLedger(file, io, clock, CustodyFile.loadLedger(file));
    }

    @Nonnull
    public Path file() {
        return file;
    }

    /** How many writes this ledger has had since it was first created. */
    public long revision() {
        return revision;
    }

    // ------------------------------------------------------------------------------------------------------------ reads

    @Nullable
    public Custody.Entry get(@Nonnull String id) {
        return entries.get(id);
    }

    /** Every entry, oldest first. */
    @Nonnull
    public List<Custody.Entry> all() {
        return List.copyOf(entries.values());
    }

    /** Entries owed to this player, in every state. */
    @Nonnull
    public List<Custody.Entry> ownedBy(@Nonnull UUID player) {
        List<Custody.Entry> out = new ArrayList<>();
        for (Custody.Entry e : entries.values()) {
            if (player.equals(e.owner())) {
                out.add(e);
            }
        }
        return out;
    }

    /** Entries this player sent, in every state. */
    @Nonnull
    public List<Custody.Entry> sentBy(@Nonnull UUID player) {
        List<Custody.Entry> out = new ArrayList<>();
        for (Custody.Entry e : entries.values()) {
            if (player.equals(e.from())) {
                out.add(e);
            }
        }
        return out;
    }

    /** Entries this player can claim now (POSTED or WAITING). */
    @Nonnull
    public List<Custody.Entry> claimableBy(@Nonnull UUID player) {
        List<Custody.Entry> out = new ArrayList<>();
        for (Custody.Entry e : entries.values()) {
            if (player.equals(e.owner()) && e.isClaimable()) {
                out.add(e);
            }
        }
        return out;
    }

    /** True when something waits for this player (for the mailbox parcel and flag). */
    public boolean hasClaimable(@Nonnull UUID player) {
        for (Custody.Entry e : entries.values()) {
            if (player.equals(e.owner()) && e.isClaimable()) {
                return true;
            }
        }
        return false;
    }

    /** Entries in any of these states. */
    @Nonnull
    public List<Custody.Entry> inState(@Nonnull Custody.State first, @Nonnull Custody.State... rest) {
        EnumSet<Custody.State> wanted = EnumSet.of(first, rest);
        List<Custody.Entry> out = new ArrayList<>();
        for (Custody.Entry e : entries.values()) {
            if (wanted.contains(e.state())) {
                out.add(e);
            }
        }
        return out;
    }

    /** PREPARED, CLAIMING and HELD entries whose state is older than this many millis (for {@code /ah mail pending}). */
    @Nonnull
    public List<Custody.Entry> unsettledOlderThan(long millis) {
        long cutoff = clock.getAsLong() - millis;
        List<Custody.Entry> out = new ArrayList<>();
        for (Custody.Entry e : inState(Custody.State.PREPARED, Custody.State.CLAIMING, Custody.State.HELD)) {
            if (e.stateAt() <= cutoff) {
                out.add(e);
            }
        }
        return out;
    }

    // ----------------------------------------------------------------------------------------------------- reservations

    /** Takes the in-memory reservation on an entry; false when another flow holds it. */
    public boolean tryReserve(@Nonnull String id) {
        return reserved.add(id);
    }

    public void unreserve(@Nonnull String id) {
        reserved.remove(id);
    }

    public boolean isReserved(@Nonnull String id) {
        return reserved.contains(id);
    }

    // ----------------------------------------------------------------------------------------------------------- writes

    /**
     * Creates an entry in PREPARED (a send), HELD (shop goods) or WAITING. The id is a new random UUID.
     *
     * <p>A PREPARED or HELD entry comes back <b>already reserved</b> for the caller's flow (taken before it reached
     * disk, so join recovery never sees it unreserved); the flow calls {@link #unreserve} in a {@code finally} when it
     * ends. If the write fails, the reservation is dropped here.
     */
    @Nonnull
    public CompletableFuture<Custody.Entry> create(@Nonnull Custody.Draft draft, @Nonnull Custody.State initial) {
        String id = UUID.randomUUID().toString();
        boolean reserve = initial == Custody.State.PREPARED || initial == Custody.State.HELD;
        CompletableFuture<Custody.Entry> created = write(map -> {
            Custody.Entry e = Custody.create(id, draft, initial, clock.getAsLong());
            if (reserve) {
                reserved.add(id);
            }
            map.put(id, e);
            return e;
        });
        if (reserve) {
            created.whenComplete((e, error) -> {
                if (error != null) {
                    reserved.remove(id);
                }
            });
        }
        return created;
    }

    /** PREPARED to POSTED: the sender's file holds the id, so the stacks have left them. */
    @Nonnull
    public CompletableFuture<Custody.Entry> post(@Nonnull String id) {
        return move(id, Custody.State.POSTED);
    }

    /** PREPARED to CANCELLED: nothing left the sender's bag. */
    @Nonnull
    public CompletableFuture<Custody.Entry> cancel(@Nonnull String id) {
        return move(id, Custody.State.CANCELLED);
    }

    /** HELD to WAITING: the shop copy is cleared and saved, so the owner may claim. */
    @Nonnull
    public CompletableFuture<Custody.Entry> release(@Nonnull String id) {
        return move(id, Custody.State.WAITING);
    }

    /** POSTED or WAITING to CLAIMING under a new claim id ({@link Custody.Entry#claimId}). */
    @Nonnull
    public CompletableFuture<Custody.Entry> beginClaim(@Nonnull String id) {
        String claimId = UUID.randomUUID().toString();
        return update(id, e -> Custody.beginClaim(e, claimId, clock.getAsLong()));
    }

    /** CLAIMING to CLAIMED: the owner's file holds the claim id, so the goods are in their bag. */
    @Nonnull
    public CompletableFuture<Custody.Entry> finishClaim(@Nonnull String id, @Nonnull String claimId) {
        return update(id, e -> Custody.finishClaim(e, claimId, clock.getAsLong()));
    }

    /** CLAIMING back to WAITING: nothing reached the bag. */
    @Nonnull
    public CompletableFuture<Custody.Entry> abortClaim(@Nonnull String id, @Nonnull String claimId) {
        return update(id, e -> Custody.abortClaim(e, claimId, clock.getAsLong()));
    }

    /** Sends a parcel back in one write: the original becomes RETURNED, a new WAITING entry is owed to the sender. */
    @Nonnull
    public CompletableFuture<Custody.Returned> returnToSender(@Nonnull String id, @Nullable String note) {
        String newId = UUID.randomUUID().toString();
        return write(map -> {
            Custody.Entry e = require(map, id);
            Custody.Returned r = Custody.returnToSender(e, newId, clock.getAsLong(), note);
            map.put(id, r.original());
            map.put(newId, r.back());
            return r;
        });
    }

    /**
     * Join recovery for one player ({@link Custody#recover}), applied in one write. The caller then drops
     * {@link Custody.Recovery#pruneOutbox} and {@link Custody.Recovery#pruneReceived} from the player's
     * {@code PlayerPostState} on their world thread. {@link PostBootstrap} does this on the first ready of every
     * connection; features need not call it.
     */
    @Nonnull
    public CompletableFuture<Custody.Recovery> recover(@Nonnull UUID player, @Nonnull Set<String> outbox, @Nonnull Set<String> received) {
        Set<String> outboxCopy = Set.copyOf(outbox);
        Set<String> receivedCopy = Set.copyOf(received);
        return write(map -> {
            Custody.Recovery plan =
                Custody.recover(map.values(), player, outboxCopy, receivedCopy, Set.copyOf(reserved), clock.getAsLong());
            for (Custody.Entry e : plan.changed()) {
                map.put(e.id(), e);
            }
            return plan;
        });
    }

    /** Removes final entries (CANCELLED, CLAIMED, RETURNED) whose state is older than the cutoff (epoch millis). */
    @Nonnull
    public CompletableFuture<Integer> purgeFinalBefore(long cutoff) {
        return write(map -> {
            int removed = 0;
            for (var it = map.values().iterator(); it.hasNext(); ) {
                Custody.Entry e = it.next();
                if (Custody.isFinal(e.state()) && e.stateAt() < cutoff) {
                    it.remove();
                    removed++;
                }
            }
            return removed;
        });
    }

    /** Completes when every write queued before it has finished. */
    @Nonnull
    public CompletableFuture<Void> flush() {
        return CompletableFuture.runAsync(() -> {}, io);
    }

    // ---------------------------------------------------------------------------------------------------------- inside

    private interface Change<T> {
        T apply(Map<String, Custody.Entry> map);
    }

    @Nonnull
    private CompletableFuture<Custody.Entry> move(@Nonnull String id, @Nonnull Custody.State to) {
        return update(id, e -> Custody.move(e, to, clock.getAsLong()));
    }

    @Nonnull
    private CompletableFuture<Custody.Entry> update(@Nonnull String id, @Nonnull UnaryOperator<Custody.Entry> rule) {
        return write(map -> {
            Custody.Entry next = rule.apply(require(map, id));
            map.put(id, next);
            return next;
        });
    }

    @Nonnull
    private <T> CompletableFuture<T> write(@Nonnull Change<T> change) {
        CompletableFuture<T> done = new CompletableFuture<>();
        try {
            io.execute(() -> {
                try {
                    Map<String, Custody.Entry> map = new LinkedHashMap<>(entries);
                    T result = change.apply(map);
                    if (!map.equals(entries)) {
                        commit(map);
                    }
                    done.complete(result);
                } catch (java.io.UncheckedIOException e) {
                    done.completeExceptionally(e.getCause());
                } catch (Throwable t) {
                    done.completeExceptionally(t);
                }
            });
        } catch (RuntimeException rejected) {
            done.completeExceptionally(rejected);
        }
        return done;
    }

    /** Writes the map to disk, then publishes it. Runs on the IO thread. */
    private void commit(@Nonnull Map<String, Custody.Entry> map) {
        long next = revision + 1;
        try {
            CustodyFile.saveLedger(file, next, map.values());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        entries = Collections.unmodifiableMap(map);
        revision = next;
    }

    @Nonnull
    private static Custody.Entry require(@Nonnull Map<String, Custody.Entry> map, @Nonnull String id) {
        Custody.Entry e = map.get(id);
        if (e == null) {
            throw new Custody.IllegalTransition("No custody entry " + id);
        }
        return e;
    }
}
