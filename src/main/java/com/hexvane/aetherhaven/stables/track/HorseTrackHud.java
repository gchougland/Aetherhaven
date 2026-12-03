package com.hexvane.aetherhaven.stables.track;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** The panel shown while riding a training track: its name, the clock, the flags passed and what to do next. */
public final class HorseTrackHud extends CustomUIHud {
    public static final String HUD_KEY = "AetherhavenHorseTrack";
    public static final String UI = "Aetherhaven/HorseTrackHud.ui";

    public HorseTrackHud(@Nonnull PlayerRef playerRef) {
        super(playerRef, HUD_KEY, 0);
    }

    @Override
    protected void build(@Nonnull UICommandBuilder commandBuilder) {
        commandBuilder.append(UI);
    }

    public void show(@Nonnull Message title, @Nonnull String timer, @Nonnull Message progress, @Nonnull Message status) {
        UICommandBuilder b = new UICommandBuilder();
        b.set("#HorseTrackTitle.TextSpans", title);
        b.set("#HorseTrackTimer.TextSpans", Message.raw(timer));
        b.set("#HorseTrackProgress.TextSpans", progress);
        b.set("#HorseTrackStatus.TextSpans", status);
        this.update(false, b);
    }

    @Nonnull
    static HorseTrackHud obtain(@Nonnull Player player, @Nonnull PlayerRef playerRef) {
        CustomUIHud existing = player.getHudManager().getCustomHud(HUD_KEY);
        if (existing instanceof HorseTrackHud hud) {
            return hud;
        }
        HorseTrackHud created = new HorseTrackHud(playerRef);
        player.getHudManager().addCustomHud(playerRef, created);
        return created;
    }

    static void remove(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (player != null && playerRef != null && player.getHudManager().getCustomHud(HUD_KEY) != null) {
            player.getHudManager().removeCustomHud(playerRef, HUD_KEY);
        }
    }
}
