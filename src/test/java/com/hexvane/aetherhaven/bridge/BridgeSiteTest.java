package com.hexvane.aetherhaven.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BridgeSiteTest {
    private static final BridgePlan.Terrain RIVER = (x, y, z) -> y > 60;
    private static final BridgeStyle WOOD = new BridgeStyle("wood", 10, "k", "Wood_Softwood_Planks", "Wood_Softwood_Fence", "Wood_Oak_Trunk");
    private static final BridgeStyle STONE = new BridgeStyle("stone", 20, "k", "Rock_Stone_Brick", "Rock_Stone_Brick_Wall", "Rock_Stone_Cobble");

    @Test
    void aBridgeAsksForAnyWoodOrAnyStoneAtOneForEveryTwoBlocks() {
        assertEquals(BridgeCost.ANY_WOOD, WOOD.resourceTypeId());
        assertEquals(BridgeCost.ANY_STONE, STONE.resourceTypeId());
        assertEquals(34, BridgeCost.count(68, 1.0));
        assertEquals(35, BridgeCost.count(69, 1.0));
        assertEquals(51, BridgeCost.count(68, 1.5));
        assertEquals(1, BridgeCost.count(1, 0.1));
        BridgePlan plan = BridgePlan.plan(0, 64, 0, 13, 64, 0, RIVER);
        BridgeSite site = new BridgeSite(plan, STONE, 1.0);
        List<MaterialRequirement> bill = site.materials();
        assertEquals(1, bill.size());
        assertEquals("Rock", bill.getFirst().getResourceTypeId());
        assertEquals(BridgeCost.count(plan.cells().size(), 1.0), bill.getFirst().getCount());
    }

    @Test
    void theSavedSiteKeepsEveryBlockThroughASaveAndLoad() {
        BridgePlan plan = BridgePlan.plan(10, 70, 20, 10, 73, -30, 5, RIVER);
        BridgeSite saved = new Gson().fromJson(new Gson().toJson(new BridgeSite(plan, WOOD, 1.0)), BridgeSite.class);
        assertEquals(plan.cells(), saved.cells());
        assertTrue(saved.alongZ());
        assertEquals(plan.length(), saved.length());
        assertEquals("Wood_Softwood_Fence", saved.blockId(BridgePlan.Part.RAIL));
        assertEquals(1, saved.materials().size());
    }

    @Test
    void theBuildingStaffSeesEveryBlockOnceAroundTheFirstEnd() {
        BridgePlan plan = BridgePlan.plan(0, 64, 0, 13, 65, 0, 4, RIVER);
        BridgeSite site = new BridgeSite(plan, WOOD, 1.0);
        Map<String, Integer> ids = Map.of("Wood_Softwood_Planks", 11, "Wood_Softwood_Fence", 12, "Wood_Oak_Trunk", 13);
        BridgePrefabBuffer buffer = BridgePrefabBuffer.of(site, 0, 64, 0, ids::get);
        Set<String> seen = new HashSet<>();
        var call = new com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferCall(new java.util.Random(0),
            PrefabRotation.fromRotation(com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None));
        buffer.forEach(
            com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer.iterateAllColumns(),
            (x, y, z, blockId, holder, support, rotation, filler, t, fluid, level) -> {
                assertTrue(seen.add(x + "," + y + "," + z), "one block per cell");
                assertEquals(blockId, buffer.getBlockId(x, y, z));
            },
            null, null, call
        );
        assertEquals(plan.cells().size(), seen.size());
        for (BridgePlan.Cell cell : plan.cells()) {
            assertTrue(seen.contains(cell.x() + "," + (cell.y() - 64) + "," + cell.z()));
            assertEquals(ids.get(site.blockId(cell.part())), buffer.getBlockId(cell.x(), cell.y() - 64, cell.z()));
        }
        assertEquals(1, buffer.getMinX());
        assertEquals(12, buffer.getMaxX());
    }
}
