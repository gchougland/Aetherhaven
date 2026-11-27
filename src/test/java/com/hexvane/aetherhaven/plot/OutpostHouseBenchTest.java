package com.hexvane.aetherhaven.plot;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Landmarks stage 9: the Outpost House is offered at the plot bench; the outpost stages never are. */
class OutpostHouseBenchTest {
    private static ConstructionDefinition def(String id) throws Exception {
        return new Gson().fromJson(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Buildings/Outposts/" + id + ".json")),
            ConstructionDefinition.class);
    }

    @Test
    void theOutpostHouseIsOfferedAtTheBenchAndTheFortStagesAreNot() throws Exception {
        assertTrue(PlotCraftingCatalog.isCraftable(def("outpost_house_quartzite")), "players get an Outpost House token at the bench");
        for (int n = 1; n <= 4; n++) {
            for (String s : new String[] {"", "_hold", "_stronghold"}) {
                assertFalse(PlotCraftingCatalog.isCraftable(def("outpost_quartzite_00" + n + s)), "a fort stage is never a token");
            }
        }
    }
}
