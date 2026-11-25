package com.hexvane.aetherhaven.post;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hypixel.hytale.codec.ExtraInfo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The custody rules, the ledger on disk, and the kill proofs of the send and claim orders (design 1.3, B.5). */
final class CustodyTest {
    private static final Executor DIRECT = Runnable::run;
    private static final UUID PIP = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID ODO = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final String GOODS = "{\"Id\":\"Ingredient_Bar_Iron\",\"Quantity\":7}";

    @TempDir
    Path dir;

    private final AtomicLong clock = new AtomicLong(1_000_000L);

    @AfterEach
    void clearHook() {
        CustodyFile.afterStep = null;
    }

    private CustodyLedger open() throws IOException {
        return CustodyLedger.open(dir.resolve("custody.json"), DIRECT, clock::get);
    }

    private static Custody.Draft parcel(UUID from, UUID to) {
        return new Custody.Draft(Custody.Kind.PARCEL, to, from, "Pip", List.of(GOODS), 25, 10, "letter-1", null, null);
    }

    private static <T> T get(CompletableFuture<T> f) {
        return f.join();
    }

    private static Throwable failure(CompletableFuture<?> f) {
        CompletionException e = assertThrows(CompletionException.class, f::join);
        return e.getCause();
    }

    // ------------------------------------------------------------------------------------------------- the machines

    @Test
    void theTableIsExactlyTheDesign() {
        Map<Custody.State, Set<Custody.State>> expected = Map.of(
            Custody.State.PREPARED, EnumSet.of(Custody.State.POSTED, Custody.State.CANCELLED),
            Custody.State.POSTED, EnumSet.of(Custody.State.CLAIMING, Custody.State.RETURNED),
            Custody.State.CANCELLED, EnumSet.noneOf(Custody.State.class),
            Custody.State.HELD, EnumSet.of(Custody.State.WAITING),
            Custody.State.WAITING, EnumSet.of(Custody.State.CLAIMING, Custody.State.RETURNED),
            Custody.State.CLAIMING, EnumSet.of(Custody.State.CLAIMED, Custody.State.WAITING),
            Custody.State.CLAIMED, EnumSet.noneOf(Custody.State.class),
            Custody.State.RETURNED, EnumSet.noneOf(Custody.State.class));
        for (Custody.State from : Custody.State.values()) {
            for (Custody.State to : Custody.State.values()) {
                assertEquals(expected.get(from).contains(to), Custody.canMove(from, to), from + " -> " + to);
            }
        }
        assertTrue(Custody.holdsGoods(Custody.State.POSTED));
        assertTrue(Custody.holdsGoods(Custody.State.HELD));
        assertFalse(Custody.holdsGoods(Custody.State.PREPARED));
        assertFalse(Custody.holdsGoods(Custody.State.RETURNED));
    }

    @ParameterizedTest
    @EnumSource(Custody.State.class)
    void onlyPreparedHeldAndWaitingCanStart(Custody.State initial) {
        boolean allowed = initial == Custody.State.PREPARED || initial == Custody.State.HELD || initial == Custody.State.WAITING;
        if (allowed) {
            assertEquals(initial, Custody.create("e", parcel(PIP, ODO), initial, 1).state());
        } else {
            assertThrows(Custody.IllegalTransition.class, () -> Custody.create("e", parcel(PIP, ODO), initial, 1));
        }
    }

    @Test
    void aSendNeedsASender() {
        Custody.Draft noSender = new Custody.Draft(Custody.Kind.ADMIN, ODO, null, null, List.of(GOODS), 0, 0, null, null, null);
        assertThrows(Custody.IllegalTransition.class, () -> Custody.create("e", noSender, Custody.State.PREPARED, 1));
        assertEquals(Custody.State.WAITING, Custody.create("e", noSender, Custody.State.WAITING, 1).state());
    }

