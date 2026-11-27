package com.hexvane.aetherhaven.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.outpost.OutpostHousing;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.town.HouseResidentAssignment;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Landmarks stage 5 (design 12.1): a visitor's house quest may be finished with a bed in a repaired outpost's fort.
 * Uses the shipped {@code q_house_townsfolk}. Town housing never hands out an outpost bed, and a finished quest is
 * never touched again.
 */
@Tag("town")
final class OutpostBedHousingQuestTest {
    private static final String Q = AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK;

    private static QuestDefinition shipped() throws Exception {
        return new Gson().fromJson(
            Files.readString(Path.of("subplugin-assets/Quests/Server/Aetherhaven/Quests/Housing/q_house_townsfolk.json")),
            QuestDefinition.class);
    }

    private static PlotInstance outpostPlot(PlotInstanceState state) {
        PlotInstance plot = new PlotInstance(UUID.randomUUID(), "outpost_quartzite_001", state,
            new PlotFootprintRecord(0, 0, 0, 30, 18, 28), 8, 7, 1, 0L);
        plot.setOutpostId(UUID.randomUUID().toString());
        return plot;
    }

    @Test
    void anOutpostBedFinishesTheShippedHousingQuest() throws Exception {
        QuestDefinition def = shipped();
        ConstructionCatalog catalog = ConstructionCatalog.empty();
        assertTrue(OutpostHousing.housesInABed(def));
        TownRecord town = new TownRecord();
        UUID visitor = UUID.randomUUID();
        town.addActiveQuest(Q);
        town.setQuestTargetEntityUuid(Q, visitor);
        QuestProgressionService.reconcile(def, catalog, town, Q);
        PlotInstance fort = outpostPlot(PlotInstanceState.COMPLETE);
        town.addPlotInstance(fort);

        // The move in gift is the player's to bring; a bed does not stand for it.
        assertNotNull(OutpostHousing.stepFirst(def, town, Q));
        assertEquals("gift", OutpostHousing.stepFirst(def, town, Q).id());
        town.completeQuestObjective(Q, "gift");
        assertNull(OutpostHousing.stepFirst(def, town, Q));
        assertEquals("token", QuestProgressionService.currentObjective(def, town, Q).id());

        // The steps toward a house in town are set aside, then the bed is given.
        assertEquals(2, OutpostHousing.markStepsABedReplaces(def, town, Q), "token and build");
        assertFalse(town.isNpcHomeResidentOnHousePlot(visitor, catalog));
        fort.setHomeResidentAt(0, visitor);
        assertTrue(town.isNpcHomeResidentOnHousePlot(visitor, catalog), "an outpost bed is a home");
        QuestProgressionService.reconcile(def, catalog, town, Q);
        assertTrue(town.isQuestObjectiveComplete(Q, "assign"), "the bed proves the assignment step");
        assertEquals("talk", QuestProgressionService.currentObjective(def, town, Q).id(), "now talk to them at the fort");

        town.completeQuestObjective(Q, "talk");
        assertTrue(QuestProgressionService.allObjectivesComplete(def, town, Q));
        town.completeQuest(Q);
        assertFalse(town.hasQuestActive(Q));
        assertEquals(0, OutpostHousing.markStepsABedReplaces(def, town, Q), "a completed quest is never granted or touched again");
    }

    @Test
    void anUnfinishedFortIsNoHome() {
        TownRecord town = new TownRecord();
        UUID who = UUID.randomUUID();
        PlotInstance ruin = outpostPlot(PlotInstanceState.ASSEMBLING);
        ruin.setHomeResidentAt(0, who);
        town.addPlotInstance(ruin);
        assertFalse(town.isNpcHomeResidentOnHousePlot(who, ConstructionCatalog.empty()));
    }

    @Test
    void townHousingNeverHandsOutAnOutpostBed() {
        ConstructionCatalog catalog = ConstructionCatalog.empty();
        TownRecord town = new TownRecord();
        PlotInstance fort = outpostPlot(PlotInstanceState.COMPLETE);
        town.addPlotInstance(fort);
        UUID villager = UUID.randomUUID();
        assertEquals(HouseResidentAssignment.Outcome.HOUSE_UNAVAILABLE,
            HouseResidentAssignment.check(town, fort.getPlotId(), 0, villager, catalog), "the town's house picker refuses a fort bed");
        assertEquals(HouseResidentAssignment.Outcome.HOUSE_UNAVAILABLE,
            HouseResidentAssignment.check(town, fort.getPlotId(), 0, null, catalog), "and cannot clear one either");
        // The outpost's own path: only beds within the plan's count, only a finished fort, and the town's own rules
        // about newcomers (here: a town too small to take one in).
        assertEquals(HouseResidentAssignment.Outcome.HOUSE_UNAVAILABLE,
            HouseResidentAssignment.checkOutpost(town, fort.getPlotId(), 4, 4, villager, catalog));
        assertEquals(HouseResidentAssignment.Outcome.TOWN_TOO_SMALL,
            HouseResidentAssignment.checkOutpost(town, fort.getPlotId(), 0, 4, villager, catalog));
        assertEquals(HouseResidentAssignment.Outcome.CLEARED,
            HouseResidentAssignment.checkOutpost(town, fort.getPlotId(), 3, 4, null, catalog));
        PlotInstance ruin = outpostPlot(PlotInstanceState.ASSEMBLING);
        town.addPlotInstance(ruin);
        assertEquals(HouseResidentAssignment.Outcome.HOUSE_UNAVAILABLE,
            HouseResidentAssignment.checkOutpost(town, ruin.getPlotId(), 0, 4, null, catalog), "not before the repair is done");
        assertFalse(HouseResidentAssignment.homeOnOutpost(town, villager));
        fort.setHomeResidentAt(1, villager);
        assertTrue(HouseResidentAssignment.homeOnOutpost(town, villager));
    }
}
