package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock;
import com.hexvane.aetherhaven.shopdisplay.ShopDisplays;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Carries the actual shop floor between pastes, including an intentionally empty layout. */
public final class PlayerShopLayout {
    private static final int QUIET = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_SEND_PARTICLES;
    public enum Operation { MOVE, RECONSTRUCT, DEMOLISH }

    public record Fixture(String block, int x, int y, int z, int rotation, ShopSpotWorldFile.Row listing) {
        static Fixture capture(String block, Vector3i pos, int facing, Vector3i anchor, Rotation yaw, ShopSpotRecord record) {
            var local = PrefabLocalOffset.inverseRotateWorldDelta(yaw, pos.x - anchor.x, pos.y - anchor.y, pos.z - anchor.z);
            int relative = PrefabRotation.fromRotation(Rotation.None.subtract(yaw)).getRotation(facing);
            return new Fixture(block, local.x, local.y, local.z, relative, ShopSpotWorldFile.row(record));
        }

        Vector3i position(Vector3i anchor, Rotation yaw) {
            return PrefabLocalOffset.rotate(yaw, x, y, z).add(anchor);
        }
    }

    private PlayerShopLayout() {}

    public static void pack(World world, AetherhavenPlugin plugin, Store<EntityStore> store, ShopSpotRegistry registry,
                            TownRecord town, PlotInstance plot, Vector3i anchor, Operation operation) {
        pack(world, plugin, store, registry, town, plot, anchor, operation, List.of());
    }

    public static void pack(World world, AetherhavenPlugin plugin, Store<EntityStore> store, ShopSpotRegistry registry,
                            TownRecord town, PlotInstance plot, Vector3i anchor, Operation operation, List<PendingBlock> prefab) {
        UUID plotId = plot.getPlotId();
        if (!ShopSpotPurchaseService.isPlayerShopPlot(plugin, town, plotId)) return;
        var sourceCells = displayCells(world, plot, registry);
        var saved = registry.layouts.get(plotId);
        if (saved == null) {
            saved = new ArrayList<>();
            for (Vector3i pos : sourceCells) {
                var block = ChunkSectionBlockUtil.blockType(world, pos.x, pos.y, pos.z);
                if (ShopDisplays.isWaitingToClear(town, plotId, pos.x, pos.y, pos.z)) continue;
                var record = registry.getAtBlock(pos.x, pos.y, pos.z);
                if (record == null) {
                    record = new ShopSpotRecord();
                    record.setSpotId(UUID.randomUUID());
                    record.setTownId(town.getTownId());
                    record.setPlotId(plotId);
                    record.setWorldName(world.getName());
                    record.setBlockPosition(pos);
                    record.setPlayerControlled(true);
                }
                ShopSpotDisplayService.removeDisplayImmediate(world, store, plugin, registry, record);
                registry.remove(record.getSpotId());
                saved.add(Fixture.capture(ShopFixtureCatalog.get(block.getId()).blockId(), pos,
                    ChunkSectionBlockUtil.rotationIndex(world, pos.x, pos.y, pos.z), anchor, plot.resolvePrefabYaw(), record));
            }
            registry.layouts.put(plotId, saved);
            ShopSpotPersistence.save(world, plugin, registry);
        }
        if (operation == Operation.DEMOLISH) registry.pastingLayouts.remove(plotId);
        else registry.pastingLayouts.add(plotId);
        clearDisplays(world, sourceCells);
        if (operation != Operation.MOVE) {
            Map<Vector3i, String> starterDisplays = new HashMap<>();
            for (PendingBlock cell : prefab) {
                if (cell.blockId() == 0 || cell.filler() != 0) continue;
                BlockType type = BlockType.getAssetMap().getAsset(cell.blockId());
                if (type != null && ShopFixtureCatalog.isDisplay(type.getId())) {
                    starterDisplays.put(new Vector3i(cell.x(), cell.y(), cell.z()).add(anchor), ShopFixtureCatalog.get(type.getId()).blockId());
                }
            }
            for (Fixture fixture : saved) {
                ShopSpotRecord record = ShopSpotWorldFile.rowToRecord(fixture.listing());
                if (isRebuiltStarter(fixture, record, starterDisplays)) {
                    registry.removeKeepingListing(record);
                } else {
                    refund(store, registry, town, fixture);
                }
            }
            // Only a move should replace the pasted fixtures with a saved layout.
            registry.layouts.remove(plotId);
            ShopSpotPersistence.save(world, plugin, registry);
            ShopSpotListingReturns.deliverToOnlineSellers(world, plugin);
        }
    }

