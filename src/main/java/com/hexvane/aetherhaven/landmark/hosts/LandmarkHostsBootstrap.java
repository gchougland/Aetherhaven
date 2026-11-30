package com.hexvane.aetherhaven.landmark.hosts;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Landmark hosts (design 16, stage 7). Called once from {@code LandmarksBootstrap.register}; inert with the feature off. */
public final class LandmarkHostsBootstrap {
    private LandmarkHostsBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        CuriosityEvents.subscribe(CuriosityEvents.LANDMARK_DISCOVERED, e -> {
            String id = e.get("landmarkId");
            World world = worldInThread();
            if (id.isEmpty() || world == null || !LandmarksFeature.enabled()) {
                return;
            }
            UUID landmark = UUID.fromString(id);
            // Discovery is posted while the entry is handled; the blocks go down as a world task of their own.
            world.execute(() -> LandmarkHosts.entered(world, landmark));
        });
    }

    @Nullable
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
