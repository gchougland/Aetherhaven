package com.hexvane.aetherhaven.shopspot;

import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * How much a villager or tourist takes from a player listing in one purchase. Building blocks go by the stack (a
 * shopper buying dirt takes a stack of 100, not one lot of 10); furniture and everything else go one lot at a time.
 */
public final class ShopperLots {
    private ShopperLots() {}

    /** Lots a shopper buys from this listing, or 0 when not even one lot is in stock. */
    public static int lotsToBuy(@Nonnull ShopPriceEntry entry, @Nullable String itemId, int stock) {
        Item item = itemId == null ? null : Item.getAssetMap().getAsset(itemId);
        boolean byStack = item != null && soldByTheStack(item);
        return lotsToBuy(entry.getBatchSize(), stock, byStack ? item.getMaxStack() : 0);
    }

    /**
     * Whole lots for one purchase. With a stack size, as many lots as fill one stack (at least one), or every whole lot
     * left when less than a stack is in stock; without one, a single lot.
     */
    static int lotsToBuy(int batchSize, int stock, int stackSize) {
        int lot = Math.max(1, batchSize);
        int inStock = Math.max(0, stock) / lot;
        if (inStock == 0) {
            return 0;
        }
        int wanted = stackSize > lot ? stackSize / lot : 1;
        return Math.min(wanted, inStock);
    }

    /** A placeable building block that is not furniture: the items shoppers buy by the stack. */
    static boolean soldByTheStack(@Nonnull Item item) {
        if (!item.hasBlockType() || item.getMaxStack() <= 1) {
            return false;
        }
        BlockType block = BlockType.getAssetMap().getAsset(item.getBlockId());
        return soldByTheStack(item.getCategories(), block == null ? null : block.getDrawType());
    }

    /**
     * Furniture categories never go by the stack. A block counts when the creative library files it under Blocks, or,
     * for blocks no category describes, when it is drawn as a cube.
     */
    static boolean soldByTheStack(@Nullable String[] categories, @Nullable DrawType drawType) {
        boolean blockCategory = false;
        if (categories != null) {
            for (String c : categories) {
                if (c == null) {
                    continue;
                }
                if (c.equals("Furniture") || c.startsWith("Furniture.")) {
                    return false;
                }
                if (c.equals("Blocks") || c.startsWith("Blocks.")) {
                    blockCategory = true;
                }
            }
        }
        return blockCategory || drawType == DrawType.Cube || drawType == DrawType.CubeWithModel;
    }
}
