package dev.diamondui;

import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hexvane.aetherhaven.hud.AetherhavenHud;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;

public final class DiamondUiPlugin extends JavaPlugin implements PlayerUiStyle {
    public DiamondUiPlugin(JavaPluginInit init) { super(init); }
    @Override protected void setup() { DiamondUi.boot(this); }
    @Override protected void shutdown() { DiamondUi.shutdown(this); }
    @Override public boolean usesDiamond(PlayerRef player) { return Switches.diamond(player.getUuid()); }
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
    }
}
