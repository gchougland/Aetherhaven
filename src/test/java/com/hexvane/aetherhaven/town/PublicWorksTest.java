package com.hexvane.aetherhaven.town;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The record that holds bridges for everyone: it survives a save, owns no land and is nobody's town. */
class PublicWorksTest {
    @TempDir
    Path dir;

    private static TownRecord holder() {
        TownRecord holder = new TownRecord(UUID.randomUUID(), TownRecord.PUBLIC_WORKS_OWNER, "default", 0, 0, 0, 0, 0, 1L);
        holder.markPublicWorks();
        return holder;
    }

    @Test
    void itComesBackFromTheSaveWithItsBridgePlotAndStillOwnsNoLand() throws Exception {
        TownRecord holder = holder();
        UUID plotId = UUID.randomUUID();
        holder.addPlotInstance(new PlotInstance(plotId, "aetherhaven_bridge", PlotInstanceState.BLUEPRINTING, new PlotFootprintRecord(0, 60, 0, 9, 66, 9), 5, 64, 5, 1L));
        Path file = dir.resolve("towns.json");
        Files.write(file, TownWorldFile.toJsonBytes(List.of(holder)));

        TownRecord loaded = TownWorldFile.readOrEmpty(file).getTowns().getFirst();
        loaded.migrateTerritoryClaimsIfNeeded();

        assertTrue(loaded.isPublicWorks());
        assertNotNull(loaded.findPlotById(plotId));
        assertTrue(loaded.getClaimedTerritoryChunks().isEmpty(), "the holder must never be given land round world spawn");
        assertEquals(null, TownTerritoryClaims.findTownContainingBlock(List.of(loaded), "default", 0, 0));
    }

    @Test
    void anyoneMayBuildItsPlotsButNobodyBelongsToIt() {
        TownRecord holder = holder();
        UUID stranger = UUID.randomUUID();
        assertTrue(holder.playerCanManageConstructions(stranger));
        assertFalse(holder.hasMemberOrOwner(stranger));
    }

    @Test
    void anOrdinaryTownIsNotPublicWorks() {
        TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "default", 0, 0, 0, 1, 1, 1L);
        assertFalse(town.isPublicWorks());
    }
}
