package com.hexvane.aetherhaven.construction;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.dialogue.DialogueCatalog;
import com.hexvane.aetherhaven.prefab.PrefabBlockCheck;
import com.hexvane.aetherhaven.prefab.PrefabJsonStream;
import com.hexvane.aetherhaven.quest.CoreVillagerHousing;
import com.hexvane.aetherhaven.quest.QuestCatalog;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hexvane.aetherhaven.villager.data.VillagerDefinitionCatalog;
import java.net.URL;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Hook 4: a building whose prefab names a block that is not loaded is left out of the catalog, safely. */
class LeftOutBuildingsTest {
    private static final ClassLoader LOADER = LeftOutBuildingsTest.class.getClassLoader();
    private static final String COTTAGE = "plot_house_hytiny_cozy_cottage";

    private static Map<String, ConstructionDefinition> shipped() {
        ConstructionCatalog catalog = ConstructionCatalog.loadFromAssetPacksOrClasspath(LOADER);
        Map<String, ConstructionDefinition> byId = new LinkedHashMap<>();
        for (ConstructionDefinition def : catalog.list()) {
            byId.put(def.getId(), def);
        }
        return byId;
    }

    private static PrefabJsonStream.Scan shippedPrefab(ConstructionDefinition def) throws Exception {
        URL url = LOADER.getResource("Server/Prefabs/" + def.getPrefabPath());
        assertNotNull(url, "shipped prefab of " + def.getId());
        return PrefabJsonStream.scan(Path.of(url.toURI()));
    }

    /** The shipped cottage variant with one of its real blocks treated as not loaded; every other building intact. */
    private static ConstructionCatalog catalogWithoutOneCottageBlock(Map<String, ConstructionDefinition> byId, String[] dropped) throws Exception {
        PrefabJsonStream.Scan cottage = shippedPrefab(byId.get(COTTAGE));
        dropped[0] = cottage.blockNames().stream().filter(n -> !n.equals("Empty")).findFirst().orElseThrow();
        return ConstructionCatalog.forTests(byId, def -> {
            if (!COTTAGE.equals(def.getId())) {
                return List.of();
            }
            try {
                return PrefabBlockCheck.missing(shippedPrefab(def), (v, n) -> n, n -> !n.equals(dropped[0]), f -> true);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void theShippedCatalogLeavesNothingOutWhenEveryBlockIsLoaded() {
        ConstructionCatalog catalog = ConstructionCatalog.loadFromAssetPacksOrClasspath(LOADER);
        assertTrue(catalog.leftOut().isEmpty());
        assertNotNull(catalog.get(COTTAGE));
    }

    @Test
    void aShippedVariantWithAMissingBlockIsLeftOutAndNamesIt() throws Exception {
        Map<String, ConstructionDefinition> byId = shipped();
        String[] dropped = new String[1];
        ConstructionCatalog catalog = catalogWithoutOneCottageBlock(byId, dropped);
        assertNull(catalog.get(COTTAGE), "left out of the catalog: never offered, crafted, placed or built");
        assertEquals(List.of(dropped[0]), catalog.leftOutMissingNames(COTTAGE));
        assertEquals(byId.size() - 1, catalog.ids().size(), "every other building stays");
        assertNotNull(catalog.get("plot_house"));
        assertTrue(catalog.leftOutMissingNames("plot_house").isEmpty());
        assertTrue(catalog.leftOutMissingNames("no_such_building").isEmpty());
    }

    @Test
    void aPlotPlacedBeforeIsKeptAndStillCountsAsItsHouse() throws Exception {
        Map<String, ConstructionDefinition> byId = shipped();
        ConstructionCatalog catalog = catalogWithoutOneCottageBlock(byId, new String[1]);
        TownRecord town = new TownRecord();
        PlotInstance plot = new PlotInstance();
        plot.setPlotId(UUID.randomUUID());
        plot.setConstructionId(COTTAGE);
        plot.setState(PlotInstanceState.COMPLETE);
        town.addPlotInstance(plot);
        // Saved and read back as the town file is: the plot row and its id survive untouched.
        TownRecord reloaded = new Gson().fromJson(new Gson().toJson(town), TownRecord.class);
        assertEquals(1, reloaded.getPlotInstances().size());
        assertEquals(COTTAGE, reloaded.getPlotInstances().getFirst().getConstructionId());
        assertEquals(PlotInstanceState.COMPLETE, reloaded.getPlotInstances().getFirst().getState());
        assertTrue(catalog.matchesGameplayConstruction(COTTAGE, "plot_house"), "its alias is still read");
        assertTrue(reloaded.hasCompletePlotWithConstruction(catalog, "plot_house"));
    }

    @Test
    void coreHousingStillLoadsWhenAWorkBuildingIsLeftOut() {
        var v = new Gson().fromJson("""
            {"npcRoleId":"Left_Out_Worker","dialogueVillagerKind":"left_out_worker","residentTreeId":"aetherhaven_alchemist",
             "displayName":"Left Out","workConstructionId":"plot_alchemist","innPoolEligible":false,"befriendable":false}
            """, VillagerDefinition.class);
        Map<String, ConstructionDefinition> byId = shipped();
        ConstructionCatalog catalog = ConstructionCatalog.forTests(byId, d -> "plot_alchemist".equals(d.getId()) ? List.of("Gone_Block") : List.of());
        assertNull(catalog.get("plot_alchemist"));
        var quests = assertDoesNotThrow(() -> CoreVillagerHousing.ensure(VillagerDefinitionCatalog.forTests(Map.of(v.getNpcRoleId(), v)),
            catalog, QuestCatalog.loadFromAssetPacksOrClasspath(LOADER), DialogueCatalog.loadFromAssetPacksOrClasspath(LOADER)));
        assertNotNull(quests.get("q_house_left_out_worker"));
    }

    @Test
    void aCheckThatThrowsLeavesTheBuildingIn() {
        Map<String, ConstructionDefinition> byId = shipped();
        ConstructionCatalog catalog = ConstructionCatalog.forTests(byId, d -> { throw new IllegalStateException("boom"); });
        assertTrue(catalog.leftOut().isEmpty());
        assertEquals(byId.size(), catalog.ids().size());
    }
}
