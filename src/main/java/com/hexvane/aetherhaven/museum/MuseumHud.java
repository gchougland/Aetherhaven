package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * Screen S6 (DESIGN 6): the gallery HUD line, top centre, inside the interior only. Rotunda and hall:
 * "Museum of X: 57 of 285 on show"; in a room: "The Forge Line 12 of 31".
 * OWNER: m2-screens. A plain class in B0 (no HUD superclass, no .ui template).
 */
public final class MuseumHud {
    private MuseumHud() {}

    /** The room task's listener: sets each player's line from the room they stand in, and clears it when the interior sleeps. */
    public static final class RoomLine implements MuseumRoomTask.Listener {
        @Override
        public void tick(@Nonnull World interior, @Nonnull UUID townId) {}

        @Override
        public void asleep(@Nonnull UUID townId) {}
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