    @Test
    void plainMovesRefuseClaimAndReturnShortcuts() {
        Custody.Entry waiting = Custody.create("e", parcel(PIP, ODO), Custody.State.WAITING, 1);
        assertThrows(Custody.IllegalTransition.class, () -> Custody.move(waiting, Custody.State.CLAIMING, 2));
        assertThrows(Custody.IllegalTransition.class, () -> Custody.move(waiting, Custody.State.RETURNED, 2));
        Custody.Entry claiming = Custody.beginClaim(waiting, "c1", 2);
        assertThrows(Custody.IllegalTransition.class, () -> Custody.move(claiming, Custody.State.WAITING, 3));
        assertThrows(Custody.IllegalTransition.class, () -> Custody.finishClaim(claiming, "other", 3));
        assertThrows(Custody.IllegalTransition.class, () -> Custody.abortClaim(claiming, "other", 3));
        assertEquals(Custody.State.CLAIMED, Custody.finishClaim(claiming, "c1", 3).state());
        assertEquals("c1", Custody.finishClaim(claiming, "c1", 3).claimId());
        Custody.Entry aborted = Custody.abortClaim(claiming, "c1", 3);
        assertEquals(Custody.State.WAITING, aborted.state());
        assertNull(aborted.claimId());
    }

    // ------------------------------------------------------------------------------------------------- the ledger

