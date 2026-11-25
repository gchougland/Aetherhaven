package com.hexvane.aetherhaven.plotcreator;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.tenancy.TenancyAuthoring;
import com.hexvane.aetherhaven.tenancy.TenancyDefinition;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.joml.Vector3i;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The core building specialty invariant for shops for rent: the Plot Creator and the Building Editor both require the
 * shop's equipment, both refuse to save without it, both write the tenancy block from what was placed, and the shipped
 * corner shop, an edit of it and a community variant of it are all held to it.
 */
@Tag("curiosities")
class RentableShopAuthoringTest {
    private static final List<String> EQUIPMENT = List.of("Aetherhaven_Shop_Sign", "Aetherhaven_Stock_Chest",
        "Aetherhaven_Strongroom_Door", "Aetherhaven_Shop_Safe");
    /** Displays are the tenant's own now: placed by hand, never required equipment. */
    private static final List<String> DISPLAYS = List.of("Aetherhaven_Shop_Counter", "Aetherhaven_Display_Shelf", "Aetherhaven_Display_Stand");

    private static PlotCreatorDraft draft(String id) {
        var d = new PlotCreatorDraft();
        d.setConstructionId(id);
        d.setKinds(List.of(PlotBuildingKind.WORK));
        d.setCornerFirst(new Vector3i(-20, 0, -20));
        d.setCornerSecond(new Vector3i(20, 12, 20));
        d.setPlotAnchor(new Vector3i(0, 1, 0));
        d.setDisplayName("Test shop");
        d.setPrefabPath("test.prefab.json");
        return d;
    }

    private static void place(PlotCreatorDraft d, String block, int x, int y, int z) {
        var p = new PlotCreatorPoiDraft();
        p.setLocal(x, y, z);
        p.setBlockTypeId(block);
        p.setTags(List.of(CoreBuildingSpecialties.TAG));
        d.getPois().add(p);
    }

    private static void placeAll(PlotCreatorDraft d) {
        int x = 0;
        for (String block : EQUIPMENT) {
            place(d, block, x++, 1, -3);
        }
    }

    @Test
    void theCornerShopRequiresEveryPieceOfItsEquipmentForNewEditedAndVariantDrafts() throws Exception {
        var fresh = draft("plot_shop_corner");
        var def = new Gson().fromJson(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Buildings/plot_shop_corner.json")), ConstructionDefinition.class);
        var edited = draft("plot_shop_corner");
        PlotCreatorDraftLoader.loadIntoDraft(edited, def);
        var variant = draft("plot_community_shop");
        variant.setCountsAsConstructionIds(List.of("plot_shop_corner"));
        for (var d : List.of(fresh, edited, variant)) {
            assertTrue(CoreBuildingSpecialties.required(d, null).containsAll(EQUIPMENT), d.getConstructionId());
            assertTrue(TenancyAuthoring.isRentable(d, null));
            d.setImportantSpotsConfirmed(true);
            var steps = PlotBuildingKindRequirements.forDraft(d, null);
            for (String block : EQUIPMENT) {
                assertTrue(steps.stream().anyMatch(s -> s.type() == PlotCreatorSubstepType.SPECIALTY_BLOCK && block.equals(s.workResidentKind()) && s.minCount() == 1),
                    "cannot omit " + block + " from " + d.getConstructionId());
            }
        }
        assertNotNull(def.getTenancy());
        assertTrue(def.getTenancy().isComplete(), "the shipped corner shop can be let");
        for (var d : List.of(fresh, edited, variant)) {
            for (String display : DISPLAYS) {
                assertFalse(CoreBuildingSpecialties.required(d, null).contains(display), display + " is no longer required in " + d.getConstructionId());
            }
            assertFalse(PlotBuildingKindRequirements.requiresNpcShopSpots(d, null), "a shop for rent needs no built-in Shop Spot");
        }
    }

    @Test
    void olderShopJsonStaysValidAndANewShopNeedsNoDisplay() {
        var older = new Gson().fromJson("{\"kind\":\"shop\",\"signLocalPos\":[2,3,0],\"stockChestLocalPos\":[2,1,-8],\"displayCount\":5}",
            TenancyDefinition.class);
        assertTrue(older.isComplete(), "a shop saved with displays still lets");
        var empty = new Gson().fromJson("{\"kind\":\"shop\",\"signLocalPos\":[2,3,0],\"displayCount\":0}", TenancyDefinition.class);
        assertTrue(empty.isComplete(), "a shop with an empty floor lets");
        assertFalse(new Gson().fromJson("{\"kind\":\"shop\",\"displayCount\":3}", TenancyDefinition.class).isComplete(), "no sign, no lease");
        var d = draft("plot_shop_corner");
        placeAll(d);
        assertNull(TenancyAuthoring.validationError(d, null), "sign, chest and safe are enough");
        d.getPois().removeIf(p -> "Aetherhaven_Stock_Chest".equals(p.getBlockTypeId()));
        assertNotNull(TenancyAuthoring.validationError(d, null), "the Stock Chest stays required");
    }

    @Test
    void bothWritersRefuseAShopWithoutItsEquipmentAndWriteTheTenancyBlock(@TempDir Path dir) throws Exception {
        var d = draft("plot_shop_corner");
        assertThrows(java.io.IOException.class, () -> PlotCreatorJsonWriter.writeBuilding(dir.resolve("new.json"), d));
        assertThrows(java.io.IOException.class, () -> BuildingEditorJsonWriter.writeMerged(dir.resolve("edit.json"), d, Map.of()));
        placeAll(d);
        assertNull(PlotCreatorProductionRules.validationError(d, null));
        PlotCreatorJsonWriter.writeBuilding(dir.resolve("new.json"), d);
        var written = new Gson().fromJson(Files.readString(dir.resolve("new.json")), ConstructionDefinition.class);
        TenancyDefinition t = written.getTenancy();
        assertNotNull(t);
        assertArrayEquals(new int[] {0, 1, -3}, t.getSignLocalPos());
        assertArrayEquals(new int[] {1, 1, -3}, t.getStockChestLocalPos());
        assertArrayEquals(new int[] {2, 1, -3}, t.getStrongroomDoorLocalPos());
        assertEquals(0, t.getDisplayCount(), "an empty shop floor saves");
        assertTrue(t.isComplete(), "and can be let");
        assertArrayEquals(new int[] {3, 1, -3}, written.getShopSafeLocalPos());

        BuildingEditorJsonWriter.writeMerged(dir.resolve("edit.json"), d, Map.of("keepMe", "yes"));
        String edited = Files.readString(dir.resolve("edit.json"));
        assertTrue(edited.contains("\"tenancy\"") && edited.contains("keepMe"), "the editor writes the block and keeps what it does not know");

        d.getPois().removeIf(p -> "Aetherhaven_Shop_Safe".equals(p.getBlockTypeId()));
        assertNotNull(PlotCreatorProductionRules.validationError(d, null), "no safe, no save");
        assertThrows(java.io.IOException.class, () -> BuildingEditorJsonWriter.writeMerged(dir.resolve("edit2.json"), d, Map.of()));
    }

    @Test
    void anOrdinaryBuildingIsNotARentableShopAndGetsNoTenancyBlock(@TempDir Path dir) throws Exception {
        var d = draft("plot_doctor");
        assertFalse(TenancyAuthoring.isRentable(d, null));
        assertNull(TenancyAuthoring.validationError(d, null));
        var root = new java.util.LinkedHashMap<String, Object>();
        TenancyAuthoring.write(root, d, null);
        assertTrue(root.isEmpty());
    }
}
