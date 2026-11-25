package com.hexvane.aetherhaven.autonomy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.hexvane.aetherhaven.plotcreator.PlotCreatorSubstepType;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorWorkActivityTags;
import com.hexvane.aetherhaven.poi.PoiEntry;
import com.hexvane.aetherhaven.poi.PoiInteractionKind;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The 5.0 villagers do their own job at work, including on spots first saved with the leisure default. */
@Tag("autonomy")
class NewVillagerWorkActivityTest {
    private static PoiEntry poi(String... tags) {
        return new PoiEntry(UUID.randomUUID(), UUID.randomUUID(), 0, 0, 0, Set.of(tags), 1, null, null,
            PoiInteractionKind.WORK_SURFACE);
    }

    @Test
    void shippedLeisureWorkSpotsGetTheirOwnJob() {
        PoiEntry shipped = poi("WORK", "workActivity:leisure");
        assertEquals(VillagerWorkActivity.SWEEP, VillagerWorkActivity.resolve(shipped, "stablemaster"));
        assertEquals(VillagerWorkActivity.READ, VillagerWorkActivity.resolve(shipped, "curator"));
        assertEquals(VillagerWorkActivity.SWEEP, VillagerWorkActivity.resolve(poi("WORK"), "stablemaster"));
        // An author's own choice still wins, and visitors never take the job.
        assertEquals(VillagerWorkActivity.TEND, VillagerWorkActivity.resolve(poi("WORK", "workActivity:tend"), "stablemaster"));
        assertEquals(VillagerWorkActivity.LEISURE, VillagerWorkActivity.resolve(shipped, "visitor_stablemaster"));
        assertEquals(VillagerWorkActivity.LEISURE, VillagerWorkActivity.resolve(shipped, "leatherworker"));
    }

    @Test
    void theStablemasterRestsBetweenSweeps() {
        PoiEntry work = poi("WORK", "workActivity:leisure");
        int sweeping = 0;
        for (int i = 0; i < 100; i++) {
            VillagerWorkActivity beat = VillagerWorkActivity.chooseBeat(work, "stablemaster", false, i / 100.0);
            if (beat == VillagerWorkActivity.SWEEP) sweeping++;
            else assertEquals(VillagerWorkActivity.LEISURE, beat);
        }
        assertEquals(60, sweeping);
    }

    @Test
    void plotCreatorStampsTheCuratorsReadingOnNewWorkSpots() {
        // Sweeping is not one of the Plot Creator's pickable activities, so the Stablemaster's spot stays "leisure"
        // and the runtime rule above turns it into sweeping.
        assertEquals("read", PlotCreatorWorkActivityTags.resolveActivityId(PlotCreatorSubstepType.WORK_POI, "curator", List.of()));
        assertEquals("leisure", PlotCreatorWorkActivityTags.resolveActivityId(PlotCreatorSubstepType.WORK_POI, "stablemaster", List.of()));
    }
}
