package com.hexvane.aetherhaven.landmark.homestead;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatureBootstrap;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.AddWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * Found houses (design 18, stage 7). Called once from {@code LandmarksBootstrap.register}, whatever the feature
 * switch says: the marker block component and the homesteader tag are always registered so saved worlds keep their
 * data; everything that acts checks {@link LandmarksFeature} when it fires. With the feature off a cottage that world
 * generation pasted is only a house: it never registers and nobody lives in it.
 */
public final class HomesteadBootstrap {
    private HomesteadBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        HomesteadMarkBlock.register(host.getChunkStoreRegistry());
        HomesteaderTag.register(host.getEntityStoreRegistry());
        HomesteadDialogue.register(core);
        core.registerAetherhavenSubcommand(new HomesteadCommand());
        host.getEventRegistry().registerGlobal(StartWorldEvent.class, e -> HomesteadService.worldStarted(e.getWorld()));
        host.getEventRegistry().registerGlobal(AddWorldEvent.class, e -> HomesteadService.worldStarted(e.getWorld()));
        host.getEventRegistry().registerGlobal(RemoveWorldEvent.class, e -> HomesteadService.worldStopped(e.getWorld()));
        CuriosityEvents.subscribe(CuriosityEvents.LANDMARK_REGISTERED, e -> {
            String id = e.data().get("landmarkId");
            World world = worldInThread();
            if (id == null || world == null || !LandmarksFeature.enabled()) {
                return;
            }
            UUID landmark = UUID.fromString(id);
            world.execute(() -> HomesteadService.registered(world, landmark));
        });
        AetherhavenFeatureBootstrap.registerShutdownHook(HomesteadService::shutdown);
    }

    /** Landmark events are posted on the thread of the world they happen in. */
    private static World worldInThread() {
        Universe u = Universe.get();
        if (u == null) {
            return null;
        }
        for (World w : u.getWorlds().values()) {
            if (w.isInThread()) {
                return w;
            }
        }
        return null;
    }
}
