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

    /**
     * m2-play-code. The metadata key that marks the Curator's copy of a lore note a member READ and lodged in the
     * Reading Room (no item left any pack). A copy is never handed to a player: not on a refusal, not owed, not taken
     * back ({@link MuseumTakeBack} refuses it and says so).
     */
    public static final String CURATOR_COPY = "AetherhavenMuseumCuratorCopy";

    /** The Curator's copy of a note: one of the note item, marked. */
    @Nonnull
    public static ItemStack curatorCopy(@Nonnull String itemId) {
        return new ItemStack(itemId, 1).withMetadata(CURATOR_COPY, com.hypixel.hytale.codec.Codec.BOOLEAN, Boolean.TRUE);
    }

    /** Whether a stack is a Curator's copy. */
    public static boolean isCuratorCopy(@Nullable ItemStack stack) {
        if (stack == null || ItemStack.isEmpty(stack)) {
            return false;
        }
        Boolean copy = stack.getFromMetadataOrNull(CURATOR_COPY, com.hypixel.hytale.codec.Codec.BOOLEAN);
        return Boolean.TRUE.equals(copy);
    }

    /** Whether a saved stack text is a Curator's copy. */
    public static boolean isCuratorCopy(@Nullable String saved) {
        return isCuratorCopy(ItemStackData.fromText(saved));
    }

    /** The stacks without the Curator's copies (which are never handed to anyone). */
    @Nonnull
    public static java.util.List<ItemStack> withoutCopies(@Nonnull java.util.List<ItemStack> stacks) {
        java.util.List<ItemStack> out = new java.util.ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            if (!isCuratorCopy(stack)) {
                out.add(stack);
            }
        }
        return out;
    }

    /** The item id a saved text names, read without asking whether the item exists here; null when unreadable. */
    @Nullable
    public static String itemIdOf(@Nullable String saved) {
        ItemStack stack = ItemStackData.fromText(saved);
        return stack == null ? null : stack.getItemId();
    }
}
