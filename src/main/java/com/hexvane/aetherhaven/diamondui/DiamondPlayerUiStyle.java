package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hexvane.aetherhaven.hud.AetherhavenHud;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;

public enum DiamondPlayerUiStyle implements PlayerUiStyle {
    INSTANCE;

    @Override public boolean usesDiamond(PlayerRef player) { return Switches.diamond(player.getUuid()); }
    @Override public boolean usesDiamondJournal(PlayerRef player) {
        // The same test the runtime's journal swap makes: its config switch, then the player's style.
        try {
            return AetherhavenWalkPlugin.config().journalStyle && Switches.diamond(player);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
    @Override public boolean usesDiamondQuestBoard(PlayerRef player) { return questBoard(player.getUuid()); }

    /** The quest board's config switch (questBoardStyle: false keeps Aetherhaven's own board), then the player's style. */
    static boolean questBoard(java.util.UUID player) {
        try {
            return AetherhavenWalkPlugin.config().questBoardStyle && Switches.diamond(player);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
    @Override public void setDiamond(PlayerRef player, boolean enabled) {
        if (usesDiamond(player) == enabled) return;
        var ref = player.getReference();
        if (ref == null || !ref.isValid()) return;
        var entity = ref.getStore().getComponent(ref, Player.getComponentType());
        if (entity == null) return;
        // Both callers run on the player's world thread. Remount before its next HUD tick.
        InfoHud.drop(player.getUuid());
        Switches.setDiamond(player.getUuid(), enabled);
        if (entity.getHudManager().getCustomHud(AetherhavenHud.HUD_KEY) instanceof AetherhavenHud hud) {
            hud.rebuildForStyle();
        }
        // A tool HUD still showing the other style's document would take this style's commands (Diamond writes its
        // key rows into #AlsoRows, which only the _Walk documents have) and the client disconnects. Take them down;
        // each tool's preview system puts its HUD back on the next tick in the new style.
        for (String key : TOOL_HUDS) {
            if (entity.getHudManager().getCustomHud(key) != null) {
                entity.getHudManager().removeCustomHud(player, key);
            }
        }
    }

    /** The tool HUDs whose rows the Diamond filter rewrites (workplace tool, path tool, patrol wand). */
    private static final String[] TOOL_HUDS = {
        "AetherhavenWorkplaceTool",
        com.hexvane.aetherhaven.AetherhavenConstants.PATH_TOOL_HUD_KEY,
        com.hexvane.aetherhaven.AetherhavenConstants.PATROL_WAND_HUD_KEY
    };
}
