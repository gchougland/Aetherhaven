package com.hexvane.aetherhaven.bridge;

import javax.annotation.Nullable;

/**
 * What a bridge may take the place of: air (water is a fluid, so a water cell holds no block) and soft wild plants.
 * Everything else, a torch or a crop included, is in the way and refuses the bridge.
 */
public final class BridgeObstacles {
    private BridgeObstacles() {}

    /**
     * @param blockId the block in the cell, null or "Empty" for none
     * @param solid whether the block has the solid material
     */
    public static boolean replaceable(@Nullable String blockId, boolean solid) {
        if (blockId == null || blockId.isEmpty() || "Empty".equals(blockId)) {
            return true;
        }
        if (solid || !blockId.startsWith("Plant_")) {
            return false;
        }
        // Someone planted these on purpose.
        return !blockId.contains("Crop") && !blockId.contains("Sapling");
    }
}
