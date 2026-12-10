package com.hexvane.aetherhaven.archaeology.excavation;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.archaeology.excavation.core.Board;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardGenerator;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardSolver;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitLayout;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitLifecycle;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSite;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSiteStore;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitWorld;
import com.hexvane.aetherhaven.archaeology.excavation.core.Slot;
import com.hexvane.aetherhaven.archaeology.excavation.core.Tool;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationIds;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Open, persist, restore and restart a pit over a fake world: the ground always comes back exactly. */
@Tag("curiosities")
class PitLifecycleTest {
    static final PitLayout LAYOUT = new PitLayout(64, 64, 70);
    static final UUID TOWN = UUID.randomUUID();
    static final UUID OWNER = UUID.randomUUID();

    static FakePitWorld world() {
        FakePitWorld w = new FakePitWorld().ground(60, 60, 72, 72, 70);
        // A grass tuft on the patch and a rotated stone deep in it: both must come back as they were.
        w.blocks.put(FakePitWorld.k(65, 71, 66), "Plant_Grass_Lush_Short");
        w.rotations.put(FakePitWorld.k(66, 67, 65), 5);
        w.blocks.put(FakePitWorld.k(66, 67, 65), "Rock_Stone_Mossy");
        // The mound on its column.
        w.blocks.put(FakePitWorld.k(65, 71, 65), "Aetherhaven_Dig_Spot");
        return w;
    }

    static PitSite open(FakePitWorld w, PitSiteStore store) throws Exception {
        Board board = BoardGenerator.generate(9L, BoardGenerator.Size.MEDIUM);
        PitSite site = new PitSite(TOWN, OWNER, LAYOUT, 1000L, board, PitLifecycle.capture(w, LAYOUT, "Aetherhaven_Dig_Spot"));
        site.setFind("Aetherhaven_Strongbox_Wooden", 1, "uncommon", "Uncommon", false, 2);
        store.add(site);
        PitLifecycle.apply(w, site, ExcavationIds::key);
        return site;
    }

    static int mismatches(PitWorld w, PitSite site) {
        int wrong = 0;
        for (int[] cell : site.layout().cells()) {
            if (!ExcavationIds.key(site.board().slot(cell[3], cell[4])).equals(w.blockKey(cell[0], cell[1], cell[2]))) {
                wrong++;
            }
        }
        return wrong;
    }

    @Test void openingSavesEveryOriginalBeforeWritingAndTheWorldMatchesTheBoard(@TempDir Path dir) throws Exception {
        FakePitWorld w = world();
        PitSiteStore store = PitSiteStore.open(dir.resolve("excavations.json"));
        Map<String, String> before = w.snapshot();
        PitSite site = open(w, store);
        assertEquals(16 * 5, site.originals().size(), "four by four columns, five rows each");
        assertTrue(Files.size(store.file()) > 0);
        assertEquals(0, mismatches(w, site));
        assertEquals(PitWorld.EMPTY, w.blockKey(65, 71, 65), "the mound sank into the pit");
        assertEquals(PitWorld.EMPTY, w.blockKey(65, 71, 66), "the grass tuft is cleared from the patch");
        assertEquals(ExcavationIds.BED, w.blockKey(64, 67, 64));
        assertNotEquals(before, w.snapshot());
        // Outside the pit nothing changed.
        assertEquals("Soil_Grass", w.blockKey(63, 70, 64));
        assertEquals("Soil_Grass", w.blockKey(68, 70, 64));
    }

    @Test void fillingInPutsBackExactlyWhatWasThere(@TempDir Path dir) throws Exception {
        FakePitWorld w = world();
        Map<String, String> before = w.snapshot();
        before.remove(FakePitWorld.k(65, 71, 65)); // the mound itself is not put back
        PitSiteStore store = PitSiteStore.open(dir.resolve("excavations.json"));
        PitSite site = open(w, store);
        BoardSolver.play(site.board());
        PitLifecycle.apply(w, site, ExcavationIds::key);
        assertEquals(PitLifecycle.Restore.DONE, PitLifecycle.restore(w, site));
        // Everything is as it was, rotations too; only the used-up mound is gone.
        assertEquals(before, w.snapshot());
        assertEquals(PitWorld.EMPTY, w.blockKey(65, 71, 65), "filling in never brings back the mound");
        assertEquals(5, w.rotation(66, 67, 65));
        assertEquals("Plant_Grass_Lush_Short", w.blockKey(65, 71, 66));
        store.remove(site);
        assertTrue(store.sites().isEmpty());
    }

    @Test void aRestartBringsThePitBackFromDiskAndItStillFillsIn(@TempDir Path dir) throws Exception {
        FakePitWorld w = world();
        Path file = dir.resolve("excavations.json");
        PitSiteStore store = PitSiteStore.open(file);
        PitSite site = open(w, store);
        site.board().stroke(5, Tool.ROD);
        site.board().stroke(0, Tool.TROWEL);
        store.save();
        PitLifecycle.apply(w, site, ExcavationIds::key);

        // "Restart": a new store from the same file, nothing kept in memory.
        PitSiteStore again = PitSiteStore.open(file);
        assertEquals(1, again.sites().size());
        PitSite back = again.sites().getFirst();
        assertEquals(site.id(), back.id());
        assertEquals(0, mismatches(w, back), "the saved board matches the blocks left in the world");
        assertEquals(site.board().patience(), back.board().patience());
        assertEquals(TOWN, back.townId());
        assertEquals("Aetherhaven_Strongbox_Wooden", back.findItemId());
        assertEquals(2, back.pityBefore());
        assertSame(back, again.siteAt(64, 70, 64));
        assertNull(again.siteAt(70, 70, 70));

        assertEquals(PitLifecycle.Restore.DONE, PitLifecycle.restore(w, back));
        assertEquals("Soil_Grass", w.blockKey(64, 70, 64));
        assertEquals("Plant_Grass_Lush_Short", w.blockKey(65, 71, 66));
        again.remove(back);
        assertTrue(PitSiteStore.open(file).sites().isEmpty(), "the record is gone from disk once the ground is back");
    }

