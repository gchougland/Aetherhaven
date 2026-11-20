package com.hexvane.aetherhaven.plot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.poi.BuildingPoisDefinition;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.joml.Vector3i;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The three 5.0 garden plots are park variants: they load, list under the park and fit their own bounds. */
@Tag("curiosities")
class ParkGardenVariantsTest {
    private static final String MANAGEMENT_BLOCK = "Aetherhaven_Management_Block";
    private static ConstructionCatalog catalog;
    private static Properties parksLang;

    @BeforeAll
    static void load() throws IOException {
        ClassLoader cl = ParkGardenVariantsTest.class.getClassLoader();
        catalog = ConstructionCatalog.loadFromAssetPacksOrClasspath(cl);
        parksLang = new Properties();
        try (InputStream in = cl.getResourceAsStream("Server/Languages/en-US/aetherhaven_parks.lang")) {
            assertNotNull(in, "aetherhaven_parks.lang is missing");
            parksLang.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"plot_park_rose_garden", "plot_park_koi_pond", "plot_park_orchard"})
    void gardenLoadsAsAParkVariantAndFitsItsBounds(String id) throws IOException {
        ConstructionDefinition def = catalog.get(id);
        assertNotNull(def, id + " did not load through the construction catalog");
        assertTrue(catalog.matchesGameplayConstruction(id, "plot_park"), id + " must count as the park");
        assertTrue(PlotCraftingCatalog.isCraftable(def), id + " must be craftable at the planning bench");
        assertTrue(PlotCraftingCatalog.groupKeysFor(catalog, def).contains("plot_park"), id + " must list under the park");

        String nameKey = def.getDisplayNameLangKey();
        assertNotNull(nameKey);
        assertTrue(nameKey.startsWith("aetherhaven_parks."), nameKey);
        assertNotNull(parksLang.getProperty(nameKey.substring("aetherhaven_parks.".length())), "missing lang " + nameKey);
        assertNotNull(parksLang.getProperty("buildings." + id + ".description"), "missing description for " + id);

        assertEquals(0, def.getTreasuryGoldCoinCost() % 5, "gold cost must be a multiple of five");
        for (MaterialRequirement m : def.getMaterials()) {
            assertEquals(0, m.getCount() % 5, id + " material counts must be multiples of five");
        }

        ClassLoader cl = getClass().getClassLoader();
        assertNotNull(
            cl.getResource("Common/Icons/ItemsGenerated/Aetherhaven_Token_" + id + ".png"),
            "missing plot token icon for " + id
        );

        String prefabPath = def.getPrefabPath();
        assertNotNull(prefabPath);
        JsonObject prefab;
        try (InputStream in = cl.getResourceAsStream("Server/Prefabs/" + prefabPath)) {
            assertNotNull(in, "prefab file missing: " + prefabPath);
            prefab = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }

        assertTrue(def.hasBoundsLocal(), id + " needs boundsLocal");
        Vector3i min = def.getBoundsLocalMin();
        Vector3i max = def.getBoundsLocalMax();
        Map<String, String> cells = new HashMap<>();
        for (JsonElement e : prefab.getAsJsonArray("blocks")) {
            JsonObject b = e.getAsJsonObject();
            int x = b.get("x").getAsInt();
            int y = b.get("y").getAsInt();
            int z = b.get("z").getAsInt();
            String name = b.get("name").getAsString();
            assertTrue(
                x >= min.x && x <= max.x && y >= min.y && y <= max.y && z >= min.z && z <= max.z,
                id + ": block " + name + " at " + x + "," + y + "," + z + " is outside boundsLocal"
            );
            assertFalse(name.startsWith("Bench_"), id + " uses a work bench block " + name);
            assertTrue(
                !name.startsWith("Aetherhaven_") || MANAGEMENT_BLOCK.equals(name),
                id + " uses a mod block " + name + "; gardens are vanilla blocks only"
            );
            if (!b.has("filler")) {
                cells.put(x + "," + y + "," + z, name);
            }
        }

        int[] mgmt = def.getManagementBlockLocalPos();
        assertNotNull(mgmt);
        assertEquals(MANAGEMENT_BLOCK, cells.get(mgmt[0] + "," + mgmt[1] + "," + mgmt[2]), id + " management block position");

        // Same band as AutonomyNavBounds.rangeForPlotFootprint, with the footprint taken from boundsLocal.
        int navFloor = min.y + def.getAutonomyNavFloorYAboveMinY();
        int navTop = Math.min(min.y + def.getAutonomyNavMaxStandYSpanAboveMinY(), max.y - def.getAutonomyNavRoofExclusionYBelowMaxY());

        List<BuildingPoisDefinition.PoiRow> pois = def.getPois();
        assertFalse(pois.isEmpty(), id + " needs leisure seats");
        for (BuildingPoisDefinition.PoiRow poi : pois) {
            String at = poi.getLocalX() + "," + poi.getLocalY() + "," + poi.getLocalZ();
            assertTrue(
                poi.getLocalY() >= navFloor && poi.getLocalY() <= navTop,
                id + " POI at " + at + " is outside the villager stand band " + navFloor + ".." + navTop
            );
            assertEquals(poi.getBlockTypeId(), cells.get(at), id + " POI at " + at + " must sit on its bench");
            assertTrue(poi.getTags().contains("FUN"), id + " POI at " + at + " must be a leisure spot");
        }
    }
}
