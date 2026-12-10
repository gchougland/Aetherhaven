package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Activates prefab-embedded shop spots when a plot build completes. */
public final class ShopSpotExtractor {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private ShopSpotExtractor() {}

    public static void registerForCompletedBuild(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> store,
        @Nonnull TownRecord town,
        @Nonnull UUID plotId,
        @Nonnull PlotInstance plot
    ) {
        PlotFootprintRecord fp = plot.toFootprint();
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        if (registry.pastingLayouts.contains(plotId)) return;
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        boolean layoutRestored = def != null && PlayerShopLayout.unpack(world, plugin, store, registry, town, plot, plot.resolvePrefabAnchorWorld(def));
        int activated = 0;
        var binding = com.hexvane.aetherhaven.shopdisplay.NpcShopDisplayBinding.begin(plugin, plot, def);
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        long epochDay = wtr != null ? wtr.getGameDateTime().toLocalDate().toEpochDay() : Long.MIN_VALUE;

        for (int x = fp.getMinX(); x <= fp.getMaxX(); x++) {
            for (int y = fp.getMinY(); y <= fp.getMaxY(); y++) {
                for (int z = fp.getMinZ(); z <= fp.getMaxZ(); z++) {
                    var block = ChunkSectionBlockUtil.blockType(world, x, y, z);
                    if (!ShopSpotBlockUtil.isShopSpotBlock(block)
                        || ChunkSectionBlockUtil.filler(world, x, y, z) != 0) {
                        continue;
                    }
                    // A display handed back to a former tenant, waiting for its chunk to be cleared: never a stall again.
                    if (com.hexvane.aetherhaven.shopdisplay.ShopDisplays.isWaitingToClear(town, plotId, x, y, z)) {
                        continue;
                    }
                    Vector3i pos = new Vector3i(x, y, z);
                    ShopSpotBlock blockComp = ShopSpotBlockUtil.getBlockComponent(world, pos);
                    if (blockComp != null && blockComp.isConfigured() && !blockComp.isTemplatePlacement()) {
                        ShopSpotRecord bound = registry.getAtBlock(x, y, z);
                        if (bound != null
                            && town.getTownId().equals(bound.getTownId())
                            && plotId.equals(bound.getPlotId())) {
                            continue;
                        }
                    }
                    activated +=
                        activateSpot(
                            world,
                            plugin,
                            store,
                            registry,
                            town,
                            plotId,
                            plot,
                            def,
                            pos,
                            block.getId(),
                            blockComp,
                            epochDay,
                            binding
                        );
                }
            }
        }

        // A rebuilt or moved building can come back without one of its stalls. Whatever a player was selling there
        // is handed back (or held for them), never dropped with the row.
        List<ShopSpotRecord> gone =
            new ArrayList<>(ShopSpotRebuild.orphans(registry, plotId, r -> stallStillStands(world, r)));
        gone.addAll(ShopSpotPlotRelocation.drainDetached(plotId));
        for (ShopSpotRecord record : gone) {
            ShopSpotDisplayService.removeDisplayImmediate(world, store, plugin, registry, record);
            ShopSpotListingReturns.retire(world, store, registry, record);
        }

        if (layoutRestored || activated > 0 || !gone.isEmpty()) {
            ShopSpotPersistence.save(world, plugin, registry);
            LOGGER.atInfo().log(
                "Activated %s shop spot(s) and retired %s for plot %s in town %s",
                activated,
                gone.size(),
                plotId,
                town.getTownId()
            );
        }
    }

    /** Unloaded terrain counts as standing: only a block we can read may retire a stall. */
    private static boolean stallStillStands(@Nonnull World world, @Nonnull ShopSpotRecord record) {
        if (!ShopSpotDisplayService.isSpotChunkLoaded(world, record)) {
            return true;
        }
        return ChunkSectionBlockUtil.filler(world, record.getBlockX(), record.getBlockY(), record.getBlockZ()) == 0
            && ShopSpotBlockUtil.isShopSpotBlock(
            ChunkSectionBlockUtil.blockType(world, record.getBlockX(), record.getBlockY(), record.getBlockZ())
        );
    }

