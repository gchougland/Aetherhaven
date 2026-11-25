package com.hexvane.aetherhaven.post;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The full send and claim tables of design B.5 through {@link PostService}, with a hard stop simulated after every step:
 * whatever was only in memory is lost, the files are opened again, the player's next join runs recovery, and the copies
 * of the goods are counted in the bags (as saved) and the ledger. Exactly one copy every time.
 */
final class PostServiceTest {
    private static final Executor DIRECT = Runnable::run;
    private static final UUID PIP = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID ODO = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String COIN = "Coin";

    @TempDir
    Path dir;

    private final AtomicLong clock = new AtomicLong(1_000_000L);

    /** A stop at a step: everything after it never runs. */
    private static final class Killed extends RuntimeException {
        Killed(String step) {
            super("killed after " + step);
        }
    }

    @AfterEach
    void clearHook() {
        PostService.killHook = null;
    }

    /** A player: a bag and post ids in memory, and the same as last written to their file. */
    private static final class FakePlayer {
        final UUID uuid;
        Map<String, Integer> bag = new LinkedHashMap<>();
        Set<String> outbox = new LinkedHashSet<>();
        Set<String> received = new LinkedHashSet<>();
        Map<String, Integer> savedBag = new LinkedHashMap<>();
        Set<String> savedOutbox = new LinkedHashSet<>();
        Set<String> savedReceived = new LinkedHashSet<>();
        boolean writeFails;
        boolean bagChanges;
        int room = 36;

        FakePlayer(UUID uuid) {
            this.uuid = uuid;
        }

        void save() {
            savedBag = new LinkedHashMap<>(bag);
            savedOutbox = new LinkedHashSet<>(outbox);
            savedReceived = new LinkedHashSet<>(received);
        }

        /** The process died: memory is gone, the player comes back as their file says. */
        void reload() {
            bag = new LinkedHashMap<>(savedBag);
            outbox = new LinkedHashSet<>(savedOutbox);
            received = new LinkedHashSet<>(savedReceived);
        }

        int count(String item) {
            return savedBag.getOrDefault(item, 0);
        }

        PostService.Hands hands(List<String> picked, int gold) {
            FakePlayer me = this;
            return new PostService.Hands() {
                @Override
                public CompletableFuture<PostService.HandOver> handOver(String entryId) {
                    if (me.bagChanges) {
                        return CompletableFuture.completedFuture(PostService.HandOver.NOTHING_MOVED);
                    }
                    for (String s : picked) {
                        String[] p = s.split(":");
                        me.bag.merge(p[0], -Integer.parseInt(p[1]), Integer::sum);
                    }
                    me.bag.merge(COIN, -gold, Integer::sum);
                    me.outbox.add(entryId);
                    PostService.step("send3");
                    return CompletableFuture.completedFuture(write());
                }

                @Override
                public CompletableFuture<PostService.HandOver> receive(Custody.Entry entry, String claimId) {
                    if (me.room < entry.stacks().size() + (entry.gold() > 0 ? 1 : 0)) {
                        return CompletableFuture.completedFuture(PostService.HandOver.NOTHING_MOVED);
                    }
                    for (String s : entry.stacks()) {
                        String[] p = s.split(":");
                        me.bag.merge(p[0], Integer.parseInt(p[1]), Integer::sum);
                    }
                    me.bag.merge(COIN, entry.gold(), Integer::sum);
                    me.received.add(claimId);
                    PostService.step("claim3");
                    return CompletableFuture.completedFuture(write());
                }
            };
        }

        PostService.HandOver write() {
            if (writeFails) {
                return PostService.HandOver.NOT_WRITTEN;
            }
            save();
            return PostService.HandOver.WRITTEN;
        }
    }

    private CustodyLedger ledger;
    private PostStore store;
    private PostService post;

    private void openFiles() throws IOException {
        ledger = CustodyLedger.open(dir.resolve("custody.json"), DIRECT, clock::get);
        store = PostStore.open(dir.resolve("letters.json"), DIRECT);
        post = new PostService(ledger, store, clock::get);
    }

    /** A restart after a hard stop, then the player's join (what {@link PostBootstrap} does on ready). */
    private void restartAndJoin(FakePlayer... players) throws IOException {
        PostService.killHook = null;
        openFiles();
        for (FakePlayer p : players) {
            p.reload();
            Custody.Recovery r = ledger.recover(p.uuid, p.outbox, p.received).join();
            p.outbox.removeAll(r.pruneOutbox());
            p.received.removeAll(r.pruneReceived());
            p.save();
        }
    }

