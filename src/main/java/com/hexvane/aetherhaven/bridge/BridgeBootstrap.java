package com.hexvane.aetherhaven.bridge;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatureBootstrap;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Bridge Builder feature. The plugin calls these three methods; keep their signatures. */
public final class BridgeBootstrap {
    /** The one interaction every input of the Bridge Builder item runs. */
    public static final String INTERACTION_ID = "AetherhavenBridgeBuilder";

    private BridgeBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getCodecRegistry(Interaction.CODEC)
            .register(INTERACTION_ID, BridgeBuilderInteraction.class, BridgeBuilderInteraction.CODEC);
        host.getEntityStoreRegistry().registerSystem(new BridgeHudSystem());
        AetherhavenTestCommand.addFeatureCheck(new BridgeTestCommand());
        AetherhavenFeatureBootstrap.registerShutdownHook(BridgeSessions::clearAll);
        AetherhavenFeatureBootstrap.registerShutdownHook(BridgeHudSystem::forgetAll);
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        BridgeStyleCatalog.set(BridgeStyleCatalog.load(loader));
    }
}
