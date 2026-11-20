package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Take-back (DESIGN 5.4): a member takes a piece back from its Placard and gets the stored stack, exactly.
 * OWNER: m2-extras (Wave 3). Empty in B0: nothing can be taken back, so the Placard shows no button.
 * Callers: m2-screens (MuseumPlacardPage asks {@link #possible} per seat and calls {@link #takeBack} on the button).
 */
public final class MuseumTakeBack {
    private MuseumTakeBack() {}

    /** Whether this piece can be taken back at all: a record with a stack that deserialises on this server. */
    public static boolean possible(@Nullable TownMuseum museum, @Nonnull String wingId, @Nonnull String itemId) {
        return false;
    }

    /**
     * Interior world thread. Removes the record under the {@code townId:wing:itemId} reservation, hands the stored
     * stack to the player and reconciles the mount. Lamps, seals, banners, paid steps, paid sets, the fossil and the
     * Wanted bonus do not move. Completes with false (and changes nothing) when it is not possible or the player is
     * not a member.
     */
    @Nonnull
    public static CompletableFuture<Boolean> takeBack(
        @Nonnull World interior, @Nonnull Ref<EntityStore> player, @Nonnull UUID townId, @Nonnull String wingId, @Nonnull String itemId
    ) {
        return CompletableFuture.completedFuture(false);
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
