package com.hexvane.aetherhaven.townsfolk;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.tourist.TouristRecord;
import com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity;
import com.hexvane.aetherhaven.townsfolk.data.TownsfolkCharacterCatalog;
import com.hexvane.aetherhaven.townsfolk.data.TownsfolkCharacterDefinition;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SettlementCharacterTest {
    @Test void purchasedResidentsKeepTheirIdentityButNeverJoinTheArrivalPool() {
        var catalog = TownsfolkCharacterCatalog.empty();
        for (String model : new String[]{"Kweebec_Sapling_Razorleaf", "Feran_Civilian"}) {
            var resident = new SettlementResidentIdentity(model, UUID.randomUUID(), UUID.randomUUID());
            String key = resident.characterId();
            assertEquals(resident, SettlementResidentIdentity.parse(key));
            var definition = catalog.byId(key);
            assertNotNull(definition);
            assertEquals(model, definition.getModelAssetId());
            assertEquals(resident.species(), definition.getRace());
            assertEquals(definition.getDisplayName(), catalog.byId(key).getDisplayName());
            assertEquals(resident.species().equals("feran"), definition.supportsAssignment("guard"));
            if (resident.species().equals("kweebec")) {
                assertEquals(java.util.Map.of("farming", 2, "mining", 2), definition.getStartingSkills());
            }
            assertFalse(catalog.allIds().contains(key));
        }
    }

    @Test void existingFeranAppearancesRoundTripThroughTheSharedSaveField() {
        var gson = new Gson();
        String saved = """
            {"feranAppearance":{"modelId":"Feran_Civilian","scale":0.88,"attachments":{"Hair":"Braids"}}}
            """;
        var resident = gson.fromJson(saved, TouristRecord.class);
        assertEquals("Braids", resident.getSettlementAppearance().attachments().get("Hair"));
        assertEquals(resident.getSettlementAppearance(), gson.fromJson(gson.toJson(resident), TouristRecord.class).getSettlementAppearance());
    }

    @Test void authoredKweebecsShareTheSettlementGuardRestriction() {
        var character = new Gson().fromJson("""
            {"race":"Kweebec","allowedAssignmentKinds":["tourist","guard","guild_adventurer"]}
            """, TownsfolkCharacterDefinition.class);
        assertTrue(character.supportsAssignment("tourist"));
        assertFalse(character.supportsAssignment("guard"));
        assertFalse(character.supportsAssignment("guild_adventurer"));
    }
}
