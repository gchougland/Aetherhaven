package com.hexvane.aetherhaven.villager.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Hook 8: {@code innPoolRequires.anyCompleteConstructionIds}, "a museum OR a farm", beside the all-of form. */
class InnPoolRequiresAnyTest {
    private static final Gson GSON = new Gson();
    private static final ConstructionCatalog CATALOG = ConstructionCatalog.forTests(Map.of(
        "plot_museum", GSON.fromJson("{\"id\":\"plot_museum\",\"prefabPath\":\"M.prefab.json\"}", ConstructionDefinition.class),
        "plot_farm", GSON.fromJson("{\"id\":\"plot_farm\",\"prefabPath\":\"F.prefab.json\"}", ConstructionDefinition.class),
        "plot_inn", GSON.fromJson("{\"id\":\"plot_inn\",\"prefabPath\":\"I.prefab.json\"}", ConstructionDefinition.class)));

    private static TownRecord townWith(String... built) {
        TownRecord town = new TownRecord();
        for (String id : built) {
            PlotInstance plot = new PlotInstance();
            plot.setPlotId(UUID.randomUUID());
            plot.setConstructionId(id);
            plot.setState(PlotInstanceState.COMPLETE);
            town.addPlotInstance(plot);
        }
        return town;
    }

    private static InnPoolRequires parse(String json) {
        return GSON.fromJson(json, InnPoolRequires.class);
    }

    @Test
    void anyOfOpensWithEitherBuilding() {
        InnPoolRequires r = parse("{\"anyCompleteConstructionIds\":[\"plot_museum\",\"plot_farm\"]}");
        assertFalse(r.isEmpty(), "an any-only requirement is a requirement");
        assertFalse(r.satisfiedBy(townWith(), CATALOG));
        assertFalse(r.satisfiedBy(townWith("plot_inn"), CATALOG));
        assertTrue(r.satisfiedBy(townWith("plot_farm"), CATALOG));
        assertTrue(r.satisfiedBy(townWith("plot_museum"), CATALOG));
    }

    @Test
    void allOfAndAnyOfMustBothHold() {
        InnPoolRequires r = parse("{\"completeConstructionIds\":[\"plot_inn\"],\"anyCompleteConstructionIds\":[\"plot_museum\",\"plot_farm\"]}");
        assertFalse(r.satisfiedBy(townWith("plot_farm"), CATALOG));
        assertFalse(r.satisfiedBy(townWith("plot_inn"), CATALOG));
        assertTrue(r.satisfiedBy(townWith("plot_inn", "plot_museum"), CATALOG));
    }

    @Test
    void absentOrEmptyAnyOfChangesNothing() {
        assertTrue(parse("{}").isEmpty());
        assertTrue(parse("{\"anyCompleteConstructionIds\":[]}").isEmpty());
        InnPoolRequires allOnly = parse("{\"completeConstructionIds\":[\"plot_inn\"],\"anyCompleteConstructionIds\":[]}");
        assertTrue(allOnly.satisfiedBy(townWith("plot_inn"), CATALOG));
        assertFalse(allOnly.satisfiedBy(townWith(), CATALOG));
    }
}
