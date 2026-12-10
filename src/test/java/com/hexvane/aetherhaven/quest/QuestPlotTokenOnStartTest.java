package com.hexvane.aetherhaven.quest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("construction")
final class QuestPlotTokenOnStartTest {
    private static final Gson GSON = new Gson();

    private static ConstructionDefinition def(String id, String token) {
        String json = token == null
            ? "{\"id\":\"" + id + "\"}"
            : "{\"id\":\"" + id + "\",\"plotTokenItemId\":\"" + token + "\"}";
        return GSON.fromJson(json, ConstructionDefinition.class);
    }

    @Test
    void baseBuildingKeepsItsOwnTokenItem() {
        ConstructionDefinition inn = def("plot_inn", "Aetherhaven_Plot_Token_Inn");
        assertTrue(QuestPlotTokenOnStart.usesOwnLegacyToken(inn, inn));
    }

    @Test
    void lookVariantBorrowingTheBaseTokenGetsTheSharedToken() {
        // The Gingerbread Inn once named the core inn's token item, so Lyren's quest built the regular inn.
        ConstructionDefinition inn = def("plot_inn", "Aetherhaven_Plot_Token_Inn");
        ConstructionDefinition gingerbread = def("plot_gingerbread_inn", "Aetherhaven_Plot_Token_Inn");
        assertFalse(QuestPlotTokenOnStart.usesOwnLegacyToken(gingerbread, inn));
    }

    @Test
    void variantWithItsOwnTokenItemKeepsIt() {
        ConstructionDefinition inn = def("plot_inn", "Aetherhaven_Plot_Token_Inn");
        ConstructionDefinition own = def("plot_custom_inn", "SomeMod_Plot_Token_Custom_Inn");
        assertTrue(QuestPlotTokenOnStart.usesOwnLegacyToken(own, inn));
    }

    @Test
    void sharedTokenBuildingsNeverUseALegacyItem() {
        ConstructionDefinition inn = def("plot_inn", "Aetherhaven_Plot_Token_Inn");
        assertFalse(QuestPlotTokenOnStart.usesOwnLegacyToken(def("plot_stormwind_inn", "Aetherhaven_Plot_Token"), inn));
        assertFalse(QuestPlotTokenOnStart.usesOwnLegacyToken(def("plot_x", null), inn));
    }
}
