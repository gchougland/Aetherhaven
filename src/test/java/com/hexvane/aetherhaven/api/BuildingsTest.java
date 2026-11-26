package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Hook 4 (c): an addon asks why its building is not offered. */
class BuildingsTest {
    @Test
    void problemsNameTheMissingBlocksOfALeftOutBuilding() {
        Gson gson = new Gson();
        ConstructionDefinition hut = gson.fromJson("{\"id\":\"addon_hut\",\"prefabPath\":\"Addon_Hut.prefab.json\"}", ConstructionDefinition.class);
        ConstructionDefinition shed = gson.fromJson("{\"id\":\"addon_shed\",\"prefabPath\":\"Addon_Shed.prefab.json\"}", ConstructionDefinition.class);
        ConstructionCatalog catalog = ConstructionCatalog.forTests(Map.of("addon_hut", hut, "addon_shed", shed),
            d -> d.getId().equals("addon_hut") ? List.of("Addon_Moth_Lamp", "Addon_Light_Sheet") : List.of());
        assertEquals(List.of("Addon_Moth_Lamp", "Addon_Light_Sheet"), Buildings.problems(catalog, "addon_hut"));
        assertTrue(Buildings.problems(catalog, "addon_shed").isEmpty());
        assertTrue(Buildings.problems(catalog, "nothing_here").isEmpty());
        assertTrue(Buildings.problems(catalog, null).isEmpty());
    }

    @Test
    void beforeAetherhavenStartsTheAnswerIsEmpty() {
        assertTrue(Buildings.problems("addon_hut").isEmpty());
    }
}
