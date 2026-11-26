package com.hexvane.aetherhaven.outpost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hypixel.hytale.math.util.ChunkUtil;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The work-site sliver (design 9.4): a block column in a chunk an outpost ring touches, but outside the ring, is not
 * the town's land for anything that has the block in hand. Protection, plots, work sites and the map border all agree
 * on the ring; only true per chunk loops keep the generous chunk answer.
 */
@Tag("curiosities")
class OutpostRingAgreementTest {
    private static final String WORLD = "default";

    private static TownRecord town() {
        TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), WORLD, 0, 64, 0, 1, 4, 1_700_000_000_000L);
        TownTerritoryClaims.initializeStarterClaims(town);
        return town;
    }

    @Test
    void aColumnInATouchedChunkButOutsideTheRingIsNobodysLandForEveryBlockLookup() {
        TownRecord town = town();
        town.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 1000, 1000, 24, 64));
        List<TownRecord> towns = List.of(town);
        int slivers = 0;
        for (int x = 940; x <= 1060; x++) {
            for (int z = 940; z <= 1060; z++) {
                boolean inRing = OutpostTerritory.inRing(1000, 1000, 24, x, z);
                boolean chunkForm = TownTerritoryClaims.contains(town, ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(z));
                // What protection asks, what a work site and a page ask, and what a plot asks: all the ring.
                assertEquals(inRing, TownTerritoryClaims.containsBlock(town, x, z), x + "," + z);
                assertEquals(inRing, TownTerritoryClaims.findTownContainingBlock(towns, WORLD, x, z) == town, x + "," + z);
                assertEquals(inRing, OutpostTerritory.regionOf(town, x, z) != null, x + "," + z);
                // The chunk form may only err on the generous side.
                assertTrue(chunkForm || !inRing, "a ring column whose chunk is not the town's: " + x + "," + z);
                if (chunkForm && !inRing) {
                    slivers++;
                }
            }
        }
        assertTrue(slivers > 1000, "the sliver is real: " + slivers + " columns sit in touched chunks outside the ring");
        // One of them, by hand: chunk 32 (blocks 1024 to 1055) is touched by its first column only.
        assertTrue(TownTerritoryClaims.contains(town, 32, 31));
        assertFalse(TownTerritoryClaims.containsBlock(town, 1040, 1000));
        assertNull(TownTerritoryClaims.findTownContainingBlock(towns, WORLD, 1040, 1000));
        assertSame(town, TownTerritoryClaims.findTownContainingBlock(towns, WORLD, 1024, 1000));
    }

    @Test
    void withNoOutpostsTheBlockFormAndTheChunkFormAreTheSameAnswer() {
        TownRecord town = town();
        assertNull(town.peekOutposts());
        for (int x = -200; x <= 200; x += 3) {
            for (int z = -200; z <= 200; z += 3) {
                assertEquals(
                    TownTerritoryClaims.contains(town, ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(z)),
                    TownTerritoryClaims.containsBlock(town, x, z), x + "," + z);
            }
        }
    }

    @Test
    void theMapBorderIsPaintedOnTheRingsOwnEdge() {
        TownRecord town = town();
        int radius = 24;
        town.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 1000, 1000, radius, 64));
        int painted = 0;
        for (int cx = 28; cx <= 34; cx++) {
            for (int cz = 28; cz <= 34; cz++) {
                for (int index : OutpostBorderRasterizer.ringPixels(town, cx, cz, 32, 32)) {
                    int x = ChunkUtil.minBlock(cx) + index % 32;
                    int z = ChunkUtil.minBlock(cz) + index / 32;
                    painted++;
                    // One pixel is one column here: the line lies on the last ring columns and the first outside.
                    assertTrue(OutpostTerritory.inRing(1000, 1000, radius + 2, x, z), "painted far outside: " + x + "," + z);
                    assertFalse(OutpostTerritory.inRing(1000, 1000, radius - 2, x, z), "painted far inside: " + x + "," + z);
                }
            }
        }
        assertTrue(painted > 100, "a whole circle was painted, got " + painted);
    }

    /** Callers that hold a block must ask the block form; these two files are the audited exceptions. */
    @Test
    void noCallerTurnsABlockIntoAChunkToAskWhoseLandItIs() throws IOException {
        Path root = Path.of("src", "main", "java");
        assertTrue(Files.isDirectory(root), "run from the project folder");
        Pattern chunkOfBlock = Pattern.compile("TownTerritoryClaims\\s*\\.\\s*contains\\(\\s*\\w+\\s*,\\s*[\\w.]*chunkCoordinate\\(");
        List<String> hits = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String name = file.getFileName().toString();
                // NativeBuildingWork keeps the generous chunk form by design 9.4 (its cells are also tested against
                // a plot footprint, and a plot lies wholly inside one region).
                if (name.equals("TownTerritoryClaims.java") || name.equals("NativeBuildingWork.java")) {
                    continue;
                }
                if (chunkOfBlock.matcher(Files.readString(file)).find()) {
                    hits.add(name);
                }
            }
        }
        assertEquals(List.of(), hits, "use TownTerritoryClaims.containsBlock(town, x, z) for a block in hand");
    }
}
