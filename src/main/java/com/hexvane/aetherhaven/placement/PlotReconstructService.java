package com.hexvane.aetherhaven.placement;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hexvane.aetherhaven.shopspot.PlayerShopLayout;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionCompleter;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.RebuildBenchCarry;
import com.hexvane.aetherhaven.construction.assembly.AssemblyWorldRegistry;
import com.hexvane.aetherhaven.poi.PoiRegistry;
import com.hexvane.aetherhaven.prefab.ConstructionAnimator;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintChunkUtil;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownDissolutionService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Clears a plot footprint and re-pastes its prefab, then runs {@link ConstructionCompleter#finishBuild}. */
public final class PlotReconstructService {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int SIGN_BREAK_SETTINGS = 10;
    private static final int INSTANT_BLOCKS_PER_BATCH = 500_000;
    private static final long INSTANT_BATCH_DELAY_MS = 1L;

    private PlotReconstructService() {}

    public enum ReconstructResult {
        OK,
        CHUNKS_UNLOADED,
        UNKNOWN_CONSTRUCTION,
        PREFAB_MISSING,
        WALL_OR_DECORATION,
        PREFAB_FAILED,
        ANCHOR_UNKNOWN
    }

    @Nonnull
    public static ReconstructResult reconstruct(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull UUID actorUuid,
        @Nonnull Store<EntityStore> entityStore
    ) {
        if (!PlotFootprintChunkUtil.isPlotFullyLoaded(world, plot)) {
            return ReconstructResult.CHUNKS_UNLOADED;
        }
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null) {
            return ReconstructResult.UNKNOWN_CONSTRUCTION;
        }
        if (def.isWallSegment() || def.isDecorationPlot()) {
            return ReconstructResult.WALL_OR_DECORATION;
        }
        Path prefabPath = PrefabResolveUtil.resolvePrefabPath(def.getPrefabPath());
        if (prefabPath == null) {
            return ReconstructResult.PREFAB_MISSING;
        }

        IPrefabBuffer buffer = PrefabBufferUtil.getCached(prefabPath);
        if (buffer == null) {
            return ReconstructResult.PREFAB_MISSING;
        }

        int signX = plot.getSignX();
        int signY = plot.getSignY();
        int signZ = plot.getSignZ();
        Rotation yaw = plot.resolvePrefabYaw();
        PlotFootprintRecord oldFootprint = plot.toFootprint();
        Vector3i anchor = PlotInPlacePrefabAnchor.resolveInPlaceAnchor(plot, yaw, buffer, oldFootprint);
        if (anchor == null) {
            return ReconstructResult.ANCHOR_UNKNOWN;
        }

        UUID plotId = plot.getPlotId();
        LOGGER.atInfo().log(
            "Plot reconstruct town=%s plot=%s construction=%s actor=%s",
            town.getTownId(),
            plotId,
            plot.getConstructionId(),
            actorUuid
        );

        if (plot.getState() == PlotInstanceState.ASSEMBLING) {
            AssemblyWorldRegistry.remove(world, plotId);
        }

        PoiRegistry poiReg = AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin);
        PlotBuildingRelocation.relocateTownNpcsOutOfFootprint(entityStore, town, oldFootprint);
        Ref<EntityStore> actorRef = findPlayerRef(entityStore, actorUuid);
        // rebuildInPlace: stalls keep their saved rows, so nothing a player has for sale is lost with the old blocks.
        TownDissolutionService.clearPlotFromWorld(
            world, plugin, town, plot, entityStore, poiReg, PlotBlockClearMode.NONE, null, actorRef, true
        );
        plot.clearAssemblyPersistence();

        PlotFootprintRecord newFp = PlotFootprintUtil.computeFootprint(anchor, yaw, buffer, def);
        plot.applySignAndFootprint(signX, signY, signZ, newFp);
        plot.setPrefabWorldPlacement(anchor.x, anchor.y, anchor.z, yaw);

        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        tm.updateTown(town);

        Vector3i finalAnchor = anchor;
        // The paste swaps every workbench for a new tier one bench. Lift the upgrades off the old benches at the last
        // moment before the paste and set them on the new ones when it finishes.
        List<ConstructionPasteOps.PendingBlock> prefabCells =
            ConstructionPasteOps.buildSequence(buffer, yaw, plot.getBlockPaletteSelections()).pendingBlocks();
        List<RebuildBenchCarry.Saved<ItemStack[]>> benchUpgrades = new ArrayList<>();
        Runnable beforeFirstBlock =
            () -> {
                if (plot.getState() == PlotInstanceState.COMPLETE) {
                    var registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
                    PlayerShopLayout.pack(world, plugin, entityStore, registry, town, plot,
                        finalAnchor, PlayerShopLayout.Operation.RECONSTRUCT, prefabCells);
                }
                benchUpgrades.addAll(RebuildBenchCarry.capture(world, finalAnchor, yaw, prefabCells));
            };
        Runnable onComplete =
            () -> {
                if (plot.getState() == PlotInstanceState.BLUEPRINTING) {
                    ChunkSectionBlockUtil.breakBlock(world, plot.getSignX(), plot.getSignY(), plot.getSignZ(), SIGN_BREAK_SETTINGS);
                }
                RebuildBenchCarry.restore(
                    world,
                    entityStore,
                    benchUpgrades,
                    finalAnchor,
                    yaw,
                    prefabCells,
                    findPlayerRef(entityStore, actorUuid)
                );
                ConstructionCompleter.finishBuild(world, plugin, actorUuid, plotId, finalAnchor, yaw);
            };
        ConstructionAnimator.start(
            plugin,
            world,
            anchor,
            yaw,
            true,
            def.isPreserveWater(),
            buffer,
            entityStore,
            INSTANT_BLOCKS_PER_BATCH,
            INSTANT_BATCH_DELAY_MS,
            onComplete,
            plot.getBlockPaletteSelections(),
            beforeFirstBlock
        );
        return ReconstructResult.OK;
    }

    @Nullable
    private static Ref<EntityStore> findPlayerRef(@Nonnull Store<EntityStore> store, @Nonnull UUID actorUuid) {
        World world = store.getExternalData().getWorld();
        for (var playerRef : world.getPlayerRefs()) {
            if (actorUuid.equals(playerRef.getUuid())) {
                Ref<EntityStore> ref = playerRef.getReference();
                if (ref != null && ref.isValid()) {
                    return ref;
                }
            }
        }
        return null;
    }
}
