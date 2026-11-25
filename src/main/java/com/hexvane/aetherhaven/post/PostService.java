package com.hexvane.aetherhaven.post;

import com.hypixel.hytale.logger.HytaleLogger;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Player mail's send and claim orders (design B.5), free of the game engine. The world side (taking stacks from a bag,
 * giving them, writing the player file) is behind {@link Hands}, so the tables can be proven step by step in tests and
 * with hard kills on a server ({@code /ah test postkill}).
 *
 * <p><b>Send.</b> 1 the caller checks {@link PostRules#checkSend}; 2 the ledger gets a PREPARED entry with the encoded
 * stacks and gold, and the letter text is written pointing at it; 3 on the sender's world thread the stacks and coins
 * leave the bag and the entry id goes in {@code PlayerPostState.outbox}, in one task; 4 the player file is written and
 * awaited; 5 the entry becomes POSTED. The letter is shown to its recipient only from step 5 on
 * ({@link PostStore#isDelivered}). A letter of text only moves nothing and is one write.
 *
 * <p><b>Claim.</b> 1 the caller checks room; 2 the entry becomes CLAIMING under a claim id; 3 the goods enter the bag
 * and the claim id goes in {@code received}, in one task; 4 the player file is written and awaited; 5 CLAIMED. When step
 * 3 moved nothing the claim goes back to WAITING.
 *
 * <p>After a hard stop the player's next join resolves the entry from their file ({@link PostBootstrap}); nothing here
 * needs to run for that.
 */
public final class PostService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** Steps the kill proofs stop at. */
    public static final List<String> KILL_STEPS =
        List.of("send2", "send3", "send4", "send5", "claim2", "claim3", "claim4", "claim5");

    /**
     * Test servers only: called with the step just finished ({@link #KILL_STEPS}). {@code /ah test postkill} sets it to
     * halt the process; unit tests throw from it.
     */
    @Nullable
    public static volatile Consumer<String> killHook;

    @Nullable
    private static volatile PostService live;
    @Nullable
    private static volatile ExecutorService storeThread;

    /** What the world side reports for steps 3 and 4. */
    public enum HandOver {
        /** Step 3 moved nothing (the bag changed, or has no room). */
        NOTHING_MOVED,
        /** Step 3 moved the goods and step 4 wrote the player file. */
        WRITTEN,
        /** Step 3 moved the goods but the player file was not written in time; the next join resolves it. */
        NOT_WRITTEN
    }

    /** The world side of one send or claim. Implementations run on the player's world thread. */
    public interface Hands {
        /**
         * Send steps 3 and 4: re-read the chosen stacks; if any is no longer exactly there, remove nothing and give
         * {@link HandOver#NOTHING_MOVED}. Otherwise remove the stacks and the gold, add {@code entryId} to the outbox, call
         * {@link #step}("send3"), write the player file and give the result.
         */
        @Nonnull
        CompletableFuture<HandOver> handOver(@Nonnull String entryId);

        /**
         * Claim steps 3 and 4: if the goods no longer fit, add nothing and give {@link HandOver#NOTHING_MOVED}. Otherwise
         * add every stack and the gold, add {@code claimId} to the received ids, call {@link #step}("claim3"), write the
         * player file and give the result.
         */
        @Nonnull
        CompletableFuture<HandOver> receive(@Nonnull Custody.Entry entry, @Nonnull String claimId);
    }

    /** What a send asks for. {@code stacks} are {@code MuseumStacks.encode} texts. */
    public record Draft(
        @Nonnull UUID sender,
        @Nonnull String senderName,
        @Nonnull UUID recipient,
        @Nonnull String recipientName,
        @Nonnull String subject,
        @Nonnull String body,
        @Nonnull List<String> stacks,
        int gold
    ) {
        public Draft {
            stacks = stacks == null ? List.of() : List.copyOf(stacks);
        }

        public boolean hasGoods() {
            return !stacks.isEmpty() || gold > 0;
        }
    }

    /** How a send or a claim ended. */
    public enum Outcome {
        /** Done: sent, or taken. */
        DONE,
        /** Nothing moved (the bag changed or filled up). The entry is CANCELLED or WAITING again. */
        NOTHING_MOVED,
        /** The goods moved but the player file was not written in time: PREPARED or CLAIMING until the next join. */
        PENDING,
        /** Another flow holds this entry. */
        BUSY,
        /** Nothing to take: not this player's, already taken, or no goods. */
        NOTHING,
        /** A file could not be written; nothing moved. */
        FAILED
    }

    /** The result of a send. */
    public record SendResult(@Nonnull Outcome outcome, @Nullable String letterId, @Nullable String entryId) {}

    private final CustodyLedger ledger;
    private final PostStore store;
    private final LongSupplier clock;

    public PostService(@Nonnull CustodyLedger ledger, @Nonnull PostStore store, @Nonnull LongSupplier clock) {
        this.ledger = ledger;
        this.store = store;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------------------------------- lifecycle

    /**
     * Opens the letter store beside the ledger and makes the service live. Called from the mail feature's setup after
     * {@code PostBootstrap.register}; does nothing (mail stays text-free) when the post did not start.
     */
    public static void start(@Nonnull Path pluginData) {
        CustodyLedger custody = PostBootstrap.ledger();
        if (custody == null) {
            LOG.atWarning().log("Post: the ledger is not open, so player mail is off");
            return;
        }
        ExecutorService thread = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "Aetherhaven-Post-Letters");
            t.setDaemon(true);
            return t;
        });
        try {
            PostStore letters = PostStore.open(PostBootstrap.folder(pluginData).resolve("letters.json"), thread);
            storeThread = thread;
            live = new PostService(custody, letters, System::currentTimeMillis);
        } catch (IOException e) {
            thread.shutdown();
            LOG.atSevere().withCause(e).log("Post: letters.json and its backup cannot be read; player mail is off");
        }
    }

    /** The live service, or null when the post is off. The ledger it uses is always the live one. */
    @Nullable
    public static PostService live() {
        PostService s = live;
        CustodyLedger now = PostBootstrap.ledger();
        if (s == null || now == null) {
            return null;
        }
        if (now != s.ledger) {
            // The post restarted under us (a plugin reload): follow the new ledger.
            s = new PostService(now, s.store, s.clock);
            live = s;
        }
        return s;
    }

    @Nonnull
    public CustodyLedger ledger() {
        return ledger;
    }

    @Nonnull
    public PostStore store() {
        return store;
    }

    /** Marks a finished step for the kill proofs. */
    public static void step(@Nonnull String name) {
        Consumer<String> hook = killHook;
        if (hook != null) {
            hook.accept(name);
        }
    }

    // ------------------------------------------------------------------------------------------------------------ send

    /** Steps 2 to 5 of a send. The caller has checked every rule (step 1). */
    @Nonnull
    public CompletableFuture<SendResult> send(@Nonnull Draft draft, @Nonnull Hands hands) {
        String letterId = UUID.randomUUID().toString();
        long now = clock.getAsLong();
        if (!draft.hasGoods()) {
            PostStore.Letter letter = new PostStore.Letter(letterId, draft.recipient(), draft.recipientName(), draft.sender(),
                draft.senderName(), draft.subject(), draft.body(), now, null, false, false);
            return store.put(letter)
                .thenApply(l -> new SendResult(Outcome.DONE, letterId, null))
                .exceptionally(error -> {
                    LOG.atWarning().withCause(error).log("Post: a letter could not be written");
                    return new SendResult(Outcome.FAILED, null, null);
                });
        }
        Custody.Draft custody = new Custody.Draft(Custody.Kind.PARCEL, draft.recipient(), draft.sender(), draft.senderName(),
            draft.stacks(), draft.gold(), 0, letterId, null, null);
        // Step 2: the ledger knows the plan (reserved for this flow), then the text is written pointing at it.
        return ledger.create(custody, Custody.State.PREPARED).thenCompose(entry -> {
            step("send2");
            PostStore.Letter letter = new PostStore.Letter(letterId, draft.recipient(), draft.recipientName(), draft.sender(),
                draft.senderName(), draft.subject(), draft.body(), now, entry.id(), false, false);
            return store.put(letter)
                .thenCompose(l -> hands.handOver(entry.id()))
                .thenCompose(handed -> afterHandOver(entry, handed, letterId))
                .handle((result, error) -> {
                    ledger.unreserve(entry.id());
                    if (error != null) {
                        LOG.atWarning().withCause(error).log("Post: send %s stopped; it stays PREPARED for recovery", entry.id());
                        return new SendResult(Outcome.FAILED, letterId, entry.id());
                    }
                    return result;
                });
        }).exceptionally(error -> {
            LOG.atWarning().withCause(error).log("Post: a send could not be prepared; nothing moved");
            return new SendResult(Outcome.FAILED, null, null);
        });
    }

    @Nonnull
    private CompletableFuture<SendResult> afterHandOver(@Nonnull Custody.Entry entry, @Nonnull HandOver handed, @Nonnull String letterId) {
        return switch (handed) {
            case NOTHING_MOVED -> ledger.cancel(entry.id()).thenApply(e -> new SendResult(Outcome.NOTHING_MOVED, letterId, entry.id()));
            // The goods left, the file did not land in time: PREPARED until the sender's next join reads their file.
            case NOT_WRITTEN -> CompletableFuture.completedFuture(new SendResult(Outcome.PENDING, letterId, entry.id()));
            case WRITTEN -> {
                step("send4");
                yield ledger.post(entry.id()).thenApply(e -> {
                    step("send5");
                    return new SendResult(Outcome.DONE, letterId, entry.id());
                });
            }
        };
    }

    // ----------------------------------------------------------------------------------------------------------- claim

    /**
     * Steps 2 to 5 of a claim of a letter's goods by its recipient. The caller has checked the room (step 1).
     */
    @Nonnull
    public CompletableFuture<Outcome> claim(@Nonnull String letterId, @Nonnull UUID claimer, @Nonnull Hands hands) {
        PostStore.Letter letter = store.get(letterId);
        Custody.Entry entry = letter == null ? null : PostStore.entryOf(letter, ledger);
        if (letter == null || entry == null || !claimer.equals(letter.to()) || !claimer.equals(entry.owner())
            || !PostStore.hasParcel(letter, ledger)) {
            return CompletableFuture.completedFuture(Outcome.NOTHING);
        }
        String id = entry.id();
        if (!ledger.tryReserve(id)) {
            return CompletableFuture.completedFuture(Outcome.BUSY);
        }
        CompletableFuture<Outcome> flow;
        try {
            flow = ledger.beginClaim(id).thenCompose(claiming -> {
                step("claim2");
                String claimId = claiming.claimId();
                if (claimId == null) {
                    throw new IllegalStateException("A claim without a claim id");
                }
                return hands.receive(claiming, claimId).thenCompose(handed -> switch (handed) {
                    case NOTHING_MOVED -> ledger.abortClaim(id, claimId).thenApply(e -> Outcome.NOTHING_MOVED);
                    case NOT_WRITTEN -> CompletableFuture.completedFuture(Outcome.PENDING);
                    case WRITTEN -> {
                        step("claim4");
                        yield ledger.finishClaim(id, claimId).thenApply(e -> {
                            step("claim5");
                            return Outcome.DONE;
                        });
                    }
                });
            });
        } catch (RuntimeException e) {
            ledger.unreserve(id);
            throw e;
        }
        return flow.handle((outcome, error) -> {
            ledger.unreserve(id);
            if (error != null) {
                LOG.atWarning().withCause(error).log("Post: claim of %s stopped; recovery settles it at the next join", id);
                return Outcome.FAILED;
            }
            if (outcome == Outcome.DONE && !letter.read()) {
                store.markRead(letterId);
            }
            return outcome;
        });
    }

    // ------------------------------------------------------------------------------------------------------------ reads

    /** The rate-limit and inbox counts for a send check at {@code now}. */
    public int sentSince(@Nonnull UUID sender, long window) {
        return PostRules.countSince(store.sendTimes(sender, ledger), clock.getAsLong(), window);
    }

    /** Player letters waiting for a recipient (counted against the inbox cap). */
    public int waitingFor(@Nonnull UUID recipient) {
        return store.inbox(recipient, ledger).size();
    }

    /** Delivered letters to this player, newest first. */
    @Nonnull
    public List<PostStore.Letter> inbox(@Nonnull UUID player) {
        return store.inbox(player, ledger);
    }

    /** True when the player's mailbox should raise its flag (an unread player letter) . */
    public boolean flagFor(@Nonnull UUID player) {
        return store.hasUnread(player, ledger) || store.hasParcelFor(player, ledger);
    }

    /** True when the player has an unread player letter. */
    public boolean hasUnread(@Nonnull UUID player) {
        return store.hasUnread(player, ledger);
    }

    /** True when a parcel waits for the player. */
    public boolean parcelFor(@Nonnull UUID player) {
        return store.hasParcelFor(player, ledger);
    }

    /** Opens a letter. */
    @Nonnull
    public CompletableFuture<PostStore.Letter> markRead(@Nonnull String letterId) {
        return store.markRead(letterId);
    }

    /** Throws a letter away; refused while it still holds goods to take or is being opened. */
    @Nonnull
    public CompletableFuture<Boolean> delete(@Nonnull String letterId, @Nonnull UUID player) {
        PostStore.Letter letter = store.get(letterId);
        if (letter == null || !player.equals(letter.to())) {
            return CompletableFuture.completedFuture(false);
        }
        Custody.Entry e = PostStore.entryOf(letter, ledger);
        if (e != null && e.holdsGoods()) {
            return CompletableFuture.completedFuture(false);
        }
        return store.markDeleted(letterId).thenApply(l -> true);
    }
}
