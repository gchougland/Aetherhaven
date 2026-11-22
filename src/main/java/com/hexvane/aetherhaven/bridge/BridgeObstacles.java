package com.hexvane.aetherhaven.bridge;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a bridge does with the blocks already in its way. Engine-free, so the rules can be tested without a server.
 *
 * <p>A bridge builds regardless of terrain: soil, stone, sand, logs, leaves, plants, crops, water and anything else
 * loose in the span is built through and replaced. Only these stop it, because they must never be destroyed:
 * <ul>
 *   <li>a block that belongs to a town: this mod's own blocks (a charter, a management block, plot signs, strongboxes
 *       and the rest), whose loss would break a town. The mod's blocks that turn up in the wild on their own
 *       ({@link #WILD_MOD_BLOCKS}: dig spots) are terrain like any other;</li>
 *   <li>a cell inside a plot building's footprint or a town wall;</li>
 *   <li>a block that holds items (a chest, a barrel), whose contents would be lost;</li>
 *   <li>a solid block that cannot be broken at all (bedrock, barriers: the game gives it no way to be gathered).</li>
 * </ul>
 * Another town's claim is refused before any of this, by {@link BridgeAccess#mayBuildInTown}.
 */
public final class BridgeObstacles {
    /** Block ids of this mod start with this. */
    public static final String MOD_BLOCK_PREFIX = "Aetherhaven_";
    /** This mod's blocks that the world places by itself and that a bridge may build through. */
    public static final java.util.Set<String> WILD_MOD_BLOCKS = java.util.Set.of("Aetherhaven_Dig_Spot");

    /** Why a cell may not become part of a bridge. {@link #NONE} means the bridge may take it. */
    public enum Refusal {
        NONE,
        TOWN_BLOCK,
        PLOT,
        HOLDS_ITEMS,
        UNBREAKABLE
    }

    private BridgeObstacles() {}

    /**
     * Whether a cell counts as open air for finding the bank under a pressed plant and for letting a post go down:
     * no block (water is a fluid, so a water cell holds none), or a soft wild plant. The ground under it is not open,
     * so posts stop on the river bed and a press on grass marks the soil it grows on.
     *
     * @param blockId the block in the cell, null or "Empty" for none
     * @param solid whether the block has the solid material
     */
    public static boolean passable(@Nullable String blockId, boolean solid) {
        if (empty(blockId)) {
            return true;
        }
        if (solid || !blockId.startsWith("Plant_")) {
            return false;
        }
        // Someone planted these on purpose: a post does not go down through them.
        return !blockId.contains("Crop") && !blockId.contains("Sapling");
    }

    /**
     * Whether the bridge may take this cell, and if not, why.
     *
     * @param blockId the block in the cell (for a cell of a block that fills several, the block it belongs to), null
     *     or "Empty" for none
     * @param breakable whether the game lets the block be broken or gathered at all
     * @param holdsItems whether the block keeps an inventory
     * @param insidePlot whether the cell lies inside a plot building's footprint or a town wall
     */
    @Nonnull
    public static Refusal refusal(@Nullable String blockId, boolean breakable, boolean holdsItems, boolean insidePlot) {
        if (insidePlot) {
            return Refusal.PLOT;
        }
        if (empty(blockId)) {
            return Refusal.NONE;
        }
        if (WILD_MOD_BLOCKS.contains(blockId)) {
            return Refusal.NONE;
        }
        if (blockId.startsWith(MOD_BLOCK_PREFIX)) {
            return Refusal.TOWN_BLOCK;
        }
        if (holdsItems) {
            return Refusal.HOLDS_ITEMS;
        }
        if (!breakable) {
            return Refusal.UNBREAKABLE;
        }
        return Refusal.NONE;
    }

    /** The lang key (after {@code aetherhaven_bridge.msg.}) of the line that explains a refusal. */
    @Nonnull
    public static String messageKey(@Nonnull Refusal refusal) {
        return switch (refusal) {
            case TOWN_BLOCK -> "blockedTown";
            case PLOT -> "blockedPlot";
            case HOLDS_ITEMS -> "blockedItems";
            case UNBREAKABLE -> "blockedUnbreakable";
            case NONE -> "planned";
        };
    }

    private static boolean empty(@Nullable String blockId) {
        return blockId == null || blockId.isEmpty() || "Empty".equals(blockId);
    }
}
