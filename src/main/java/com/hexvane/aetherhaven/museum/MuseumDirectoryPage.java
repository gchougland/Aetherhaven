package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * Screen S4 (DESIGN 6): the Directory, a floor plan drawn from the generated plan, with "Go to room".
 * OWNER: m2-screens. A plain class in B0 (no page superclass, no .ui template).
 * Callers: MuseumScreenUse.Directory (the Directory Stand block).
 */
public final class MuseumDirectoryPage {
    private MuseumDirectoryPage() {}

    /** World thread of the interior, never inside an interaction tick. Returns false when nothing was opened (B0: always). */
    public static boolean open(@Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, @Nonnull UUID townId) {
        return false;
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core) {}
}
