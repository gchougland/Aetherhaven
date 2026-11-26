package com.hexvane.aetherhaven.inventory;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Item tags as an item's JSON writes them ({@code "Tags": {"Family": ["CozyBugs"]}}), read for the dialogue condition
 * {@code item_tag}. A tag is written {@code Family=CozyBugs} (that key holds that value) or {@code Family} (the item
 * has that key at all). Keys and values are matched exactly, as the engine stores them. Tags an item inherits from
 * its parent count: the engine merges them.
 */
public final class ItemTags {
    private ItemTags() {}

    /** Whether a set of raw tags holds {@code Key=Value}, or the key alone when no value is given. */
    public static boolean matches(@Nullable Map<String, String[]> rawTags, @Nullable String tag) {
        if (rawTags == null || rawTags.isEmpty() || tag == null) {
            return false;
        }
        String wanted = tag.trim();
        if (wanted.isEmpty()) {
            return false;
        }
        int split = wanted.indexOf(AssetExtraInfo.Data.TAG_VALUE_SEPARATOR);
        if (split < 0) {
            return rawTags.containsKey(wanted);
        }
        String key = wanted.substring(0, split).trim();
        String value = wanted.substring(split + 1).trim();
        if (key.isEmpty() || value.isEmpty()) {
            return false;
        }
        String[] values = rawTags.get(key);
        if (values == null) {
            return false;
        }
        for (String v : values) {
            if (value.equals(v)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the stack's item carries the tag. An empty stack or an item that no longer exists carries none. */
    public static boolean hasTag(@Nullable ItemStack stack, @Nonnull String tag) {
        if (ItemStack.isEmpty(stack)) {
            return false;
        }
        Item item = Item.getAssetMap().getAsset(stack.getItemId());
        AssetExtraInfo.Data data = item == null ? null : item.getData();
        return data != null && matches(data.getRawTags(), tag);
    }

    /** How many items in the container carry the tag, counting every item of every stack. */
    public static int count(@Nonnull ItemContainer container, @Nonnull String tag) {
        return container.countItemStacks(stack -> hasTag(stack, tag));
    }
}
