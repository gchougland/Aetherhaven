package com.hexvane.aetherhaven.lots;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.Instant;
import java.time.LocalDateTime;
import javax.annotation.Nonnull;

/**
 * Looks for rent that has come due. The game day used here turns over at dawn, so a week's rent is asked for at dawn
 * of the eighth day. The tick only reads; the charge itself runs later on the world thread.
 */
final class LotsRentListener implements GameTimeTickListener {
    /** Game minutes between looks. Rent is not urgent, and a holder who logs in later is found on the next look. */
    private static final long CHECK_EVERY_MINUTES = 10L;

    private final AetherhavenPlugin plugin;

    LotsRentListener(@Nonnull AetherhavenPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onSmoothGameMinuteAdvanced(
        @Nonnull Store<EntityStore> store, @Nonnull World world, @Nonnull WorldTimeResource wtr,
        long prevEpochMinute, long newEpochMinute
    ) {
        if (Math.floorMod(newEpochMinute, CHECK_EVERY_MINUTES) == 0L) {
            check(store, world);
        }
    }

    @Override
    public void onGameTimeDiscontinuity(
        @Nonnull Store<EntityStore> store, @Nonnull World world, @Nonnull WorldTimeResource wtr,
        @Nonnull Instant from, @Nonnull Instant to, @Nonnull LocalDateTime toDateTime, boolean backward
    ) {
        if (!backward) {
            check(store, world);
        }
    }

    private void check(@Nonnull Store<EntityStore> store, @Nonnull World world) {
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.DEEDED_LOTS)) {
            return;
        }
        long today = VillagerReputationService.currentGameEpochDay(store);
        if (LotsService.anyRentDue(AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin), today)) {
            world.execute(() -> LotsService.settleDueRents(plugin, world));
        }
    }
}
