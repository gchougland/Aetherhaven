package com.hexvane.aetherhaven.lockpick;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.lockpick.found.FoundStrongboxBootstrap;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Lockpicking feature. The plugin calls these three methods; keep their signatures. */
public final class LockpickBootstrap {
    private LockpickBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        LockpickSessions.clear();
        LockpickPlayerSkill.register(host.getEntityStoreRegistry());
        // A strongbox in the hand opens its lock. The root interaction of the item asks for this page by id.
        OpenCustomUIInteraction.registerCustomPageSupplier(
            core,
            LockpickPage.class,
            LockpickPage.PAGE_ID,
            (ref, componentAccessor, playerRef, context) -> {
                if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.LOCKPICKING)) {
                    return null;
                }
                StrongboxTier tier = tierOf(context.getHeldItem());
                if (tier == null) {
                    // The key prompt runs this input through the player's own overrides, where the interaction may
                    // not carry the held item, so ask the hand itself.
                    tier = tierOf(InventoryComponent.getItemInHand(componentAccessor, ref));
                }
                return tier == null ? null : new LockpickPage(playerRef, tier.id());
            }
        );
        AetherhavenTestCommand.addFeatureCheck(new LockpickTestCommand());
        AetherhavenTestCommand.addFeatureCheck(new LockpickPageTestCommand());
        FoundStrongboxBootstrap.register(core, host);
    }

    @Nullable
    private static StrongboxTier tierOf(@Nullable ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : LockpickCatalog.get().byItem(stack.getItemId());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return FoundStrongboxBootstrap.gameTimeListener();
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        LockpickCatalog.reload(loader);
        FoundStrongboxBootstrap.reloadCatalogs(loader);
    }
}
