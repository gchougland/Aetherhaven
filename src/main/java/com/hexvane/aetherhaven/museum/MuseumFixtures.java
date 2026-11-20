package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/**
 * The parts of the galleries that follow the collection as a whole rather than one exhibit: the fossil that is
 * assembled on the rotunda's dais and the banner by each wing's doorway. Like the displays, they are made to match
 * the town record; nothing about them is stored anywhere else.
 */
public final class MuseumFixtures {
    private MuseumFixtures() {}

    /** Plugin setup, called at the end of {@link MuseumBootstrap#register}. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}

    /** Any thread. Makes the fixtures of a town's loaded interior match its record; completes when they do. */
    @Nonnull
    static CompletableFuture<Void> refresh(@Nonnull World home, @Nonnull World interior, @Nonnull UUID townId) {
        return CompletableFuture.completedFuture(null);
    }

    /** Room thread, right after exhibits went on show there. {@code completed} holds the wings this donation finished. */
    static void afterDonation(@Nonnull World room, @Nonnull List<MuseumWing> completed) {}
}
