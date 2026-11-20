package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The one place a given stack is turned into the text saved in {@code TownMuseum.Donation.stack} and
 * {@code TownMuseum.owed}, and back (DESIGN 4.4, 5.4). OWNER: m2-mounts. The saved form is a String: the stack as
 * the engine serialises it, written as text. Check the codec with javap on the 0.7.7 HytaleServer.jar before use.
 *
 * <p>Callers: m2-mounts (MuseumDonations writes the stack with every new record and every owed stack), m2-extras
 * (MuseumTakeBack reads it), m2-life (handing owed stacks over at the Door).
 */
public final class MuseumStacks {
    private MuseumStacks() {}

    /** The stack as saved text, or null when it cannot be serialised. Empty in B0: nothing is stored yet. */
    @Nullable
    public static String encode(@Nonnull ItemStack stack) {
        return null;
    }

    /**
     * The stack a saved text holds, exactly as given, or null when the text is null, is from another game version or
     * names an item that does not exist on this server. A null means "given for good" (no Take back button).
     */
    @Nullable
    public static ItemStack decode(@Nullable String saved) {
        return null;
    }
}
