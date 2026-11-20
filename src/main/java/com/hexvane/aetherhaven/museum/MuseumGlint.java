package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * The glint (DESIGN 5.4): every seat filled since the interior last woke carries a slow maroon-and-white glint until
 * the interior sleeps. In memory only; nothing is saved. OWNER: m2-extras (Wave 3). Empty in B0.
 * Callers: m2-mounts ({@link #mark} after every placing, the Prep Desk included); the room task calls {@link Emitter}.
 */
public final class MuseumGlint {
    private MuseumGlint() {}

    /** A seat ({@code wing:itemId}) was filled just now in this town's interior. Any thread. */
    public static void mark(@Nonnull UUID townId, @Nonnull String seatKey) {}

    /** The seats filled since the interior last woke. Never null. */
    @Nonnull
    public static Set<String> marked(@Nonnull UUID townId) {
        return Set.of();
    }

    /** The room task's listener: emits the glint on every tick and forgets a town's marks when its interior sleeps. */
    public static final class Emitter implements MuseumRoomTask.Listener {
        @Override
        public void tick(@Nonnull World interior, @Nonnull UUID townId) {}

        @Override
        public void asleep(@Nonnull UUID townId) {}
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
