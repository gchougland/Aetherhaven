package com.hexvane.aetherhaven.posting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.posting.PostingReconciler.AssignResult;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Each row of the assignment table (design 11.4), including a stop between steps, against {@link FakePostingWorld}.
 * The town is at 0,0 and the far place at 1000,1000.
 */
@Tag("town")
class PostingReconcilerTest {
    private static final String BOB = "townsfolk:bob";
    private static final PostingPlace FAR = PostingPlace.point(1000, 64, 1000);

    private static FakePostingWorld world() {
        return new FakePostingWorld();
    }

    private static AssignResult post(FakePostingWorld w, PostingPlace place) {
        return PostingReconciler.assign(w, w.town, BOB, place, PostingDuty.RESIDENT);
    }

    // ---- the save comes first ----

    @Test
    void nothingIsRemovedOrMadeUntilThePostingIsOnDisk() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);

        assertEquals(AssignResult.OK, post(w, FAR));
        assertTrue(w.saveRequested, "assigning asks for an immediate save");
        w.tick();
        w.tick();

        assertTrue(w.entities.containsKey(old), "the town copy stays until the save lands");
        assertEquals(1, w.copies(BOB));
        assertEquals(0, w.count("spawn"));
        NpcPosting p = w.town.findPosting(BOB);
        assertEquals(NpcPosting.STEP_REMOVING, p.getTransit().getStep());
        assertFalse(p.isArmed());
        assertTrue(p.isTombstoned(old));
        assertNull(p.getEntityUuid());
        // Already frozen for every other system, though not yet removed.
        assertFalse(w.ledger.mayActOn(old));
        assertFalse(w.ledger.belongsHere(w.town.getTownId(), BOB, PostingPlace.TOWN));
        assertFalse(w.ledger.belongsHere(w.town.getTownId(), BOB, FAR));
    }

    // ---- row 1: town copy loaded, place loaded ----

    @Test
    void loadedAndLoaded_burstInTownThenBurstAndArrivalAtThePlace() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(5, 5);
        w.playerAt(1000, 1000);

        post(w, FAR);
        w.landSave();
        w.tick();

        assertFalse(w.entities.containsKey(old), "the town copy is gone");
        assertEquals(1, w.count("burst 5,5"), "burst at its feet, a player being within 32");
        assertEquals(1, w.count("burst 1000,1000"));
        assertEquals(1, w.count("spawn"));
        assertEquals(1, w.copies(BOB));
        assertEquals(1, w.copiesNear(BOB, 1000, 1000, 2));
        NpcPosting p = w.town.findPosting(BOB);
        assertNull(p.getTransit());
        assertEquals(w.records.get(BOB), p.getEntityUuid(), "the town's records moved to the new entity");
        assertNotEquals(old, p.getEntityUuid());
        assertTrue(w.town.isEntityUuidSuperseded(old), "the in-memory list older code reads is fed too");
        assertTrue(w.saveRequested, "the arrival is saved at once");
        assertTrue(w.ledger.belongsHere(w.town.getTownId(), BOB, FAR));
        assertFalse(w.ledger.townMayActOn(p.getEntityUuid()));
        assertTrue(w.ledger.mayActOn(p.getEntityUuid()));

        w.tick();
        w.tick();
        assertEquals(1, w.copies(BOB), "and it stays one");
        assertEquals(1, w.count("spawn"));
    }

    // ---- row 2: town copy unloaded, place loaded ----

    @Test
    void unloadedTownCopy_arrivesAtOnceAndTheOldCopyGoesWhenItsChunkLoads() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);

        post(w, FAR);
        w.landSave();
        w.tick();

        assertTrue(w.entities.containsKey(old), "unloaded is unknown: nothing is done to it");
        assertEquals(1, w.copiesNear(BOB, 1000, 1000, 2));
        assertEquals(0, w.count("remove"));

        w.load(0, 0);
        w.tick();
        assertFalse(w.entities.containsKey(old), "the saved tombstone removes it when its chunk loads");
        assertEquals(0, w.count("burst 5,5"), "silently: no player is near");
        assertEquals(1, w.copies(BOB));
    }

    // ---- row 3: town copy loaded, place unloaded ----

    @Test
    void unloadedPlace_burstInTownAndArrivalOnlyWhenAPlayerComesWithin40() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.playerAt(5, 5);

        post(w, FAR);
        w.landSave();
        w.tick();
        assertFalse(w.entities.containsKey(old));
        assertEquals(1, w.count("burst 5,5"));
        assertEquals(0, w.copies(BOB), "nobody anywhere until the place is visited");
        assertEquals(NpcPosting.STEP_ARRIVING, w.town.findPosting(BOB).getTransit().getStep());

        w.load(1000, 1000);
        w.tick();
        assertEquals(0, w.copies(BOB), "loaded is not enough without a player near");

        w.playerAt(1000 + 60, 1000);
        w.tick();
        assertEquals(0, w.copies(BOB), "60 blocks is outside the 40 block radius");

        w.playerAt(1000 + 30, 1000);
        w.tick();
        assertEquals(1, w.copiesNear(BOB, 1000, 1000, 2));
        assertEquals(1, w.copies(BOB));
    }

    // ---- row 4: both unloaded ----

    @Test
    void bothUnloaded_onlyThePostingIsWritten_bothEffectsHappenAsPlacesLoad() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);

        post(w, FAR);
        w.landSave();
        w.tick();
        w.tick();
        assertTrue(w.entities.containsKey(old));
        assertEquals(1, w.copies(BOB));
        assertEquals(0, w.count("spawn") + w.count("remove"));

        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        w.tick();
        assertEquals(1, w.copiesNear(BOB, 1000, 1000, 2));

        w.load(0, 0);
        w.tick();
        assertFalse(w.entities.containsKey(old));
        assertEquals(1, w.copies(BOB));
    }

    // ---- rows 5 to 7: a stop between steps ----

    @Test
    void stopBeforeThePostingReachedDisk_theNpcIsStillInTownAndNothingIsLost() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.landSave();
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);

        post(w, FAR);
        w.tick();
        w.restart();
        w.tick();

        assertNull(w.town.findPosting(BOB), "the posting never happened");
        assertNull(w.town.getPostingsOrNull());
        assertTrue(w.entities.containsKey(old));
        assertEquals(1, w.copies(BOB));
        assertTrue(w.ledger.isEmpty());
    }

    @Test
    void stopAfterStep1_onLoadTheTownCopyIsRemovedAndTheNpcAppearsWhenVisited() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(0, 0);

        post(w, FAR);
        w.landSave();
        w.restart();

        NpcPosting p = w.town.findPosting(BOB);
        assertEquals(FAR, p.getPlace());
        assertEquals(NpcPosting.STEP_REMOVING, p.getTransit().getStep());
        assertTrue(p.isArmed(), "what was loaded from disk is on disk");
        assertNotNull(w.ledger.sanitize(w.town.getTownId(), BOB, old, 5, 5, true), "the chunk-load check removes it");

        w.tick();
        assertFalse(w.entities.containsKey(old));
        assertEquals(0, w.copies(BOB));

        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        w.tick();
        assertEquals(1, w.copies(BOB));
        assertEquals(1, w.copiesNear(BOB, 1000, 1000, 2));
    }

    @Test
    void stopAfterStep2BeforeStep3_itAppearsWhenThePlaceIsNextVisited() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(0, 0);

        post(w, FAR);
        w.landSave();
        w.tick();
        assertFalse(w.entities.containsKey(old));
        w.landSave();
        w.restart();

        assertEquals(NpcPosting.STEP_ARRIVING, w.town.findPosting(BOB).getTransit().getStep());
        w.tick();
        assertEquals(0, w.copies(BOB));

        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        w.tick();
        assertEquals(1, w.copies(BOB));
    }

    @Test
    void stopAfterStep2WithoutAnotherSave_isTheSameAsAStopAfterStep1() {
        FakePostingWorld w = world();
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);

        post(w, FAR);
        w.landSave();
        w.tick();
        // The step change to ARRIVING never reached disk.
        w.restart();

        assertEquals(NpcPosting.STEP_REMOVING, w.town.findPosting(BOB).getTransit().getStep());
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        w.tick();
        assertEquals(1, w.copies(BOB));
        assertEquals(1, w.copiesNear(BOB, 1000, 1000, 2));
    }

    @Test
    void stopAfterSpawningBeforeItWasSaved_theCopyIsAdoptedNotMadeTwice() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);

        post(w, FAR);
        w.landSave();
        w.tick();
        UUID made = w.town.findPosting(BOB).getEntityUuid();
        assertNotNull(made);
        // The arrival (canonical UUID, moved records) never reached disk; the entity did, with its chunk.
        w.restart();

        assertNull(w.town.findPosting(BOB).getEntityUuid());
        assertEquals(old, w.records.get(BOB), "the town's records are back on the old entity");
        w.tick();

        assertEquals(1, w.count("spawn"), "no second spawn");
        assertEquals(1, w.count("adopt " + made));
        NpcPosting p = w.town.findPosting(BOB);
        assertEquals(made, p.getEntityUuid());
        assertNull(p.getTransit());
        assertEquals(made, w.records.get(BOB), "and the records are moved again");
        assertEquals(2, w.copies(BOB), "the old copy still sits in its unloaded chunk");

        w.load(0, 0);
        w.tick();
        assertFalse(w.entities.containsKey(old), "and is removed by its tombstone when that chunk loads");
        assertEquals(1, w.copies(BOB));
    }

    // ---- back to town mirrors it ----

    @Test
    void backToTown_removedAtThePlaceAndAppearsAtTheTownSpot_thenTheTownIsTheAuthorityAgain() {
        FakePostingWorld w = world();
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        post(w, FAR);
        w.landSave();
        w.tick();
        UUID away = w.town.findPosting(BOB).getEntityUuid();
        w.landSave();

        assertEquals(AssignResult.OK, post(w, PostingPlace.TOWN));
        assertFalse(w.ledger.belongsHere(w.town.getTownId(), BOB, PostingPlace.TOWN), "in transit it belongs nowhere");
        w.landSave();
        w.tick();
        assertFalse(w.entities.containsKey(away));
        assertEquals(0, w.copies(BOB), "no player in town yet");

        w.playerAt(0, 0);
        w.tick();
        assertEquals(1, w.copies(BOB));
        assertEquals(1, w.copiesNear(BOB, FakePostingWorld.TOWN_SPOT[0], FakePostingWorld.TOWN_SPOT[2], 2));
        NpcPosting p = w.town.findPosting(BOB);
        assertEquals(PostingPlace.TOWN, p.getPlace());
        assertNull(p.getTransit());
        assertNull(p.getEntityUuid(), "settled in town, the posting names no entity");
        assertEquals(2, p.tombstoneCount(), "both superseded copies stay tombstoned");
        UUID home = w.records.get(BOB);
        assertTrue(w.ledger.townMayActOn(home));
        assertTrue(w.ledger.belongsHere(w.town.getTownId(), BOB, PostingPlace.TOWN));

        w.now += 60_000;
        w.entities.remove(home);
        w.tick();
        w.now += 60_000;
        w.tick();
        assertEquals(1, w.count("spawn townsfolk:bob at 0,0"), "in town the reconciler never makes anyone again");
        assertEquals(2, w.count("spawn"));
    }

    // ---- between two raw points, the town nowhere near ----

    @Test
    void fromOnePointToAnother_theCopyAtTheFirstGoesAndOneStandsAtTheSecond() {
        PostingPlace second = PostingPlace.point(-2000, 64, 3000);
        FakePostingWorld w = world();
        UUID inTown = w.addNpc(BOB, 5, 5);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        post(w, FAR);
        w.landSave();
        w.tick();
        UUID atFirst = w.town.findPosting(BOB).getEntityUuid();
        w.landSave();

        // The player travels on: the first point unloads behind them, the town was never loaded.
        w.unloadAll();
        w.noPlayers();
        w.load(-2000, 3000);
        w.playerAt(-2000, 3000);
        assertEquals(AssignResult.OK, post(w, second));
        NpcPosting p = w.town.findPosting(BOB);
        assertEquals(FAR.encode(), p.getTransit().getFrom());
        assertEquals(second.encode(), p.getTransit().getTo());
        w.tick();
        assertEquals(1, w.count("spawn"), "nothing before the save");
        w.landSave();
        w.tick();

        UUID atSecond = p.getEntityUuid();
        assertNotNull(atSecond);
        assertNotEquals(atFirst, atSecond);
        assertEquals(1, w.copiesNear(BOB, -2000, 3000, 2));
        assertEquals(atSecond, w.records.get(BOB), "the town's records follow");
        assertTrue(p.isTombstoned(inTown));
        assertTrue(p.isTombstoned(atFirst));
        assertTrue(w.ledger.belongsHere(w.town.getTownId(), BOB, second));
        assertFalse(w.ledger.belongsHere(w.town.getTownId(), BOB, FAR));
        assertEquals(3, w.copies(BOB), "the two older copies are still in their unloaded chunks");

        w.load(1000, 1000);
        w.tick();
        assertFalse(w.entities.containsKey(atFirst), "the copy at the first point goes when its chunk loads");
        w.load(0, 0);
        w.tick();
        assertFalse(w.entities.containsKey(inTown), "and so does the one in town");
        assertEquals(1, w.copies(BOB));
        assertEquals(1, w.copiesNear(BOB, -2000, 3000, 2));
        assertEquals(2, w.count("spawn"));
    }

    // ---- unloaded is unknown, never absent ----

    @Test
    void aCanonicalCopyOutOfSightIsOnlyReplacedAfterTheGraceAndAfterASave() {
        FakePostingWorld w = world();
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        post(w, FAR);
        w.landSave();
        w.tick();
        w.landSave();
        UUID first = w.town.findPosting(BOB).getEntityUuid();

        // It walks off into terrain that is not loaded.
        w.entities.put(first, new FakePostingWorld.Ent(BOB, 3000, 64, 3000));
        w.tick();
        w.now += 7_000;
        w.tick();
        assertEquals(1, w.count("spawn"), "seven seconds: still within the grace");

        w.now += 2_000;
        w.tick();
        NpcPosting p = w.town.findPosting(BOB);
        assertEquals(1, w.count("spawn"), "retired on disk first, not replaced in the same breath");
        assertTrue(p.isTombstoned(first));
        assertNull(p.getEntityUuid());
        assertFalse(p.isArmed());

        w.tick();
        assertEquals(1, w.count("spawn"), "still waiting for that save");
        w.landSave();
        w.tick();
        assertEquals(2, w.count("spawn"));
        assertEquals(2, w.copies(BOB), "the first still exists, unloaded");

        w.load(3000, 3000);
        w.tick();
        assertFalse(w.entities.containsKey(first), "and is removed the moment it loads");
        assertEquals(1, w.copies(BOB));
    }

    @Test
    void aCopyThatIsSeenAgainWithinTheGraceIsKept() {
        FakePostingWorld w = world();
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        post(w, FAR);
        w.landSave();
        w.tick();
        UUID first = w.town.findPosting(BOB).getEntityUuid();
        FakePostingWorld.Ent here = w.entities.get(first);

        w.entities.put(first, new FakePostingWorld.Ent(BOB, 3000, 64, 3000));
        w.tick();
        w.now += 5_000;
        w.entities.put(first, here);
        w.tick();
        w.now += 5_000;
        w.entities.put(first, new FakePostingWorld.Ent(BOB, 3000, 64, 3000));
        w.tick();
        w.now += 5_000;
        w.tick();

        assertEquals(1, w.count("spawn"), "the grace starts again each time it is seen");
        assertEquals(first, w.town.findPosting(BOB).getEntityUuid());
    }

    @Test
    void aConfirmedDeathIsNeverQuietlyRemade() {
        FakePostingWorld w = world();
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        post(w, FAR);
        w.landSave();
        w.tick();
        UUID first = w.town.findPosting(BOB).getEntityUuid();

        w.entities.remove(first);
        w.dead.add(first);
        for (int i = 0; i < 5; i++) {
            w.now += 10_000;
            w.tick();
        }
        assertEquals(1, w.count("spawn"));
        assertEquals(0, w.copies(BOB));
    }

    @Test
    void aPlaceNothingCanResolveYetIsLeftCompletelyAlone() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.playerAt(5, 5);

        assertEquals(AssignResult.OK, post(w, PostingPlace.outpost("ruin_a")));
        w.landSave();
        for (int i = 0; i < 5; i++) {
            w.now += 10_000;
            w.tick();
        }
        assertFalse(w.entities.containsKey(old), "the posting is honoured in town");
        assertEquals(0, w.count("spawn"), "but nobody is made at a place that cannot be found");

        w.outposts.put("ruin_a", new double[] {1000, 64, 1000});
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        w.tick();
        assertEquals(1, w.copiesNear(BOB, 1000, 1000, 2), "once a resolver knows the outpost, the NPC appears");
    }

    @Test
    void awayMeansNoEntityAnywhere() {
        FakePostingWorld w = world();
        UUID old = w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.playerAt(5, 5);

        post(w, PostingPlace.away("expedition"));
        w.landSave();
        w.tick();
        w.now += 60_000;
        w.tick();

        assertFalse(w.entities.containsKey(old));
        assertEquals(0, w.copies(BOB));
        NpcPosting p = w.town.findPosting(BOB);
        assertNull(p.getTransit());
        assertNull(p.getEntityUuid());
        assertFalse(w.ledger.belongsHere(w.town.getTownId(), BOB, PostingPlace.TOWN));
    }

    @Test
    void aFailedSpawnIsRetriedLaterAndNeverLeavesTwo() {
        FakePostingWorld w = world();
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        w.spawnFails = true;
        post(w, FAR);
        w.landSave();
        w.tick();
        w.tick();
        assertEquals(1, w.count("spawn-failed"), "not hammered every tick");

        w.spawnFails = false;
        w.now += PostingReconciler.SPAWN_RETRY_MS + 1;
        w.tick();
        assertEquals(1, w.copies(BOB));
    }

    // ---- what may be posted ----

    @Test
    void refusals() {
        FakePostingWorld w = world();
        assertEquals(AssignResult.UNKNOWN_NPC, post(w, FAR), "the town has no such NPC");
        assertEquals(AssignResult.UNSUPPORTED,
            PostingReconciler.assign(w, w.town, "villager:Aetherhaven_Chef", FAR, PostingDuty.RESIDENT),
            "core villagers are not posted (design 12.2)");
        assertEquals(AssignResult.UNSUPPORTED, PostingReconciler.assign(w, w.town, "bob", FAR, PostingDuty.RESIDENT));
        assertNull(w.town.getPostingsOrNull(), "a refusal writes nothing");

        w.addNpc(BOB, 5, 5);
        assertEquals(AssignResult.UNCHANGED, post(w, PostingPlace.TOWN), "an unposted NPC is already in town");
        assertNull(w.town.getPostingsOrNull());
        assertEquals(AssignResult.OK, post(w, FAR));
        w.landSave();
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        w.tick();
        assertEquals(AssignResult.UNCHANGED, post(w, FAR));
    }

    @Test
    void endingAPostingTombstonesItsEntityAndMakesNothing() {
        FakePostingWorld w = world();
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        w.playerAt(0, 0);
        post(w, FAR);
        w.landSave();
        w.tick();
        UUID away = w.town.findPosting(BOB).getEntityUuid();

        assertTrue(PostingReconciler.end(w, w.town, BOB));
        NpcPosting p = w.town.findPosting(BOB);
        assertEquals(PostingPlace.TOWN, p.getPlace());
        assertNull(p.getTransit());
        assertTrue(p.isTombstoned(away));
        assertTrue(w.ledger.belongsHere(w.town.getTownId(), BOB, PostingPlace.TOWN), "the town may act at once");
        assertFalse(w.ledger.mayActOn(away));
        w.tick();
        assertTrue(w.entities.containsKey(away), "its removal still waits for the save");
        w.landSave();
        w.tick();
        assertFalse(w.entities.containsKey(away));
        assertEquals(1, w.count("spawn"), "the caller respawns the NPC itself; the reconciler makes nothing");
        assertFalse(PostingReconciler.end(w, w.town, BOB), "ending twice is a no-op");
    }

    @Test
    void anOlderSystemsRespawnOfAPostedNpcIsFollowed() {
        FakePostingWorld w = world();
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        post(w, FAR);
        w.landSave();
        w.tick();
        UUID away = w.town.findPosting(BOB).getEntityUuid();
        UUID replacement = UUID.randomUUID();

        assertTrue(PostingReconciler.onEntityUuidReplaced(w.town, away, replacement));
        assertEquals(replacement, w.town.findPosting(BOB).getEntityUuid());
        assertTrue(w.town.findPosting(BOB).isTombstoned(away));
        assertFalse(PostingReconciler.onEntityUuidReplaced(w.town, UUID.randomUUID(), UUID.randomUUID()));
    }
}
