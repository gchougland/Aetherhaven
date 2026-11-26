package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

/**
 * Drives outpost repairs twice a second per world. The tick itself only decides whether there is anything to do
 * (one flag and a walk over the world's towns); the work runs as a world task, never inside the tick.
 */
public final class OutpostRepairSystem extends TickingSystem<EntityStore> {
    private static final long INTERVAL_MS = 500L;

    @Nonnull
    private final AetherhavenPlugin plugin;
    private final ConcurrentHashMap<String, Long> lastRunByWorld = new ConcurrentHashMap<>();

    public OutpostRepairSystem(@Nonnull AetherhavenPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void tick(float dt, int systemIndex, @Nonnull Store<EntityStore> store) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        World world = store.getExternalData().getWorld();
        long now = System.currentTimeMillis();
        Long last = lastRunByWorld.get(world.getName());
        if (last != null && now - last < INTERVAL_MS) {
            return;
        }
        lastRunByWorld.put(world.getName(), now);
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm == null) {
            return;
        }
        boolean any = OutpostRepairService.hasOwedRefund(world);
        for (TownRecord town : tm.allTowns()) {
            if (town.peekOutposts() != null && world.getName().equals(town.getWorldName())) {
                any = true;
                break;
            }
        }
        if (any) {
            world.execute(() -> OutpostRepairService.tick(world, plugin));
        }
    }
}
