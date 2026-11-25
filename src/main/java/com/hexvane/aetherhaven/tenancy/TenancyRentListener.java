package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

/**
 * Every 10 game minutes: settles rent that has come due, whether the tenant is online or not, and redraws the shop
 * signs (the Open and Closed board follows the hours). The first look in each world also finishes any lease end a
 * stop or a kill interrupted ({@link TenancyService#reconcile}).
 */
final class TenancyRentListener implements GameTimeTickListener {
    private static final long CHECK_EVERY_MINUTES = 10L;
    private final AetherhavenPlugin plugin;
    private final Set<String> reconciled = ConcurrentHashMap.newKeySet();

    TenancyRentListener(@Nonnull AetherhavenPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onSmoothGameMinuteAdvanced(@Nonnull Store<EntityStore> store, @Nonnull World world,
                                           @Nonnull WorldTimeResource wtr, long prevEpochMinute, long newEpochMinute) {
        if (!reconciled.contains(world.getName()) || Math.floorMod(newEpochMinute, CHECK_EVERY_MINUTES) == 0L) {
            check(store, world);
        }
    }

    @Override
    public void onGameTimeDiscontinuity(@Nonnull Store<EntityStore> store, @Nonnull World world,
                                        @Nonnull WorldTimeResource wtr, @Nonnull Instant from, @Nonnull Instant to,
                                        @Nonnull LocalDateTime toDateTime, boolean backward) {
        check(store, world);
    }

    private void check(@Nonnull Store<EntityStore> store, @Nonnull World world) {
        if (!TenancyHooks.enabled()) {
            return;
        }
        boolean first = reconciled.add(world.getName());
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        boolean due = TenancyService.anyRentDue(tm, TenancyService.today(store));
        world.execute(() -> {
            if (first) {
                TenancyService.reconcile(plugin, world);
            }
            if (due) {
                TenancyService.settleDueRents(plugin, world);
            }
            for (TownRecord town : tm.allTowns()) {
                if (town.peekShops() != null) {
                    TenancySigns.refresh(plugin, world, town);
                }
            }
        });
    }
}
