package com.hexvane.aetherhaven.lots;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Deeded lots feature. The plugin calls these three methods; keep their signatures. */
public final class LotsBootstrap {
    private LotsBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        OpenCustomUIInteraction.registerCustomPageSupplier(
            core,
            LotsSignPage.class,
            LotsConstants.PAGE_LOT_SIGN,
            (ref, componentAccessor, playerRef, context) -> {
                if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.DEEDED_LOTS)) {
                    return null;
                }
                BlockPosition target = context.getTargetBlock();
                if (target == null) {
                    return null;
                }
                var base = LotsService.signBase(ref.getStore().getExternalData().getWorld(), target.x, target.y, target.z);
                return LotsSignPage.create(ref, playerRef, base.x, base.y, base.z);
            });
        host.getEntityStoreRegistry().registerSystem(new LotSignBreakSystem(core));
        AetherhavenTestCommand.addFeatureCheck(new LotsTestCommand());
        AetherhavenTestCommand.addFeatureCheck(new LotsOpenCommand());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return new LotsRentListener(core);
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {}
}
