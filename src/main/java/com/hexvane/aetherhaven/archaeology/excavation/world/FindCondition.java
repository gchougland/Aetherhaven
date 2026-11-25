package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hexvane.aetherhaven.archaeology.excavation.core.Condition;
import com.hexvane.aetherhaven.shopspot.ShopListing;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A find's condition on its stack, and what it does to the price. Relics, strongboxes and finds that do not stack (old
 * tools) carry the condition, written into the stack's metadata. Materials (coins, clay, bone, ores) carry none, so
 * they keep merging with their kind; a careful dig gives more of them instead.
 */
public final class FindCondition {
    /** Metadata key on the stack, a whole number 0 to 100. */
    public static final String META_KEY = "FindCondition";

    /** The key used before the name was made neutral. Read so finds dug under it keep their condition; never written. */
    private static final String LEGACY_META_KEY = "AetherhavenFindCondition";

    private FindCondition() {}

    /** The stack a lifted find becomes. */
    @Nonnull
    public static ItemStack stack(@Nonnull String itemId, int count, int condition) {
        if (stacks(itemId)) {
            return new ItemStack(itemId, Condition.scaleCount(count, condition));
        }
        return new ItemStack(itemId, Math.max(1, count)).withMetadata(META_KEY, Codec.INTEGER, Condition.clamp(condition));
    }

    /**
     * True for a find that is a material (coins, clay, bone, ores, gems, shells): it carries no condition, so it keeps
     * stacking with its kind, and a careful dig gives more of it instead. Relics, strongboxes and anything that does not
     * stack carry their condition on the stack.
     */
    public static boolean stacks(@Nonnull String itemId) {
        if (itemId.startsWith("Aetherhaven_Artifact_") || itemId.startsWith("Aetherhaven_Strongbox_")) {
            return false;
        }
        Item item = Item.getAssetMap().getAsset(itemId);
        return item != null && item.getMaxStack() > 1;
    }

    /** The condition on a stack, or null when it has none. */
    @Nullable
    public static Integer read(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return null;
        }
        Integer condition = stack.getFromMetadataOrNull(META_KEY, Codec.INTEGER);
        return condition != null ? condition : stack.getFromMetadataOrNull(LEGACY_META_KEY, Codec.INTEGER);
    }

    /**
     * What a stall pays per lot for a find in its condition: the full price for a Pristine find, less for a worse one.
     * Listings that carry no condition are paid as before.
     */
    public static long scaleShopGold(@Nonnull ShopSpotRecord record, long goldPerBatch) {
        if (goldPerBatch <= 0L) {
            return goldPerBatch;
        }
        Integer condition = read(ShopListing.stack(record, 1));
        return condition == null ? goldPerBatch : Condition.scalePrice(goldPerBatch, condition);
    }
}