    @Test void anUnloadedChunkOrAPlayerInThePitWaits(@TempDir Path dir) throws Exception {
        FakePitWorld w = world();
        PitSiteStore store = PitSiteStore.open(dir.resolve("excavations.json"));
        PitSite site = open(w, store);
        w.loaded = false;
        int writes = w.writes;
        assertEquals(PitLifecycle.Restore.NOT_LOADED, PitLifecycle.restore(w, site));
        assertEquals(0, PitLifecycle.reconcile(w, site, ExcavationIds::key, ExcavationIds::isPitBlock));
        assertEquals(writes, w.writes, "nothing is written to a chunk that is not in memory");
        w.loaded = true;
        w.player = new int[] {65, 68, 65};
        assertEquals(PitLifecycle.Restore.PLAYER_INSIDE, PitLifecycle.restore(w, site));
        assertEquals(0, mismatches(w, site), "no earth is filled in on a player");
        assertNotNull(w.movedTo, "the player is lifted out to the rim");
        assertFalse(site.layout().containsColumn(w.movedTo[0], w.movedTo[2]), "the rim is beside the pit");
        assertEquals(LAYOUT.topY() + 1, w.movedTo[1], "standing on the old ground");
        assertEquals(PitLifecycle.Restore.DONE, PitLifecycle.restore(w, site), "and the next pass fills the pit in");
    }

    @Test void aPitWithOneSectionMissingStaysOpenUntilItCanAllBeFilledIn(@TempDir Path dir) throws Exception {
        // 0.8 keeps a column in memory while some of its sections are not: the bottom of this pit is in one of them.
        FakePitWorld w = world();
        PitSiteStore store = PitSiteStore.open(dir.resolve("excavations.json"));
        PitSite site = open(w, store);
        w.missingY.add(LAYOUT.minY());
        int writes = w.writes;
        assertEquals(PitLifecycle.Restore.NOT_LOADED, PitLifecycle.restore(w, site), "a half-written fill-in would leave a hole");
        assertEquals(writes, w.writes, "nothing is written while part of the pit is missing");
        w.missingY.clear();
        assertEquals(PitLifecycle.Restore.DONE, PitLifecycle.restore(w, site));
        for (PitSite.Original o : site.originals()) {
            assertEquals(o.key == null ? PitWorld.EMPTY : o.key, w.blockKey(o.x, o.y, o.z), "and then every cell is back");
        }
    }

    @Test void theRecordWinsOverAnythingThatSlippedThrough(@TempDir Path dir) throws Exception {
        FakePitWorld w = world();
        PitSiteStore store = PitSiteStore.open(dir.resolve("excavations.json"));
        PitSite site = open(w, store);
        w.set(64, 70, 64, PitWorld.EMPTY, 0); // a strata block knocked out
        w.set(65, 69, 65, ExcavationIds.BED, 0); // a pit block in the wrong cell
        w.set(66, 71, 66, "Furniture_Village_Crate", 0); // something foreign put into an empty cell
        int fixed = PitLifecycle.reconcile(w, site, ExcavationIds::key, ExcavationIds::isPitBlock);
        assertEquals(2, fixed);
        assertEquals("Furniture_Village_Crate", w.blockKey(66, 71, 66), "a foreign block is never destroyed by the repair");
        assertEquals(PitLifecycle.Restore.DONE, PitLifecycle.restore(w, site));
        assertEquals(PitWorld.EMPTY, w.blockKey(66, 71, 66), "the fill-in puts back the air that was there");
    }

    @Test void fluidThatGotInIsClearedWhenTheGroundComesBack(@TempDir Path dir) throws Exception {
        FakePitWorld w = world();
        PitSiteStore store = PitSiteStore.open(dir.resolve("excavations.json"));
        PitSite site = open(w, store);
        w.fluids.add(FakePitWorld.k(64, 68, 64));
        PitLifecycle.restore(w, site);
        assertFalse(w.hasFluid(64, 68, 64));
    }

    @Test void aPitExpiresAfterOneGameDay() {
        PitSite site = new PitSite(TOWN, OWNER, LAYOUT, 1000L, BoardGenerator.generate(1L, BoardGenerator.Size.SMALL), java.util.List.of());
        assertFalse(site.expired(1000L, 1440L));
        assertFalse(site.expired(2439L, 1440L));
        assertTrue(site.expired(2440L, 1440L));
        assertTrue(site.expired(-5000L, 1440L), "a clock set far back does not keep a pit open for ever");
    }

    @Test void theBedRowAndAboveRowFrameTheBoard() {
        assertEquals(LAYOUT.topY() + 1, LAYOUT.maxY());
        assertEquals(LAYOUT.topY() - 3, LAYOUT.minY());
        assertTrue(LAYOUT.withinOneChunk());
        assertFalse(new PitLayout(30, 0, 70).withinOneChunk());
        assertEquals(Slot.BED, BoardGenerator.generate(3L, BoardGenerator.Size.SMALL).slot(0, Board.BED_ROW));
    }
}
