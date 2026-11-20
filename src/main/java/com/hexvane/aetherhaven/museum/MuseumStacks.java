package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.inventory.ItemStackData;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The one place a given stack is turned into the text saved in {@code TownMuseum.Donation.stack} and
 * {@code TownMuseum.owed}, and back (DESIGN 4.4, 5.4). OWNER: m2-mounts.
 *
 * <p>The saved form is the stack as the engine's own codec writes it ({@code ItemStack.CODEC}, a
 * {@code BuilderCodec<ItemStack>} in the 0.7.7 jar, checked with javap), as the JSON text of that document: item id,
 * quantity, durability, metadata. Nothing is invented here, so a fish keeps its quality and a tool its wear.
 *
 * <p>Callers: m2-mounts (MuseumDonations writes the stack with every new record and every owed stack), m2-extras
 * (MuseumTakeBack reads it), m2-life (handing owed stacks over at the Door).
 */
public final class MuseumStacks {
    private MuseumStacks() {}

    /** The stack as saved text, or null when it is empty or cannot be serialised. */
    @Nullable
    public static String encode(@Nonnull ItemStack stack) {
        try {
            return ItemStackData.toText(stack);
        } catch (RuntimeException unwritable) {
            return null;
        }
    }

    /**
     * The stack a saved text holds, exactly as given, or null when the text is null, is from another game version or
     * names an item that does not exist on this server. A null means "given for good" (no Take back button).
     */
    @Nullable
    public static ItemStack decode(@Nullable String saved) {
        ItemStack stack = ItemStackData.fromText(saved);
        if (stack == null || stack.getItemId() == null) {
            return null;
        }
        return Item.getAssetMap().getAsset(stack.getItemId()) == null ? null : stack;
    }

    /** The item id a saved text names, read without asking whether the item exists here; null when unreadable. */
    @Nullable
    public static String itemIdOf(@Nullable String saved) {
        ItemStack stack = ItemStackData.fromText(saved);
        return stack == null ? null : stack.getItemId();
    }
}
