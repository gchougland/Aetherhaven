package com.hexvane.aetherhaven.landmark;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Entry points of the Landmarks feature ({@code Hexvane:Landmarks}).
 *
 * <p>{@link #register} always runs: it adds the saved player component (so discoveries survive the switch going off
 * and on) and {@code /ah landmark} (which says the feature is off when it is). Everything else is gated by
 * {@link LandmarksFeature}: with the switch off the type catalog stays empty, nothing registers, nothing loads or
 * saves, and every query answers empty. With it on but no landmark registered, nothing runs at all until something
 * asks.
 */
public final class LandmarksBootstrap {
    private LandmarksBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        LandmarkDiscovery.register(host.getEntityStoreRegistry());
        // The two clearing settings come from the mod's config file, read live so a Save or a reload takes effect.
        com.hexvane.aetherhaven.landmark.roster.LandmarkRosterSettings.setSource(
            new com.hexvane.aetherhaven.landmark.roster.LandmarkRosterSettings.Source() {
                @Override
                public String respawnPolicy() {
                    return core.getConfig().get().getLandmarkRespawnPolicy();
                }

                @Override
                public int respawnDays() {
                    return core.getConfig().get().getLandmarkRespawnDays();
                }
            });
        core.registerAetherhavenSubcommand(new LandmarkCommand());
        com.hexvane.aetherhaven.landmark.recognise.LandmarkRecogniseBootstrap.register(core, host);
        com.hexvane.aetherhaven.landmark.map.LandmarkMapBootstrap.register(core, host);
        com.hexvane.aetherhaven.landmark.roster.LandmarkRosterBootstrap.register(core, host);
        com.hexvane.aetherhaven.outpost.OutpostBootstrap.register(core, host);
        com.hexvane.aetherhaven.landmark.hosts.LandmarkHostsBootstrap.register(core, host);
        com.hexvane.aetherhaven.landmark.homestead.HomesteadBootstrap.register(core, host);
    }

    /** Landmarks need no game-time listener in this stage. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload while the feature is on. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        LandmarkTypeCatalog.reload(loader);
    }
}
