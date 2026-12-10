package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.shopdisplay.ShopDisplays;
import com.hexvane.aetherhaven.shopdisplay.ShopDisplayAccess;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.ArrayList;
import java.util.UUID;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

public final class ShopSpotBootstrap {
    private ShopSpotBootstrap() {}

    public static void reconcileAfterWorldLoad(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        world.execute(
            () -> {
                ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
                Store<EntityStore> store = world.getEntityStore().getStore();
                for (ShopSpotRecord record : registry.allRecords()) {
                    record.markDisplayReconciled(null);
                }
                // Keep recorded UUIDs until reconciliation removes their entities, so neighbors
                // cannot mistake a valid display for an orphan during startup.
                ShopSpotDisplayService.syncAllInWorld(world, store, plugin, registry);
                ShopSpotPersistence.save(world, plugin, registry);
            }
        );
    }

    /** Loaded fixture block entities can arrive after the plot registry and after the player's column. */
    public static void restoreLoadedDisplays(World world, AetherhavenPlugin plugin) {
        var registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        var chunks = world.getChunkStore().getStore();
        var positions = new ArrayList<Vector3i>();
        chunks.forEachChunk(Query.and(ShopSpotBlock.getComponentType(), BlockModule.BlockStateInfo.getComponentType()),
            (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    var marker = chunk.getComponent(i, ShopSpotBlock.getComponentType());
                    if (!marker.isPlayerControlled() || marker.isTemplatePlacement()) continue;
                    var pos = new Vector3i();
                    var info = chunk.getComponent(i, BlockModule.BlockStateInfo.getComponentType());
                    if (info.fillWorldPos(buffer, pos)) positions.add(pos);
                }
            });
        boolean recovered = false;
        for (var pos : positions) {
            var existing = registry.getAtBlock(pos.x, pos.y, pos.z);
            if (existing == null) {
                recovered |= recoverBoundDisplay(world, plugin, registry, pos) != null;
            } else if (ShopSpotDisplayService.isSpotChunkLoaded(world, existing)) {
                var town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).getTown(existing.getTownId());
                if (town != null) ShopSpotDisplayService.syncDisplay(world, world.getEntityStore().getStore(), plugin, registry, existing, town);
            }
        }
        if (recovered) ShopSpotPersistence.save(world, plugin, registry);
    }

    /** Rebuild only the shop binding. The listing may already have been returned to its seller. */
    static ShopSpotRecord recoverBoundDisplay(World world, AetherhavenPlugin plugin, ShopSpotRegistry registry, Vector3i pos) {
        var block = ChunkSectionBlockUtil.blockType(world, pos);
        if (block == null || !ShopFixtureCatalog.isDisplay(block.getId())) return null;
        var marker = ShopSpotBlockUtil.getBlockComponent(world, pos);
        if (marker == null || !marker.isConfigured() || !marker.isPlayerControlled() || marker.isTemplatePlacement()) return null;
        UUID id;
        UUID townId;
        UUID plotId;
        try {
            id = UUID.fromString(marker.getSpotId());
            townId = UUID.fromString(marker.getTownId());
            plotId = UUID.fromString(marker.getPlotId());
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (registry.get(id) != null || registry.layouts.containsKey(plotId) || registry.pastingLayouts.contains(plotId)) return null;
        var town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).getTown(townId);
        var plot = town == null ? null : ShopDisplays.shopPlotAt(town, pos);
        if (plot == null || !plotId.equals(plot.getPlotId()) || ShopDisplays.kindOf(plugin, town, plot) == ShopDisplayAccess.ShopKind.NONE
                || ShopDisplays.isWaitingToClear(town, plotId, pos.x, pos.y, pos.z)) return null;
        var row = new ShopSpotRecord();
        row.setSpotId(id);
        row.setTownId(townId);
        row.setPlotId(plotId);
        row.setWorldName(world.getName());
        row.setBlockPosition(pos);
        row.setDisplayYawRadians(ShopSpotDisplayRotation.yawFromBlockAt(world, pos));
        marker.applyToRecord(row);
        registry.put(row);
        ShopSpotDisplayService.syncDisplay(world, world.getEntityStore().getStore(), plugin, registry, row, town);
        return row;
    }
}