    private static PostService.Draft draft(int iron, int gold) {
        return new PostService.Draft(PIP, "Pip", ODO, "Odo", "Iron", "For the forge", iron > 0 ? List.of(IRON + ":" + iron) : List.of(), gold);
    }

    /** Iron in both saved bags plus iron the ledger holds. */
    private int ironCopies(FakePlayer... players) {
        int n = 0;
        for (FakePlayer p : players) {
            n += p.count(IRON);
        }
        for (Custody.Entry e : ledger.all()) {
            if (e.holdsGoods()) {
                for (String s : e.stacks()) {
                    n += Integer.parseInt(s.split(":")[1]);
                }
            }
        }
        return n;
    }

    private int goldCopies(FakePlayer... players) {
        int n = 0;
        for (FakePlayer p : players) {
            n += p.count(COIN);
        }
        for (Custody.Entry e : ledger.all()) {
            if (e.holdsGoods()) {
                n += e.gold();
            }
        }
        return n;
    }

    private FakePlayer[] twoPlayers() {
        FakePlayer pip = new FakePlayer(PIP);
        pip.bag.put(IRON, 7);
        pip.bag.put(COIN, 40);
        pip.save();
        FakePlayer odo = new FakePlayer(ODO);
        odo.save();
        return new FakePlayer[] {pip, odo};
    }

