package com.hexvane.aetherhaven.outpost;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.plotcreator.CoreBuildingSpecialties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MageTowerOutpostTest {
    private static final Path SERVER = Path.of("src/main/resources/Server");

    private static JsonObject read(Path file) throws Exception {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    @Test void shaleTowerRepairExplicitlyDrainsTheBasement() throws Exception {
        var tower = read(SERVER.resolve("Prefabs/Aetherhaven/MageTowers/Mage_Tower_Shale_Tier3_001_Restored.prefab.json"));
        assertTrue(tower.getAsJsonArray("fluids").isEmpty());
        // This cell contained only water in the original ruin. A sparse overlay must list it
        // for the repair's fluid pass to clear the water already present in the world.
        assertTrue(tower.getAsJsonArray("blocks").asList().stream().map(entry -> entry.getAsJsonObject())
            .anyMatch(block -> block.get("x").getAsInt() == 14 && block.get("y").getAsInt() == 24
                && block.get("z").getAsInt() == -1 && block.get("name").getAsString().equals("Empty")));
    }

    @Test void sandstoneTierThreeRestorationsKeepTheEntranceFromTheFrontStepsClear() throws Exception {
        Path towers = SERVER.resolve("Prefabs/Aetherhaven/MageTowers");
        for (String variant : new String[]{"001", "002"}) {
            var overlay = read(towers.resolve("Mage_Tower_Sandstone_Tier3_" + variant + "_Restored.prefab.json"));
            for (var entry : overlay.getAsJsonArray("blocks")) {
                var block = entry.getAsJsonObject();
                int x = block.get("x").getAsInt();
                int y = block.get("y").getAsInt();
                int z = block.get("z").getAsInt();
                // Both originals have a five-block-wide passage from the front steps to the hall.
                if (x >= 0 && x <= 4 && z >= -14 && z <= -5 && y >= 9 && y <= 11) {
                    assertEquals("Empty", block.get("name").getAsString(),
                        "Entrance obstructed in variant %s at (%d, %d, %d)".formatted(variant, x, y, z));
                }
            }
        }
    }

    @Test void eachTowerHasAGoldAndMaterialsBillBedsAndAWorkingEssenceStockpile() throws Exception {
        try (var files = Files.list(SERVER.resolve("Aetherhaven/Landmarks"))) {
            var towers = files.filter(f -> f.getFileName().toString().startsWith("mage_tower_")).toList();
            assertEquals(14, towers.size());
            for (var tower : towers) {
                var type = read(tower);
                assertTrue(type.get("clearable").getAsBoolean());
                assertTrue(type.get("claimable").getAsBoolean());
                var plan = type.getAsJsonObject("outpost");
                String id = plan.get("constructionId").getAsString();
                var def = read(SERVER.resolve("Aetherhaven/Buildings/Outposts/" + id + ".json"));
                assertEquals(plan.get("repairedPrefab"), def.get("prefabPath"), id);
                assertEquals("essences", plan.get("product").getAsString(), id);
                assertFalse(plan.has("purchaseGold"), id);
                var bill = new HashMap<String, Integer>();
                for (var entry : plan.getAsJsonArray("materials")) {
                    var line = entry.getAsJsonObject();
                    bill.put(line.get("item").getAsString(), line.get("count").getAsInt());
                }
                int tier = Integer.parseInt(id.substring(id.indexOf("_tier") + 5, id.lastIndexOf('_')));
                assertEquals(switch (tier) { case 2 -> 2000; case 3 -> 3000; case 4 -> 4500; case 5 -> 6000;
                    default -> throw new AssertionError(id); }, bill.get(AetherhavenConstants.ITEM_GOLD_COIN), id);
                assertTrue(bill.size() >= 3, id);
                for (var entry : def.getAsJsonArray("materials")) {
                    var line = entry.getAsJsonObject();
                    String key = line.has("resourceTypeId") ? "resource:" + line.get("resourceTypeId").getAsString() : line.get("itemId").getAsString();
                    assertEquals(line.get("count").getAsInt(), bill.remove(key), id + " " + key);
                }
                assertTrue(bill.isEmpty(), id);
                var overlay = read(SERVER.resolve("Prefabs").resolve(def.get("prefabPath").getAsString()));
                var cells = new HashMap<String, String>();
                for (var entry : overlay.getAsJsonArray("blocks")) {
                    var block = entry.getAsJsonObject();
                    if (block.has("filler") && block.get("filler").getAsInt() != 0) continue;
                    int[] xyz = {block.get("x").getAsInt()-overlay.get("anchorX").getAsInt(),
                        block.get("y").getAsInt()-overlay.get("anchorY").getAsInt(), block.get("z").getAsInt()-overlay.get("anchorZ").getAsInt()};
                    cells.put(Arrays.toString(xyz), block.get("name").getAsString());
                }
                int beds = 0;
                for (var entry : def.getAsJsonArray("pois")) {
                    var poi = entry.getAsJsonObject();
                    int[] cell = {poi.get("localX").getAsInt(), poi.get("localY").getAsInt(), poi.get("localZ").getAsInt()};
                    String block = poi.get("blockTypeId").getAsString();
                    assertEquals(block, cells.get(Arrays.toString(cell)), id + " " + Arrays.toString(cell));
                    if ("SLEEP".equals(poi.get("interactionKind").getAsString())) beds++;
                    if (OutpostResidentsService.STOCKPILE_BLOCK.equals(block))
                        assertArrayEquals(cell, OutpostProductionCatalog.get().stockpileLocal(id), id);
                }
                assertTrue(beds > 0, id);
                assertEquals(plan.get("beds").getAsInt(), beds, id);
                assertEquals(beds, def.get("maxHomeResidents").getAsInt(), id);
                assertTrue(CoreBuildingSpecialties.auditedBuildings().get(id).contains(OutpostResidentsService.STOCKPILE_BLOCK), id);
            }
        }
    }
}
