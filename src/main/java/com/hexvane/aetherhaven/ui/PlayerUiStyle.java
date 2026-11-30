package com.hexvane.aetherhaven.ui;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.plugin.PluginState;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import javax.annotation.Nullable;

/** Player-scoped controls exposed by the optional Diamond UI addon. */
public interface PlayerUiStyle {
    PluginIdentifier DIAMOND_UI = new PluginIdentifier("Jacobwasbeast", "DiamondUI");

    boolean usesDiamond(PlayerRef player);
    void setDiamond(PlayerRef player, boolean enabled);

    @Nullable
    static PlayerUiStyle available() {
        var addon = PluginManager.get().getPlugin(DIAMOND_UI);
        return addon instanceof PlayerUiStyle styles && addon.getState() == PluginState.ENABLED ? styles : null;
    }
}
