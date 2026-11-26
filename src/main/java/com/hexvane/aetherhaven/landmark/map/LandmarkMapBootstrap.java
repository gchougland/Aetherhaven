package com.hexvane.aetherhaven.landmark.map;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatureBootstrap;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.events.AddWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import javax.annotation.Nonnull;

/**
 * Map and compass markers, entry detection and discovery. Called once from {@code LandmarksBootstrap.register},
 * which runs whether or not the feature is on; every hook here checks the switch when it fires, so with it off no
 * provider is added, no volume is made and no task starts.
 */
public final class LandmarkMapBootstrap {
    private LandmarkMapBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        host.getEventRegistry().registerGlobal(StartWorldEvent.class, e -> LandmarkMapService.worldStarted(e.getWorld()));
        host.getEventRegistry().registerGlobal(AddWorldEvent.class, e -> LandmarkMapService.worldStarted(e.getWorld()));
        host.getEventRegistry().registerGlobal(RemoveWorldEvent.class, e -> LandmarkMapService.worldStopped(e.getWorld()));
        LandmarkTriggerVolumes.listen(host, LandmarkMapService::onVolumeEnter);
        for (String type : new String[] {
            CuriosityEvents.LANDMARK_REGISTERED,
            CuriosityEvents.LANDMARK_DISCOVERED,
            CuriosityEvents.LANDMARK_CLEARED,
            CuriosityEvents.LANDMARK_CLAIMED,
            CuriosityEvents.LANDMARK_ABANDONED,
            CuriosityEvents.LANDMARK_FORGOTTEN
        }) {
            CuriosityEvents.subscribe(type, e -> LandmarkMapService.onLandmarkEvent(e.type()));
        }
        AetherhavenFeatureBootstrap.registerShutdownHook(LandmarkMapService::shutdown);
    }
}
