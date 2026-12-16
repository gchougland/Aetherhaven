package com.hexvane.aetherhaven.town;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.outpost.OutpostRecord;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Moving the charter moves the town's claimed chunks; which buildings must still fit. */
class CharterMoveTerritoryTest {
    private static TownRecord town() {
        TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "world", 8, 64, 8, 1, 2, 1_700_000_000_000L);
        TownTerritoryClaims.initializeStarterClaims(town);
        return town;
    }

    private static PlotInstance plot(int minX, int minZ, int maxX, int maxZ) {
        return new PlotInstance(UUID.randomUUID(), "house", PlotInstanceState.COMPLETE,
            new PlotFootprintRecord(minX, 64, minZ, maxX, 70, maxZ), minX, 64, minZ, 1_700_000_000_000L);
    }

    /** An outpost's fort may reach past its ring (a started upgrade, a fort larger than the ruin it was sized from). */
    @Test
    void anOutpostsOwnBuildingNeverBlocksAMove() {
        TownRecord town = town();
        OutpostRecord outpost = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), -600, 0, 10, 40);
        town.addOutpost(outpost);
        PlotInstance fort = plot(-625, -25, -575, 25);
        fort.setOutpostId(outpost.id());
        town.addPlotInstance(fort);
        assertNull(TownManager.firstPlotOutsideAfterClaimShift(town, 1, 0));
    }

    @Test
    void aTownBuildingLeftBehindIsNamed() {
        TownRecord town = town();
        PlotInstance house = plot(0, 0, 4, 4);
        town.addPlotInstance(house);
        assertNull(TownManager.firstPlotOutsideAfterClaimShift(town, 0, 0));
        assertSame(house, TownManager.firstPlotOutsideAfterClaimShift(town, 50, 0));
    }

    /** A house built in an outpost's ring stays with the ring, wherever the charter goes. */
    @Test
    void aBuildingInsideAnOutpostRingStillCounts() {
        TownRecord town = town();
        town.addOutpost(new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), -600, 0, 30, 40));
        town.addPlotInstance(plot(-605, -5, -595, 5));
        assertNull(TownManager.firstPlotOutsideAfterClaimShift(town, 3, 0));
    }
}