    static boolean isRebuiltStarter(Fixture fixture, ShopSpotRecord record, Map<Vector3i, String> starterDisplays) {
        return record.getPlacedBy() == null && fixture.block().equals(starterDisplays.get(record.getBlockPosition()));
    }

    static boolean unpack(World world, AetherhavenPlugin plugin, Store<EntityStore> store, ShopSpotRegistry registry, TownRecord town,
                          PlotInstance plot, Vector3i anchor) {
        List<Fixture> fixtures = registry.layouts.get(plot.getPlotId());
        if (fixtures == null) return false;
        clearDisplays(world, displayCells(world, plot, registry));
        Rotation yaw = plot.resolvePrefabYaw();
        for (Fixture fixture : fixtures) {
            Vector3i pos = fixture.position(anchor, yaw);
            BlockType block = BlockType.getAssetMap().getAsset(fixture.block());
            int rotation = PrefabRotation.fromRotation(yaw).getRotation(fixture.rotation());
            if (block == null || !ChunkSectionBlockUtil.setBlock(world, pos.x, pos.y, pos.z,
                    BlockType.getAssetMap().getIndex(fixture.block()), block, rotation, 0, QUIET)) {
                refund(store, registry, town, fixture);
                continue;
            }
            ShopSpotRecord record = ShopSpotWorldFile.rowToRecord(fixture.listing());
            record.setBlockPosition(pos);
            record.setDisplayYawRadians(ShopSpotDisplayRotation.yawFromBlockAt(world, pos));
            registry.put(record);
            ShopSpotBlockUtil.syncConfigToBlock(world, pos, record);
            ShopSpotDisplayService.syncDisplay(world, store, plugin, registry, record, town);
        }
        registry.layouts.remove(plot.getPlotId());
        return true;
    }

    private static void refund(Store<EntityStore> store, ShopSpotRegistry registry, TownRecord town, Fixture fixture) {
        ShopSpotRecord record = ShopSpotWorldFile.rowToRecord(fixture.listing());
        registry.removeKeepingListing(record);
        UUID owner = record.getPlacedBy() != null ? record.getPlacedBy() : town.getOwnerUuid();
        if (owner == null) {
            ShopSpotItemDelivery.dropOnGround(store, List.of(new ItemStack(fixture.block(), 1)),
                new Vector3d(record.getBlockX() + 0.5, record.getBlockY() + 0.5, record.getBlockZ() + 0.5));
            return;
        }
        registry.removeKeepingListing(fixtureReturn(record, fixture.block(), owner));
    }

    static ShopSpotRecord fixtureReturn(ShopSpotRecord source, String item, UUID owner) {
        ShopSpotRecord result = new ShopSpotRecord();
        result.setSpotId(UUID.randomUUID());
        result.setWorldName(source.getWorldName());
        result.setPlotId(source.getPlotId());
        result.setTownId(source.getTownId());
        result.setBlockPosition(source.getBlockPosition());
        result.setPlayerControlled(true);
        result.setSellerUuid(owner);
        result.setItemId(item);
        result.setStock(1);
        return result;
    }

    private static List<Vector3i> displayCells(World world, PlotInstance plot, ShopSpotRegistry registry) {
        var bounds = plot.toFootprint();
        var cells = new ArrayList<Vector3i>();
        for (int x = bounds.getMinX(); x <= bounds.getMaxX(); x++)
            for (int z = bounds.getMinZ(); z <= bounds.getMaxZ(); z++)
                for (int y = bounds.getMinY() - 1; y <= bounds.getMaxY() + 1; y++) {
                    if (y < bounds.getMinY() || y > bounds.getMaxY()) {
                        var row = registry.getAtBlock(x, y, z);
                        if (row == null || !plot.getPlotId().equals(row.getPlotId())) continue;
                    }
                    var block = ChunkSectionBlockUtil.blockType(world, x, y, z);
                    if (block != null && ShopFixtureCatalog.isDisplay(block.getId())
                        && ChunkSectionBlockUtil.filler(world, x, y, z) == 0) cells.add(new Vector3i(x, y, z));
                }
        return cells;
    }

    private static void clearDisplays(World world, List<Vector3i> origins) {
        for (var p : origins) ChunkSectionBlockUtil.setBlockEmpty(world, p.x, p.y, p.z, QUIET);
    }
}
