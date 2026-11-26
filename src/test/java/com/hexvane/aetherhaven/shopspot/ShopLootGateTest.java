package com.hexvane.aetherhaven.shopspot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.hexvane.aetherhaven.reputation.VillagerReputationEntry;
import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Hook 8: loot rows gated by town level and by reputation; absent gates change nothing. */
class ShopLootGateTest {
    private static final String TABLE = """
        { "entries": [
          { "itemId": "Net_Willow", "weight": 5 },
          { "itemId": "Net_Silk", "weight": 2, "minTownLevel": 3 },
          { "itemId": "Net_Star", "weight": 1, "minReputation": { "npcRoleId": "CozyBugs_Naturalist", "amount": 50 } },
          { "itemId": "Net_Royal", "weight": 1, "minTownLevel": 5, "minReputation": { "npcRoleId": "CozyBugs_Naturalist", "amount": 25 } }
        ] }
        """;

    private record Gates(int townLevel, Map<String, Integer> rep) implements ShopLootTable.TownGates {
        @Override public int bestReputation(String npcRoleId) { return rep.getOrDefault(npcRoleId, 0); }
    }

    private static List<String> ids(ShopLootTable t) {
        return t.getEntries().stream().map(ShopLootTable.Entry::getItemId).toList();
    }

    @Test
    void aTableWithoutGatesIsTheSameTableForEveryTown() {
        ShopLootTable plain = ShopLootTable.parseJson("{\"entries\":[{\"itemId\":\"A\",\"weight\":1},{\"itemId\":\"B\",\"weight\":3}]}");
        assertSame(plain, plain.openFor(null));
        assertSame(plain, plain.openFor(new Gates(1, Map.of())));
        assertNull(plain.getEntries().get(0).getMinTownLevel());
        assertNull(plain.getEntries().get(0).getMinReputation());
    }

    @Test
    void gatesAreReadFromTheRow() {
        ShopLootTable t = ShopLootTable.parseJson(TABLE);
        assertEquals(3, t.getEntries().get(1).getMinTownLevel());
        assertEquals(new ShopLootTable.ReputationGate("CozyBugs_Naturalist", 50), t.getEntries().get(2).getMinReputation());
    }

    @Test
    void rowsOpenByLevelAndReputation() {
        ShopLootTable t = ShopLootTable.parseJson(TABLE);
        assertEquals(List.of("Net_Willow"), ids(t.openFor(new Gates(2, Map.of()))));
        assertEquals(List.of("Net_Willow", "Net_Silk"), ids(t.openFor(new Gates(3, Map.of("CozyBugs_Naturalist", 49)))));
        assertEquals(List.of("Net_Willow", "Net_Silk", "Net_Star"), ids(t.openFor(new Gates(4, Map.of("CozyBugs_Naturalist", 50)))));
        assertEquals(List.of("Net_Willow", "Net_Silk", "Net_Star", "Net_Royal"), ids(t.openFor(new Gates(5, Map.of("CozyBugs_Naturalist", 60)))));
        // Both gates of one row must hold.
        assertEquals(List.of("Net_Willow", "Net_Silk"), ids(t.openFor(new Gates(6, Map.of("CozyBugs_Naturalist", 10)))));
    }

    @Test
    void gatedRowsAreClosedWithNoTownToAsk() {
        assertEquals(List.of("Net_Willow"), ids(ShopLootTable.parseJson(TABLE).openFor(null)));
    }

    @Test
    void gatesSurviveAPackMerge() {
        ShopLootTable merged = ShopLootFiles.mergeLayers(ShopLootTable.parseJson("{\"entries\":[{\"itemId\":\"A\",\"weight\":1}]}"), List.of(TABLE));
        assertEquals(List.of("A", "Net_Willow"), ids(merged.openFor(new Gates(1, Map.of()))));
    }

    @Test
    void reputationIsTheBestAnyMemberHasWithAResidentOfThatRole() {
        TownRecord town = new TownRecord();
        UUID naturalist = UUID.randomUUID();
        ResidentNpcRecord resident = new ResidentNpcRecord();
        resident.setNpcRoleId("CozyBugs_Naturalist");
        resident.setLastEntityUuid(naturalist);
        town.getResidentNpcRecords().add(resident);
        for (int rep : new int[] {12, 57}) {
            VillagerReputationEntry entry = new VillagerReputationEntry();
            entry.setReputation(rep);
            town.getPlayerVillagerReputation().put(UUID.randomUUID().toString(), new java.util.LinkedHashMap<>(Map.of(naturalist.toString(), entry)));
        }
        ShopLootTable.TownGates gates = ShopLootGates.of(town);
        assertEquals(57, gates.bestReputation("CozyBugs_Naturalist"));
        assertEquals(0, gates.bestReputation("Someone_Else"));
    }
}
