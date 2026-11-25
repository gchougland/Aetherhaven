package com.hexvane.aetherhaven.critters;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Critter catching feature. The plugin calls these three methods; keep their signatures. */
public final class CrittersBootstrap {
    /** Interaction codec ids used by the item JSON. */
    public static final String NET_INTERACTION = "AetherhavenCrittersNetSwing";
    public static final String RELEASE_INTERACTION = "AetherhavenCrittersRelease";

    private CrittersBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getCodecRegistry(Interaction.CODEC)
            .register(NET_INTERACTION, CritterNetInteraction.class, CritterNetInteraction.CODEC);
        core.getCodecRegistry(Interaction.CODEC)
            .register(RELEASE_INTERACTION, CritterReleaseInteraction.class, CritterReleaseInteraction.CODEC);
        AetherhavenTestCommand.addFeatureCheck(new CrittersCheckCommand());
        CritterNetRecipeGate.register(core);
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        CritterCatalog.set(CritterCatalog.load(loader));
        CritterNetRecipeGate.apply();
    }
}
