package com.hexvane.aetherhaven.posting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownWorldFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Saved tombstones (design 11.6): the superseded copy of an NPC that sat in an unloaded chunk across a restart is
 * removed when its chunk loads, and nothing else ever is.
 */
@Tag("town")
class TombstoneTest {
    private static final PostingPlace FAR = PostingPlace.point(1000, 64, 1000);
    private static final String BOB = "townsfolk:bob";

    @TempDir
    Path tempDir;

    private static TownRecord town() {
        return new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "default", 0, 64, 0, 1, 4, 1_700_000_000_000L);
    }

    /** Writes the town to a real towns.json and reads it back, as a restart does. */
    private TownRecord restart(TownRecord town) throws Exception {
        Path file = tempDir.resolve("towns.json");
        TownWorldFile.writeBytesAtomic(file, TownWorldFile.toJsonBytes(List.of(town)));
        return TownWorldFile.readOrEmpty(file).getTowns().get(0);
    }

    private static PostingLedger ledgerOf(TownRecord town) {
        PostingLedger ledger = new PostingLedger();
        ledger.rebuild(List.of(town));
        return ledger;
    }

    @Test
    void afterARestartTheOldCopyInAnUnloadedChunkIsRemovedOnLoad() throws Exception {
        TownRecord before = town();
        UUID oldCopy = UUID.randomUUID();
        UUID canonical = UUID.randomUUID();
        NpcPosting p = new NpcPosting(BOB, FAR, PostingDuty.RESIDENT, 7L);
        p.addTombstone(oldCopy);
        p.setEntityUuid(canonical);
        before.getOrCreatePostings().put(BOB, p);

        TownRecord after = restart(before);
        NpcPosting loaded = after.findPosting(BOB);
        assertNotNull(loaded);
        assertEquals(FAR, loaded.getPlace());
        assertEquals(PostingDuty.RESIDENT, loaded.getDuty());
        assertEquals(7L, loaded.getSince());
        assertEquals(canonical, loaded.getEntityUuid());
        assertEquals(List.of(oldCopy), loaded.getTombstones());
        assertTrue(loaded.isArmed(), "a loaded posting is on disk by definition");

        PostingLedger ledger = ledgerOf(after);
        PostingLedger.Removal removal = ledger.sanitize(after.getTownId(), BOB, oldCopy, 5, 5, true);
        assertNotNull(removal, "the old copy's chunk loads: it goes");
        assertEquals(BOB, removal.npcKey());
        assertEquals(oldCopy, removal.entityUuid());
        assertEquals("tombstone", removal.reason());

        assertNull(ledger.sanitize(after.getTownId(), BOB, canonical, 1000, 1000, false), "the canonical copy stays");
    }

    @Test
    void aTombstoneRemovesAnEntityWhateverItsComponentsSay() {
        TownRecord town = town();
        UUID oldCopy = UUID.randomUUID();
        NpcPosting p = new NpcPosting(BOB, PostingPlace.TOWN, PostingDuty.RESIDENT, 0L);
        p.addTombstone(oldCopy);
        town.getOrCreatePostings().put(BOB, p);
        PostingLedger ledger = ledgerOf(town);

        assertNotNull(ledger.sanitize(town.getTownId(), null, oldCopy, 0, 0, false), "no key needed: the UUID is exact");
        assertNotNull(ledger.sanitize(UUID.randomUUID(), "villager:x", oldCopy, 0, 0, false));
    }

    @Test
    void onlyAnExactUuidMatchRemoves_anUnpostedNpcIsNeverTouched() {
        TownRecord town = town();
        NpcPosting p = new NpcPosting(BOB, PostingPlace.TOWN, PostingDuty.RESIDENT, 0L);
        p.addTombstone(UUID.randomUUID());
        town.getOrCreatePostings().put(BOB, p);
        PostingLedger ledger = ledgerOf(town);

        // Bob's current copy in town: same key, a UUID no posting names. Settled in town, so it is the town's.
        assertNull(ledger.sanitize(town.getTownId(), BOB, UUID.randomUUID(), 5, 5, true));
        // Other people.
        assertNull(ledger.sanitize(town.getTownId(), "townsfolk:tia", UUID.randomUUID(), 5, 5, true));
        assertNull(ledger.sanitize(town.getTownId(), "villager:Aetherhaven_Elder", UUID.randomUUID(), 5, 5, true));
        assertNull(ledger.sanitize(town.getTownId(), null, UUID.randomUUID(), 5, 5, true));
        assertNull(ledger.sanitize(UUID.randomUUID(), BOB, UUID.randomUUID(), 5, 5, true), "another town's bob");
    }

    @Test
    void aTombstoneDoesNothingBeforeItsSaveHasLanded() {
        TownRecord town = town();
        UUID oldCopy = UUID.randomUUID();
        NpcPosting p = new NpcPosting(BOB, FAR, PostingDuty.RESIDENT, 0L);
        p.addTombstone(oldCopy);
        p.setAwaitingSaveSeq(3L);
        town.getOrCreatePostings().put(BOB, p);
        PostingLedger ledger = ledgerOf(town);

        assertNull(ledger.sanitize(town.getTownId(), BOB, oldCopy, 5, 5, true),
            "removing it now and stopping before the save would lose both copies");
        assertFalse(ledger.mayActOn(oldCopy), "but every other system already leaves it alone");

        p.setAwaitingSaveSeq(null);
        ledger.rebuild(List.of(town));
        assertNotNull(ledger.sanitize(town.getTownId(), BOB, oldCopy, 5, 5, true));
    }

    @Test
    void aSecondCopyIsRemovedOnlyWhenThePostingNamesAnotherAndThisOneIsElsewhere() {
        TownRecord town = town();
        UUID canonical = UUID.randomUUID();
        UUID stray = UUID.randomUUID();
        NpcPosting p = new NpcPosting(BOB, FAR, PostingDuty.RESIDENT, 0L);
        p.setEntityUuid(canonical);
        town.getOrCreatePostings().put(BOB, p);
        PostingLedger ledger = ledgerOf(town);

        // The place has not been resolved yet: only a copy standing inside its town's land is "elsewhere".
        assertNull(ledger.sanitize(town.getTownId(), BOB, stray, 500, 500, false), "cannot tell where it should be: keep");
        PostingLedger.Removal inTown = ledger.sanitize(town.getTownId(), BOB, stray, 5, 5, true);
        assertNotNull(inTown);
        assertTrue(inTown.reason().startsWith("posted_elsewhere"));
        assertTrue(inTown.reason().contains(canonical.toString()), "the log names the canonical UUID");

        // Once the place is known, distance from it decides.
        ledger.setAnchor(town.getTownId(), BOB, 1000, 64, 1000);
        assertNull(ledger.sanitize(town.getTownId(), BOB, stray, 1010, 1010, false), "standing at the place: keep");
        assertNotNull(ledger.sanitize(town.getTownId(), BOB, stray, 5, 5, true));
        assertNull(ledger.sanitize(town.getTownId(), BOB, stray, Double.NaN, Double.NaN, false), "position unknown: keep");

        // No canonical entity named: nothing to compare against, so nothing is removed.
        p.setEntityUuid(null);
        ledger.rebuild(List.of(town));
        assertNull(ledger.sanitize(town.getTownId(), BOB, stray, 5, 5, true));

        // Mid move: likewise.
        p.setEntityUuid(canonical);
        p.setTransit(new NpcPosting.Transit("TOWN", FAR.encode(), NpcPosting.STEP_ARRIVING));
        ledger.rebuild(List.of(town));
        assertNull(ledger.sanitize(town.getTownId(), BOB, stray, 5, 5, true));
    }

    @Test
    void tombstonesAreCappedAt32PerNpc_oldestDropped_andSurviveASave() throws Exception {
        TownRecord town = town();
        NpcPosting p = new NpcPosting(BOB, PostingPlace.TOWN, PostingDuty.RESIDENT, 0L);
        List<UUID> all = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            UUID u = UUID.randomUUID();
            all.add(u);
            p.addTombstone(u);
        }
        p.addTombstone(all.get(39));
        p.addTombstone(new UUID(0L, 0L));
        town.getOrCreatePostings().put(BOB, p);
        assertEquals(NpcPosting.MAX_TOMBSTONES, p.tombstoneCount());
        assertEquals(all.get(39), p.lastTombstone());

        NpcPosting loaded = restart(town).findPosting(BOB);
        assertEquals(all.subList(8, 40), loaded.getTombstones());
        assertFalse(loaded.isTombstoned(all.get(7)));
        assertTrue(loaded.isTombstoned(all.get(8)));
    }

    @Test
    void transitIsSavedAndTheSaveWaitIsNot() throws Exception {
        TownRecord town = town();
        NpcPosting p = new NpcPosting(BOB, FAR, PostingDuty.REPAIR_CREW, 0L);
        p.setTransit(new NpcPosting.Transit("TOWN", FAR.encode(), NpcPosting.STEP_ARRIVING));
        p.setAwaitingSaveSeq(9L);
        p.setUnseenSinceMs(123L);
        town.getOrCreatePostings().put(BOB, p);

        NpcPosting loaded = restart(town).findPosting(BOB);
        assertEquals(NpcPosting.STEP_ARRIVING, loaded.getTransit().getStep());
        assertEquals("TOWN", loaded.getTransit().getFrom());
        assertEquals(FAR.encode(), loaded.getTransit().getTo());
        assertEquals(PostingDuty.REPAIR_CREW, loaded.getDuty());
        assertNull(loaded.getAwaitingSaveSeq());
        assertEquals(0L, loaded.getUnseenSinceMs());
    }

    @Test
    void aPlaceFromANewerBuildIsKeptButNeverActedOn() {
        String json = "{\"npcKey\":\"townsfolk:bob\",\"place\":\"MOON:base\",\"duty\":\"RESIDENT\",\"entityUuid\":\""
            + UUID.randomUUID() + "\"}";
        NpcPosting p = new com.google.gson.Gson().fromJson(json, NpcPosting.class);
        assertNull(p.getPlace());
        assertEquals("MOON:base", p.getPlaceRaw());

        FakePostingWorld w = new FakePostingWorld();
        UUID stray = w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.playerAt(0, 0);
        w.town.getOrCreatePostings().put(BOB, p);
        w.ledger.rebuild(List.of(w.town));
        w.tick();
        assertTrue(w.events.isEmpty(), "nothing made, nothing removed");
        assertNull(w.ledger.sanitize(w.town.getTownId(), BOB, stray, 5, 5, true));
        assertFalse(w.ledger.belongsHere(w.town.getTownId(), BOB, PostingPlace.TOWN), "and the town does not respawn them");
    }

    @Test
    void placesRoundTripThroughTheirSavedText() {
        for (PostingPlace place : List.of(
            PostingPlace.TOWN,
            PostingPlace.outpost("ruin_a"),
            PostingPlace.landmark("lm:42"),
            PostingPlace.away("expedition"),
            PostingPlace.point(1000, 64.5, -20))) {
            assertEquals(place, PostingPlace.parse(place.encode()), place.encode());
        }
        assertEquals(PostingPlace.point(1000, 80, 1000), PostingPlace.parse("point:1000/80/1000"));
        assertEquals(PostingPlace.TOWN, PostingPlace.parse("town"));
        assertNull(PostingPlace.parse("point:1/2"));
        assertNull(PostingPlace.parse("outpost:"));
        assertNull(PostingPlace.parse("nowhere"));
        assertNull(PostingPlace.parse(null));
    }
}
