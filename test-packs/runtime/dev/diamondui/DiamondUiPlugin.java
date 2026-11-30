package dev.diamondui;

import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;

public final class DiamondUiPlugin extends JavaPlugin implements PlayerUiStyle {
    public DiamondUiPlugin(JavaPluginInit init) { super(init); }
    @Override protected void setup() { DiamondUi.boot(this); }
    @Override protected void shutdown() { DiamondUi.shutdown(this); }
    @Override public boolean usesDiamond(PlayerRef player) { return Switches.diamond(player.getUuid()); }
    @Override public void setDiamond(PlayerRef player, boolean enabled) {
        Switches.setDiamond(player.getUuid(), enabled);
        InfoHud.refresh(player);
    }
}
