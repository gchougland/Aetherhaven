package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * Screens S1 and S2 (DESIGN 6): the Placard of a mount or a set, and the Habitat Placard. Nothing is ever placed
 * from it; a member may take a piece back (MuseumTakeBack).
 * OWNER: m2-screens. A plain class in B0 (no page superclass, no .ui template): m2-screens makes it the real page
 * and keeps these static entry points.
 * Callers: m2-mounts (MuseumDonations, on a Use with an empty hand or an item that does not fit).
 */
public final class MuseumPlacardPage {
    private MuseumPlacardPage() {}

    /**
     * World thread of the interior, never inside an interaction tick. Opens the Placard of a mount (or of the set
     * whose Set_Plaque this is). Returns false when nothing was opened (B0: always), so the caller may fall back to
     * the chat line it sends today.
     */
    public static boolean openMount(
        @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, @Nonnull UUID townId,
        @Nonnull String roomId, @Nonnull String mountId
    ) {
        return false;
    }

    /** The same for a habitat: opened from its Resident Board, Keeper's Hatch or Release Gate with an empty hand. */
    public static boolean openHabitat(
        @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, @Nonnull UUID townId,
        @Nonnull String roomId, @Nonnull String habitatId
    ) {
        return false;
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core) {}
}
