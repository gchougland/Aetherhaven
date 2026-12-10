package com.hexvane.aetherhaven.stables.track;

import com.hexvane.aetherhaven.bard.BardEnvironmentMusic;
import com.hypixel.hytale.builtin.audio.components.ForcedMusicTracker;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.musiccontainer.config.MusicContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/**
 * Music for a training ride: it plays, looping, from reaching the track until the lesson ends. While it plays the
 * bard and backpack jukebox music leave the rider alone, and pick up again afterwards.
 */
public final class HorseTrackMusic {
    public static final String MUSIC = "Track_Aetherhaven_Horse_Track";

    private HorseTrackMusic() {}

    /** Starts or stops the course music for this rider. Call outside store processing (a command buffer run). */
    static void set(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, boolean on) {
        if (!ref.isValid()) {
            return;
        }
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        ForcedMusicTracker tracker = store.getComponent(ref, ForcedMusicTracker.getComponentType());
        if (playerRef == null || tracker == null) {
            return;
        }
        int index = 0;
        if (on) {
            index = MusicContainer.getAssetMap().getIndex(MUSIC);
            if (index == 0 || index == Integer.MIN_VALUE) {
                return;
            }
        } else if (tracker.getCurrentContainerIndex() != MusicContainer.getAssetMap().getIndex(MUSIC)) {
            return; // something else already took over the music
        }
        BardEnvironmentMusic.setForcedMusic(ref, null, store, playerRef, tracker, index);
    }
}
