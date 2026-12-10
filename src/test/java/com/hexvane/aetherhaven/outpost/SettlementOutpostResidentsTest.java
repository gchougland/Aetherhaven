package com.hexvane.aetherhaven.outpost;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity;
import com.hexvane.aetherhaven.townsfolk.data.TownsfolkCharacterCatalog;
import java.util.UUID;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SettlementOutpostResidentsTest {
    @Test void aSavedCitizenRetainsItsOwnIdentityAndSettlementAppearanceWithoutEnteringTheRandomPool() {
        var landmark = UUID.randomUUID();
        var first = new SettlementResidentIdentity("Feran_Windwalker", landmark, UUID.randomUUID());
        var second = new SettlementResidentIdentity("Feran_Windwalker", landmark, UUID.randomUUID());
        assertNotEquals(first.characterId(), second.characterId());
        assertEquals(first, SettlementResidentIdentity.parse(first.characterId()));
        var freshCatalog = TownsfolkCharacterCatalog.empty();
        var definition = freshCatalog.byId(first.characterId());
        assertEquals("Feran_Windwalker", definition.getModelAssetId());
        assertEquals("feran", definition.getRace());
        assertFalse(definition.getDisplayName().isBlank());
        assertEquals(definition.getDisplayName(), TownsfolkCharacterCatalog.empty().byId(first.characterId()).getDisplayName());
        assertTrue(definition.supportsAssignment("guard"));
        assertFalse(freshCatalog.allById().containsKey(first.characterId()));
        assertNull(SettlementResidentIdentity.parse("feran_settler_corrupt"));
    }

    @Test void aRecreatedCitizenCanRecoverTheOriginalCoatAndScaleFromTownData() {
        var citizen = new com.hexvane.aetherhaven.tourist.TouristRecord("resident", UUID.randomUUID(), UUID.randomUUID(), true, true);
        var appearance = new com.hexvane.aetherhaven.tourist.TouristRecord.SettlementAppearance(
            "Feran_Civilian", 1.07f, java.util.Map.of("Fur", "Sand"), java.util.Map.of("Tail", "Long"));
        citizen.setSettlementAppearance(appearance);
        var restored = new Gson().fromJson(new Gson().toJson(citizen), com.hexvane.aetherhaven.tourist.TouristRecord.class);
        assertEquals(appearance, restored.getSettlementAppearance());
    }

    @Test void originalBedCountSurvivesRestartsAndRepeatedAdoption() {
        var landmark = UUID.randomUUID();
        var post = new OutpostRecord(UUID.randomUUID(), landmark, 20, 30, 12, 20);
        String first = new SettlementResidentIdentity("Feran_Civilian", landmark, UUID.randomUUID()).characterId();
        String second = new SettlementResidentIdentity("Feran_Cub", landmark, UUID.randomUUID()).characterId();
        var bedA = new SettlementBeds.Bed(18, 61, 32);
        var bedB = new SettlementBeds.Bed(23, 61, 35);
        post.recordSettlementBeds(java.util.List.of(bedA, bedA, bedB));
        assertEquals(2, SettlementOutpostResidents.beds(post));
        assertTrue(post.enrollSettlementResident(first));
        assertTrue(post.enrollSettlementResident(second));
        var saved = new Gson().fromJson(new Gson().toJson(post), OutpostRecord.class);
        assertFalse(saved.enrollSettlementResident(first));
        assertFalse(saved.enrollSettlementResident("surplus-settler"));
        saved.recordSettlementBeds(java.util.List.of());
        assertEquals(2, SettlementOutpostResidents.beds(saved));
        assertEquals(0, SettlementOutpostResidents.beds(new Gson().fromJson("{}", OutpostRecord.class)));
    }

    @Test void aVillageWithNoBedsKeepsItsEmptyRosterAfterReload() {
        var post = new OutpostRecord(UUID.randomUUID(), UUID.randomUUID(), 0, 0, 10, 10);
        post.recordSettlementBeds(java.util.List.of());
        assertFalse(post.enrollSettlementResident("kweebec"));
        var saved = new Gson().fromJson(new Gson().toJson(post), OutpostRecord.class);
        assertTrue(saved.settlementBeds().isEmpty());
        assertFalse(saved.enrollSettlementResident("feran"));
    }

    @Test void scanningOnlyRunsNearTheSettlementAndSelectsFeranMarkers() {
        var bounds = new LandmarkBox(-12, 50, -20, 7, 70, 12);
        assertTrue(SettlementOutpostResidents.near(bounds, new Vector3d(8, 65, 15)));
        assertFalse(SettlementOutpostResidents.near(bounds, new Vector3d(105, 65, 0)));
        assertTrue(SettlementOutpostResidents.nativeRole("feran", "Feran"));
        assertTrue(SettlementOutpostResidents.nativeRole("feran", "Feran_T1"));
        assertTrue(SettlementOutpostResidents.nativeRole("feran", "Temple_Feran_Longtooth"));
        assertFalse(SettlementOutpostResidents.nativeRole("feran", "Scorpion"));
        assertFalse(SettlementOutpostResidents.nativeRole("feran", "Kweebec_Elder"));
        assertTrue(SettlementOutpostResidents.nativeRole("kweebec", "Kweebec_Elder"));
        assertTrue(SettlementOutpostResidents.nativeRole("kweebec", "Kweebec"));
    }
}
