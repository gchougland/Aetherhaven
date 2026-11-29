package com.hexvane.aetherhaven.plotcreator;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.tenancy.TenancyAuthoring;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3i;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Core Player Shop equipment in shipped, edited and community plots. */
@Tag("curiosities")
class RentableShopAuthoringTest {
    private static final List<String> EQUIPMENT = List.of("Aetherhaven_Stock_Chest",
        "Aetherhaven_Shop_Safe");
    /** Displays are the tenant's own now: placed by hand, never required equipment. */
    private static final List<String> DISPLAYS = List.of("Aetherhaven_Shop_Counter", "Aetherhaven_Display_Shelf", "Aetherhaven_Display_Stand");

    private static PlotCreatorDraft draft(String id) {
        var d = new PlotCreatorDraft();
        d.setConstructionId(id);
        d.setKinds(List.of(PlotBuildingKind.PLAYER_SHOP));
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
    void thePlayerShopRequiresEveryPieceOfItsEquipmentForNewEditedAndVariantDrafts() throws Exception {
        var fresh = draft("plot_player_shop");
        var def = new Gson().fromJson(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Buildings/plot_player_shop.json")), ConstructionDefinition.class);
        var edited = draft("plot_player_shop");
        PlotCreatorDraftLoader.loadIntoDraft(edited, def);
        var variant = draft("plot_community_shop");
        variant.setCountsAsConstructionIds(List.of("plot_player_shop"));
        for (var d : List.of(fresh, edited, variant)) {
            assertTrue(CoreBuildingSpecialties.required(d, null).containsAll(EQUIPMENT), d.getConstructionId());
            assertFalse(TenancyAuthoring.isRentable(d, null));
            d.setImportantSpotsConfirmed(true);
            var steps = PlotBuildingKindRequirements.forDraft(d, null);
            for (String block : EQUIPMENT) {
                assertTrue(steps.stream().anyMatch(s -> s.type() == PlotCreatorSubstepType.SPECIALTY_BLOCK && block.equals(s.workResidentKind()) && s.minCount() == 1),
                    "cannot omit " + block + " from " + d.getConstructionId());
            }
        }
        assertNull(def.getTenancy());
        for (var d : List.of(fresh, edited, variant)) {
            for (String display : DISPLAYS) {
                assertFalse(CoreBuildingSpecialties.required(d, null).contains(display), display + " is no longer required in " + d.getConstructionId());
            }
            assertFalse(PlotBuildingKindRequirements.requiresNpcShopSpots(d, null), "a shop for rent needs no built-in Shop Spot");
        }
    }

    @Test
    void shippedPlayerShopFixturePositionsMatchThePlacedBlocks() throws Exception {
        Path server = Path.of("src/main/resources/Server");
        var def = new Gson().fromJson(Files.readString(server.resolve("Aetherhaven/Buildings/plot_player_shop.json")), ConstructionDefinition.class);
        var prefab = JsonParser.parseString(Files.readString(server.resolve("Prefabs").resolve(def.getPrefabPath()))).getAsJsonObject();
        Map<String, int[]> fixtures = new HashMap<>();
        for (var entry : prefab.getAsJsonArray("blocks")) {
            var block = entry.getAsJsonObject();
            String name = block.get("name").getAsString();
            if (!block.has("filler") && name.startsWith("Aetherhaven_")) {
                assertNull(fixtures.put(name, new int[]{block.get("x").getAsInt(), block.get("y").getAsInt(), block.get("z").getAsInt()}), name);
            }
        }
        assertArrayEquals(def.getManagementBlockLocalPos(), fixtures.get("Aetherhaven_Management_Block"));
        assertArrayEquals(def.getShopSafeLocalPos(), fixtures.get("Aetherhaven_Shop_Safe"));
        assertFalse(fixtures.containsKey("Aetherhaven_Shop_Sign"));
        assertArrayEquals(def.getStockChestLocalPos(), fixtures.get("Aetherhaven_Stock_Chest"));
        assertFalse(fixtures.containsKey("Aetherhaven_Strongroom_Door"));
        assertFalse(fixtures.containsKey("Aetherhaven_Shop_Spot"));
    }

    @Test
    void bothWritersRequireThePlayerShopEquipmentWithoutARentSign(@TempDir Path dir) throws Exception {
        var d = draft("plot_player_shop");
        assertThrows(java.io.IOException.class, () -> PlotCreatorJsonWriter.writeBuilding(dir.resolve("new.json"), d));
        assertThrows(java.io.IOException.class, () -> BuildingEditorJsonWriter.writeMerged(dir.resolve("edit.json"), d, Map.of()));
        placeAll(d);
        assertNull(PlotCreatorProductionRules.validationError(d, null));
        PlotCreatorJsonWriter.writeBuilding(dir.resolve("new.json"), d);
        var written = new Gson().fromJson(Files.readString(dir.resolve("new.json")), ConstructionDefinition.class);
        assertNull(written.getTenancy());
        assertArrayEquals(new int[] {0, 1, -3}, written.getStockChestLocalPos());
        assertArrayEquals(new int[] {1, 1, -3}, written.getShopSafeLocalPos());

        BuildingEditorJsonWriter.writeMerged(dir.resolve("edit.json"), d, Map.of("keepMe", "yes"));
        String edited = Files.readString(dir.resolve("edit.json"));
        assertFalse(edited.contains("\"tenancy\""));
        assertTrue(edited.contains("keepMe"));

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