    private static int activateSpot(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> store,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull TownRecord town,
        @Nonnull UUID plotId,
        @Nonnull PlotInstance plot,
        @Nullable ConstructionDefinition def,
        @Nonnull Vector3i pos,
        @Nonnull String blockId,
        @Nullable ShopSpotBlock blockComp,
        long epochDay,
        @Nullable com.hexvane.aetherhaven.shopdisplay.NpcShopDisplayBinding.Pass binding
    ) {
        ShopSpotRecord existing = registry.getAtBlock(pos.x, pos.y, pos.z);
        // A display the building's own prefab put there belongs to the villager's shop, whatever data it was saved
        // with (a Plot Creator export keeps the item's player-shop defaults).
        if (blockComp != null && com.hexvane.aetherhaven.shopdisplay.NpcShopDisplayBinding.claims(binding, pos, blockId)) {
            blockComp = null;
        }
        boolean templateConfigured = blockComp != null && blockComp.isConfigured();
        // Same building pasted again where it stood: the saved row, and anything listed on it, stays.
        boolean keep =
            ShopSpotRebuild.keepsRow(
                existing,
                town.getTownId(),
                plotId,
                templateConfigured,
                templateConfigured && blockComp.isPlayerControlled()
            );
        if (existing != null && !keep) {
            ShopSpotDisplayService.removeDisplayImmediate(world, store, plugin, registry, existing);
            ShopSpotListingReturns.retire(world, store, registry, existing);
        }

        ShopSpotRecord record = keep ? existing : null;
        if (record != null) {
            if (templateConfigured && !record.isPlayerControlled()) {
                record.setLootTableId(blockComp.getLootTableId().trim());
            }
            record.setDisplayYawRadians(ShopSpotDisplayRotation.yawFromBlockAt(world, pos));
        } else if (def != null) {
            record = ShopSpotPlotRelocation.takeDetached(plotId, pos, plot, def);
            if (record != null) {
                record.setDisplayEntityUuid(null);
                record.setListingDisplaySignature(null);
                record.setDisplayYawRadians(ShopSpotDisplayRotation.yawFromBlockAt(world, pos));
            }
        }
        boolean fresh = record == null;
        if (record == null) {
            record = new ShopSpotRecord();
            record.setSpotId(UUID.randomUUID());
            record.setDisplayYawRadians(ShopSpotDisplayRotation.yawFromBlockAt(world, pos));
            if (blockComp != null && blockComp.isConfigured()) {
                blockComp.applyToRecord(record);
            } else if (com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog.isDisplay(blockId)
                    && ShopSpotPurchaseService.isPlayerShopPlot(plugin, town, plotId)) {
                // A freshly pasted starter fixture can be scanned before its block entity initializes.
                record.setPlayerControlled(true);
            }
        }
        // A villager-run shop's display gets its table from the shop's stock list, then stock on every listing.
        boolean bound =
            com.hexvane.aetherhaven.shopdisplay.NpcShopDisplayBinding.bind(binding, world, registry, plotId, pos, blockId, record);
        if ((fresh || bound) && !record.isPlayerControlled()) {
            ShopSpotDailyRerollService.initialRollIfNeeded(record, plugin, epochDay, town,
                com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog.get(blockId));
        }
        record.setWorldName(world.getName());
        record.setBlockPosition(pos);
        record.setTownId(town.getTownId());
        record.setPlotId(plotId);

        registry.put(record);
        ShopSpotBlockUtil.syncConfigToBlock(world, pos, record);
        ShopSpotDisplayService.syncDisplay(world, store, plugin, registry, record, town);
        return 1;
    }
}
