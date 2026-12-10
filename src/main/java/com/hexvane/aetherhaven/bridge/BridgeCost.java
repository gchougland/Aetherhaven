package com.hexvane.aetherhaven.bridge;

/**
 * What a bridge costs. Like a base building it asks for any wood or any stone, never particular blocks, and far fewer
 * than the blocks it is made of: one for every two blocks, scaled by the town's resource cost setting.
 */
public final class BridgeCost {
    public static final String ANY_WOOD = "Wood_All";
    public static final String ANY_STONE = "Rock";
    public static final int BLOCKS_PER_MATERIAL = 2;

    private BridgeCost() {}

    public static int count(int blocks, double multiplier) {
        if (blocks <= 0) {
            return 0;
        }
        int base = (blocks + BLOCKS_PER_MATERIAL - 1) / BLOCKS_PER_MATERIAL;
        double scale = multiplier > 0 ? multiplier : 1.0;
        return Math.max(1, (int) Math.ceil(base * scale));
    }
}
