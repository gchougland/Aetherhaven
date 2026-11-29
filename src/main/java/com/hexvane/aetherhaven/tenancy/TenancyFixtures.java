package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.UUID;
import javax.annotation.Nonnull;

/** Labelled fixtures for the in-game checks. Never used on a real town. */
final class TenancyFixtures {
    private TenancyFixtures() {}

    /** Lets the fixture town's rented plot to a made-up tenant at 25 gold a week. */
    static ShopLease leaseForCheck(@Nonnull TownRecord town, @Nonnull PlotInstance plot, @Nonnull UUID tenant, @Nonnull World world) {
        ShopLease lease = town.getShops().getOrCreate(plot.getPlotId());
        lease.bindSign(new int[]{2, 3, 0}, true);
        lease.setOffer(ShopLease.OFFER_RENT);
        lease.setPrice(25);
        long today = VillagerReputationService.currentGameEpochDay(world.getEntityStore().getStore());
        TenancyRules.take(lease, tenant, "Fixture Tenant", today);
        return lease;
    }
}
