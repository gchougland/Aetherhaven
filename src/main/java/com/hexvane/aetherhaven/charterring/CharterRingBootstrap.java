package com.hexvane.aetherhaven.charterring;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Charter Ring feature. The plugin calls these three methods; keep their signatures. */
public final class CharterRingBootstrap {
    private CharterRingBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getCodecRegistry(Interaction.CODEC)
            .register(CharterRingUseInteraction.TYPE, CharterRingUseInteraction.class, CharterRingUseInteraction.CODEC);
        host.getEntityStoreRegistry().registerSystem(new CharterRingDamageSystem());
        AetherhavenTestCommand.addFeatureCheck(new CharterRingCheckCommand());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        CharterRingTuning.reload(loader);
    }
}
