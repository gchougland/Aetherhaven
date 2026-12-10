package com.hexvane.aetherhaven.ui;

import com.hexvane.aetherhaven.diamondui.DiamondPlayerUiStyle;
import com.hypixel.hytale.server.core.universe.PlayerRef;

/** Per-player presentation preferences shared by the journal, HUD and commands. */
public interface PlayerUiStyle {
    boolean usesDiamond(PlayerRef player);
    void setDiamond(PlayerRef player, boolean enabled);

    /** Whether the player's journal is the Diamond one (QuestJournal_Walk.ui): Diamond, with the journal swap on. */
    default boolean usesDiamondJournal(PlayerRef player) {
        return usesDiamond(player);
    }

    /** Whether the player's quest board is the Diamond one (QuestBoardPage_Diamond.ui): Diamond, with the board's switch on. */
    default boolean usesDiamondQuestBoard(PlayerRef player) {
        return usesDiamond(player);
    }

    static PlayerUiStyle available() {
        return DiamondPlayerUiStyle.INSTANCE;
    }
}