    @Test
    void sendThenClaimEndToEndAndEveryIllegalMoveIsRefused() throws IOException {
        CustodyLedger ledger = open();
        Custody.Entry e = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED));
        String id = e.id();
        assertEquals(Custody.State.PREPARED, e.state());

        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.beginClaim(id)), "PREPARED cannot be claimed");
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.release(id)));
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.returnToSender(id, null)));
        assertEquals(Custody.State.POSTED, get(ledger.post(id)).state());
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.post(id)), "POSTED twice");
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.cancel(id)), "POSTED cannot be cancelled");
        assertTrue(ledger.hasClaimable(ODO));
        assertFalse(ledger.hasClaimable(PIP));

        long before = ledger.revision();
        Custody.Entry claiming = get(ledger.beginClaim(id));
        assertEquals(before + 1, ledger.revision());
        assertNotNull(claiming.claimId());
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.beginClaim(id)), "two claims at once");
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.returnToSender(id, null)), "CLAIMING cannot return");
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.finishClaim(id, "wrong")));
        assertEquals(before + 1, ledger.revision(), "a refused move writes nothing");

        assertEquals(Custody.State.WAITING, get(ledger.abortClaim(id, claiming.claimId())).state());
        Custody.Entry again = get(ledger.beginClaim(id));
        Custody.Entry claimed = get(ledger.finishClaim(id, again.claimId()));
        assertEquals(Custody.State.CLAIMED, claimed.state());
        for (CompletableFuture<?> f : List.of(ledger.beginClaim(id), ledger.post(id), ledger.cancel(id), ledger.release(id),
            ledger.returnToSender(id, null), ledger.abortClaim(id, again.claimId()))) {
            assertInstanceOf(Custody.IllegalTransition.class, failure(f), "CLAIMED is final");
        }
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.post("no-such-id")));
        assertEquals(Custody.State.CLAIMED, open().get(id).state());
    }

    @Test
    void cancelIsFinal() throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        assertEquals(Custody.State.CANCELLED, get(ledger.cancel(id)).state());
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.post(id)));
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.beginClaim(id)));
    }

    @Test
    void returnToSenderIsOneWriteAndNeverPingPongs() throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        get(ledger.post(id));
        long before = ledger.revision();
        Custody.Returned r = get(ledger.returnToSender(id, "Returned: Odo did not collect this"));
        assertEquals(before + 1, ledger.revision(), "one write");
        assertEquals(Custody.State.RETURNED, r.original().state());
        assertEquals(Custody.State.WAITING, r.back().state());
        assertEquals(Custody.Kind.MAIL_RETURN, r.back().kind());
        assertEquals(PIP, r.back().owner());
        assertEquals(ODO, r.back().from());
        assertEquals(List.of(GOODS), r.back().stacks());
        assertEquals(25, r.back().gold());
        assertEquals(0, r.back().postage());
        assertEquals(id, r.back().refs().get("returnOf"));
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.returnToSender(r.back().id(), null)), "no ping-pong");
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.returnToSender(id, null)), "RETURNED is final");
        CustodyLedger reopened = open();
        assertEquals(Custody.State.RETURNED, reopened.get(id).state());
        assertEquals(1, reopened.claimableBy(PIP).size());
        assertEquals(0, reopened.claimableBy(ODO).size());
    }

    @Test
    void shopGoodsAreHeldUntilReleasedThenFollowTheClaimPath() throws IOException {
        CustodyLedger ledger = open();
        Custody.Draft shop = new Custody.Draft(Custody.Kind.SHOP_RETURN, PIP, null, null, List.of(GOODS, GOODS), 140, 0, null,
            null, Map.of("worldName", "default", "townId", "t-1", "plotId", "p-9"));
        Custody.Entry held = get(ledger.create(shop, Custody.State.HELD));
        assertFalse(held.isClaimable());
        assertFalse(ledger.hasClaimable(PIP));
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.beginClaim(held.id())));
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.returnToSender(held.id(), null)));
        assertEquals(1, ledger.unsettledOlderThan(0).size());
        get(ledger.release(held.id()));
        assertTrue(ledger.hasClaimable(PIP));
        Custody.Entry c = get(ledger.beginClaim(held.id()));
        assertEquals(Custody.State.CLAIMED, get(ledger.finishClaim(held.id(), c.claimId())).state());
        assertInstanceOf(Custody.IllegalTransition.class, failure(ledger.returnToSender(held.id(), null)));
    }

    @Test
    void saveAndLoadRoundTripKeepsEveryField() throws IOException {
        CustodyLedger ledger = open();
        Custody.Entry a = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED));
        clock.addAndGet(500);
        get(ledger.post(a.id()));
        Custody.Draft shop = new Custody.Draft(Custody.Kind.SHOP_RETURN, PIP, null, null, List.of(GOODS), 3, 0, null, "lease end",
            Map.of("plotId", "p-9"));
        Custody.Entry b = get(ledger.create(shop, Custody.State.HELD));
        CustodyLedger reopened = open();
        assertEquals(ledger.all(), reopened.all());
        assertEquals(ledger.revision(), reopened.revision());
        Custody.Entry a2 = reopened.get(a.id());
        assertEquals(Custody.State.POSTED, a2.state());
        assertEquals(1_000_000L, a2.createdAt());
        assertEquals(1_000_500L, a2.stateAt());
        assertEquals("letter-1", a2.letterRef());
        assertEquals(10, a2.postage());
        assertEquals("p-9", reopened.get(b.id()).refs().get("plotId"));
        assertEquals("lease end", reopened.get(b.id()).note());
        assertEquals(List.of(a2), reopened.sentBy(PIP));
        assertEquals(2, reopened.ownedBy(PIP).size() + reopened.ownedBy(ODO).size());
    }

    @Test
    void anEmptyFolderIsAnEmptyLedger() throws IOException {
        CustodyLedger ledger = open();
        assertTrue(ledger.all().isEmpty());
        assertEquals(0, ledger.revision());
        assertFalse(Files.exists(dir.resolve("custody.json")), "reading writes nothing");
    }

    @Test
    void aDamagedFileFallsBackToTheBackup() throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        get(ledger.post(id));
        Path main = dir.resolve("custody.json");
        Path bak = CustodyFile.backupOf(main);
        assertTrue(Files.isRegularFile(bak));
        // The backup is the version before the last write: PREPARED.
        Files.writeString(main, "{\"entries\":[{\"id\":", StandardCharsets.UTF_8);
        assertEquals(Custody.State.PREPARED, open().get(id).state());
        Files.write(main, new byte[0]);
        assertEquals(Custody.State.PREPARED, open().get(id).state());
        Files.delete(main);
        assertEquals(Custody.State.PREPARED, open().get(id).state());
    }

    @Test
    void aLeftoverTempFileIsNeverTrusted() throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        Files.writeString(dir.resolve("custody.json.tmp"), "{\"entries\":[]}", StandardCharsets.UTF_8);
        assertEquals(Custody.State.PREPARED, open().get(id).state());
        get(open().post(id));
        assertEquals(Custody.State.POSTED, open().get(id).state());
    }

    @Test
    void bothCopiesDamagedRefusesToStartRatherThanForget() throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        get(ledger.post(id));
        Files.writeString(dir.resolve("custody.json"), "not json", StandardCharsets.UTF_8);
        Files.writeString(CustodyFile.backupOf(dir.resolve("custody.json")), "", StandardCharsets.UTF_8);
        assertThrows(IOException.class, this::open);
        Files.writeString(dir.resolve("custody.json"), "{\"entries\":[{\"id\":\"x\"}]}", StandardCharsets.UTF_8);
        assertThrows(IOException.class, this::open, "an incomplete entry is damage, not an empty ledger");
    }

    /** A kill at each point inside one ledger write leaves the old ledger or the new one, and it reads. */
    @ParameterizedTest
    @EnumSource(CustodyFile.Step.class)
    void aKillInsideOneWriteLeavesTheOldOrTheNewLedger(CustodyFile.Step at) throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        get(ledger.post(id)); // so a .bak exists too
        CustodyFile.afterStep = step -> {
            if (step == at) {
                throw new SimulatedKill();
            }
        };
        assertInstanceOf(SimulatedKill.class, failure(ledger.beginClaim(id)));
        CustodyFile.afterStep = null;
        Custody.State expected = at == CustodyFile.Step.REPLACED ? Custody.State.CLAIMING : Custody.State.POSTED;
        assertEquals(expected, open().get(id).state(), "killed after " + at);
        if (at != CustodyFile.Step.REPLACED) {
            assertEquals(Custody.State.POSTED, ledger.get(id).state(), "memory is published only after the disk write");
        }
    }

    @Test
    void recoverySkipsReservedEntries() throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        assertTrue(ledger.isReserved(id), "created reserved for the send that made it");
        assertFalse(ledger.tryReserve(id), "one flow at a time");
        Custody.Recovery r = get(ledger.recover(PIP, Set.of(), Set.of()));
        assertTrue(r.changed().isEmpty());
        assertEquals(Custody.State.PREPARED, ledger.get(id).state());
        ledger.unreserve(id);
        assertEquals(Custody.State.CANCELLED, get(ledger.recover(PIP, Set.of(), Set.of())).changed().get(0).state());
    }

    @Test
    void recoveryNeverPrunesAnIdItDoesNotKnow() throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        ledger.unreserve(id);
        Custody.Recovery r = get(ledger.recover(PIP, Set.of(id, "foreign"), Set.of("unknown-claim")));
        assertEquals(Set.of(id), r.pruneOutbox(), "the settled send is pruned");
        assertTrue(r.pruneReceived().isEmpty(), "an id with no entry is kept");
        assertEquals(Custody.State.POSTED, ledger.get(id).state());
    }

    @Test
    void aFailedCreateLeavesNothingBehind() throws IOException {
        CustodyLedger ledger = open();
        arm(CustodyFile.Step.TEMP_WRITTEN);
        assertInstanceOf(SimulatedKill.class, failure(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)));
        CustodyFile.afterStep = null;
        assertTrue(ledger.all().isEmpty());
        assertTrue(open().all().isEmpty());
    }

    /**
     * A load that fell back to the backup puts it back as the real file, so a kill during the next write's backup step
     * cannot leave two damaged copies.
     */
    @ParameterizedTest
    @EnumSource(CustodyFile.Step.class)
    void aHealedFileSurvivesAKillInTheNextWrite(CustodyFile.Step at) throws IOException {
        CustodyLedger ledger = open();
        String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        get(ledger.post(id));
        Path main = dir.resolve("custody.json");
        Files.writeString(main, "{\"entries\":[{\"id\":", StandardCharsets.UTF_8);
        CustodyLedger healed = open();
        assertEquals(Custody.State.PREPARED, healed.get(id).state(), "the backup's version");
        arm(at);
        failure(healed.post(id));
        CustodyFile.afterStep = null;
        Custody.State expected = at == CustodyFile.Step.REPLACED ? Custody.State.POSTED : Custody.State.PREPARED;
        assertEquals(expected, open().get(id).state(), "cut at " + at);
        Files.writeString(CustodyFile.backupOf(main), "damaged", StandardCharsets.UTF_8);
        assertEquals(expected, open().get(id).state(), "the real file alone is whole");
    }

    @Test
    void recoveryOnlyJudgesThePlayersOwnEntries() throws IOException {
        CustodyLedger ledger = open();
        String sent = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        Custody.Recovery r = get(ledger.recover(ODO, Set.of(), Set.of()));
        assertTrue(r.isEmpty(), "the recipient's join says nothing about the sender's bag");
        assertEquals(Custody.State.PREPARED, ledger.get(sent).state());
    }

    @Test
    void purgeRemovesOnlyOldFinalEntries() throws IOException {
        CustodyLedger ledger = open();
        String done = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        get(ledger.cancel(done));
        String live = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
        get(ledger.post(live));
        clock.addAndGet(10_000);
        assertEquals(1, get(ledger.purgeFinalBefore(clock.get())));
        assertNull(open().get(done));
        assertNotNull(open().get(live));
        long rev = ledger.revision();
        assertEquals(0, get(ledger.purgeFinalBefore(clock.get())));
        assertEquals(rev, ledger.revision(), "nothing to purge writes nothing");
    }

    // -------------------------------------------------------------------------------- kill proofs of the B.5 tables

    /** A player as the engine keeps them: live in memory, and the file on disk (replaced whole on each save). */
    private static final class FakePlayer {
        final UUID uuid;
        List<String> bag = new ArrayList<>();
        Set<String> outbox = new LinkedHashSet<>();
        Set<String> received = new LinkedHashSet<>();
        private FakePlayer file;

        FakePlayer(UUID uuid) {
            this.uuid = uuid;
        }

        FakePlayer copy() {
            FakePlayer c = new FakePlayer(uuid);
            c.bag = new ArrayList<>(bag);
            c.outbox = new LinkedHashSet<>(outbox);
            c.received = new LinkedHashSet<>(received);
            return c;
        }

        void save() {
            file = copy();
        }

        /** After a kill: only the file is left. */
        FakePlayer restart() {
            return file == null ? new FakePlayer(uuid) : file.copy();
        }

        long count(String stack) {
            return bag.stream().filter(stack::equals).count();
        }
    }

    private static long ledgerCopies(CustodyLedger ledger, String stack) {
        return ledger.all().stream().filter(Custody.Entry::holdsGoods).mapToLong(e -> e.stacks().stream().filter(stack::equals).count()).sum();
    }

    /** What the next connection does: recovery from the player's file, then the prune. */
    private static void join(CustodyLedger ledger, FakePlayer p) {
        Custody.Recovery r = get(ledger.recover(p.uuid, p.outbox, p.received));
        p.outbox.removeAll(r.pruneOutbox());
        p.received.removeAll(r.pruneReceived());
    }

    /**
     * The send order, killed after each step (1 to 5), with and without the engine's own timer save landing in the
     * middle. Restart from the files, let the sender join: exactly one copy, in the bag or in the ledger, and nothing
     * left PREPARED.
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5})
    void aKillAnywhereInTheSendLeavesExactlyOneCopy(int killAfter) throws IOException {
        for (boolean timerSaveAfterStep3 : new boolean[] {false, true}) {
            Path sub = Files.createDirectories(dir.resolve("send-" + killAfter + "-" + timerSaveAfterStep3));
            CustodyLedger ledger = CustodyLedger.open(sub.resolve("custody.json"), DIRECT, clock::get);
            FakePlayer pip = new FakePlayer(PIP);
            pip.bag.add(GOODS);
            pip.save();
            runSend(ledger, pip, killAfter, timerSaveAfterStep3);

            CustodyLedger after = CustodyLedger.open(sub.resolve("custody.json"), DIRECT, clock::get);
            FakePlayer back = pip.restart();
            join(after, back);
            String label = "kill after step " + killAfter + (timerSaveAfterStep3 ? " (timer save after 3)" : "");
            assertEquals(1, back.count(GOODS) + ledgerCopies(after, GOODS), label);
            assertTrue(after.inState(Custody.State.PREPARED).isEmpty(), label + ": resolved on join");
            assertTrue(back.outbox.isEmpty(), label + ": outbox pruned");
            // A second join changes nothing.
            assertTrue(get(after.recover(PIP, back.outbox, back.received)).isEmpty(), label);
        }
    }

    private void runSend(CustodyLedger ledger, FakePlayer pip, int killAfter, boolean timerSave) {
        // 1: check (nothing moves).
        if (killAfter == 1 || killAfter == 0) {
            return;
        }
        // 2: ledger PREPARED, synchronous.
        Custody.Entry e = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED));
        assertTrue(ledger.isReserved(e.id()), "a new PREPARED entry comes back reserved");
        if (killAfter == 2) {
            return;
        }
        // 3: one world-thread task: remove the stacks and record the id.
        pip.bag.remove(GOODS);
        pip.outbox.add(e.id());
        if (timerSave) {
            pip.save();
        }
        if (killAfter == 3) {
            return;
        }
        // 4: the player's file now.
        pip.save();
        if (killAfter == 4) {
            return;
        }
        // 5: ledger POSTED.
        get(ledger.post(e.id()));
        ledger.unreserve(e.id());
    }

    /** The claim order, killed after each step: exactly one copy, and nothing left CLAIMING. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5})
    void aKillAnywhereInTheClaimLeavesExactlyOneCopy(int killAfter) throws IOException {
        for (boolean timerSaveAfterStep3 : new boolean[] {false, true}) {
            Path sub = Files.createDirectories(dir.resolve("claim-" + killAfter + "-" + timerSaveAfterStep3));
            CustodyLedger ledger = CustodyLedger.open(sub.resolve("custody.json"), DIRECT, clock::get);
            String id = get(ledger.create(parcel(PIP, ODO), Custody.State.PREPARED)).id();
            get(ledger.post(id));
            ledger.unreserve(id); // the send that made it has ended
            FakePlayer odo = new FakePlayer(ODO);
            odo.save();

            String label = "kill after step " + killAfter + (timerSaveAfterStep3 ? " (timer save after 3)" : "");
            if (killAfter >= 2) {
                assertTrue(ledger.tryReserve(id));
                Custody.Entry claiming = get(ledger.beginClaim(id));
                if (killAfter >= 3) {
                    odo.bag.add(GOODS);
                    odo.received.add(claiming.claimId());
                    if (timerSaveAfterStep3) {
                        odo.save();
                    }
                }
                if (killAfter >= 4) {
                    odo.save();
                }
                if (killAfter >= 5) {
                    get(ledger.finishClaim(id, claiming.claimId()));
                    ledger.unreserve(id);
                }
            }

            CustodyLedger after = CustodyLedger.open(sub.resolve("custody.json"), DIRECT, clock::get);
            FakePlayer back = odo.restart();
            join(after, back);
            assertEquals(1, back.count(GOODS) + ledgerCopies(after, GOODS), label);
            assertTrue(after.inState(Custody.State.CLAIMING).isEmpty(), label + ": resolved on join");
            assertTrue(back.received.isEmpty(), label + ": received pruned");
        }
    }

    /** A kill inside the ledger write of step 2 or step 5 of a send (the file-level cut) also leaves one copy. */
    @ParameterizedTest
    @EnumSource(CustodyFile.Step.class)
    void aKillInsideTheLedgerWritesOfTheSendLeavesOneCopy(CustodyFile.Step at) throws IOException {
        for (int ledgerWrite : new int[] {2, 5}) {
            Path sub = Files.createDirectories(dir.resolve("sendfile-" + at + "-" + ledgerWrite));
            CustodyLedger ledger = CustodyLedger.open(sub.resolve("custody.json"), DIRECT, clock::get);
            FakePlayer pip = new FakePlayer(PIP);
            pip.bag.add(GOODS);
            pip.save();
            arm(ledgerWrite == 2 ? at : null);
            CompletableFuture<Custody.Entry> prepared = ledger.create(parcel(PIP, ODO), Custody.State.PREPARED);
            if (!prepared.isCompletedExceptionally()) {
                String id = prepared.join().id();
                pip.bag.remove(GOODS);
                pip.outbox.add(id);
                pip.save();
                arm(ledgerWrite == 5 ? at : null);
                ledger.post(id);
            }
            CustodyFile.afterStep = null;
            CustodyLedger after = CustodyLedger.open(sub.resolve("custody.json"), DIRECT, clock::get);
            FakePlayer back = pip.restart();
            join(after, back);
            assertEquals(1, back.count(GOODS) + ledgerCopies(after, GOODS), "write " + ledgerWrite + " cut at " + at);
        }
    }

    private static void arm(CustodyFile.Step at) {
        CustodyFile.afterStep = at == null ? null : step -> {
            if (step == at) {
                throw new SimulatedKill();
            }
        };
    }

    @Test
    void sendThenClaimAcrossTwoPlayersMovesTheStackOnce() throws IOException {
        CustodyLedger ledger = open();
        FakePlayer pip = new FakePlayer(PIP);
        FakePlayer odo = new FakePlayer(ODO);
        pip.bag.add(GOODS);
        runSend(ledger, pip, 99, false);
        Custody.Entry posted = ledger.claimableBy(ODO).get(0);
        Custody.Entry claiming = get(ledger.beginClaim(posted.id()));
        odo.bag.add(GOODS);
        odo.received.add(claiming.claimId());
        odo.save();
        get(ledger.finishClaim(posted.id(), claiming.claimId()));
        join(ledger, pip);
        join(ledger, odo);
        assertEquals(0, pip.count(GOODS));
        assertEquals(1, odo.count(GOODS));
        assertEquals(0, ledgerCopies(ledger, GOODS));
        assertTrue(pip.outbox.isEmpty());
        assertTrue(odo.received.isEmpty());
    }

    // ------------------------------------------------------------------------------------------------ the component

    @Test
    void playerPostStateRoundTripsThroughItsCodec() {
        PlayerPostState state = new PlayerPostState();
        state.addOutbox("e-1");
        state.addOutbox("e-2");
        state.addReceived("c-1");
        state.addMark("tenancy.listing:9");
        assertTrue(state.block(ODO));
        assertFalse(state.block(ODO));
        var saved = PlayerPostState.CODEC.encode(state, new ExtraInfo());
        PlayerPostState loaded = PlayerPostState.CODEC.decode(saved, new ExtraInfo());
        assertEquals(Set.of("e-1", "e-2"), loaded.outbox());
        assertEquals(Set.of("c-1"), loaded.received());
        assertEquals(Set.of(ODO), loaded.blocked());
        assertTrue(loaded.hasMark("tenancy.listing:9"));
        PlayerPostState empty = PlayerPostState.CODEC.decode(PlayerPostState.CODEC.encode(new PlayerPostState(), new ExtraInfo()),
            new ExtraInfo());
        assertTrue(empty.outbox().isEmpty());
        loaded.prune(new Custody.Recovery(List.of(), Set.of("e-1"), Set.of("c-1")));
        assertEquals(Set.of("e-2"), loaded.outbox());
        assertTrue(loaded.received().isEmpty());
        assertEquals(Set.of("tenancy.listing:9"), loaded.marks(), "the post never prunes a feature's marks");
        PlayerPostState copy = (PlayerPostState) loaded.clone();
        copy.addOutbox("e-3");
        assertEquals(Set.of("e-2"), loaded.outbox(), "a clone is independent");
    }

    /** What a kill looks like to the code that was running. */
    private static final class SimulatedKill extends RuntimeException {
        SimulatedKill() {
            super("simulated kill");
        }
    }
}
