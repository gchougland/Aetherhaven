package com.hexvane.aetherhaven.critters;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.plugin.PluginState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hook A2: hides the Critter Net's recipe while Cozy Tales Bug Catching is installed, so there is one family of nets.
 * Modelled on Cozy Tales Fishing's {@code CoralRecipeGating}: the recipe asset is removed from the recipe store when
 * the other mod is loaded and put back when it is not. Nets already made keep working either way. Without that mod
 * this does nothing at all.
 */
final class CritterNetRecipeGate {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** The mod whose nets replace this one. */
    static final PluginIdentifier BUG_CATCHING = new PluginIdentifier("Hexvane", "CozyTalesBugCatching");
    /** Recipes an item file declares are named {@code <item>_Recipe_Generated_<n>}. */
    static final String RECIPE_PREFIX = CritterNetInteraction.NET_ITEM_ID + "_Recipe_Generated_";

    private static final Map<String, CraftingRecipe> CACHED = new LinkedHashMap<>();
    private static boolean applying;

    private CritterNetRecipeGate() {}

    static void register(@Nonnull AetherhavenPlugin core) {
        core.getEventRegistry().register(EventPriority.LAST, LoadedAssetsEvent.class, CraftingRecipe.class,
            CritterNetRecipeGate::onRecipesLoaded);
    }

    static boolean isGatedRecipeId(@Nullable String id) {
        return id != null && id.startsWith(RECIPE_PREFIX);
    }

    /** Whether the recipe should be hidden, given which mods are present. Free of the engine for tests. */
    static boolean shouldHide(@Nonnull Predicate<PluginIdentifier> loaded) {
        return loaded.test(BUG_CATCHING);
    }

    /** Whether a mod is loaded on this server (present and not failed or disabled). */
    static boolean isLoaded(@Nonnull PluginIdentifier id) {
        PluginManager manager = PluginManager.get();
        PluginBase plugin = manager == null ? null : manager.getPlugin(id);
        if (plugin == null) {
            return false;
        }
        PluginState state = plugin.getState();
        return state != PluginState.FAILED && state != PluginState.DISABLED;
    }

    private static void onRecipesLoaded(
        @Nonnull LoadedAssetsEvent<String, CraftingRecipe, DefaultAssetMap<String, CraftingRecipe>> event
    ) {
        for (Map.Entry<String, CraftingRecipe> entry : event.getLoadedAssets().entrySet()) {
            if (isGatedRecipeId(entry.getKey())) {
                synchronized (CACHED) {
                    CACHED.put(entry.getKey(), entry.getValue());
                }
            }
        }
        apply();
    }

    /** Removes or restores the recipe. Does nothing when nothing needs changing (always, without the other mod). */
    static void apply() {
        boolean hide = shouldHide(CritterNetRecipeGate::isLoaded);
        synchronized (CACHED) {
            if (applying) {
                return;
            }
            applying = true;
            try {
                if (hide) {
                    for (Map.Entry<String, CraftingRecipe> entry : CraftingRecipe.getAssetMap().getAssetMap().entrySet()) {
                        if (isGatedRecipeId(entry.getKey())) {
                            CACHED.putIfAbsent(entry.getKey(), entry.getValue());
                        }
                    }
                    List<String> present = new ArrayList<>();
                    for (String id : CACHED.keySet()) {
                        if (CraftingRecipe.getAssetMap().getAsset(id) != null) {
                            present.add(id);
                        }
                    }
                    if (!present.isEmpty()) {
                        CraftingRecipe.getAssetStore().removeAssets(present);
                        LOGGER.atInfo().log("Critter Net recipe hidden: %s is installed", BUG_CATCHING);
                    }
                } else {
                    List<CraftingRecipe> missing = new ArrayList<>();
                    for (CraftingRecipe recipe : CACHED.values()) {
                        if (CraftingRecipe.getAssetMap().getAsset(recipe.getId()) == null) {
                            missing.add(recipe);
                        }
                    }
                    if (!missing.isEmpty()) {
                        CraftingRecipe.getAssetStore().loadAssets(DefaultAssetMap.DEFAULT_PACK_KEY, missing);
                        LOGGER.atInfo().log("Critter Net recipe shown again: %s is not installed", BUG_CATCHING);
                    }
                }
            } finally {
                applying = false;
            }
        }
    }
}
