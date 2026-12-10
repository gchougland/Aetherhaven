package com.hexvane.aetherhaven.posting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** {@code /ah villager reset} at an outpost: residents are made again at the outpost by the reconciler itself. */
@Tag("town")
class PostingRemakeAtPlaceTest {
    private static final String BOB = "townsfolk:bob";
    private static final String OUTPOST_ID = "fort-1";
    private static final PostingPlace FORT = PostingPlace.outpost(OUTPOST_ID);

    /** Bob posted to and standing at the fort at 1000,1000, with a player there. */
    private static FakePostingWorld settledAtFort() {
        FakePostingWorld w = new FakePostingWorld();
        w.outposts.put(OUTPOST_ID, new double[] {1000, 64, 1000});
        w.addNpc(BOB, 5, 5);
        w.load(0, 0);
        w.load(1000, 1000);
        w.playerAt(1000, 1000);
        PostingReconciler.assign(w, w.town, BOB, FORT, PostingDuty.RESIDENT);
        w.landSave();
        w.tick();
        w.events.clear();
        return w;
    }

    @Test
    void remakesTheResidentAtItsOutpostAfterTheSaveLands() {
        FakePostingWorld w = settledAtFort();
        UUID before = w.town.findPosting(BOB).getEntityUuid();
        // A stray second copy wandered off; the reset clears it too.
        UUID stray = w.addNpc(BOB, 1010, 1010);
        w.records.put(BOB, before);

        assertTrue(PostingReconciler.remakeAtPlace(w, w.town, BOB));
        NpcPosting p = w.town.findPosting(BOB);
        assertEquals(before, p.lastTombstone(), "the records' entity stays the newest tombstone");
        assertTrue(p.isTombstoned(stray));
        assertEquals(FORT, p.getPlace(), "still posted to the outpost");

        w.tick();
        assertEquals(0, w.count("spawn"), "nothing is made before the save lands");
        assertTrue(w.entities.containsKey(before));

        w.landSave();
        w.tick();
        assertFalse(w.entities.containsKey(before));
        assertFalse(w.entities.containsKey(stray));
        assertEquals(1, w.copies(BOB));
        assertEquals(1, w.copiesNear(BOB, 1000, 1000, 2), "made again at the outpost, not near the town");
        UUID after = w.town.findPosting(BOB).getEntityUuid();
        assertNotEquals(before, after);
        assertEquals(after, w.records.get(BOB));
    }

    @Test
    void aConfirmedDeadResidentIsNotRemade() {
        FakePostingWorld w = settledAtFort();
        UUID before = w.town.findPosting(BOB).getEntityUuid();
        w.dead.add(before);
        assertFalse(PostingReconciler.remakeAtPlace(w, w.town, BOB));
        assertEquals(before, w.town.findPosting(BOB).getEntityUuid());
    }

    @Test
    void doesNothingForAnNpcInTown() {
        FakePostingWorld w = new FakePostingWorld();
        w.addNpc(BOB, 5, 5);
        assertFalse(PostingReconciler.remakeAtPlace(w, w.town, BOB));
    }
}
