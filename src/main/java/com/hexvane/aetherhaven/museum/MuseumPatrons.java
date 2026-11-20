package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * Patrons (DESIGN 5.4): static figure props on townsfolk model ids at the {@code patron} cells of room files, two at
 * a Count of 0.5 and four at 0.65, placed on wake in the rooms with the newest pieces. Only after proof P17.
 * OWNER: m2-extras (Wave 3). Empty in B0: no patron is ever placed.
 */
public final class MuseumPatrons {
    private MuseumPatrons() {}

    /** The room task's listener: places the patrons after each wake. Patrons are swept like any stray on the next build. */
    public static final class OnWake implements MuseumRoomTask.Listener {
        @Override
        public void tick(@Nonnull World interior, @Nonnull UUID townId) {}

        @Override
        public void awake(@Nonnull World interior, @Nonnull UUID townId) {}
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
