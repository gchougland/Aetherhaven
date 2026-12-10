package com.hexvane.aetherhaven.townsfolk;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.outpost.OutpostProduction;
import com.hexvane.aetherhaven.outpost.OutpostRecord;
import com.hexvane.aetherhaven.posting.Postings;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity;
import com.hexvane.aetherhaven.workplace.WorkplaceFood;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KweebecWorkTest {
    private static final String ID = new SettlementResidentIdentity("Kweebec_Sapling", UUID.randomUUID(), UUID.randomUUID()).characterId();

    @Test void automaticPrioritiesManualChangesAndReloadUseTheSamePolicy() {
        var progress = new TownsfolkProgress();
        progress.bindCharacter(ID);
        progress.setEmployed(true);
        for (var skill : TownsfolkSkill.values()) progress.setSkill(skill, 5);
        Set<TownsfolkWorkType> allowed = Set.of(TownsfolkWorkType.FARMING, TownsfolkWorkType.BERRIES,
            TownsfolkWorkType.MYCOLOGY, TownsfolkWorkType.MINING);
        assertEquals(allowed, progress.startingPriorities().keySet());
        for (var type : TownsfolkWorkType.values()) progress.setPriority(type, 1);
        var town = new TownRecord();
        town.getTownsfolkProgress().put(ID, progress);
        var gson = new Gson();
        var restored = gson.fromJson(gson.toJson(town), TownRecord.class).getTownsfolkProgress().get(ID);
        for (var type : TownsfolkWorkType.values()) {
            assertEquals(allowed.contains(type), restored.canPerform(type, false, false, true), type.id);
        }
        assertFalse(restored.train(TownsfolkSkill.COMMERCE));
    }

    @Test void mixedOutpostCrewsReceiveTheSpeciesBonusOnlyForFarming() {
        var crew = List.of(new OutpostProduction.Resident(Postings.townsfolkKey(ID), 0),
            new OutpostProduction.Resident(Postings.townsfolkKey("other"), 0));
        var conditions = new OutpostProduction.Conditions(true, null, 1, 1, 4, item -> 100);
        for (var expected : Map.of("farming", 21, "mining", 20, "woodcutting", 10).entrySet()) {
            var specialty = new OutpostProduction.Specialty(expected.getKey(), "farming", null, "", "", 1,
                Map.of(0, List.of(new OutpostProduction.Line("output", 1))));
            var stock = new OutpostRecord.Production();
            for (int halfHours = 0; halfHours < 20; halfHours++) OutpostProduction.earn(stock, specialty, crew, 1800, conditions);
            assertEquals(expected.getValue(), stock.stock().get("output"), expected.getKey());
        }
    }

    @Test void onlySuccessfulKweebecTendingIncreasesFarmFoodAndItSurvivesReload() {
        var food = new WorkplaceFood();
        food.observeFarm(20, 0, true);
        for (int tick = 0; tick < 48; tick++) food.work(.25, true, true);
        assertFalse(food.completeCare(() -> false, "Watered", true));
        assertEquals(0, food.foodPoints());
        assertTrue(food.completeCare(() -> true, "Watered", true));
        var gson = new Gson();
        food = gson.fromJson(gson.toJson(food), WorkplaceFood.class);
        assertEquals(22, food.foodPoints());
        food.observeFarm(5, 0, true);
        assertEquals(55, food.foodPointTenths());
        food.observeFarm(20, 0, true);
        food.advance(WorkplaceFood.TENDING_INTERVAL_MINUTES, true, true, true);
        for (int tick = 0; tick < 48; tick++) food.work(.25, true, true);
        assertTrue(food.completeCare(() -> true, "Watered"));
        assertEquals(20, food.foodPoints());
    }
}
