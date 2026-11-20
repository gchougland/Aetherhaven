package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Horse Stables feature. The plugin calls these three methods; keep their signatures. */
public final class StablesBootstrap {
    /** Dialogue action that sells a horse. The Stablemaster uses it. */
    public static final String DIALOGUE_BUY = "buy_horse";

    private StablesBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getDialogueActionRegistry().register(DIALOGUE_BUY, (action, playerRef, store, out, npcRef) -> {
            out.setCloseDialogue(true);
            // The sale spends gold and spawns an entity, so it runs as its own world task. It is queued here, not
            // through the after-close hook: that hook is for opening a follow-up page and leaves the dialogue open,
            // where a second press would buy a second horse.
            store.getExternalData().getWorld().execute(() -> StablesService.buyHorse(core, playerRef, store, npcRef));
        });
        AetherhavenTestCommand.addFeatureCheck(new StablesCheckCommand());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {}
}
