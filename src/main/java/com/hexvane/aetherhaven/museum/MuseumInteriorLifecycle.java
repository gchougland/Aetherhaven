package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;

/**
 * When a town's galleries are in memory and when they are not: put to sleep once nobody is inside, woken when someone
 * comes to the Door, and removed for good with their town.
 */
public final class MuseumInteriorLifecycle {
    private MuseumInteriorLifecycle() {}

    /** Plugin setup, called at the end of {@link MuseumBootstrap#register}. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
