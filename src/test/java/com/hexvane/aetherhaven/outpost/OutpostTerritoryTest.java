package com.hexvane.aetherhaven.outpost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.map.TownBorderMapRenderer;
import com.hexvane.aetherhaven.town.ClaimedTerritoryChunkRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.town.TownWorldFile;
import com.hypixel.hytale.math.util.ChunkUtil;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Outpost land (design 9): rings of block columns that the three territory lookups know, that never enter the claimed
 * chunk list, and that change nothing at all for a town without outposts.
 */
@Tag("curiosities")
class OutpostTerritoryTest {
    private static final String WORLD = "default";

    @TempDir
    Path tempDir;

    /** A town whose starter land is chunks -4..3 on both axes (blocks -128..127). */
    private static TownRecord town(String name) {
        TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), WORLD, 0, 64, 0, 1, 4, 1_700_000_000_000L);
        town.setDisplayName(name);
        TownTerritoryClaims.initializeStarterClaims(town);
        return town;
    }

    private static OutpostRecord outpost(int cx, int cz, int radius) {
        return new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), cx, cz, radius, 64);
    }

    // ---- what the lookups did before outposts existed, written out again ----

    private static boolean oldContains(TownRecord town, int chunkX, int chunkZ) {
        for (ClaimedTerritoryChunkRecord c : town.getClaimedTerritoryChunks()) {
            if (c.getChunkX() == chunkX && c.getChunkZ() == chunkZ) {
                return true;
            }
        }
        return false;
    }

    private static TownRecord oldOwningChunk(List<TownRecord> towns, int chunkX, int chunkZ, UUID exclude) {
        for (TownRecord t : towns) {
            if (!WORLD.equals(t.getWorldName()) || (exclude != null && exclude.equals(t.getTownId()))) {
                continue;
            }
            if (oldContains(t, chunkX, chunkZ)) {
                return t;
            }
        }
        return null;
    }

    private static String json(TownRecord town) {
        return new String(TownWorldFile.toJsonBytes(List.of(town)), StandardCharsets.UTF_8);
    }

    @Test
    void withNoOutpostsEveryLookupAnswersAsBefore() {
        TownRecord a = town("Alder");
        TownRecord b = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), WORLD, 640, 64, 640, 1, 2, 1L);
        b.setDisplayName("Birch");
        TownTerritoryClaims.initializeStarterClaims(b);
        TownTerritoryClaims.addClaimBlock(b, 22, 18);
        List<TownRecord> towns = List.of(a, b);
        int claimedA = a.getClaimedTerritoryChunks().size();
        int claimedB = b.getClaimedTerritoryChunks().size();
        String before = json(a) + json(b);

        assertNull(a.peekOutposts());
        for (int cx = -8; cx <= 26; cx++) {
            for (int cz = -8; cz <= 26; cz++) {
                for (TownRecord t : towns) {
                    assertEquals(oldContains(t, cx, cz), TownTerritoryClaims.contains(t, cx, cz), "contains " + cx + "," + cz);
                    assertEquals(oldContains(t, cx, cz), TownTerritoryClaims.containsClaimedChunk(t, cx, cz));
                }
                assertSame(oldOwningChunk(towns, cx, cz, null), TownTerritoryClaims.findTownOwningChunk(towns, WORLD, cx, cz, null));
                assertSame(oldOwningChunk(towns, cx, cz, a.getTownId()),
                    TownTerritoryClaims.findTownOwningChunk(towns, WORLD, cx, cz, a.getTownId()));
                // The block forms answered per chunk before; sample the corners and the middle of every chunk.
                int[] offsets = {0, 15, 31};
                for (int ox : offsets) {
                    for (int oz : offsets) {
                        int x = ChunkUtil.minBlock(cx) + ox;
                        int z = ChunkUtil.minBlock(cz) + oz;
                        for (TownRecord t : towns) {
                            assertEquals(oldContains(t, cx, cz), TownTerritoryClaims.containsBlock(t, x, z));
                        }
                        assertSame(oldOwningChunk(towns, cx, cz, null),
                            TownTerritoryClaims.findTownContainingBlock(towns, WORLD, x, z));
                    }
                }
            }
        }
        // Another world still answers nothing.
        assertNull(TownTerritoryClaims.findTownOwningChunk(towns, "elsewhere", 0, 0, null));
        assertNull(TownTerritoryClaims.findTownContainingBlock(towns, "elsewhere", 0, 0));

        assertEquals(claimedA, a.getClaimedTerritoryChunks().size());
        assertEquals(claimedB, b.getClaimedTerritoryChunks().size());
        assertEquals(before, json(a) + json(b), "asking must not change a town");
        assertFalse(before.contains("\"outposts\""), "a town with no outposts saves no outposts field");
    }

    @Test
    void anOldSaveLoadsAndSavesWithoutAnOutpostsField() throws Exception {
        TownRecord old = town("Oldtown");
        Path file = tempDir.resolve("towns.json");
        Files.write(file, TownWorldFile.toJsonBytes(List.of(old)));
        String saved = Files.readString(file);
        assertFalse(saved.contains("outposts"));

        TownRecord loaded = TownWorldFile.readOrEmpty(file).getTowns().get(0);
        assertNull(loaded.peekOutposts());
        assertEquals(saved, json(loaded), "loading and saving an old town changes nothing");
    }

    @Test
    void aRingIsBlockColumnsNotChunks() {
        TownRecord town = town("Alder");
        OutpostRecord o = outpost(1000, 1000, 24);
        town.addOutpost(o);

        assertTrue(TownTerritoryClaims.containsBlock(town, 1000, 1000));
        assertTrue(TownTerritoryClaims.containsBlock(town, 1024, 1000), "on the radius");
        assertFalse(TownTerritoryClaims.containsBlock(town, 1025, 1000), "one past the radius");
        assertTrue(TownTerritoryClaims.containsBlock(town, 1000, 976));
        assertFalse(TownTerritoryClaims.containsBlock(town, 1000, 975));
        assertTrue(TownTerritoryClaims.containsBlock(town, 1016, 1017), "16^2 + 17^2 = 545 <= 576");
        assertFalse(TownTerritoryClaims.containsBlock(town, 1017, 1017), "17^2 + 17^2 = 578 > 576");
        assertFalse(TownTerritoryClaims.containsBlock(town, 1024, 1024), "the corner of the square is not in the circle");

        // Counted column by column, the land is a disc: close to pi r^2, far from the chunk square around it.
        int inside = 0;
        for (int x = 960; x <= 1040; x++) {
            for (int z = 960; z <= 1040; z++) {
                if (TownTerritoryClaims.containsBlock(town, x, z)) {
                    inside++;
                }
            }
        }
        assertTrue(Math.abs(inside - Math.PI * 24 * 24) < 60, "disc area, got " + inside);

        // The old town land is still whole chunks.
        assertTrue(TownTerritoryClaims.containsBlock(town, 127, 127));
        assertFalse(TownTerritoryClaims.containsBlock(town, 128, 127));
    }

    @Test
    void theChunkFormIsGenerousAndTheBlockFormIsExact() {
        TownRecord town = town("Alder");
        town.addOutpost(outpost(1000, 1000, 24));
        // Chunk 32 holds blocks 1024..1055; only its first column touches the ring.
        assertEquals(32, ChunkUtil.chunkCoordinate(1024));
        assertTrue(TownTerritoryClaims.contains(town, 32, 31), "any column of the chunk inside the ring");
        assertFalse(TownTerritoryClaims.containsBlock(town, 1030, 1000), "that chunk's other columns are not outpost land");
        assertFalse(TownTerritoryClaims.containsClaimedChunk(town, 32, 31), "and it is no claimed chunk");
        assertFalse(TownTerritoryClaims.contains(town, 33, 31));
        // The ring's corner chunk has no column inside the circle.
        assertFalse(TownTerritoryClaims.contains(town, ChunkUtil.chunkCoordinate(1030), ChunkUtil.chunkCoordinate(1030)));

        List<TownRecord> towns = List.of(town);
        assertSame(town, TownTerritoryClaims.findTownOwningChunk(towns, WORLD, 32, 31, null));
        assertNull(TownTerritoryClaims.findTownOwningChunk(towns, WORLD, 32, 31, town.getTownId()));
        assertSame(town, TownTerritoryClaims.findTownContainingBlock(towns, WORLD, 1024, 1000));
        assertNull(TownTerritoryClaims.findTownContainingBlock(towns, WORLD, 1025, 1000));
        assertNull(TownTerritoryClaims.findTownContainingBlock(towns, "elsewhere", 1000, 1000));
    }

    @Test
    void anOutpostNeverEntersTheClaimedChunkList() {
        TownRecord town = town("Alder");
        int claimed = town.getClaimedTerritoryChunks().size();
        LongSet chunksBefore = TownTerritoryClaims.toChunkIndexSet(town);
        int[] boundsBefore = new int[4];
        TownTerritoryClaims.claimBlockBounds(town, boundsBefore);
        int edgeBefore = TownTerritoryClaims.maxCharterToClaimEdgeBlocks(town);
        int expansionBefore = TownTerritoryClaims.countExpansionChunks(town);

        town.addOutpost(outpost(1000, 1000, 24));
        town.addOutpost(outpost(-900, 400, 40));

        assertEquals(claimed, town.getClaimedTerritoryChunks().size());
        assertEquals(chunksBefore, TownTerritoryClaims.toChunkIndexSet(town));
        int[] bounds = new int[4];
        TownTerritoryClaims.claimBlockBounds(town, bounds);
        assertEquals(List.of(boundsBefore[0], boundsBefore[1], boundsBefore[2], boundsBefore[3]),
            List.of(bounds[0], bounds[1], bounds[2], bounds[3]), "the bounding box does not stretch to the outpost");
        assertEquals(edgeBefore, TownTerritoryClaims.maxCharterToClaimEdgeBlocks(town));
        assertEquals(TownTerritoryClaims.charterToClaimBorderAlong(town, 1, 0), 127);
        assertEquals(expansionBefore, TownTerritoryClaims.countExpansionChunks(town), "land is no dearer");
        assertEquals(0, TownTerritoryClaims.countExpansionClaimBlocks(town));
        // Adjacency: land next to the ring is not "next to the town".
        assertFalse(TownTerritoryClaims.isAdjacentToClaim(town, 33, 31));
        assertFalse(TownTerritoryClaims.isAdjacentToClaim(town, 32, 31));
        // Connectivity and selling look at claimed chunks only.
        assertFalse(TownTerritoryClaims.isClaimBlockFullyOwned(town, 30, 30));
        assertEquals(TownTerritoryClaims.SellClaimBlockReject.NOT_OWNED,
            TownTerritoryClaims.reasonCannotSellClaimBlock(town, 30, 30));
        // The town border on the map still closes around the town: a claimed chunk beside a ring keeps its edge.
        LongSet perimeter = new LongOpenHashSet();
        TownBorderMapRenderer.collectPerimeterChunkIndices(List.of(town), perimeter);
        assertTrue(perimeter.contains(ChunkUtil.indexChunk(3, 0)));
        // Charter relocation moves claimed chunks; the outposts stay where they are.
        TownTerritoryClaims.shiftAllClaims(town, 2, 0);
        assertTrue(TownTerritoryClaims.containsClaimedChunk(town, 5, 0));
        assertTrue(TownTerritoryClaims.containsBlock(town, 1000, 1000));
        assertEquals(1000, town.peekOutposts().get(0).centreX());
    }

    @Test
    void landNeverGrowsOverARing() {
        TownRecord town = town("Alder");
        TownRecord other = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), WORLD, 5000, 64, 5000, 1, 2, 1L);
        other.setDisplayName("Birch");
        TownTerritoryClaims.initializeStarterClaims(other);
        List<TownRecord> towns = new ArrayList<>(List.of(town, other));

        // Chunks 4..5 by 0..1 lie beside the town: buying them is allowed while nothing is there.
        assertTrue(TownTerritoryClaims.canClaimBlock(town, 4, 0, towns));
        // Another town's ring over those chunks refuses the sale (design 8.3).
        OutpostRecord theirs = outpost(170, 16, 24);
        other.addOutpost(theirs);
        assertFalse(TownTerritoryClaims.canClaimBlock(town, 4, 0, towns));
        assertSame(other, TownTerritoryClaims.findTownOwningChunk(towns, WORLD, 4, 0, town.getTownId()));
        other.removeOutpost(theirs.id());
        assertTrue(TownTerritoryClaims.canClaimBlock(town, 4, 0, towns));
        // The town's own ring refuses it too: the outpost would vanish into the town.
        town.addOutpost(outpost(170, 16, 24));
        assertFalse(TownTerritoryClaims.canClaimBlock(town, 4, 0, towns));
        // Buying land toward its own outpost, short of the ring, is allowed; the two stay separate regions.
        assertTrue(TownTerritoryClaims.canClaimBlock(town, 4, 2, towns));
        assertTrue(TownTerritoryClaims.addClaimBlock(town, 4, 2));
        assertEquals(OutpostTerritory.REGION_TOWN, OutpostTerritory.regionOf(town, 130, 70));
        assertEquals(town.peekOutposts().get(0).id(), OutpostTerritory.regionOf(town, 170, 16));

        // Founding (or moving a charter) over a ring is refused through the same overlap test.
        LongSet starter = TownTerritoryClaims.buildStarterChunkIndexSet(230, 16, 1);
        assertTrue(TownTerritoryClaims.intersects(starter, town, null), "intersects also tests rings");
        assertFalse(TownTerritoryClaims.intersects(starter, town, town.getTownId()), "the excluded town is skipped there");
        OutpostTerritory.Hit hit = OutpostTerritory.findRingTouching(towns, WORLD, starter);
        assertNotNull(hit, "but every town's rings are tested for a new charter, its own included");
        assertSame(town, hit.town());
        assertNull(OutpostTerritory.findRingTouching(towns, "elsewhere", starter));
        assertNull(OutpostTerritory.findRingTouching(towns, WORLD, TownTerritoryClaims.buildStarterChunkIndexSet(3000, 3000, 2)));
    }

    @Test
    void aPlotMustLieWhollyInsideOneRegion() {
        TownRecord town = town("Alder");
        OutpostRecord far = outpost(1000, 1000, 24);
        town.addOutpost(far);

        assertEquals(OutpostTerritory.REGION_TOWN, OutpostTerritory.regionOf(town, 0, 0));
        assertEquals(far.id(), OutpostTerritory.regionOf(town, 1000, 1000));
        assertNull(OutpostTerritory.regionOf(town, 500, 500));

        assertEquals(OutpostTerritory.REGION_TOWN, OutpostTerritory.singleRegionOf(town, -10, -10, 10, 10));
        assertEquals(far.id(), OutpostTerritory.singleRegionOf(town, 990, 990, 1010, 1010));
        assertNull(OutpostTerritory.singleRegionOf(town, 1010, 990, 1030, 1010), "across the ring's edge");
        assertNull(OutpostTerritory.singleRegionOf(town, 120, 0, 140, 10), "across the town's edge");

        // A ring that touches the town's edge (data the claim rules never make): a plot cannot straddle the two
        // even though every one of its columns is the town's land.
        OutpostRecord touching = outpost(140, 16, 24);
        town.addOutpost(touching);
        for (int x = 120; x <= 135; x++) {
            assertTrue(TownTerritoryClaims.containsBlock(town, x, 16));
        }
        assertNull(OutpostTerritory.singleRegionOf(town, 120, 14, 135, 18), "town and outpost are two regions");
        // Two outposts are two regions as well.
        OutpostRecord second = outpost(1040, 1000, 24);
        town.addOutpost(second);
        assertNull(OutpostTerritory.singleRegionOf(town, 1015, 1000, 1030, 1000));
    }

    @Test
    void givingAnOutpostUpPutsEverythingBack() throws Exception {
        TownRecord town = town("Alder");
        String before = json(town);
        OutpostRecord o = outpost(1000, 1000, 24);
        o.setStandard(1001, 70, 1002, "Aetherhaven_Landmark_Socket", 3);
        o.posts().add(new int[] {1024, 71, 1000});
        town.addOutpost(o);

        String with = json(town);
        assertTrue(with.contains("\"outposts\""));
        Path file = tempDir.resolve("with-outpost.json");
        Files.writeString(file, with);
        TownRecord reread = TownWorldFile.readOrEmpty(file).getTowns().get(0);
        OutpostRecord back = reread.peekOutposts().get(0);
        assertEquals(o.id(), back.id());
        assertEquals(o.landmarkId(), back.landmarkId());
        assertEquals(24, back.radius());
        assertEquals(64, back.maxRadius());
        assertEquals(List.of(1001, 70, 1002), List.of(back.standardPos()[0], back.standardPos()[1], back.standardPos()[2]));
        assertEquals("Aetherhaven_Landmark_Socket", back.replacedBlock());
        assertEquals(3, back.replacedRotation());
        assertEquals(1, back.posts().size());
        assertTrue(TownTerritoryClaims.containsBlock(reread, 1000, 1000), "protection survives a save and load");
        assertTrue(OutpostClaimService.isFixtureCell(reread, 1001, 70, 1002));
        assertTrue(OutpostClaimService.isFixtureCell(reread, 1024, 71, 1000));
        assertFalse(OutpostClaimService.isFixtureCell(reread, 1001, 71, 1002));

        assertTrue(town.removeOutpost(o.id()));
        assertNull(town.peekOutposts());
        assertFalse(TownTerritoryClaims.containsBlock(town, 1000, 1000), "the land is free again");
        assertFalse(TownTerritoryClaims.contains(town, 31, 31));
        assertNull(TownTerritoryClaims.findTownContainingBlock(List.of(town), WORLD, 1000, 1000));
        assertEquals(before, json(town), "a town that gave its last outpost up saves as it did before");
        assertFalse(town.removeOutpost(o.id()));
    }

    @Test
    void boundaryPostColumnsRunAroundTheRingInsideIt() {
        List<int[]> columns = OutpostBorderPosts.ringColumns(1000, -500, 24, OutpostBorderPosts.SPACING);
        assertEquals(19, columns.size(), "2 pi 24 / 8, rounded");
        for (int[] c : columns) {
            assertTrue(OutpostTerritory.inRing(1000, -500, 24, c[0], c[1]), "a post stands on protected land");
            double d = Math.hypot(c[0] - 1000, c[1] + 500);
            assertTrue(d > 22.0, "and at the edge, not inside the ruin: " + d);
        }
        // Neighbours are about the spacing apart.
        for (int i = 0; i < columns.size(); i++) {
            int[] a = columns.get(i);
            int[] b = columns.get((i + 1) % columns.size());
            double gap = Math.hypot(a[0] - b[0], a[1] - b[1]);
            assertTrue(gap > 5.0 && gap < 11.0, "gap " + gap);
        }
        assertEquals(8, OutpostBorderPosts.ringColumns(0, 0, 3, 8).size(), "a tiny ring still gets posts");
    }

    @Test
    void theRingIsDrawnAsACircleOnTheMap() {
        TownRecord town = town("Alder");
        LongSet none = new LongOpenHashSet();
        OutpostBorderRasterizer.addRingChunks(town, none);
        assertTrue(none.isEmpty(), "nothing to draw for a town with no outposts");
        assertEquals(0, OutpostBorderRasterizer.ringPixels(town, 31, 31, 32, 32).length);
        LongSet townOnly = new LongOpenHashSet();
        TownBorderMapRenderer.collectPerimeterChunkIndices(List.of(town), townOnly);

        town.addOutpost(outpost(1000, 1000, 40));
        LongSet withRing = new LongOpenHashSet();
        TownBorderMapRenderer.collectPerimeterChunkIndices(List.of(town), withRing);
        assertTrue(withRing.containsAll(townOnly));
        assertTrue(withRing.size() > townOnly.size(), "the overlay now also repaints the chunks the circle crosses");
        // The circle crosses the chunk east of the centre; with radius 40 no chunk lies wholly inside it, but a
        // chunk far outside is not repainted.
        assertTrue(withRing.contains(ChunkUtil.indexChunk(ChunkUtil.chunkCoordinate(1040), ChunkUtil.chunkCoordinate(1000))));
        assertFalse(withRing.contains(ChunkUtil.indexChunk(ChunkUtil.chunkCoordinate(1100), ChunkUtil.chunkCoordinate(1000))));

        int total = 0;
        for (long key : withRing) {
            if (townOnly.contains(key)) {
                continue;
            }
            int cx = ChunkUtil.xOfChunkIndex(key);
            int cz = ChunkUtil.zOfChunkIndex(key);
            for (int index : OutpostBorderRasterizer.ringPixels(town, cx, cz, 32, 32)) {
                double x = ChunkUtil.minBlock(cx) + index % 32 + 0.5;
                double z = ChunkUtil.minBlock(cz) + index / 32 + 0.5;
                double d = Math.hypot(x - 1000.5, z - 1000.5);
                assertTrue(Math.abs(d - 40.5) <= 0.8, "a painted pixel lies on the ring's edge: " + d);
                total++;
            }
        }
        assertTrue(total > 200 && total < 500, "about one circumference of pixels, got " + total);

        // The renderer paints those pixels into the tile in the town's colour slot.
        int chunkX = ChunkUtil.chunkCoordinate(1040);
        int chunkZ = ChunkUtil.chunkCoordinate(1000);
        TownBorderMapRenderer.BorderGeometry geometry =
            TownBorderMapRenderer.collectBorderGeometry(chunkX, chunkZ, 32, 32, List.of(town), new int[] {0});
        assertEquals(OutpostBorderRasterizer.ringPixels(town, chunkX, chunkZ, 32, 32).length, geometry.pixelIndices.length);
        assertFalse(geometry.isEmpty());
    }
}
