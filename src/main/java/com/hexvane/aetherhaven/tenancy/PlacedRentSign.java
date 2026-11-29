package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hexvane.aetherhaven.lots.LotAccessPolicy;
import com.hexvane.aetherhaven.shopspot.ShopSpotPurchaseService;
import com.hexvane.aetherhaven.town.*;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.UUID;
import org.joml.Vector3i;

/** A player-placed rental sign belongs to the completed plot it stands in. */
public final class PlacedRentSign {
    private PlacedRentSign() {}

    public static boolean canPlace(AetherhavenPlugin plugin, World world, TownRecord town, UUID player, Vector3i pos) {
        if (!TenancyHooks.enabled() || !LotAccessPolicy.mayManage(town, player)) return false;
        var plot = TenancyService.plotAt(town, pos.x, pos.y, pos.z);
        if (plot == null || TenancyService.definition(plugin, plot) == null) return false;
        var site = TenancyService.site(plugin, town, plot);
        if (site == null) return true;
        Vector3i old = TenancySigns.position(world, site);
        return site.lease().hasPlacedSign() && (pos.equals(old) || old != null
            && ChunkSectionBlockUtil.isChunkInMemory(world, old.x, old.z) && !TenancySigns.isSignAt(world, old));
    }

    public static boolean bind(AetherhavenPlugin plugin, World world, TownManager manager, TownRecord town, UUID player, Vector3i pos) {
        if (!TenancySigns.isSignAt(world, pos) || !canPlace(plugin, world, town, player, pos)) return false;
        var plot = TenancyService.plotAt(town, pos.x, pos.y, pos.z);
        var def = TenancyService.definition(plugin, plot);
        var delta = new Vector3i(pos).sub(plot.resolvePrefabAnchorWorld(def));
        var local = PrefabLocalOffset.inverseRotateWorldDelta(plot.resolvePrefabYaw(), delta.x, delta.y, delta.z);
        var lease = town.getShops().getOrCreate(plot.getPlotId());
        lease.bindSign(new int[]{local.x, local.y, local.z}, ShopSpotPurchaseService.isPlayerShopPlot(plugin, town, plot.getPlotId()));
        manager.updateTown(town);
        return true;
    }

    public static boolean allowBreak(AetherhavenPlugin plugin, World world, TownManager manager, TownRecord town, UUID player, Vector3i pos) {
        var site = TenancyService.siteAt(plugin, town, pos);
        if (site == null || !pos.equals(TenancySigns.position(world, site))) return true;
        var lease = site.lease();
        if (lease.hasTenant() || lease.isEnding() || !LotAccessPolicy.mayManage(town, player)) return false;
        if (lease.hasPlacedSign()) {
            var cell = new Vector3i(pos);
            world.execute(() -> {
                if (!TenancySigns.isSignAt(world, cell) && !lease.hasTenant() && cell.equals(TenancySigns.position(world, site))) {
                    lease.detachSign();
                    manager.updateTown(town);
                }
            });
        }
        return lease.hasPlacedSign();
    }

    public static boolean tenantAt(World world, Vector3i pos, UUID player) {
        var plugin = AetherhavenPlugin.get();
        if (plugin == null || !TenancyHooks.enabled()) return false;
        var town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).findTownContainingBlock(world.getName(), pos.x, pos.z);
        var plot = town == null ? null : TenancyService.plotAt(town, pos.x, pos.y, pos.z);
        var lease = plot == null ? null : TenancyService.leaseOf(town, plot.getPlotId());
        return lease != null && lease.hasPlacedSign() && !lease.isEnding() && lease.isTenant(player);
    }
}