    @Test
    void aSendAndAClaimWithNoStop() throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        PostService.SendResult sent = post.send(draft(7, 25), p[0].hands(List.of(IRON + ":7"), 25)).join();
        assertEquals(PostService.Outcome.DONE, sent.outcome());
        assertEquals(Custody.State.POSTED, ledger.get(sent.entryId()).state());
        assertEquals(1, post.inbox(ODO).size());
        assertTrue(post.parcelFor(ODO));
        assertTrue(post.flagFor(ODO));
        assertFalse(ledger.isReserved(sent.entryId()), "the reservation is let go");
        assertEquals(PostService.Outcome.DONE, post.claim(sent.letterId(), ODO, p[1].hands(List.of(), 0)).join());
        assertEquals(7, p[1].count(IRON));
        assertEquals(25, p[1].count(COIN));
        assertEquals(15, p[0].count(COIN));
        assertEquals(Custody.State.CLAIMED, ledger.get(sent.entryId()).state());
        assertFalse(post.parcelFor(ODO));
        assertFalse(post.flagFor(ODO), "read and taken: the flag drops");
        assertEquals(7, ironCopies(p));
        assertEquals(40, goldCopies(p));
        assertTrue(post.delete(sent.letterId(), ODO).join());
        assertEquals(0, post.inbox(ODO).size());
    }

    @Test
    void aLetterOfTextOnlyIsOneWrite() throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        PostService.SendResult sent = post.send(draft(0, 0), p[0].hands(List.of(), 0)).join();
        assertEquals(PostService.Outcome.DONE, sent.outcome());
        assertEquals(0, ledger.all().size());
        assertTrue(post.flagFor(ODO));
        assertFalse(post.parcelFor(ODO));
        assertEquals(PostService.Outcome.NOTHING, post.claim(sent.letterId(), ODO, p[1].hands(List.of(), 0)).join());
        post.markRead(sent.letterId()).join();
        assertFalse(post.flagFor(ODO));
    }

    @ParameterizedTest
    @ValueSource(strings = {"send2", "send3", "send4", "send5"})
    void aStopDuringASendLeavesOneCopy(String step) throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        PostService.killHook = s -> {
            if (s.equals(step)) {
                throw new Killed(s);
            }
        };
        post.send(draft(7, 25), p[0].hands(List.of(IRON + ":7"), 25)).join();
        restartAndJoin(p);
        assertEquals(7, ironCopies(p), "iron after a stop at " + step);
        assertEquals(40, goldCopies(p), "gold after a stop at " + step);
        boolean sent = step.equals("send4") || step.equals("send5");
        assertEquals(sent ? 0 : 7, p[0].count(IRON));
        assertEquals(sent ? 1 : 0, post.inbox(ODO).size(), "the letter shows only when the goods left");
        for (Custody.Entry e : ledger.all()) {
            assertTrue(e.state() == Custody.State.POSTED || e.state() == Custody.State.CANCELLED, e.state().toString());
        }
        assertTrue(p[0].outbox.isEmpty(), "settled ids are pruned at the join");
    }

    @ParameterizedTest
    @ValueSource(strings = {"claim2", "claim3", "claim4", "claim5"})
    void aStopDuringAClaimLeavesOneCopy(String step) throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        PostService.SendResult sent = post.send(draft(7, 25), p[0].hands(List.of(IRON + ":7"), 25)).join();
        PostService.killHook = s -> {
            if (s.equals(step)) {
                throw new Killed(s);
            }
        };
        post.claim(sent.letterId(), ODO, p[1].hands(List.of(), 0)).join();
        restartAndJoin(p);
        assertEquals(7, ironCopies(p), "iron after a stop at " + step);
        assertEquals(40, goldCopies(p), "gold after a stop at " + step);
        boolean taken = step.equals("claim4") || step.equals("claim5");
        assertEquals(taken ? 7 : 0, p[1].count(IRON));
        assertEquals(taken ? Custody.State.CLAIMED : Custody.State.WAITING, ledger.get(sent.entryId()).state());
        if (!taken) {
            // Nothing was lost on the way: the parcel can still be taken, once.
            assertEquals(PostService.Outcome.DONE, post.claim(sent.letterId(), ODO, p[1].hands(List.of(), 0)).join());
            assertEquals(7, p[1].count(IRON));
            assertEquals(7, ironCopies(p));
        }
        assertEquals(PostService.Outcome.NOTHING, post.claim(sent.letterId(), ODO, p[1].hands(List.of(), 0)).join(),
            "never twice");
    }

    @Test
    void aBagThatChangedSendsNothing() throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        p[0].bagChanges = true;
        PostService.SendResult sent = post.send(draft(7, 25), p[0].hands(List.of(IRON + ":7"), 25)).join();
        assertEquals(PostService.Outcome.NOTHING_MOVED, sent.outcome());
        assertEquals(Custody.State.CANCELLED, ledger.get(sent.entryId()).state());
        assertEquals(0, post.inbox(ODO).size());
        assertEquals(0, post.sentSince(PIP, PostRules.DAY), "a cancelled send does not count against the limits");
        assertEquals(7, ironCopies(p));
    }

    @Test
    void aPlayerFileThatDidNotLandWaitsForTheJoin() throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        p[0].writeFails = true;
        PostService.SendResult sent = post.send(draft(7, 25), p[0].hands(List.of(IRON + ":7"), 25)).join();
        assertEquals(PostService.Outcome.PENDING, sent.outcome());
        assertEquals(Custody.State.PREPARED, ledger.get(sent.entryId()).state());
        assertFalse(ledger.isReserved(sent.entryId()), "a pending send lets its reservation go");
        assertEquals(0, post.inbox(ODO).size(), "not delivered while PREPARED");
        // The engine's own timer saves the player before they leave.
        p[0].save();
        restartAndJoin(p);
        assertEquals(Custody.State.POSTED, ledger.get(sent.entryId()).state());
        assertEquals(7, ironCopies(p));
        assertEquals(1, post.inbox(ODO).size());
    }

    @Test
    void aFullBagTakesNothing() throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        PostService.SendResult sent = post.send(draft(7, 25), p[0].hands(List.of(IRON + ":7"), 25)).join();
        p[1].room = 0;
        assertEquals(PostService.Outcome.NOTHING_MOVED, post.claim(sent.letterId(), ODO, p[1].hands(List.of(), 0)).join());
        assertEquals(Custody.State.WAITING, ledger.get(sent.entryId()).state());
        assertEquals(0, p[1].count(IRON));
        assertTrue(post.parcelFor(ODO));
        assertFalse(post.delete(sent.letterId(), ODO).join(), "a letter still holding goods cannot be thrown away");
    }

    @Test
    void twoPagesCannotOpenOneParcel() throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        PostService.SendResult sent = post.send(draft(7, 25), p[0].hands(List.of(IRON + ":7"), 25)).join();
        assertTrue(ledger.tryReserve(sent.entryId()));
        assertEquals(PostService.Outcome.BUSY, post.claim(sent.letterId(), ODO, p[1].hands(List.of(), 0)).join());
        ledger.unreserve(sent.entryId());
        assertEquals(PostService.Outcome.NOTHING, post.claim(sent.letterId(), PIP, p[0].hands(List.of(), 0)).join(),
            "only the recipient may take it");
    }

    @Test
    void sendsCountAgainstTheLimits() throws IOException {
        openFiles();
        FakePlayer[] p = twoPlayers();
        for (int i = 0; i < 3; i++) {
            post.send(draft(0, 0), p[0].hands(List.of(), 0)).join();
            clock.addAndGet(PostRules.HOUR / 2);
        }
        assertEquals(2, post.sentSince(PIP, PostRules.HOUR));
        assertEquals(3, post.sentSince(PIP, PostRules.DAY));
        assertEquals(3, post.waitingFor(ODO));
        assertNotNull(store.file());
    }
}
