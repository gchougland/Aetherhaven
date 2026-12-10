package com.hexvane.aetherhaven.construction.assembly;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BuildingStaffManaTest {
    @Test
    void eachStaffTierGrantsItsManaPoolAndNothingElseDoes() {
        // Old totals 150/250/400/600/900 minus the 100 every player has had since Hytale 0.7.
        assertEquals(50f, BuildingStaffMana.manaFor("Aetherhaven_Building_Staff"));
        assertEquals(150f, BuildingStaffMana.manaFor(BuildingStaffTiers.STAFF_ITEM_ID_IRON));
        assertEquals(300f, BuildingStaffMana.manaFor(BuildingStaffTiers.STAFF_ITEM_ID_THORIUM));
        assertEquals(500f, BuildingStaffMana.manaFor(BuildingStaffTiers.STAFF_ITEM_ID_COBALT));
        assertEquals(800f, BuildingStaffMana.manaFor(BuildingStaffTiers.STAFF_ITEM_ID_ADAMANTITE));
        // The hidden Workplace Tool alias inherits the base staff in JSON, so it keeps the base pool.
        assertEquals(50f, BuildingStaffMana.manaFor("Aetherhaven_Workplace_Tool"));
        assertEquals(0f, BuildingStaffMana.manaFor("Aetherhaven_Path_Tool"));
        assertEquals(0f, BuildingStaffMana.manaFor(null));
    }
}
