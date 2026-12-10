package com.hexvane.aetherhaven.diamondui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Which quest board a player gets: the Diamond one (QuestBoardPage_Diamond.ui) when their style is Diamond and the
 * server's questBoardStyle switch is on; Aetherhaven's own board otherwise, as the config's comment promises.
 */
class QuestBoardStyleSwitchTest {
    private final Config saved = AetherhavenWalkPlugin.config;
    private final UUID player = UUID.randomUUID();

    @AfterEach void restore() {
        AetherhavenWalkPlugin.config = saved;
        CamWatch.setStyle(player, null);
    }

    @Test void diamondPlayersGetTheDiamondBoard() {
        AetherhavenWalkPlugin.config = new Config();
        assertTrue(AetherhavenWalkPlugin.config().questBoardStyle, "the Diamond board is on by default");
        Switches.setDiamond(player, true);
        assertTrue(DiamondPlayerUiStyle.questBoard(player));
    }

    @Test void classicPlayersKeepTheClassicBoard() {
        AetherhavenWalkPlugin.config = new Config();
        Switches.setDiamond(player, false);
        assertFalse(DiamondPlayerUiStyle.questBoard(player));
    }

    @Test void theServerSwitchKeepsEveryoneOnTheClassicBoard() {
        Config off = new Config();
        off.questBoardStyle = false;
        AetherhavenWalkPlugin.config = off;
        Switches.setDiamond(player, true);
        assertTrue(Switches.diamond(player), "the player's style is still Diamond");
        assertFalse(DiamondPlayerUiStyle.questBoard(player));
    }

    @Test void thePlayerDefaultFollowsDiamondHud() {
        Config on = new Config();
        on.diamondHud = true;
        AetherhavenWalkPlugin.config = on;
        assertTrue(DiamondPlayerUiStyle.questBoard(player), "a player who never chose follows diamondHud");
        Config off = new Config();
        off.diamondHud = false;
        AetherhavenWalkPlugin.config = off;
        assertFalse(DiamondPlayerUiStyle.questBoard(player));
    }
}
