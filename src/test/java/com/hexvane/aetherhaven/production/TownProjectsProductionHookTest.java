package com.hexvane.aetherhaven.production;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.config.AetherhavenPluginConfig;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.TownProjectRules;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The Town Projects production perk at its real call site, the accrual engine. Here because Entry.create is package-private. */
@Tag("curiosities")
class TownProjectsProductionHookTest {
    private static TownRecord town() {
        return new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "test", 0, 100, 0, 1, 1, 0);
    }

    /** Entity ticks the engine needs before the miners' hut stores its first ore. */
    private static int ticksToFirstOre(TownRecord town) {
        var entry = ProductionCatalog.Entry.create(List.of("Ore_Copper"), new int[]{400}, new long[]{25});
        var state = new PlotProductionState();
        for (int tick = 1; tick <= 10_000; tick++) {
            ProductionAccrualEngine.applyEntityTicks(state, entry, town, "plot_miners_hut",
                ConstructionCatalog.empty(), new AetherhavenPluginConfig(), null, 0, 0, 1);
            if (state.getAmount("Ore_Copper") > 0) return tick;
        }
        return -1;
    }

    private static void finishProductionProject(TownRecord town, int percent) {
        ProjectDefinition def = new ProjectDefinition();
        def.id = "wheel";
        def.nameLangKey = "aetherhaven_projects.projects.waterwheel.name";
        def.requirements = new ArrayList<>(List.of(new ProjectDefinition.Requirement("Rock_Stone_Cobble", null, null, 5)));
        def.perk = new ProjectDefinition.Perk("production", percent);
        TownProjectRules.record(town.getProjects(), def, "item:Rock_Stone_Cobble", "p", 5);
        assertTrue(TownProjectRules.completeIfReady(town.getProjects(), def));
    }

    @Test
    void finishedProductionProjectsSpeedUpTheMineAndNothingElseChanges() {
        TownRecord oldSave = town();
        assertNull(oldSave.peekProjects());
        int base = ticksToFirstOre(oldSave);
        assertTrue(base > 0);
        assertNull(oldSave.peekProjects(), "accrual never creates project state");

        TownRecord noPerk = town();
        noPerk.getProjects();
        assertEquals(base, ticksToFirstOre(noPerk), "project state with nothing finished changes nothing");

        TownRecord withPerk = town();
        finishProductionProject(withPerk, 25);
        int boosted = ticksToFirstOre(withPerk);
        assertTrue(boosted < base, "the mine is faster with the perk: " + boosted + " vs " + base);
    }
}
