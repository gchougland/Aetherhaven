package com.hexvane.aetherhaven.shears;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Sapling Shears feature. The plugin calls these three methods; keep their signatures. */
public final class ShearsBootstrap {
    private ShearsBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        host.getEntityStoreRegistry().registerSystem(new SaplingShearsBreakBlockSystem());
        AetherhavenTestCommand.addFeatureCheck(new ShearsCheckCommand());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        SaplingShearsCatalog.reload(loader);
    }
}
