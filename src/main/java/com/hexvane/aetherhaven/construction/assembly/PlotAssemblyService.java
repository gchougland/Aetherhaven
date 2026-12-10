package com.hexvane.aetherhaven.construction.assembly;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.config.AetherhavenPluginConfig;
import com.hexvane.aetherhaven.construction.ConstructionCompleter;
import com.hexvane.aetherhaven.plot.PlotBlockStamper;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock;
import com.hexvane.aetherhaven.construction.ConstructionPrefabSequence;
import com.hexvane.aetherhaven.construction.DecorationBuild;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.BenchAdjacentChestUtil;
import com.hexvane.aetherhaven.mastery.BuilderMastery;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintChunkUtil;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.workplace.BuildingProjectAutoQueue;
import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.util.ChunkUtil;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hypixel.hytale.server.core.prefab.event.PrefabPasteEvent;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.PrefabUtil;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Plot assembly: passive ticks and building staff paint cells on a <strong>growth frontier</strong> — any unplaced block
 * face-adjacent (6-neighbor in prefab space) to an already placed cell, starting from the lowest-Y layer. Passive places
 * one block every {@link #computeSlotWallMs} of {@link com.hypixel.hytale.server.core.modules.time.TimeResource} time
 * (dilated), independent of how many blocks the staff placed; staff only speeds completion by reducing remaining work.
 * While the core Builder stands at the site a step comes {@link BuilderMastery#STEP_DIVISOR} times as often and places
 * as many blocks as his Mastery level; he earns Mastery for the blocks those steps really place or clear.
 */
public final class PlotAssemblyService {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int BREAK_SIGN_SETTINGS = 10;
    /** Passive assembly with nobody at the site: at most one prefab cell per plot per {@link #tickPassive} step. */
    private static final int PASSIVE_BLOCKS_PER_WORLD_TICK_PER_JOB = 1;
    /** Passive clearing with nobody at the site: cells per step. */
    private static final int PASSIVE_CLEARING_BLOCKS_PER_WORLD_TICK_PER_JOB = 1;
    private static final long REHYDRATE_SCAN_INTERVAL_MS = 3_000L;
    private static final ConcurrentHashMap<String, Long> LAST_REHYDRATE_SCAN_MS = new ConcurrentHashMap<>();
    private static final int COMPLETION_SOLIDS_BATCH = 48;
    private static final int COMPLETION_INTERACTIVE_BATCH = 16;
    private static final int COMPLETION_ENTITIES_BATCH = 8;
    /** Why a villager was moved, for the log. */
    private static final String FINISHING = "standing where a building is being finished";

    /** Clearing advance: {@code progressed} advances the passive burst; {@code brokeBlock} is true only when a solid was removed. */
    public record ClearingAdvanceOutcome(boolean progressed, boolean brokeBlock) {
        @Nonnull
        public static ClearingAdvanceOutcome noProgress() {
            return new ClearingAdvanceOutcome(false, false);
        }

        @Nonnull
        public static ClearingAdvanceOutcome skipped() {
            return new ClearingAdvanceOutcome(true, false);
        }

        @Nonnull
        public static ClearingAdvanceOutcome blockBroken() {
            return new ClearingAdvanceOutcome(true, true);
        }
    }

    /**
     * Placement advance: {@code progressed} advances the passive burst; {@code wroteBlock} is true when world state
     * changed. {@code bodyInTheWay} is set, with no progress, when the piece was left for later because a player or one
     * of this mod's villagers stands where it goes; that body is {@code blocker}.
     */
    public record PlacementAdvanceOutcome(boolean progressed, boolean wroteBlock, boolean bodyInTheWay, @Nullable SiteBodies.Body blocker) {
        public PlacementAdvanceOutcome(boolean progressed, boolean wroteBlock) {
            this(progressed, wroteBlock, false, null);
        }

        @Nonnull
        public static PlacementAdvanceOutcome noProgress() {
            return new PlacementAdvanceOutcome(false, false);
        }

        @Nonnull
        public static PlacementAdvanceOutcome skipped() {
            return new PlacementAdvanceOutcome(true, false);
        }

        @Nonnull
        public static PlacementAdvanceOutcome committed() {
            return new PlacementAdvanceOutcome(true, true);
        }

        /** Nothing was placed and nothing is lost: the piece stays on the frontier and is tried again. */
        @Nonnull
        public static PlacementAdvanceOutcome waitingFor(@Nonnull SiteBodies.Body blocker) {
            return new PlacementAdvanceOutcome(false, false, true, blocker);
        }
    }

    private PlotAssemblyService() {}

    /** Set only while an outpost's own crew places a piece; see {@link #advanceCrewPlacementAtIndex}. */
    private static final ThreadLocal<Boolean> CREW_CALL = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /**
     * The one way a piece of a {@link PlotInstance#isCrewOnly() crew only} plot is placed: by the outpost's posted
     * crew. Every other caller of {@link #advancePlacementAtIndex} is refused for such a plot.
     */
    @Nonnull
    public static PlacementAdvanceOutcome advanceCrewPlacementAtIndex(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job,
        int placementIndex,
        boolean persistProgress
    ) {
        CREW_CALL.set(Boolean.TRUE);
        try {
            return advancePlacementAtIndex(
                world, plugin, entityStore, town, plot, job, placementIndex, false, null, true, persistProgress, null
            );
        } finally {
            CREW_CALL.set(Boolean.FALSE);
        }
    }

    /** World cells the finishing pass of a plot must not write, by plot id. Kept in memory; set again by the crew. */
    private static final ConcurrentHashMap<UUID, java.util.Set<Vector3i>> COMPLETION_KEEP = new ConcurrentHashMap<>();

    /**
     * Cells the finishing pass leaves exactly as they are for this plot (an outpost's raised standard stands inside
     * its own building). Null or empty clears them.
     */
    public static void setCompletionKeepCells(@Nonnull UUID plotId, @Nullable java.util.Collection<int[]> worldCells) {
        if (worldCells == null || worldCells.isEmpty()) {
            COMPLETION_KEEP.remove(plotId);
            return;
        }
        java.util.Set<Vector3i> keep = new java.util.HashSet<>();
        for (int[] c : worldCells) {
            keep.add(new Vector3i(c[0], c[1], c[2]));
        }
        COMPLETION_KEEP.put(plotId, keep);
    }

    /** Asked for a crew only plot's keep cells when none are set (after a restart, or before its crew ever worked). */
    @Nullable
    private static volatile java.util.function.BiFunction<World, PlotInstance, java.util.Collection<int[]>> completionKeepProvider;

    public static void setCompletionKeepProvider(
        @Nullable java.util.function.BiFunction<World, PlotInstance, java.util.Collection<int[]>> provider
    ) {
        completionKeepProvider = provider;
    }

    private static void ensureCompletionKeepCells(@Nonnull World world, @Nonnull PlotInstance plot) {
        java.util.function.BiFunction<World, PlotInstance, java.util.Collection<int[]>> provider = completionKeepProvider;
        if (provider != null && plot.isCrewOnly() && !COMPLETION_KEEP.containsKey(plot.getPlotId())) {
            setCompletionKeepCells(plot.getPlotId(), provider.apply(world, plot));
        }
    }

    @Nonnull
    static List<PendingBlock> withoutKeptCells(@Nonnull UUID plotId, @Nonnull Vector3i anchor, @Nonnull List<PendingBlock> cells) {
        java.util.Set<Vector3i> keep = COMPLETION_KEEP.get(plotId);
        if (keep == null) {
            return cells;
        }
        List<PendingBlock> out = new ArrayList<>(cells.size());
        Vector3i probe = new Vector3i();
        for (PendingBlock pb : cells) {
            if (!keep.contains(probe.set(anchor.x + pb.x(), anchor.y + pb.y(), anchor.z + pb.z()))) {
                out.add(pb);
            }
        }
        return out;
    }

    /** The crew's own call to finish a crew only plot whose every piece is in (for example after a restart). */
    public static void finalizeCrewAssemblyWhenDone(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        CREW_CALL.set(Boolean.TRUE);
        try {
            tryFinalizeWhenFrontierExhausted(world, plugin, town, plot, job);
        } finally {
            CREW_CALL.set(Boolean.FALSE);
        }
    }

    /**
     * Starts a crew only plot (an outpost repair): no sign to break, no gold, no clearing phase and no passive clock.
     * The plot's stored prefab anchor and yaw must already be set. Cells that already hold their block cost nothing,
     * so a ruin's standing walls are kept as they are.
     *
     * @return the registered job, or null when the construction or its prefab is missing or the paste was refused
     */
    @Nullable
    public static PlotAssemblyJob startCrewOnlyAssembly(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull UUID ownerUuid
    ) {
        if (!plot.isCrewOnly() || world.getEntityStore() == null) {
            return null;
        }
        Store<EntityStore> entityStore = world.getEntityStore().getStore();
        if (plot.getState() == PlotInstanceState.ASSEMBLING) {
            return ensureAssemblyJob(world, plugin, town, plot, entityStore);
        }
        if (plot.getState() != PlotInstanceState.BLUEPRINTING || !plot.hasStoredPrefabWorldAnchor()) {
            return null;
        }
        plot.setState(PlotInstanceState.ASSEMBLING);
        plot.setLastStateChangeEpochMs(System.currentTimeMillis());
        plot.resetAssemblyPlacementProgress();
        plot.resetAssemblyPassiveTimers();
        plot.setAssemblySectionDivisions(1, 1, 1);
        plot.setAssemblyActiveSectionIndex(null);
        plot.setAssemblyOwnerUuid(ownerUuid);
        // Never offered to a Builder's yard: only the posted crew works on it.
        plot.setBuilderYardOffered(true);
        PlotAssemblyJob job = rehydratePlotIfNeeded(world, plugin, town, plot, entityStore);
        if (job == null) {
            plot.setState(PlotInstanceState.BLUEPRINTING);
            plot.clearAssemblyPersistence();
        }
        AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
        return job;
    }

    private static void markAssemblyTownDirty(@Nonnull Map<UUID, TownRecord> dirty, @Nonnull TownRecord town) {
        dirty.put(town.getTownId(), town);
    }

    private static void flushDirtyAssemblyTowns(@Nonnull TownManager tm, @Nonnull Map<UUID, TownRecord> dirty) {
        // An idle assembly tick must not flush unrelated production/needs changes,
        // bypassing TownSaveCoordinator's debounce and doing disk IO on the world thread.
        if (dirty.isEmpty()) return;
        for (TownRecord town : dirty.values()) {
            tm.markDirty(town);
        }
        dirty.clear();
        tm.flushDirtyToDisk();
    }

    @Nullable
    private static TownRecord resolveAssemblyTown(@Nonnull TownManager tm, @Nonnull World world, @Nonnull UUID plotId) {
        UUID townId = AssemblyWorldRegistry.townId(world, plotId);
        if (townId != null) {
            TownRecord cached = tm.getTown(townId);
            if (cached != null) {
                return cached;
            }
        }
        return tm.findTownOwningPlot(plotId);
    }

    /**
     * One full in-game day/night cycle length in wall-clock ms from world settings, or config override when {@code > 0}.
     */
    public static long msPerGameDay(@Nonnull World world, @Nonnull AetherhavenPluginConfig cfg) {
        long o = cfg.getAssemblyGameDayLengthMsOverride();
        if (o > 0L) {
            return o;
        }
        int d = world.getDaytimeDurationSeconds();
        int n = world.getNighttimeDurationSeconds();
        long sec = (long) d + (long) n;
        return Math.max(1L, sec) * 1000L;
    }

    /**
     * Schedules assembly job restoration on the world thread (and retries) after load. In-memory jobs are cleared on
     * unload; {@link PrefabPasteEvent} can also fail if rehydrate runs before the world is ready.
     */
    public static void scheduleRehydrateAfterWorldLoad(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        world.execute(() -> rehydrateOnWorldThread(world, plugin));
        plugin.scheduleOnWorld(world, () -> rehydrateOnWorldThread(world, plugin), 2_000L);
        plugin.scheduleOnWorld(world, () -> rehydrateOnWorldThread(world, plugin), 10_000L);
    }

    /** Restores in-memory assembly jobs for every {@link PlotInstanceState#ASSEMBLING} plot missing from {@link AssemblyWorldRegistry}. */
    public static void rehydrateOnWorldThread(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Store<EntityStore> entityStore = world.getEntityStore().getStore();
        for (TownRecord town : tm.allTownsAndPublicWorks()) {
            for (PlotInstance plot : town.getPlotInstances()) {
                rehydratePlotIfNeeded(world, plugin, town, plot, entityStore);
            }
        }
    }

    /**
     * Returns the active job for {@code plot}, registering one from persisted assembly state when missing (e.g. after
     * re-entering a world).
     */
    @Nullable
    public static PlotAssemblyJob ensureAssemblyJob(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull Store<EntityStore> entityStore
    ) {
        PlotAssemblyJob existing = AssemblyWorldRegistry.get(world, plot.getPlotId());
        if (existing != null) {
            return existing;
        }
        return rehydratePlotIfNeeded(world, plugin, town, plot, entityStore);
    }

    @Nullable
    private static PlotAssemblyJob rehydratePlotIfNeeded(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull Store<EntityStore> entityStore
    ) {
        if (plot.getState() != PlotInstanceState.ASSEMBLING) {
            return null;
        }
        UUID plotId = plot.getPlotId();
        PlotAssemblyJob existing = AssemblyWorldRegistry.get(world, plotId);
        if (existing != null) {
            return existing;
        }
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null) {
            LOGGER.atWarning().log("Rehydrate assembly: unknown construction %s plot %s", plot.getConstructionId(), plotId);
            return null;
        }
        Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
        IPrefabBuffer buffer = com.hexvane.aetherhaven.bridge.BridgePlots.bufferFor(plot, anchor);
        if (buffer == null) {
            Path prefabPath = PrefabResolveUtil.resolvePrefabPath(def.getPrefabPath());
            if (prefabPath == null) {
                LOGGER.atWarning().log("Rehydrate assembly: missing prefab %s", def.getPrefabPath());
                return null;
            }
            buffer = PrefabBufferUtil.getCached(prefabPath);
        }
        Rotation yaw = plot.resolvePrefabYaw();
        UUID owner = plot.getAssemblyOwnerUuid() != null ? plot.getAssemblyOwnerUuid() : town.getOwnerUuid();
        if (owner == null) {
            LOGGER.atWarning().log("Rehydrate assembly: no assembler or town owner for plot %s", plotId);
            return null;
        }
        if (!tryRegisterJob(world, plugin, town, plot, anchor, yaw, def, buffer, owner, entityStore)) {
            LOGGER.atWarning().log("Rehydrate assembly: could not register job for plot %s (prefab paste start cancelled?)", plotId);
            return null;
        }
        return AssemblyWorldRegistry.get(world, plotId);
    }

    /**
     * Starts assembly on the world thread: paste begin, optional clearing phase, break plot sign, persist ASSEMBLING,
     * register job. Spends treasury gold and clears material deposits after paste is accepted.
     */
    @Nonnull
    public static PlotAssemblyBuildStartResult startFromBuildClick(
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull World world,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull Vector3i physicalSignWorld,
        @Nonnull UUID assemblyOwnerUuid,
        @Nonnull Vector3i anchor,
        @Nonnull Rotation yaw,
        @Nonnull ConstructionDefinition def,
        @Nonnull IPrefabBuffer buffer,
        long goldCost,
        boolean creativeBypassPayment
    ) {
        if (plot.isCrewOnly()) {
            // An outpost repair is never started by the Build click: its crew starts it.
            return PlotAssemblyBuildStartResult.BUILDER_UNAVAILABLE;
        }
        if (world.getEntityStore() == null) {
            return PlotAssemblyBuildStartResult.BUILDER_UNAVAILABLE;
        }
        Store<EntityStore> entityStore = world.getEntityStore().getStore();
        UUID plotId = plot.getPlotId();
        if (plot.getState() == PlotInstanceState.ASSEMBLING) {
            LOGGER.atWarning().log("Build click while plot already assembling %s", plotId);
            return PlotAssemblyBuildStartResult.ALREADY_ASSEMBLING;
        }
        if (AssemblyWorldRegistry.hasJob(world, plotId)) {
            LOGGER.atWarning().log("Assembly already active for plot %s", plotId);
            return PlotAssemblyBuildStartResult.ASSEMBLY_ALREADY_ACTIVE;
        }
        int prefabId = PrefabUtil.getNextPrefabId();
        PrefabPasteEvent start = new PrefabPasteEvent(prefabId, true);
        entityStore.invoke(start);
        if (start.isCancelled()) {
            LOGGER.atWarning().log("Prefab paste start cancelled for plot %s", plotId);
            return PlotAssemblyBuildStartResult.PASTE_CANCELLED;
        }
        if (!creativeBypassPayment) {
            Ref<EntityStore> builderRef = entityStore.getExternalData().getRefFromUUID(assemblyOwnerUuid);
            if (builderRef == null || !builderRef.isValid()) {
                return PlotAssemblyBuildStartResult.BUILDER_UNAVAILABLE;
            }
            Player player = entityStore.getComponent(builderRef, Player.getComponentType());
            if (player == null) {
                return PlotAssemblyBuildStartResult.BUILDER_UNAVAILABLE;
            }
            CombinedItemContainer inv =
                BenchAdjacentChestUtil.combinedPlayerAndAdjacentChestsForBlock(
                    world,
                    entityStore,
                    builderRef,
                    physicalSignWorld.x,
                    physicalSignWorld.y,
                    physicalSignWorld.z
                );
            if (inv == null) {
                return PlotAssemblyBuildStartResult.PAYMENT_FAILED;
            }
            if (goldCost > 0L) {
                boolean allowTreasury = town.playerCanSpendTreasuryGold(assemblyOwnerUuid);
                if (!GoldCoinPayment.canAfford(town, inv, goldCost, allowTreasury)) {
                    return PlotAssemblyBuildStartResult.PAYMENT_FAILED;
                }
                if (GoldCoinPayment.trySpendReturningBreakdown(town, inv, goldCost, allowTreasury) == null) {
                    return PlotAssemblyBuildStartResult.PAYMENT_FAILED;
                }
            }
            PlotMaterialDepositService.clearDeposits(plot);
        }
        TownManager tmPay = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        tmPay.updateTown(town);

        ConstructionPrefabSequence seq = DecorationBuild.sequenceFor(buffer, yaw, plot);
        List<PendingBlock> footprintCells =
            ConstructionPasteOps.withReservedFestivalAirCells(
                seq.pendingBlocks(),
                seq.prefabRotation(),
                def
            );
        List<PendingBlock> nonAirCells = ConstructionPasteOps.withoutPureAirCells(footprintCells);
        List<PendingBlock> placementOrder = nonAirCells;

        ChunkSectionBlockUtil.breakBlock(world, physicalSignWorld.x, physicalSignWorld.y, physicalSignWorld.z, BREAK_SIGN_SETTINGS);

        long wallNow = System.currentTimeMillis();
        plot.setPrefabWorldPlacement(anchor.x, anchor.y, anchor.z, yaw);
        plot.setState(PlotInstanceState.ASSEMBLING);
        plot.setLastStateChangeEpochMs(wallNow);
        plot.resetAssemblyPlacementProgress();
        plot.resetAssemblyPassiveTimers();
        int chunkSize = plugin.getConfig().get().getAssemblySectionChunkSizeBlocks();
        AssemblySectionMapper sectionMapper = AssemblySectionMapper.tryCreateAuto(placementOrder, chunkSize);
        if (sectionMapper != null) {
            plot.setAssemblySectionDivisions(
                sectionMapper.divisionsX(),
                sectionMapper.divisionsY(),
                sectionMapper.divisionsZ()
            );
            plot.setAssemblyActiveSectionIndex(
                AssemblySectionMapper.firstOccupiedFlatSection(placementOrder, sectionMapper)
            );
        } else {
            plot.setAssemblySectionDivisions(1, 1, 1);
            plot.setAssemblyActiveSectionIndex(null);
        }
        plot.setAssemblyPrefabId(prefabId);
        plot.setAssemblyOwnerUuid(assemblyOwnerUuid);
        // A started project goes on one Builder's yard by itself, along with any that were waiting for room.
        BuildingProjectAutoQueue.offer(town, plot, assemblyOwnerUuid);
        BuildingProjectAutoQueue.offerWaiting(town);
        long slot = computeSlotWallMs(world, plugin, def, placementOrder.size());
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        tm.updateTown(town);

        AssemblyFootprintIndex footprintIndex = AssemblyFootprintIndex.build(footprintCells);
        PlotAssemblyJob job =
            new PlotAssemblyJob(
                plotId,
                assemblyOwnerUuid,
                anchor,
                yaw,
                footprintCells,
                footprintIndex,
                placementOrder,
                seq.prefabEntitiesInOrder(),
                buffer,
                seq.prefabRotation(),
                prefabId,
                slot,
                def.isPreserveWater(),
                def.getId()
            );
        AssemblySectionMapper clearingMapper = sectionMapper;
        if (clearingMapper != null) {
            AssemblyObstructionUtil.clearSoftSkippedBlocksInFootprint(
                world, job, clearingMapper, plot.getAssemblyActiveSectionIndex()
            );
        } else {
            AssemblyObstructionUtil.clearSoftSkippedBlocksInFootprint(world, job);
        }
        if (AssemblyObstructionUtil.hasObstructionsInLoadedChunks(world, job, clearingMapper)) {
            registerClearingJob(world, tm, town, plot, job);
        } else {
            beginPlacingPhase(world, plugin, entityStore, tm, town, plot, job);
        }
        notifyBuildStarted(world, entityStore, assemblyOwnerUuid, def);
        return PlotAssemblyBuildStartResult.OK;
    }

    private static void notifyBuildStarted(
        @Nonnull World world,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull UUID builderUuid,
        @Nonnull ConstructionDefinition def
    ) {
        Ref<EntityStore> ref = entityStore.getExternalData().getRefFromUUID(builderUuid);
        if (ref == null || !ref.isValid()) {
            return;
        }
        PlayerRef pr = entityStore.getComponent(ref, PlayerRef.getComponentType());
        if (pr == null) {
            return;
        }
        NotificationUtil.sendNotification(
            pr.getPacketHandler(),
            Message.translation("aetherhaven_misc.aetherhaven.assembly.buildStarted.title"),
            Message.translation("aetherhaven_misc.aetherhaven.assembly.buildStarted.body")
                .param("name", def.getDisplayName()),
            NotificationStyle.Success
        );
    }

    /**
     * Restores missing in-memory jobs for every assembling plot in the world (preview/staff safety).
     */
    public static void ensureAssemblyJobsForAssemblingPlots(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore
    ) {
        if (!anyAssemblingPlotMissingJob(world, plugin)) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : tm.allTownsAndPublicWorks()) {
            if (!world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (PlotInstance plot : town.getPlotInstances()) {
                if (plot.getState() == PlotInstanceState.ASSEMBLING
                    && !AssemblyWorldRegistry.hasJob(world, plot.getPlotId())) {
                    ensureAssemblyJob(world, plugin, town, plot, entityStore);
                }
            }
        }
    }

    public static boolean anyAssemblingPlotMissingJob(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : tm.allTownsAndPublicWorks()) {
            if (!world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (PlotInstance plot : town.getPlotInstances()) {
                if (plot.getState() == PlotInstanceState.ASSEMBLING
                    && !AssemblyWorldRegistry.hasJob(world, plot.getPlotId())) {
                    return true;
                }
            }
        }
        return false;
    }

    public static void schedulePassiveFromHub(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        if (!plugin.getConfig().get().isPassivePlotAssemblyEnabled()) {
            return;
        }
        if (AssemblyWorldRegistry.jobs(world).isEmpty()) {
            return;
        }
        if (PlotAssemblyTickSystem.ranRecently(world, PlotAssemblyTickSystem.MIN_INTERVAL_MS + 50L)) {
            return;
        }
        if (world.getEntityStore() == null) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        tickPassive(world, plugin, store, store);
    }

    /**
     * When the builder villager begins assisting, snap the passive timer so a higher boost applies immediately.
     */
    public static void snapPassiveDueForBoost(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull UUID plotId,
        int newBoost
    ) {
        if (newBoost <= 1) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownOwningPlot(plotId);
        if (town == null) {
            return;
        }
        PlotInstance plot = town.findPlotById(plotId);
        if (plot == null || plot.getState() != PlotInstanceState.ASSEMBLING) {
            return;
        }
        if (world.getEntityStore() == null) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Instant simNow = store.getResource(TimeResource.getResourceType()).getNow();
        long simNowMs = simNow.toEpochMilli();
        long due = plot.getAssemblyNextPassiveDueSimMs();
        if (due > simNowMs) {
            plot.setAssemblyNextPassiveDueSimMs(simNowMs);
            tm.updateTown(town);
        }
    }

    private static void registerClearingJob(
        @Nonnull World world,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        AssemblySectionMapper mapper = clearingSectionMapper(job, plot);
        PlotAssemblyClearingRuntime clearingRt;
        if (mapper != null) {
            clearingRt = PlotAssemblyClearingRuntime.empty();
            int active = plot.getAssemblyActiveSectionIndex();
            clearingRt.scanSectionFootprintMerge(world, job, mapper, active);
        } else {
            clearingRt = PlotAssemblyClearingRuntime.scanLoadedFootprint(world, job);
        }
        if (mapper != null && !clearingRt.isEmpty()) {
            ArrayList<Vector3i> obstructed = new ArrayList<>();
            clearingRt.appendObstructedCells(obstructed);
            int active = plot.getAssemblyActiveSectionIndex();
            if (!clearingSectionHasAnyObstructedCell(mapper, job.anchor(), obstructed, active)) {
                plot.setAssemblyActiveSectionIndex(
                    AssemblySectionMapper.firstOccupiedFlatSectionForWorldCells(mapper, job.anchor(), obstructed)
                );
                tm.updateTown(town);
            }
        }
        PlotAssemblyClearingFrontierRuntime clearingFrontierRt = null;
        if (!clearingRt.isEmpty()) {
            int activeSection = plot.getAssemblyActiveSectionIndex();
            clearingFrontierRt =
                PlotAssemblyClearingFrontierRuntime.rebuild(
                    world, job, clearingRt, mapper, activeSection
                );
        }
        AssemblyWorldRegistry.put(
            world,
            plot.getPlotId(),
            town.getTownId(),
            job,
            PlotAssemblyPhase.CLEARING,
            null,
            clearingRt,
            clearingFrontierRt
        );
    }

    private static boolean tryRegisterJob(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull Vector3i anchor,
        @Nonnull Rotation yaw,
        @Nonnull ConstructionDefinition def,
        @Nonnull IPrefabBuffer buffer,
        @Nonnull UUID ownerUuid,
        @Nonnull Store<EntityStore> entityStore
    ) {
        PrefabPasteEvent start = new PrefabPasteEvent(PrefabUtil.getNextPrefabId(), true);
        entityStore.invoke(start);
        if (start.isCancelled()) {
            return false;
        }
        int prefabId = start.getPrefabId();
        ConstructionPrefabSequence seq = DecorationBuild.sequenceFor(buffer, yaw, plot);
        List<PendingBlock> footprintCells =
            ConstructionPasteOps.withReservedFestivalAirCells(
                seq.pendingBlocks(),
                seq.prefabRotation(),
                def
            );
        List<PendingBlock> nonAirCells = ConstructionPasteOps.withoutPureAirCells(footprintCells);
        List<PendingBlock> placementOrder = nonAirCells;
        long slot = computeSlotWallMs(world, plugin, def, placementOrder.size());
        plot.setAssemblyPrefabId(prefabId);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        tm.updateTown(town);
        AssemblyFootprintIndex footprintIndex = AssemblyFootprintIndex.build(footprintCells);
        PlotAssemblyJob job =
            new PlotAssemblyJob(
                plot.getPlotId(),
                ownerUuid,
                anchor,
                yaw,
                footprintCells,
                footprintIndex,
                placementOrder,
                seq.prefabEntitiesInOrder(),
                buffer,
                seq.prefabRotation(),
                prefabId,
                slot,
                def.isPreserveWater(),
                def.getId()
            );
        AssemblySectionMapper clearingMapper = clearingSectionMapper(job, plot);
        // Never clear soft blocks when rehydrating mid-placement: those cells are already in the placed set and
        // would not be written again (wall torches, plants, etc. would stay missing through completion).
        // A crew only plot (an outpost repair) has no clearing phase at all: the whole ruin would count as in the way.
        boolean pastClearing = plot.isCrewOnly() || assemblyPastClearingPhase(plot);
        if (!pastClearing) {
            if (clearingMapper != null) {
                AssemblyObstructionUtil.clearSoftSkippedBlocksInFootprint(
                    world, job, clearingMapper, plot.getAssemblyActiveSectionIndex()
                );
            } else {
                AssemblyObstructionUtil.clearSoftSkippedBlocksInFootprint(world, job);
            }
        }
        // Placed prefab cells are non-air; treating them as obstructions would restart CLEARING and break progress.
        if (!pastClearing
            && AssemblyObstructionUtil.hasObstructionsInLoadedChunks(world, job, clearingMapper)) {
            registerClearingJob(world, tm, town, plot, job);
        } else {
            PlotAssemblyFrontierRuntime assemblyRt =
                PlotAssemblyFrontierRuntime.create(
                    placementOrder,
                    plot,
                    sectionMapperFor(plot, placementOrder)
                );
            AssemblyWorldRegistry.put(
                world,
                plot.getPlotId(),
                town.getTownId(),
                job,
                PlotAssemblyPhase.PLACING,
                assemblyRt,
                null,
                null
            );
            if (plot.getAssemblyStartEpochMs() == 0L && !plot.isCrewOnly()) {
                Instant simNow = entityStore.getResource(TimeResource.getResourceType()).getNow();
                plot.setAssemblyStartEpochMs(simNow.toEpochMilli());
                plot.setAssemblyNextPassiveDueSimMs(simNow.toEpochMilli() + slot);
                tm.updateTown(town);
            }
        }
        return true;
    }

    /**
     * {@code true} when persisted assembly state shows the plot already left the manual clearing phase (timer started
     * in {@link #beginPlacingPhase} or at least one frontier block was committed).
     */
    private static boolean assemblyPastClearingPhase(@Nonnull PlotInstance plot) {
        return plot.getAssemblyPlacedBlockCount() > 0 || plot.getAssemblyStartEpochMs() > 0L;
    }

    /**
     * Transitions a job from {@link PlotAssemblyPhase#CLEARING} to {@link PlotAssemblyPhase#PLACING}: clears stray
     * fluids, starts the passive assembly clock, and registers the frontier runtime.
     */
    public static void beginPlacingPhase(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        if (AssemblyWorldRegistry.phase(world, job.plotId()) == PlotAssemblyPhase.PLACING) {
            return;
        }
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        ConstructionPasteOps.prepAssemblySite(
            world,
            job.anchor(),
            job.footprintCells(),
            false,
            job.preserveWater(),
            job.prefabRotation(),
            job.buffer(),
            blockTypeMap
        );
        ConstructionPasteOps.clearNonPrefabFluidsInFootprint(
            world,
            job.anchor(),
            job.footprintCells(),
            job.preserveWater(),
            blockTypeMap
        );
        AssemblySectionMapper sectionMapper = sectionMapperFor(plot, job.pendingBlocks());
        if (sectionMapper != null) {
            plot.setAssemblyActiveSectionIndex(
                AssemblySectionMapper.firstOccupiedFlatSection(job.pendingBlocks(), sectionMapper)
            );
            tm.updateTown(town);
        }
        if (plot.getAssemblyStartEpochMs() == 0L) {
            Instant assemblySimStart = entityStore.getResource(TimeResource.getResourceType()).getNow();
            plot.setAssemblyStartEpochMs(assemblySimStart.toEpochMilli());
            plot.setAssemblyNextPassiveDueSimMs(assemblySimStart.toEpochMilli() + job.slotWallMs());
            tm.updateTown(town);
        }
        PlotAssemblyFrontierRuntime assemblyRt =
            PlotAssemblyFrontierRuntime.create(job.pendingBlocks(), plot, sectionMapperFor(plot, job.pendingBlocks()));
        AssemblyWorldRegistry.transitionToPlacing(world, job.plotId(), assemblyRt);
    }

    private static void maybeBeginPlacingAfterClear(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        if (AssemblyWorldRegistry.phase(world, job.plotId()) != PlotAssemblyPhase.CLEARING) {
            return;
        }
        PlotAssemblyClearingRuntime clearingRt = AssemblyWorldRegistry.clearingRuntime(world, job.plotId());
        if (clearingRt == null || clearingRt.isEmpty()) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            beginPlacingPhase(world, plugin, entityStore, tm, town, plot, job);
        }
    }

    /**
     * Milliseconds of {@link TimeResource} (dilated world dt) between passive frontier placements for one block slot.
     */
    private static long computeSlotWallMs(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull ConstructionDefinition def, int pendingCount) {
        long msDay = msPerGameDay(world, plugin.getConfig().get());
        double days = def.getSelfBuildGameDays();
        long total = Math.max(1L, (long) Math.ceil(days * (double) msDay));
        int n = Math.max(1, pendingCount);
        return Math.max(1L, total / n);
    }

    /**
     * {@link PlotInstance#getAssemblyStartEpochMs()} stores {@link TimeResource#getNow()} millis. Legacy saves may
     * still hold wall-clock ms (always after sim {@code Now}); those are snapped forward once.
     */
    @Nonnull
    private static Instant resolvePassiveAssemblyStart(
        @Nonnull PlotInstance plot,
        @Nonnull Instant simNow,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town
    ) {
        long raw = plot.getAssemblyStartEpochMs();
        Instant start = raw == 0L ? simNow : Instant.ofEpochMilli(raw);
        if (start.isAfter(simNow)) {
            plot.setAssemblyStartEpochMs(simNow.toEpochMilli());
            tm.updateTown(town);
            return simNow;
        }
        return start;
    }

    /**
     * {@link PlotInstance#getAssemblyNextPassiveDueSimMs()} uses sim time; legacy wall clock values far ahead of
     * {@link TimeResource#getNow()} stall passive ticks until snapped once.
     */
    private static long resolvePassiveNextDue(
        @Nonnull PlotInstance plot,
        @Nonnull Instant simNow,
        long slot,
        @Nonnull Instant assemblyStart,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town
    ) {
        long simNowMs = simNow.toEpochMilli();
        long nextDue = plot.getAssemblyNextPassiveDueSimMs();
        if (nextDue == 0L) {
            nextDue = assemblyStart.toEpochMilli() + slot;
            plot.setAssemblyNextPassiveDueSimMs(nextDue);
            tm.updateTown(town);
            return nextDue;
        }
        long wallNow = System.currentTimeMillis();
        if (nextDue > wallNow + 86_400_000L || nextDue > simNowMs + 3_600_000L) {
            plot.setAssemblyNextPassiveDueSimMs(simNowMs);
            tm.updateTown(town);
            return simNowMs;
        }
        return nextDue;
    }

    /**
     * Cells one passive step may handle. With the core Builder at the site that is his Mastery level, read each step
     * so a level gained during a build counts at once. Townsfolk builders and the building staff place through
     * {@link #advancePlacementAtIndex} directly and are not limited by this.
     */
    static int passiveBlocksPerStep(@Nonnull TownRecord town, boolean builderAtSite, int unattended) {
        return builderAtSite ? BuilderMastery.blocksPerStep(town) : unattended;
    }

    public static void tickPassive(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull ComponentAccessor<EntityStore> entityAccessor
    ) {
        if (!plugin.getConfig().get().isPassivePlotAssemblyEnabled()) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        HashMap<UUID, TownRecord> dirtyTowns = new HashMap<>();
        Instant simNow = entityStore.getResource(TimeResource.getResourceType()).getNow();
        long simNowMs = simNow.toEpochMilli();
        for (PlotAssemblyJob job : AssemblyWorldRegistry.jobs(world)) {
            if (AssemblyWorldRegistry.phase(world, job.plotId()) == PlotAssemblyPhase.CLEARING) {
                TownRecord clearingTown = resolveAssemblyTown(tm, world, job.plotId());
                if (clearingTown == null) {
                    AssemblyWorldRegistry.remove(world, job.plotId());
                    continue;
                }
                PlotInstance clearingPlot = clearingTown.findPlotById(job.plotId());
                if (clearingPlot == null || clearingPlot.getState() != PlotInstanceState.ASSEMBLING) {
                    AssemblyWorldRegistry.remove(world, job.plotId());
                    continue;
                }
                if (clearingPlot.isCrewOnly()) {
                    continue;
                }
                PlotAssemblyClearingRuntime clearingRt = AssemblyWorldRegistry.clearingRuntime(world, job.plotId());
                if (clearingRt != null) {
                    clearingRt.pruneStaleIfDue(world, job);
                }
                if (clearingRt != null && !clearingRt.isEmpty()) {
                    int boost = AssemblyPassiveBoostRegistry.boostFor(world, job.plotId());
                    boolean builderAtSite = boost > 1;
                    long slot = Math.max(1L, job.slotWallMs() / boost);
                    int maxBlocks = passiveBlocksPerStep(clearingTown, builderAtSite, PASSIVE_CLEARING_BLOCKS_PER_WORLD_TICK_PER_JOB);
                    int builderCleared = 0;
                    Instant assemblyStart = resolvePassiveAssemblyStart(clearingPlot, simNow, tm, clearingTown);
                    long nextDue = resolvePassiveNextDue(clearingPlot, simNow, slot, assemblyStart, tm, clearingTown);
                    if (simNowMs >= nextDue) {
                        AssemblySectionMapper clearingMapper = clearingSectionMapper(job, clearingPlot);
                        maybeAdvanceClearingSection(
                            tm, clearingTown, clearingPlot, job, clearingRt, world, clearingMapper, dirtyTowns
                        );
                        PlotAssemblyClearingFrontierRuntime clearingFrontierRt =
                            AssemblyWorldRegistry.clearingFrontierRuntime(world, job.plotId());
                        if (clearingFrontierRt == null) {
                            int activeSection = clearingPlot.getAssemblyActiveSectionIndex();
                            clearingFrontierRt =
                                PlotAssemblyClearingFrontierRuntime.rebuild(
                                    world, job, clearingRt, clearingMapper, activeSection
                                );
                            AssemblyWorldRegistry.updateClearingFrontierRuntime(
                                world, job.plotId(), clearingFrontierRt
                            );
                        }
                        int burst = 0;
                        int clearingAttempts = 0;
                        int maxClearingAttempts = Math.max(maxBlocks * 32, 32);
                        while (burst < maxBlocks
                            && clearingFrontierRt != null
                            && !clearingFrontierRt.isEmpty()
                            && clearingAttempts < maxClearingAttempts) {
                            clearingAttempts++;
                            Vector3i cell = clearingFrontierRt.firstWorldCell();
                            if (cell == null) {
                                break;
                            }
                            if (!isChunkLoadedForWorldCell(world, cell.x, cell.z)) {
                                break;
                            }
                            ClearingAdvanceOutcome outcome =
                                advanceClearingAtCell(
                                    world,
                                    plugin,
                                    entityAccessor,
                                    entityStore,
                                    clearingTown,
                                    clearingPlot,
                                    job,
                                    cell,
                                    null,
                                    clearingFrontierRt
                                );
                            if (!outcome.progressed()) {
                                continue;
                            }
                            clearingPlot.setAssemblyNextPassiveDueSimMs(simNowMs + slot);
                            markAssemblyTownDirty(dirtyTowns, clearingTown);
                            burst++;
                            if (outcome.brokeBlock()) {
                                builderCleared++;
                            }
                            maybeAdvanceClearingSection(
                                tm, clearingTown, clearingPlot, job, clearingRt, world, clearingMapper, dirtyTowns
                            );
                            if (clearingRt.isEmpty()) {
                                break;
                            }
                        }
                        if (builderAtSite) {
                            BuilderMastery.earn(clearingTown, builderCleared);
                        }
                    }
                }
                maybeBeginPlacingAfterClear(world, plugin, entityStore, clearingTown, clearingPlot, job);
                continue;
            }
            TownRecord town = resolveAssemblyTown(tm, world, job.plotId());
            if (town == null) {
                AssemblyWorldRegistry.remove(world, job.plotId());
                continue;
            }
            PlotInstance plot = town.findPlotById(job.plotId());
            if (plot == null || plot.getState() != PlotInstanceState.ASSEMBLING) {
                AssemblyWorldRegistry.remove(world, job.plotId());
                continue;
            }
            if (plot.isCrewOnly()) {
                // Passive assembly never advances an outpost repair: its posted crew does.
                continue;
            }
            List<PendingBlock> pending = job.pendingBlocks();
            int placedCount = plot.getAssemblyPlacedBlockCount();
            if (placedCount >= pending.size()) {
                scheduleCompleteAssembly(world, plugin, town, plot, job);
                continue;
            }
            Instant assemblyStart = resolvePassiveAssemblyStart(plot, simNow, tm, town);
            int boost = AssemblyPassiveBoostRegistry.boostFor(world, job.plotId());
            boolean builderAtSite = boost > 1;
            long slot = Math.max(1L, job.slotWallMs() / boost);
            int maxBlocks = passiveBlocksPerStep(town, builderAtSite, PASSIVE_BLOCKS_PER_WORLD_TICK_PER_JOB);
            long nextDue = resolvePassiveNextDue(plot, simNow, slot, assemblyStart, tm, town);
            if (simNowMs < nextDue) {
                continue;
            }
            int builderPlaced = 0;
            int burst = 0;
            int placementAttempts = 0;
            int maxPlacementAttempts = Math.max(maxBlocks * 32, 32);
            // Pieces with someone standing in them: left for a later step, and not counted against this one.
            IntOpenHashSet waitingForBodies = null;
            ArrayList<SiteBodies.Body> inTheWay = null;
            List<SiteBodies.Body> bodies = null;
            while (burst < maxBlocks
                && placedCount < pending.size()
                && placementAttempts < maxPlacementAttempts) {
                placementAttempts++;
                PlotAssemblyFrontierRuntime rt = frontierRuntimeOrRebuild(world, job, plot, pending);
                int pick = rt.smallestPlacementIndex(waitingForBodies);
                if (pick < 0 && waitingForBodies != null) {
                    // Someone stands in every piece this step could still place.
                    break;
                }
                if (pick < 0) {
                    rt.rebuildFrontierFromPlot(pending, plot);
                    pick = rt.smallestPlacementIndex();
                    if (pick < 0) {
                        LOGGER.atWarning().log(
                            "Assembly frontier empty but plot %s incomplete (%d/%d); finalizing",
                            job.plotId(),
                            placedCount,
                            pending.size()
                        );
                        scheduleCompleteAssembly(world, plugin, town, plot, job);
                        break;
                    }
                }
                if (!isChunkLoadedForBlock(world, job.anchor(), pending.get(pick))) {
                    break;
                }
                if (bodies == null) {
                    bodies = bodiesNearSite(entityAccessor, job, rt);
                }
                PlacementAdvanceOutcome outcome =
                    advancePlacementAtIndex(
                        world, plugin, entityStore, town, plot, job, pick, false, null, true, false, bodies
                    );
                if (outcome.bodyInTheWay()) {
                    if (waitingForBodies == null) {
                        waitingForBodies = new IntOpenHashSet();
                        inTheWay = new ArrayList<>();
                    }
                    waitingForBodies.add(pick);
                    if (outcome.blocker() != null && !inTheWay.contains(outcome.blocker())) {
                        inTheWay.add(outcome.blocker());
                    }
                    // Not an attempt: the step still owes its full count of other pieces.
                    placementAttempts--;
                    continue;
                }
                if (!outcome.progressed()) {
                    continue;
                }
                plot.setAssemblyNextPassiveDueSimMs(simNowMs + slot);
                markAssemblyTownDirty(dirtyTowns, town);
                burst++;
                if (outcome.wroteBlock()) {
                    builderPlaced++;
                }
                placedCount = plot.getAssemblyPlacedBlockCount();
            }
            if (builderAtSite) {
                BuilderMastery.earn(town, builderPlaced);
            }
            if (burst > 0 || inTheWay == null) {
                SiteRefuge.notWaiting(job.plotId());
            } else if (SiteRefuge.waitedOut(job.plotId(), System.currentTimeMillis())) {
                // The site has been able to place nothing else for a while. Villagers are moved; a player's cell waits.
                for (int b = 0; b < inTheWay.size(); b++) {
                    SiteRefuge.moveOut(world, entityAccessor, inTheWay.get(b), null, "standing in the last pieces of a building site");
                }
            }
        }
        flushDirtyAssemblyTowns(tm, dirtyTowns);
        maybeRehydrateAssemblingPlots(world, plugin, entityStore, tm);
    }

    private static void maybeRehydrateAssemblingPlots(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownManager tm
    ) {
        if (!anyAssemblingPlotMissingJob(world, plugin)) {
            return;
        }
        long now = System.currentTimeMillis();
        String worldName = world.getName();
        Long last = LAST_REHYDRATE_SCAN_MS.get(worldName);
        if (last != null && now - last < REHYDRATE_SCAN_INTERVAL_MS) {
            return;
        }
        LAST_REHYDRATE_SCAN_MS.put(worldName, now);
        for (TownRecord town : tm.allTownsAndPublicWorks()) {
            for (PlotInstance plot : town.getPlotInstances()) {
                if (plot.getState() == PlotInstanceState.ASSEMBLING
                    && AssemblyWorldRegistry.get(world, plot.getPlotId()) == null) {
                    rehydratePlotIfNeeded(world, plugin, town, plot, entityStore);
                }
            }
        }
    }

    /**
     * @param staffActor when non-null, permission is checked against this player for the plot's town.
     * @return whether the assembly queue advanced and whether world state was written.
     */
    @Nonnull
    public static PlacementAdvanceOutcome advancePlacementAtIndex(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job,
        int placementIndex,
        boolean fromStaff,
        @Nullable UUID staffActor,
        boolean deferCompletionWhenFullyPlaced,
        boolean persistProgress
    ) {
        return advancePlacementAtIndex(
            world, plugin, entityStore, town, plot, job, placementIndex, fromStaff, staffActor,
            deferCompletionWhenFullyPlaced, persistProgress, null
        );
    }

    /**
     * Every way a piece of a site is placed one at a time comes through here: the site's own steps (with or without the
     * Builder), a townsfolk builder's piece and the building staff. A piece that would put a solid block where a player
     * or one of this mod's villagers stands is not placed: the call answers
     * {@link PlacementAdvanceOutcome#waitingFor} and the piece stays on the frontier.
     *
     * @param bodies who is near the site right now, from {@link SiteBodies#near}, when the caller places several pieces
     *     in one go; null to look around this one piece
     */
    @Nonnull
    public static PlacementAdvanceOutcome advancePlacementAtIndex(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job,
        int placementIndex,
        boolean fromStaff,
        @Nullable UUID staffActor,
        boolean deferCompletionWhenFullyPlaced,
        boolean persistProgress,
        @Nullable List<SiteBodies.Body> bodies
    ) {
        if (plot.getState() != PlotInstanceState.ASSEMBLING) {
            return PlacementAdvanceOutcome.noProgress();
        }
        if (plot.isCrewOnly() && !CREW_CALL.get()) {
            // The Building Staff, a yard builder or any other caller: only the outpost's crew places these.
            return PlacementAdvanceOutcome.noProgress();
        }
        if (AssemblyWorldRegistry.phase(world, job.plotId()) != PlotAssemblyPhase.PLACING) {
            return PlacementAdvanceOutcome.noProgress();
        }
        if (fromStaff && staffActor != null && !town.playerCanManageConstructions(staffActor)) {
            return PlacementAdvanceOutcome.noProgress();
        }
        List<PendingBlock> pending = job.pendingBlocks();
        if (placementIndex < 0 || placementIndex >= pending.size()) {
            return PlacementAdvanceOutcome.noProgress();
        }
        IntOpenHashSet placedSet = new IntOpenHashSet();
        plot.fillAssemblyPlacedSet(placedSet, pending.size());
        if (placedSet.contains(placementIndex)) {
            return PlacementAdvanceOutcome.noProgress();
        }
        PlotAssemblyFrontierRuntime rt = frontierRuntimeOrRebuild(world, job, plot, pending);
        if (!rt.frontierContains(placementIndex)) {
            return PlacementAdvanceOutcome.noProgress();
        }
        if (!isChunkLoadedForBlock(world, job.anchor(), pending.get(placementIndex))) {
            return PlacementAdvanceOutcome.noProgress();
        }
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        PendingBlock pb = pending.get(placementIndex);
        boolean wroteBlock =
            !ConstructionPasteOps.isAssemblyPlacementNoOp(world, job.anchor(), pb, blockTypeMap);
        if (wroteBlock) {
            SiteBodies.Body blocker = bodyInTheWay(entityStore, job, pb, blockTypeMap, bodies);
            if (blocker != null) {
                SiteRefuge.countDeferred();
                return PlacementAdvanceOutcome.waitingFor(blocker);
            }
            if (!ConstructionPasteOps.placeOne(world, job.anchor(), pb, true, job.preserveWater(), blockTypeMap)) {
                return PlacementAdvanceOutcome.noProgress();
            }
        }
        plot.addAssemblyPlacedIndex(placementIndex);
        rt.onBlockPlaced(placementIndex, pending, plot);
        AssemblySectionMapper sm = rt.getSectionMapper();
        if (sm != null && plot.getAssemblyPlacedBlockCount() < pending.size()) {
            TownManager tmAdv = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            if (maybeAdvanceAssemblySection(tmAdv, town, plot, pending, sm, persistProgress)) {
                rt.rebuildFrontierFromPlot(pending, plot);
            }
        }
        if (fromStaff && staffActor != null && wroteBlock) {
            PlotAssemblyPreviewSystem.markStaffAssemblyBlockPlaced(staffActor);
        }
        if (persistProgress) {
            AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
        }
        boolean fullyIndexed = plot.getAssemblyPlacedBlockCount() >= pending.size();
        boolean frontierExhausted = !fullyIndexed && rt.smallestPlacementIndex() < 0;
        if (frontierExhausted) {
            rt.rebuildFrontierFromPlot(pending, plot);
            frontierExhausted = rt.smallestPlacementIndex() < 0;
        }
        if (fullyIndexed || frontierExhausted) {
            if (deferCompletionWhenFullyPlaced) {
                scheduleCompleteAssembly(world, plugin, town, plot, job);
            } else {
                completeAssembly(world, plugin, entityStore, town, plot, job);
            }
            return wroteBlock ? PlacementAdvanceOutcome.committed() : PlacementAdvanceOutcome.skipped();
        }
        return wroteBlock ? PlacementAdvanceOutcome.committed() : PlacementAdvanceOutcome.skipped();
    }

    /**
     * The player or villager standing where this piece would put a solid block, or null when the space is free. Read at
     * the moment of placing, from each entity's own bounding box, so it is right however long ago the piece was chosen.
     */
    @Nullable
    private static SiteBodies.Body bodyInTheWay(
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PendingBlock pb,
        @Nonnull BlockTypeAssetMap<String, BlockType> blockTypeMap,
        @Nullable List<SiteBodies.Body> bodies
    ) {
        Box box = SiteBodies.pieceBox(pb, blockTypeMap);
        if (box == null) {
            return null;
        }
        int x = job.anchor().x + pb.x();
        int y = job.anchor().y + pb.y();
        int z = job.anchor().z + pb.z();
        List<SiteBodies.Body> near = bodies;
        if (near == null) {
            double reach = Math.max(box.width(), Math.max(box.height(), box.depth())) + 3.0;
            near = SiteBodies.near(entityStore, x + 0.5, y + 0.5, z + 0.5, reach);
        }
        return SiteBodies.blocker(near, x, y, z, box);
    }

    /** Players and villagers anywhere near a site, for one step that may place several pieces. */
    @Nonnull
    static List<SiteBodies.Body> bodiesNearSite(
        @Nonnull ComponentAccessor<EntityStore> accessor,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotAssemblyFrontierRuntime rt
    ) {
        double hx = (rt.maxPrefabX() - rt.minPrefabX() + 1) / 2.0;
        double hy = (rt.maxPrefabY() - rt.minPrefabY() + 1) / 2.0;
        double hz = (rt.maxPrefabZ() - rt.minPrefabZ() + 1) / 2.0;
        return SiteBodies.near(
            accessor,
            job.anchor().x + rt.minPrefabX() + hx,
            job.anchor().y + rt.minPrefabY() + hy,
            job.anchor().z + rt.minPrefabZ() + hz,
            Math.sqrt(hx * hx + hy * hy + hz * hz) + 4.0
        );
    }

    /**
     * {@link ConstructionPasteOps#finishFluidsAndEntities} spawns prefab entities via {@link Store#addEntity}, which
     * cannot run while the entity store is mid-tick (e.g. interaction systems). Defer to the next world task.
     *
     * <p>Resolves the job by plot id at run time so a rehydrated/replaced job still completes when the frontier is
     * fully placed (reference equality on the scheduled job instance is not required).
     */
    private static void scheduleCompleteAssembly(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        UUID plotId = plot.getPlotId();
        if (!AssemblyWorldRegistry.markCompletionScheduled(world, plotId)) {
            return;
        }
        world.execute(() -> runCompletionTask(world, plugin, town, plot, job));
    }

    private static void runCompletionTask(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        UUID plotId = plot.getPlotId();
        if (plot.getState() != PlotInstanceState.ASSEMBLING) {
            AssemblyWorldRegistry.clearCompletionScheduled(world, plotId);
            return;
        }
        if (world.getEntityStore() == null) {
            AssemblyWorldRegistry.clearCompletionScheduled(world, plotId);
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        PlotAssemblyJob toComplete = AssemblyWorldRegistry.get(world, plotId);
        if (toComplete == null) {
            toComplete = job;
        }
        if (toComplete == null) {
            AssemblyWorldRegistry.clearCompletionScheduled(world, plotId);
            return;
        }
        final PlotAssemblyJob completionJob = toComplete;
        boolean finished = advanceCompletionStep(world, plugin, store, town, plot, completionJob);
        if (finished) {
            AssemblyWorldRegistry.clearCompletionScheduled(world, plotId);
            return;
        }
        world.execute(() -> runCompletionTask(world, plugin, town, plot, completionJob));
    }

    /**
     * Runs one batched completion step. @return {@code true} when assembly bookkeeping is finished.
     */
    private static boolean advanceCompletionStep(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        UUID plotId = plot.getPlotId();
        if (plot.getState() != PlotInstanceState.ASSEMBLING) {
            releaseCompletionProgress(world, plotId);
            return true;
        }
        AssemblyCompletionProgress progress = AssemblyWorldRegistry.completionProgress(world, plotId);
        if (progress == null) {
            ensureCompletionKeepCells(world, plot);
            IPrefabBuffer completionBuffer = acquireCompletionPrefabBuffer(plugin, job);
            boolean borrowed = completionBuffer != job.buffer();
            progress = new AssemblyCompletionProgress(completionBuffer, borrowed);
            AssemblyWorldRegistry.setCompletionProgress(world, plotId, progress);
        }
        try {
            switch (progress.phase) {
                case SOLIDS -> {
                    if (progress.solidCells == null) {
                        ConstructionPrefabSequence seq =
                            DecorationBuild.sequenceFor(progress.completionBuffer, job.yaw(), plot);
                        progress.solidCells = withoutKeptCells(
                            plotId, job.anchor(), ConstructionPasteOps.withoutPureAirCells(seq.pendingBlocks()));
                    }
                    // The finishing pass writes whatever stands there. Villagers are sent out of its way first.
                    SiteRefuge.clearTheWay(
                        world, entityStore, job.anchor(), progress.solidCells, progress.index,
                        progress.index + COMPLETION_SOLIDS_BATCH, null, FINISHING
                    );
                    progress.index =
                        ConstructionPasteOps.forcePasteSolidsBatch(
                            world,
                            job.anchor(),
                            job.preserveWater(),
                            progress.completionBuffer,
                            progress.solidCells,
                            progress.index,
                            COMPLETION_SOLIDS_BATCH
                        );
                    if (progress.index >= progress.solidCells.size()) {
                        progress.phase = AssemblyCompletionProgress.Phase.INTERACTIVE;
                        progress.index = 0;
                    }
                    return false;
                }
                case INTERACTIVE -> {
                    if (progress.interactiveCells == null) {
                        ConstructionPrefabSequence seq =
                            DecorationBuild.sequenceFor(progress.completionBuffer, job.yaw(), plot);
                        progress.interactiveCells = withoutKeptCells(
                            plotId, job.anchor(), ConstructionPasteOps.withoutPureAirCells(seq.pendingBlocks()));
                    }
                    SiteRefuge.clearTheWay(
                        world, entityStore, job.anchor(), progress.interactiveCells, progress.index,
                        progress.index + COMPLETION_INTERACTIVE_BATCH, null, FINISHING
                    );
                    progress.index =
                        ConstructionPasteOps.placeInteractiveCellsBatch(
                            world,
                            job.anchor(),
                            progress.interactiveCells,
                            progress.index,
                            COMPLETION_INTERACTIVE_BATCH
                        );
                    if (progress.index >= progress.interactiveCells.size()) {
                        progress.phase = AssemblyCompletionProgress.Phase.FLUIDS;
                        progress.index = 0;
                    }
                    return false;
                }
                case FLUIDS -> {
                    ConstructionPasteOps.applyCompletionFluids(
                        world,
                        job.anchor(),
                        job.prefabRotation(),
                        job.preserveWater(),
                        progress.completionBuffer
                    );
                    progress.phase = AssemblyCompletionProgress.Phase.ENTITIES;
                    progress.index = 0;
                    return false;
                }
                case ENTITIES -> {
                    progress.index =
                        ConstructionPasteOps.spawnPrefabEntitiesBatch(
                            world,
                            job.anchor(),
                            job.prefabRotation(),
                            job.prefabId(),
                            job.prefabEntitiesInOrder(),
                            progress.index,
                            COMPLETION_ENTITIES_BATCH,
                            entityStore
                        );
                    if (progress.index >= job.prefabEntitiesInOrder().size()) {
                        progress.phase = AssemblyCompletionProgress.Phase.BOOKKEEPING;
                    }
                    return false;
                }
                case BOOKKEEPING -> {
                    finishAssemblyBookkeeping(world, plugin, entityStore, town, plot, job);
                    releaseCompletionProgress(world, plotId);
                    return true;
                }
                default -> {
                    releaseCompletionProgress(world, plotId);
                    return true;
                }
            }
        } catch (RuntimeException e) {
            LOGGER.atSevere().withCause(e).log(
                "Assembly completion step failed for plot %s at phase %s; applying bookkeeping anyway",
                plotId,
                progress.phase
            );
            finishAssemblyBookkeeping(world, plugin, entityStore, town, plot, job);
            releaseCompletionProgress(world, plotId);
            return true;
        }
    }

    private static void releaseCompletionProgress(@Nonnull World world, @Nonnull UUID plotId) {
        AssemblyCompletionProgress progress = AssemblyWorldRegistry.completionProgress(world, plotId);
        if (progress != null && progress.borrowedCompletionBuffer) {
            AssemblyWorldRegistry.releasePrefabBufferQuietly(progress.completionBuffer);
        }
        AssemblyWorldRegistry.setCompletionProgress(world, plotId, null);
    }

    public static void completeAssembly(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        while (!advanceCompletionStep(world, plugin, entityStore, town, plot, job)) {
            // Run all completion steps synchronously when placement defers completion on the same thread.
        }
    }

    /**
     * One-shot force paste for creative/debug instant finish ({@link #instantCompleteJob}). Mirrors
     * {@link com.hexvane.aetherhaven.prefab.ConstructionAnimator} final pass without tick-spread batching.
     */
    private static void completeAssemblyInstant(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        ensureCompletionKeepCells(world, plot);
        if (plot.isBuildAsDecoration() || COMPLETION_KEEP.containsKey(plot.getPlotId())) {
            // The force paste below rereads the whole prefab: it would put the working blocks back, and it would
            // write over cells this plot must keep (an outpost's raised standard). The stepped pass leaves both out.
            completeAssembly(world, plugin, entityStore, town, plot, job);
            return;
        }
        UUID plotId = plot.getPlotId();
        IPrefabBuffer buffer = acquireCompletionPrefabBuffer(plugin, job);
        try {
            SiteRefuge.clearTheWay(world, entityStore, job.anchor(), job.pendingBlocks(), 0, job.pendingBlocks().size(), null, FINISHING);
            ConstructionPasteOps.forcePasteAllSolids(
                world,
                job.anchor(),
                job.yaw(),
                job.preserveWater(),
                buffer
            );
            ConstructionPasteOps.placeInteractiveBlockEntitiesFromPrefab(
                world,
                job.anchor(),
                job.yaw(),
                buffer
            );
            ConstructionPasteOps.finishFluidsAndEntities(
                world,
                job.anchor(),
                job.prefabRotation(),
                job.prefabId(),
                job.preserveWater(),
                buffer,
                job.prefabEntitiesInOrder(),
                entityStore
            );
            finishAssemblyBookkeeping(world, plugin, entityStore, town, plot, job);
        } catch (RuntimeException e) {
            LOGGER.atSevere().withCause(e).log("Instant assembly completion failed for plot %s", plotId);
            finishAssemblyBookkeeping(world, plugin, entityStore, town, plot, job);
        }
    }

    private static void finishAssemblyBookkeeping(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        UUID plotId = plot.getPlotId();
        try {
            PrefabPasteEvent end = new PrefabPasteEvent(job.prefabId(), false);
            entityStore.invoke(end);
        } catch (RuntimeException e) {
            LOGGER.atWarning().withCause(e).log("PrefabPasteEvent end failed for plot %s", plotId);
        }
        AssemblyWorldRegistry.remove(world, plotId);
        UUID finisher = plot.getAssemblyOwnerUuid() != null ? plot.getAssemblyOwnerUuid() : town.getOwnerUuid();
        UUID notifyUuid =
            finisher != null && town.playerCanManageConstructions(finisher) ? finisher : town.getOwnerUuid();
        try {
            // An outpost repair announces itself to the whole town when its crew is done.
            if (notifyUuid != null && !plot.isCrewOnly()) {
                AssemblyCompletionEffects.tryNotifyFinisher(world, plugin, entityStore, notifyUuid, plot);
            }
        } catch (RuntimeException e) {
            LOGGER.atWarning().withCause(e).log("Assembly completion notify failed for plot %s", plotId);
        }
        if (finisher != null) {
            ConstructionCompleter.finishBuild(world, plugin, finisher, plotId, job.anchor(), job.yaw());
        } else {
            LOGGER.atWarning().log("Assembly complete with no finisher or town owner for plot %s", plotId);
        }
        // The repair places a missing records shelf or storage, which a decoration left out on purpose.
        if (!plot.isBuildAsDecoration()) {
            verifyPlotBlockLinksAfterComplete(world, plugin, town, plot, job);
        }
        AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
    }

    /**
     * When the growth frontier is empty but the plot is still ASSEMBLING, run the same finalize path as
     * {@code /ah plots finishassembly} (deferred via {@link #scheduleCompleteAssembly}).
     */
    public static void tryFinalizeWhenFrontierExhausted(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        if (plot.getState() != PlotInstanceState.ASSEMBLING || (plot.isCrewOnly() && !CREW_CALL.get())) {
            return;
        }
        if (AssemblyWorldRegistry.phase(world, job.plotId()) != PlotAssemblyPhase.PLACING) {
            return;
        }
        List<PendingBlock> pending = job.pendingBlocks();
        PlotAssemblyFrontierRuntime rt = frontierRuntimeOrRebuild(world, job, plot, pending);
        if (rt.smallestPlacementIndex() >= 0) {
            return;
        }
        rt.rebuildFrontierFromPlot(pending, plot);
        if (rt.smallestPlacementIndex() >= 0) {
            return;
        }
        scheduleCompleteAssembly(world, plugin, town, plot, job);
    }

    private static void verifyPlotBlockLinksAfterComplete(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null) {
            return;
        }
        PlotBlockStamper.PlotBlockRepairResult repair =
            PlotBlockStamper.verifyAndRepairPlot(world, town, plot, def, job.anchor(), job.yaw());
        if (repair.getRelinked() > 0) {
            LOGGER.atInfo().log(
                "Post-assembly link repair for plot %s: relinked=%d",
                plot.getPlotId(),
                repair.getRelinked()
            );
            AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
        }
    }

    private static boolean bruteForcePlaceRemaining(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        List<PendingBlock> pending = job.pendingBlocks();
        IntOpenHashSet placedSet = new IntOpenHashSet();
        plot.fillAssemblyPlacedSet(placedSet, pending.size());
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        boolean any = false;
        if (world.getEntityStore() != null) {
            SiteRefuge.clearTheWay(world, world.getEntityStore().getStore(), job.anchor(), pending, 0, pending.size(), null, FINISHING);
        }
        for (int i = 0; i < pending.size(); i++) {
            if (placedSet.contains(i)) {
                continue;
            }
            if (!isChunkLoadedForBlock(world, job.anchor(), pending.get(i))) {
                return false;
            }
            if (!ConstructionPasteOps.placeOne(world, job.anchor(), pending.get(i), true, job.preserveWater(), blockTypeMap)) {
                continue;
            }
            plot.addAssemblyPlacedIndex(i);
            any = true;
        }
        if (any) {
            AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
        }
        return plot.getAssemblyPlacedBlockCount() >= pending.size();
    }

    /**
     * Returns a live prefab accessor for the completion pass. The job's buffer may already be released when several
     * assembling plots share a prefab path and an earlier completion or preview released the cached accessor.
     */
    @Nonnull
    private static IPrefabBuffer acquireCompletionPrefabBuffer(@Nonnull AetherhavenPlugin plugin, @Nonnull PlotAssemblyJob job) {
        ConstructionDefinition def = plugin.getConstructionCatalog().get(job.constructionId());
        if (def != null) {
            Path prefabPath = PrefabResolveUtil.resolvePrefabPath(def.getPrefabPath());
            if (prefabPath != null) {
                return PrefabBufferUtil.getCached(prefabPath);
            }
        }
        return job.buffer();
    }

    @Nonnull
    private static PlotAssemblyFrontierRuntime frontierRuntimeOrRebuild(
        @Nonnull World world,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotInstance plot,
        @Nonnull List<PendingBlock> pending
    ) {
        PlotAssemblyFrontierRuntime rt = AssemblyWorldRegistry.frontierRuntime(world, job.plotId());
        if (rt == null) {
            rt =
                PlotAssemblyFrontierRuntime.create(
                    pending,
                    plot,
                    sectionMapperFor(plot, pending)
                );
            AssemblyWorldRegistry.transitionToPlacing(world, job.plotId(), rt);
        }
        return rt;
    }

    private static int assemblySectionChunkSizeBlocks() {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin != null && plugin.getConfig() != null && plugin.getConfig().get() != null) {
            return plugin.getConfig().get().getAssemblySectionChunkSizeBlocks();
        }
        return 15;
    }

    @Nullable
    private static AssemblySectionMapper sectionMapperFor(
        @Nonnull PlotInstance plot,
        @Nonnull List<PendingBlock> pending
    ) {
        int[] d = new int[3];
        plot.resolveAssemblySectionDivisions(d);
        if (d[0] <= 1 && d[1] <= 1 && d[2] <= 1) {
            return AssemblySectionMapper.tryCreateAuto(pending, assemblySectionChunkSizeBlocks());
        }
        return AssemblySectionMapper.create(pending, d[0], d[1], d[2]);
    }

    private static boolean maybeAdvanceAssemblySection(
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull List<PendingBlock> pending,
        @Nonnull AssemblySectionMapper mapper,
        boolean persistProgress
    ) {
        int active = plot.getAssemblyActiveSectionIndex();
        if (!mapper.isSectionComplete(pending, plot, active)) {
            return false;
        }
        int vol = mapper.sectionCount();
        int next = active + 1;
        while (next < vol && !mapper.sectionHasAnyCell(pending, next)) {
            next++;
        }
        if (next >= vol) {
            return false;
        }
        plot.setAssemblyActiveSectionIndex(next);
        if (persistProgress) {
            tm.updateTown(town);
        } else {
            tm.markDirty(town);
        }
        return true;
    }

    @Nullable
    private static AssemblySectionMapper clearingSectionMapper(@Nonnull PlotAssemblyJob job, @Nonnull PlotInstance plot) {
        return sectionMapperFor(plot, job.pendingBlocks());
    }

    private static boolean clearingSectionHasAnyObstructedCell(
        @Nonnull AssemblySectionMapper mapper,
        @Nonnull Vector3i anchor,
        @Nonnull ArrayList<Vector3i> obstructedWorldCells,
        int flatSection
    ) {
        for (int i = 0; i < obstructedWorldCells.size(); i++) {
            Vector3i c = obstructedWorldCells.get(i);
            if (mapper.isWorldCellInSection(anchor, c.x, c.y, c.z, flatSection)) {
                return true;
            }
        }
        return false;
    }

    private static void maybeAdvanceClearingSection(
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotAssemblyClearingRuntime clearingRt,
        @Nonnull World world,
        @Nullable AssemblySectionMapper mapper,
        @Nonnull Map<UUID, TownRecord> dirtyTowns
    ) {
        if (mapper == null) {
            return;
        }
        ArrayList<Vector3i> obstructed = new ArrayList<>();
        clearingRt.appendObstructedCells(obstructed);
        int active = plot.getAssemblyActiveSectionIndex();
        if (clearingSectionHasAnyObstructedCell(mapper, job.anchor(), obstructed, active)) {
            return;
        }
        int vol = mapper.sectionCount();
        int next = active + 1;
        while (next < vol) {
            clearingRt.scanSectionFootprintMerge(world, job, mapper, next);
            AssemblyObstructionUtil.clearSoftSkippedBlocksInFootprint(world, job, mapper, next);
            obstructed.clear();
            clearingRt.appendObstructedCells(obstructed);
            if (clearingSectionHasAnyObstructedCell(mapper, job.anchor(), obstructed, next)) {
                plot.setAssemblyActiveSectionIndex(next);
                markAssemblyTownDirty(dirtyTowns, town);
                PlotAssemblyClearingFrontierRuntime rebuilt =
                    PlotAssemblyClearingFrontierRuntime.rebuild(world, job, clearingRt, mapper, next);
                AssemblyWorldRegistry.updateClearingFrontierRuntime(world, job.plotId(), rebuilt);
                return;
            }
            next++;
        }
    }

    /** Appends world-space clearing frontier cells for the active section (for previews / ray tests). */
    public static void appendClearingFrontierWorldCells(
        @Nonnull World world,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotInstance plot,
        @Nonnull List<Vector3i> out
    ) {
        PlotAssemblyClearingRuntime clearingRt = AssemblyWorldRegistry.clearingRuntime(world, job.plotId());
        if (clearingRt == null || clearingRt.isEmpty()) {
            return;
        }
        PlotAssemblyClearingFrontierRuntime clearingFrontierRt =
            AssemblyWorldRegistry.clearingFrontierRuntime(world, job.plotId());
        if (clearingFrontierRt != null && !clearingFrontierRt.isEmpty()) {
            clearingFrontierRt.appendFrontierWorldCells(out);
            return;
        }
        AssemblySectionMapper mapper = clearingSectionMapper(job, plot);
        int activeSection = plot.getAssemblyActiveSectionIndex();
        clearingFrontierRt =
            PlotAssemblyClearingFrontierRuntime.rebuild(
                world, job, clearingRt, mapper, activeSection
            );
        AssemblyWorldRegistry.updateClearingFrontierRuntime(world, job.plotId(), clearingFrontierRt);
        clearingFrontierRt.appendFrontierWorldCells(out);
    }

    private static boolean resolveClearingFrontierCell(
        @Nonnull World world,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotInstance plot,
        @Nonnull Vector3i cellWorld
    ) {
        PlotAssemblyClearingRuntime clearingRt = AssemblyWorldRegistry.clearingRuntime(world, job.plotId());
        if (clearingRt == null || !clearingRt.containsWorldCell(cellWorld.x, cellWorld.y, cellWorld.z)) {
            return false;
        }
        PlotAssemblyClearingFrontierRuntime clearingFrontierRt =
            AssemblyWorldRegistry.clearingFrontierRuntime(world, job.plotId());
        if (clearingFrontierRt != null) {
            return clearingFrontierRt.containsWorldCell(cellWorld.x, cellWorld.y, cellWorld.z);
        }
        ArrayList<Vector3i> frontierScratch = new ArrayList<>();
        appendClearingFrontierWorldCells(world, job, plot, frontierScratch);
        for (int i = 0; i < frontierScratch.size(); i++) {
            Vector3i c = frontierScratch.get(i);
            if (c.x == cellWorld.x && c.y == cellWorld.y && c.z == cellWorld.z) {
                return true;
            }
        }
        return false;
    }

    private static boolean isChunkLoadedForBlock(@Nonnull World world, @Nonnull Vector3i origin, @Nonnull PendingBlock pb) {
        int bx = origin.x + pb.x();
        int bz = origin.z + pb.z();
        return isChunkLoadedForWorldCell(world, bx, bz);
    }

    private static boolean isChunkLoadedForWorldCell(@Nonnull World world, int wx, int wz) {
        return ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(wx, wz)) != null;
    }

    /** Appends world-space integer cells for every frontier placement (for previews / ray tests). */
    public static void appendFrontierWorldCells(
        @Nonnull World world,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotInstance plot,
        @Nonnull List<Vector3i> out
    ) {
        List<PendingBlock> pending = job.pendingBlocks();
        PlotAssemblyFrontierRuntime rt = AssemblyWorldRegistry.frontierRuntime(world, job.plotId());
        if (rt != null) {
            rt.appendFrontierWorldCells(job.anchor(), pending, out);
            return;
        }
        IntOpenHashSet placedSet = new IntOpenHashSet();
        plot.fillAssemblyPlacedSet(placedSet, pending.size());
        AssemblySectionMapper mapper = sectionMapperFor(plot, pending);
        IntArrayList frontier =
            mapper != null
                ? PlotAssemblyFrontier.frontierIndicesForActiveSection(
                    pending,
                    placedSet,
                    plot.getAssemblyActiveSectionIndex(),
                    mapper
                )
                : PlotAssemblyFrontier.frontierIndices(pending, placedSet);
        for (int k = 0; k < frontier.size(); k++) {
            PendingBlock pb = pending.get(frontier.getInt(k));
            out.add(new Vector3i(job.anchor().x + pb.x(), job.anchor().y + pb.y(), job.anchor().z + pb.z()));
        }
    }

    /**
     * @return pending sequence index if {@code cellWorld} matches a frontier cell for this plot, else {@code -1}.
     */
    public static int resolveFrontierPlacementIndex(
        @Nonnull World world,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotInstance plot,
        @Nonnull Vector3i cellWorld
    ) {
        List<PendingBlock> pending = job.pendingBlocks();
        PlotAssemblyFrontierRuntime rt = AssemblyWorldRegistry.frontierRuntime(world, job.plotId());
        if (rt != null) {
            return rt.resolveFrontierPlacementIndex(job.anchor(), pending, cellWorld);
        }
        IntOpenHashSet placedSet = new IntOpenHashSet();
        plot.fillAssemblyPlacedSet(placedSet, pending.size());
        AssemblySectionMapper mapper = sectionMapperFor(plot, pending);
        IntArrayList frontier =
            mapper != null
                ? PlotAssemblyFrontier.frontierIndicesForActiveSection(
                    pending,
                    placedSet,
                    plot.getAssemblyActiveSectionIndex(),
                    mapper
                )
                : PlotAssemblyFrontier.frontierIndices(pending, placedSet);
        for (int k = 0; k < frontier.size(); k++) {
            int pi = frontier.getInt(k);
            PendingBlock pb = pending.get(pi);
            int bx = job.anchor().x + pb.x();
            int by = job.anchor().y + pb.y();
            int bz = job.anchor().z + pb.z();
            if (bx == cellWorld.x && by == cellWorld.y && bz == cellWorld.z) {
                return pi;
            }
        }
        return -1;
    }

    /**
     * Frontier indices whose world block lies within Chebyshev {@code radius} of {@code centerWorld}, ordered by
     * distance from the center ascending then by prefab sequence index (deterministic batch for the staff brush).
     */
    @Nonnull
    public static IntArrayList frontierPlacementIndicesNearChebyshev(
        @Nonnull World world,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotInstance plot,
        @Nonnull Vector3i centerWorld,
        int radius
    ) {
        List<PendingBlock> pending = job.pendingBlocks();
        PlotAssemblyFrontierRuntime rt = frontierRuntimeOrRebuild(world, job, plot, pending);
        IntArrayList matches = new IntArrayList();
        int cx = centerWorld.x;
        int cy = centerWorld.y;
        int cz = centerWorld.z;
        Vector3i anchor = job.anchor();
        IntIterator fit = rt.frontierIterator();
        while (fit.hasNext()) {
            int pi = fit.nextInt();
            PendingBlock pb = pending.get(pi);
            int bx = anchor.x + pb.x();
            int by = anchor.y + pb.y();
            int bz = anchor.z + pb.z();
            int dx = Math.abs(bx - cx);
            int dy = Math.abs(by - cy);
            int dz = Math.abs(bz - cz);
            if (Math.max(Math.max(dx, dy), dz) <= radius) {
                matches.add(pi);
            }
        }
        if (matches.size() <= 1) {
            return matches;
        }
        for (int i = 0; i + 1 < matches.size(); i++) {
            int best = i;
            for (int j = i + 1; j < matches.size(); j++) {
                int idxBest = matches.getInt(best);
                int idxJ = matches.getInt(j);
                int dBest = chebyshevDistTo(anchor, pending.get(idxBest), cx, cy, cz);
                int dJ = chebyshevDistTo(anchor, pending.get(idxJ), cx, cy, cz);
                if (dJ < dBest || (dJ == dBest && idxJ < idxBest)) {
                    best = j;
                }
            }
            if (best != i) {
                int tmp = matches.getInt(i);
                matches.set(i, matches.getInt(best));
                matches.set(best, tmp);
            }
        }
        return matches;
    }

    private static int chebyshevDistTo(
        @Nonnull Vector3i anchor,
        @Nonnull PendingBlock pb,
        int cx,
        int cy,
        int cz
    ) {
        int bx = anchor.x + pb.x();
        int by = anchor.y + pb.y();
        int bz = anchor.z + pb.z();
        return Math.max(Math.max(Math.abs(bx - cx), Math.abs(by - cy)), Math.abs(bz - cz));
    }

    @Nullable
    public static PlotAssemblyJob findJobContainingPreview(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Vector3i cellWorld
    ) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (PlotAssemblyJob job : AssemblyWorldRegistry.jobs(world)) {
            TownRecord town = resolveAssemblyTown(tm, world, job.plotId());
            if (town == null) {
                continue;
            }
            PlotInstance plot = town.findPlotById(job.plotId());
            if (plot == null || plot.getState() != PlotInstanceState.ASSEMBLING) {
                continue;
            }
            if (AssemblyWorldRegistry.phase(world, job.plotId()) == PlotAssemblyPhase.CLEARING) {
                if (resolveClearingFrontierCell(world, job, plot, cellWorld)) {
                    return job;
                }
                continue;
            }
            if (resolveFrontierPlacementIndex(world, job, plot, cellWorld) >= 0) {
                return job;
            }
        }
        return null;
    }

    @Nullable
    public static PlotAssemblyJob findClearingJobForObstructedCell(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Vector3i cellWorld
    ) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (PlotAssemblyJob job : AssemblyWorldRegistry.jobs(world)) {
            if (AssemblyWorldRegistry.phase(world, job.plotId()) != PlotAssemblyPhase.CLEARING) {
                continue;
            }
            TownRecord town = resolveAssemblyTown(tm, world, job.plotId());
            if (town == null) {
                continue;
            }
            PlotInstance plot = town.findPlotById(job.plotId());
            if (plot == null || plot.getState() != PlotInstanceState.ASSEMBLING) {
                continue;
            }
            if (resolveClearingFrontierCell(world, job, plot, cellWorld)) {
                return job;
            }
        }
        return null;
    }

    /**
     * @return whether the clearing queue advanced and whether a solid block was broken.
     */
    @Nonnull
    public static ClearingAdvanceOutcome advanceClearingAtCell(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ComponentAccessor<EntityStore> entityAccessor,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job,
        @Nonnull Vector3i cellWorld,
        @Nullable UUID staffActor
    ) {
        return advanceClearingAtCell(
            world,
            plugin,
            entityAccessor,
            entityStore,
            town,
            plot,
            job,
            cellWorld,
            staffActor,
            AssemblyWorldRegistry.clearingFrontierRuntime(world, job.plotId())
        );
    }

    @Nonnull
    public static ClearingAdvanceOutcome advanceClearingAtCell(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ComponentAccessor<EntityStore> entityAccessor,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job,
        @Nonnull Vector3i cellWorld,
        @Nullable UUID staffActor,
        @Nullable PlotAssemblyClearingFrontierRuntime clearingFrontierRt
    ) {
        if (plot.getState() != PlotInstanceState.ASSEMBLING || plot.isCrewOnly()) {
            return ClearingAdvanceOutcome.noProgress();
        }
        if (AssemblyWorldRegistry.phase(world, job.plotId()) != PlotAssemblyPhase.CLEARING) {
            return ClearingAdvanceOutcome.noProgress();
        }
        if (staffActor != null && !town.playerCanManageConstructions(staffActor)) {
            return ClearingAdvanceOutcome.noProgress();
        }
        if (!resolveClearingFrontierCell(world, job, plot, cellWorld)) {
            return ClearingAdvanceOutcome.noProgress();
        }
        PlotAssemblyClearingRuntime clearingRt = AssemblyWorldRegistry.clearingRuntime(world, job.plotId());
        if (clearingRt == null || !clearingRt.containsWorldCell(cellWorld.x, cellWorld.y, cellWorld.z)) {
            maybeBeginPlacingAfterClear(world, plugin, entityStore, town, plot, job);
            return ClearingAdvanceOutcome.noProgress();
        }
        if (!AssemblyObstructionUtil.isObstructedFootprintCell(world, job, cellWorld)) {
            noteClearingCellCleared(
                world, job, plot, clearingRt, clearingFrontierRt, cellWorld
            );
            maybeBeginPlacingAfterClear(world, plugin, entityStore, town, plot, job);
            return ClearingAdvanceOutcome.skipped();
        }
        if (!AssemblyStaffClearBreak.breakWithLoot(world, cellWorld, entityAccessor)) {
            if (!AssemblyObstructionUtil.isObstructedFootprintCell(world, job, cellWorld)) {
                noteClearingCellCleared(
                    world, job, plot, clearingRt, clearingFrontierRt, cellWorld
                );
                maybeBeginPlacingAfterClear(world, plugin, entityStore, town, plot, job);
                return ClearingAdvanceOutcome.skipped();
            }
            return ClearingAdvanceOutcome.noProgress();
        }
        noteClearingCellCleared(
            world, job, plot, clearingRt, clearingFrontierRt, cellWorld
        );
        if (staffActor != null) {
            PlotAssemblyPreviewSystem.markStaffAssemblyBlockPlaced(staffActor);
        }
        HashMap<UUID, TownRecord> dirtyTowns = new HashMap<>();
        AssemblySectionMapper clearingMapper = clearingSectionMapper(job, plot);
        if (clearingMapper != null) {
            TownManager tmAdv = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            maybeAdvanceClearingSection(tmAdv, town, plot, job, clearingRt, world, clearingMapper, dirtyTowns);
            flushDirtyAssemblyTowns(tmAdv, dirtyTowns);
        }
        maybeBeginPlacingAfterClear(world, plugin, entityStore, town, plot, job);
        return ClearingAdvanceOutcome.blockBroken();
    }

    private static void noteClearingCellCleared(
        @Nonnull World world,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyClearingRuntime clearingRt,
        @Nullable PlotAssemblyClearingFrontierRuntime clearingFrontierRt,
        @Nonnull Vector3i cellWorld
    ) {
        clearingRt.removeCell(cellWorld.x, cellWorld.y, cellWorld.z);
        if (clearingFrontierRt != null) {
            AssemblySectionMapper clearingMapper = clearingSectionMapper(job, plot);
            int activeSection = plot.getAssemblyActiveSectionIndex();
            clearingFrontierRt.onCellCleared(
                world,
                job,
                clearingRt,
                cellWorld.x,
                cellWorld.y,
                cellWorld.z,
                clearingMapper,
                activeSection
            );
        }
    }

    /**
     * Clearing frontier world cells within Chebyshev {@code radius} of {@code centerWorld}, nearest first.
     */
    @Nonnull
    public static ArrayList<Vector3i> obstructionCellsNearChebyshev(
        @Nonnull World world,
        @Nonnull PlotAssemblyJob job,
        @Nonnull PlotInstance plot,
        @Nonnull Vector3i centerWorld,
        int radius
    ) {
        ArrayList<Vector3i> matches = new ArrayList<>();
        if (AssemblyWorldRegistry.phase(world, job.plotId()) != PlotAssemblyPhase.CLEARING) {
            return matches;
        }
        PlotAssemblyClearingRuntime clearingRt = AssemblyWorldRegistry.clearingRuntime(world, job.plotId());
        if (clearingRt == null) {
            return matches;
        }
        ArrayList<Vector3i> frontier = new ArrayList<>();
        appendClearingFrontierWorldCells(world, job, plot, frontier);
        if (frontier.isEmpty()) {
            return matches;
        }
        int cx = centerWorld.x;
        int cy = centerWorld.y;
        int cz = centerWorld.z;
        for (int i = 0; i < frontier.size(); i++) {
            Vector3i cell = frontier.get(i);
            int dx = Math.abs(cell.x - cx);
            int dy = Math.abs(cell.y - cy);
            int dz = Math.abs(cell.z - cz);
            if (Math.max(Math.max(dx, dy), dz) <= radius) {
                matches.add(cell);
            }
        }
        if (matches.size() <= 1) {
            return matches;
        }
        matches.sort(
            (a, b) -> {
                int da = chebyshevDistWorld(a, cx, cy, cz);
                int db = chebyshevDistWorld(b, cx, cy, cz);
                if (da != db) {
                    return Integer.compare(da, db);
                }
                if (a.y != b.y) {
                    return Integer.compare(a.y, b.y);
                }
                if (a.x != b.x) {
                    return Integer.compare(a.x, b.x);
                }
                return Integer.compare(a.z, b.z);
            }
        );
        return matches;
    }

    private static int chebyshevDistWorld(@Nonnull Vector3i cell, int cx, int cy, int cz) {
        return Math.max(
            Math.max(Math.abs(cell.x - cx), Math.abs(cell.y - cy)),
            Math.abs(cell.z - cz)
        );
    }

    public static final class InstantCompleteTownResult {
        private int finished;
        private int failed;
        private int stillAssembling;
        private int linksRepaired;

        public int getFinished() {
            return finished;
        }

        public int getFailed() {
            return failed;
        }

        public int getStillAssembling() {
            return stillAssembling;
        }

        public int getLinksRepaired() {
            return linksRepaired;
        }
    }

    /**
     * Creative/debug: force-paste the prefab and finalize the plot on the same thread (no deferred task).
     * Caller must be on the world thread.
     *
     * @return true when the plot left {@link PlotInstanceState#ASSEMBLING}, false on unloaded chunks or bad state.
     */
    public static boolean instantCompleteJob(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town,
        @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job
    ) {
        if (plot.getState() != PlotInstanceState.ASSEMBLING) {
            return false;
        }
        PlotAssemblyJob registered = AssemblyWorldRegistry.get(world, plot.getPlotId());
        if (registered != job) {
            return false;
        }
        if (!PlotFootprintChunkUtil.isPlotFullyLoaded(world, plot)) {
            return false;
        }
        UUID plotId = plot.getPlotId();
        AssemblyWorldRegistry.clearCompletionScheduled(world, plotId);
        releaseCompletionProgress(world, plotId);
        if (AssemblyWorldRegistry.phase(world, job.plotId()) == PlotAssemblyPhase.CLEARING) {
            BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
            ConstructionPasteOps.prepAssemblySite(
                world,
                job.anchor(),
                job.footprintCells(),
                true,
                job.preserveWater(),
                job.prefabRotation(),
                job.buffer(),
                blockTypeMap
            );
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            beginPlacingPhase(world, plugin, entityStore, tm, town, plot, job);
        }
        completeAssemblyInstant(world, plugin, entityStore, town, plot, job);
        // A finished decoration or wall piece is simply gone from the town, with its old state still on it.
        return plot.getState() != PlotInstanceState.ASSEMBLING || town.findPlotById(plotId) == null;
    }

    /**
     * Completes every in-world assembly job owned by {@code town} (same thread as {@link #instantCompleteJob}).
     *
     * @return how many jobs reached completion.
     */
    public static int instantCompleteAllAssemblingJobsForTown(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town
    ) {
        return instantCompleteAllAssemblingJobsForTownDetailed(world, plugin, entityStore, town).getFinished();
    }

    @Nonnull
    public static InstantCompleteTownResult instantCompleteAllAssemblingJobsForTownDetailed(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> entityStore,
        @Nonnull TownRecord town
    ) {
        InstantCompleteTownResult result = new InstantCompleteTownResult();
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot.getState() != PlotInstanceState.ASSEMBLING) {
                continue;
            }
            if (!PlotFootprintChunkUtil.isPlotFullyLoaded(world, plot)) {
                LOGGER.atInfo().log(
                    "instantComplete skipped plot %s: footprint chunks unloaded",
                    plot.getPlotId()
                );
                result.failed++;
                continue;
            }
            PlotAssemblyJob job = ensureAssemblyJob(world, plugin, town, plot, entityStore);
            if (job == null) {
                result.failed++;
                continue;
            }
            if (instantCompleteJob(world, plugin, entityStore, town, plot, job)) {
                result.finished++;
            } else {
                result.failed++;
            }
        }
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot.getState() == PlotInstanceState.ASSEMBLING) {
                result.stillAssembling++;
            }
        }
        return result;
    }
}
