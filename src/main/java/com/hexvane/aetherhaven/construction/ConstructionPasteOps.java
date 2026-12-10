package com.hexvane.aetherhaven.construction;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;

import com.hexvane.aetherhaven.entity.BlockEntityScaleMigration;
import com.hexvane.aetherhaven.entity.EntityRotationUtil;
import com.hexvane.aetherhaven.blockpalette.BlockPaletteRemapper;
import com.hexvane.aetherhaven.construction.assembly.AssemblyObstructionUtil;
import com.hexvane.aetherhaven.festival.CustomFestivalPaths;
import com.hexvane.aetherhaven.festival.FestivalPrefabSize;
import com.hexvane.aetherhaven.placement.PrefabFootprintClearUtil;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorSpotViz;
import com.hexvane.aetherhaven.prefab.EditorMarkerBlocks;
import com.hexvane.aetherhaven.prefab.PrefabSupportUtil;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import org.joml.Vector3d;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.FromPrefab;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.event.PrefabPlaceEntityEvent;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferCall;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Shared prefab paste steps used by {@link com.hexvane.aetherhaven.prefab.ConstructionAnimator} and passive assembly.
 * Keeps ordering, RNG seed, and block settings aligned with the original animator.
 */
public final class ConstructionPasteOps {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /**
     * {@code placeBlock} settings for chests/benches at build completion: bit 2 skips automatic block-entity
     * attachment; we attach explicitly on a ticking chunk (same as {@link com.hexvane.aetherhaven.placement.PlotPlacementCommit}).
     */
    private static final int INTERACTIVE_BLOCK_PLACE_SETTINGS = 10;

    /** Emptying one cell of a block several cells big without breaking the rest: no state, no filler break. */
    private static final int FILLER_REWRITE_CLEAR_SETTINGS = 2 | 16;

    /**
     * {@link com.hypixel.hytale.server.core.universe.world.accessor.BlockAccessor#placeBlock} settings for prefab
     * construction ({@link com.hypixel.hytale.server.core.util.PrefabUtil} uses {@code 0} for force paste).
     * Must stay {@code 0}: {@code placeBlock} maps bit 2 to {@code setBlock} flag 256 ({@code updateBlockArea}), which
     * marks blocks ticking during incremental assembly and breaks furniture that needs support below. Use
     * {@code placeBlock} (not raw {@code setBlock} with bit 2 set) so benches, chests, and other
     * {@link BlockType#getBlockEntity()} blocks still get working components/interactions.
     */
    public static final int SET_BLOCK_SETTINGS_PLACE = 0;
    /** Air clears: keep {@code 8|2} tuning from earlier construction fixes. */
    public static final int SET_BLOCK_SETTINGS_CLEAR = 10;

    /**
     * Each {@link IPrefabBuffer#forEach} pass that reads chance blocks must use the same RNG sequence from the
     * start of the iteration (see {@link com.hypixel.hytale.server.core.prefab.selection.buffer.impl.PrefabBuffer}).
     */
    public static final long PREFAB_BUFFER_ITERATION_SEED = 0L;

    private ConstructionPasteOps() {}

    public record PendingBlock(
        int x,
        int y,
        int z,
        int blockId,
        @Nullable Holder<ChunkStore> holder,
        int supportValue,
        int blockRotation,
        int filler,
        int fluidId,
        int fluidLevel
    ) {}

    @Nonnull
    public static ConstructionPrefabSequence buildSequence(@Nonnull IPrefabBuffer bufferAccess, @Nonnull Rotation yaw) {
        return buildSequence(bufferAccess, yaw, null);
    }

    @Nonnull
    public static ConstructionPrefabSequence buildSequence(
        @Nonnull IPrefabBuffer bufferAccess,
        @Nonnull Rotation yaw,
        @Nullable Map<String, String> blockPaletteSelections
    ) {
        Random bufferIterationRandom = new Random(PREFAB_BUFFER_ITERATION_SEED);
        PrefabRotation prefabRotation = PrefabRotation.fromRotation(yaw);
        PrefabBufferCall call = new PrefabBufferCall(bufferIterationRandom, prefabRotation);
        List<PendingBlock> pending = new ArrayList<>();
        List<Holder<EntityStore>> prefabEntitiesInOrder = new ArrayList<>();
        bufferAccess.forEach(
            IPrefabBuffer.iterateAllColumns(),
            (x, y, z, blockId, holder, supportValue, blockRotation, filler, t, fluidId, fluidLevel) -> {
                blockId = EditorMarkerBlocks.normalizePrefabBlockId(blockId);
                blockId = BlockPaletteRemapper.remapBlockId(blockId, blockPaletteSelections);
                if (blockId == 0 && filler == 0) {
                    pending.add(new PendingBlock(x, y, z, 0, null, 0, 0, 0, fluidId, fluidLevel));
                    return;
                }
                pending.add(new PendingBlock(x, y, z, blockId, holder, supportValue, blockRotation, filler, fluidId, fluidLevel));
            },
            (x, z, entityWrappers, tt) -> {
                if (entityWrappers == null || entityWrappers.length == 0) {
                    return;
                }
                for (Holder<EntityStore> h : entityWrappers) {
                    if (h != null && !PlotCreatorSpotViz.isSpotViz(h)) {
                        prefabEntitiesInOrder.add(h.clone());
                    }
                }
            },
            null,
            call
        );
        Comparator<PendingBlock> byColumn =
            Comparator.comparingInt(PendingBlock::y).thenComparingInt(PendingBlock::x).thenComparingInt(PendingBlock::z);
        pending.sort(byColumn);
        return new ConstructionPrefabSequence(pending, prefabEntitiesInOrder, prefabRotation);
    }

    /**
     * Festival prefabs omit Empty air. Assembly clearing still needs every cell of the reserved box from the paved
     * floor up, so trees, grass, and other terrain in the gaps are removed before paste. The layers under the floor
     * ({@link FestivalPrefabSize#FLOOR_LOCAL_Y}) are not added: the everyday square lists nothing there, so the ground
     * it sits on never has to be dug out. A festival's foundation is laid there later by the swap, not by the builder.
     */
    @Nonnull
    public static List<PendingBlock> withReservedFestivalAirCells(
        @Nonnull List<PendingBlock> cells,
        @Nonnull PrefabRotation rotation,
        @Nullable ConstructionDefinition def
    ) {
        if (!FestivalPrefabSize.usesReservedFootprint(def)) {
            return cells;
        }
        return withReservedFestivalAirCells(cells, rotation, CustomFestivalPaths.BASE_PREFAB_PATH);
    }

    @Nonnull
    public static List<PendingBlock> withReservedFestivalAirCells(
        @Nonnull List<PendingBlock> cells,
        @Nonnull PrefabRotation rotation,
        @Nullable String prefabPathKey
    ) {
        if (!FestivalPrefabSize.usesReservedFootprint(prefabPathKey)) {
            return cells;
        }
        int reserved =
            FestivalPrefabSize.WIDTH_X
                * (FestivalPrefabSize.LOCAL_MAX_Y - FestivalPrefabSize.FLOOR_LOCAL_Y + 1)
                * FestivalPrefabSize.DEPTH_Z;
        LongOpenHashSet seen = new LongOpenHashSet(Math.max(cells.size(), reserved));
        for (int i = 0; i < cells.size(); i++) {
            PendingBlock pb = cells.get(i);
            seen.add(packLocalCell(pb.x(), pb.y(), pb.z()));
        }
        List<PendingBlock> out = new ArrayList<>(Math.max(cells.size(), reserved));
        out.addAll(cells);
        for (int x = FestivalPrefabSize.LOCAL_MIN_X; x <= FestivalPrefabSize.LOCAL_MAX_X; x++) {
            // From the floor up only: cells under the floor that the prefab does not list stay as the world has them.
            for (int y = FestivalPrefabSize.FLOOR_LOCAL_Y; y <= FestivalPrefabSize.LOCAL_MAX_Y; y++) {
                for (int z = FestivalPrefabSize.LOCAL_MIN_Z; z <= FestivalPrefabSize.LOCAL_MAX_Z; z++) {
                    Vector3i corner = new Vector3i(x, y, z);
                    rotation.rotate(corner);
                    if (!seen.add(packLocalCell(corner.x, corner.y, corner.z))) {
                        continue;
                    }
                    out.add(new PendingBlock(corner.x, corner.y, corner.z, 0, null, 0, 0, 0, 0, 0));
                }
            }
        }
        out.sort(
            Comparator.comparingInt(PendingBlock::y).thenComparingInt(PendingBlock::x).thenComparingInt(PendingBlock::z)
        );
        return out;
    }

    private static long packLocalCell(int x, int y, int z) {
        final int bias = 1 << 20;
        long px = (long) x + bias;
        long py = (long) y + bias;
        long pz = (long) z + bias;
        return px | (py << 21) | (pz << 42);
    }

    /**
     * Prefab air with no fluid ({@code blockId == 0}, {@code filler == 0}, {@code fluidId == 0}). Assembly and batched
     * placement skip these so players do not spend ticks “building” empty cells; {@link #prepAssemblySite} still walks
     * the full sequence so interiors are carved. Prefab fluids are not applied during prep or incremental placement —
     * only at completion via {@link #finishFluidsAndEntities}.
     */
    public static boolean isPureAirPrefabCell(@Nonnull PendingBlock pb) {
        return pb.blockId == 0 && pb.filler == 0 && pb.fluidId == 0;
    }

    /**
     * Prefab air cells only ({@link #isPureAirPrefabCell}): when {@code preserveWater} is on, existing world water is kept.
     * Editor empty markers still clear water so interiors can be carved out.
     */
    public static boolean isPrefabWaterPreservingCell(@Nonnull PendingBlock pb) {
        return isPureAirPrefabCell(pb);
    }

    public static boolean worldHasFluidAt(
        @Nonnull World world,
        int bx,
        int by,
        int bz
    ) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, bx, by, bz);
        if (section == null) {
            return false;
        }
        FluidSection fluidSection = world.getChunkStore().getStore().getComponent(section, FluidSection.getComponentType());
        return fluidSection != null && fluidSection.getFluidId(bx, by, bz) != 0;
    }

    public static boolean shouldPreserveWorldWaterAtPrefabCell(
        boolean preserveWater,
        @Nonnull PendingBlock pb,
        @Nonnull World world,
        int bx,
        int by,
        int bz
    ) {
        return preserveWater
            && isPrefabWaterPreservingCell(pb)
            && worldHasFluidAt(world, bx, by, bz);
    }

    @Nonnull
    public static List<PendingBlock> withoutPureAirCells(@Nonnull List<PendingBlock> full) {
        return full.stream().filter(pb -> !isPureAirPrefabCell(pb)).collect(Collectors.toUnmodifiableList());
    }

    /**
     * {@code true} when {@link #placeOne} would not change loaded block state (air-on-air, matching block already
     * present, filler segment with no holder). Lets passive assembly and the builder skip empty frontier cells in one
     * burst instead of pacing each no-op slot.
     */
    public static boolean isAssemblyPlacementNoOp(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PendingBlock pb,
        @Nonnull BlockTypeAssetMap<String, BlockType> blockTypeMap
    ) {
        if (isPureAirPrefabCell(pb)) {
            return true;
        }
        if (isInteractiveBlockEntityOrigin(pb, blockTypeMap)) {
            return true;
        }
        if (pb.filler() != 0) {
            return pb.holder() == null;
        }
        int wx = origin.x + pb.x();
        int wy = origin.y + pb.y();
        int wz = origin.z + pb.z();
        if (ChunkSectionBlockUtil.sectionRefAt(world, wx, wy, wz) == null) {
            return false;
        }
        BlockType worldBlock = ChunkSectionBlockUtil.blockType(world, wx, wy, wz);
        if (worldBlock == null) {
            return false;
        }
        if (pb.blockId() == 0) {
            return worldBlock == BlockType.EMPTY;
        }
        BlockType target = blockTypeMap.getAsset(pb.blockId());
        if (target == null) {
            return false;
        }
        if (target == BlockType.EMPTY || target.getMaterial() == BlockMaterial.Empty) {
            return worldBlock == BlockType.EMPTY || AssemblyObstructionUtil.isSoftClearingSkippedBlock(worldBlock);
        }
        String targetId = target.getId();
        String worldId = worldBlock.getId();
        if (targetId == null || !targetId.equals(worldId)) {
            return false;
        }
        if (blockTypeNeedsLiveBlockEntityRef(target)) {
            BlockComponentSection blockComponents =
                ChunkSectionBlockUtil.blockComponentSectionAt(world, wx, wy, wz);
            if (blockComponents == null) {
                return false;
            }
            int index = ChunkUtil.indexBlock(wx, wy, wz);
            if (target.getBench() != null) {
                return ChunkSectionBlockUtil.blockEntityRefAt(world, wx, wy, wz) != null;
            }
            Ref<ChunkStore> blockRef = blockComponents.getBlockReference(index);
            ItemContainerBlock container =
                blockRef != null
                    ? world.getChunkStore().getStore().getComponent(blockRef, ItemContainerBlock.getComponentType())
                    : null;
            return container != null || ChunkSectionBlockUtil.blockEntityRefAt(world, wx, wy, wz) != null;
        }
        // A stair or bed can have the correct block ID while facing the wrong way.
        return ChunkSectionBlockUtil.rotationIndex(world, wx, wy, wz) == pb.blockRotation()
            && ChunkSectionBlockUtil.filler(world, wx, wy, wz) == 0;
    }

    /**
     * Origin voxels for chests, workbenches, aquariums, and other blocks with live block-entity state. These are
     * deferred from {@link #placeOne} / {@link #forcePasteAllSolids} and written once at build completion via
     * {@link #placeInteractiveBlockEntitiesFromPrefab}.
     *
     * <p>Placing them during incremental assembly and again in {@code forcePasteAllSolids} removes the first
     * block entity ({@code RemoveReason.REMOVE}), which drops stored contents (vanilla item containers, modded
     * aquariums, etc.) even though the replacement still has the prefab state.
     */
    public static boolean isInteractiveBlockEntityOrigin(
        @Nonnull PendingBlock pb,
        @Nonnull BlockTypeAssetMap<String, BlockType> blockTypeMap
    ) {
        if (pb.filler() != FillerBlockUtil.NO_FILLER || pb.blockId() == 0) {
            return false;
        }
        BlockType block = blockTypeMap.getAsset(pb.blockId());
        if (block == null) {
            return false;
        }
        if (holderHasSerializedBlockEntityState(pb.holder())) {
            return true;
        }
        return blockTypeNeedsLiveBlockEntityRef(block);
    }

    /**
     * Prefab cell carried a block-entity holder (chest inventory, aquarium contents, placement metadata, …).
     * Always defer so force-paste does not destroy-and-recreate that entity mid-build.
     */
    private static boolean holderHasSerializedBlockEntityState(@Nullable Holder<ChunkStore> holder) {
        return holder != null;
    }

    private static boolean blockTypeNeedsLiveBlockEntityRef(@Nonnull BlockType block) {
        if (block.getBench() != null) {
            return true;
        }
        Holder<ChunkStore> template = block.getBlockEntity();
        // Any block-entity template (not only ItemContainerBlock): aquariums and similar drop on REMOVE.
        if (template != null) {
            return true;
        }
        Map<InteractionType, String> interactions = block.getInteractions();
        if (interactions == null || interactions.isEmpty()) {
            return false;
        }
        String use = interactions.get(InteractionType.Use);
        if (use == null) {
            return false;
        }
        String lower = use.toLowerCase();
        return lower.contains("open_container") || lower.contains("bench");
    }

    /**
     * Places chests, workbenches, and other interactive block entities on ticking chunks with explicit entity
     * attachment. Call once at build completion after {@link #forcePasteAllSolids}.
     */
    public static void placeInteractiveBlockEntitiesFromPrefab(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull Rotation yaw,
        @Nonnull IPrefabBuffer bufferAccess
    ) {
        placeInteractiveBlockEntitiesFromPrefab(world, origin, yaw, bufferAccess, null);
    }

    public static void placeInteractiveBlockEntitiesFromPrefab(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull Rotation yaw,
        @Nonnull IPrefabBuffer bufferAccess,
        @Nullable Map<String, String> blockPaletteSelections
    ) {
        ConstructionPrefabSequence seq = buildSequence(bufferAccess, yaw, blockPaletteSelections);
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        int failed = 0;
        int placed = 0;
        for (PendingBlock pb : withoutPureAirCells(seq.pendingBlocks())) {
            if (!isInteractiveBlockEntityOrigin(pb, blockTypeMap)) {
                continue;
            }
            if (placeInteractiveBlockEntityCell(world, origin, pb, blockTypeMap)) {
                placed++;
            } else {
                failed++;
            }
        }
        if (failed > 0) {
            LOGGER.at(Level.WARNING).log(
                "Interactive block-entity placement at %s: %d ok, %d failed",
                origin,
                placed,
                failed
            );
        }
    }

    /**
     * Places up to {@code maxCells} interactive block entities from {@code cells} starting at {@code startIndex}.
     * Returns the next index ({@code cells.size()} when finished).
     */
    public static int placeInteractiveCellsBatch(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull List<PendingBlock> cells,
        int startIndex,
        int maxCells
    ) {
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        int end = Math.min(cells.size(), startIndex + Math.max(0, maxCells));
        for (int i = startIndex; i < end; i++) {
            PendingBlock pb = cells.get(i);
            if (!isInteractiveBlockEntityOrigin(pb, blockTypeMap)) {
                continue;
            }
            placeInteractiveBlockEntityCell(world, origin, pb, blockTypeMap);
        }
        return end;
    }

    /** Writes prefab fluid cells from {@code bufferAccess} (deferred from incremental assembly). */
    public static void applyCompletionFluids(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PrefabRotation prefabRotation,
        boolean preserveWater,
        @Nonnull IPrefabBuffer bufferAccess
    ) {
        PrefabBufferCall secondPassCall = new PrefabBufferCall(new Random(PREFAB_BUFFER_ITERATION_SEED), prefabRotation);
        bufferAccess.forEach(
            IPrefabBuffer.iterateAllColumns(),
            (x, y, z, blockId, holder, supportValue, blockRotation, filler, t, fluidId, fluidLevel) -> {
                int bx = origin.x + x;
                int by = origin.y + y;
                int bz = origin.z + z;
                if (fluidId == 0) {
                    PendingBlock pb =
                        new PendingBlock(x, y, z, blockId, holder, supportValue, blockRotation, filler, fluidId, fluidLevel);
                    if (shouldPreserveWorldWaterAtPrefabCell(preserveWater, pb, world, bx, by, bz)) {
                        return;
                    }
                }
                applyPrefabFluidForCell(world, bx, by, bz, fluidId, fluidLevel);
            },
            null,
            null,
            secondPassCall
        );
    }

    /**
     * Spawns up to {@code maxEntities} prefab entities from {@code prefabEntitiesInOrder} starting at {@code startIndex}.
     * Returns the next index ({@code prefabEntitiesInOrder.size()} when finished).
     */
    public static int spawnPrefabEntitiesBatch(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PrefabRotation prefabRotation,
        int prefabId,
        @Nonnull List<Holder<EntityStore>> prefabEntitiesInOrder,
        int startIndex,
        int maxEntities,
        @Nonnull ComponentAccessor<EntityStore> entityAccessor
    ) {
        int end = Math.min(prefabEntitiesInOrder.size(), startIndex + Math.max(0, maxEntities));
        for (int i = startIndex; i < end; i++) {
            Holder<EntityStore> source = prefabEntitiesInOrder.get(i);
            try {
                spawnPrefabEntityLikePaste(world, origin, prefabRotation, prefabId, entityAccessor, source);
            } catch (RuntimeException e) {
                HytaleLogger.forEnclosingClass()
                    .atWarning()
                    .withCause(e)
                    .log("Failed to spawn prefab entity %d for prefabId %s", i, prefabId);
            }
        }
        return end;
    }

    /**
     * Force-pastes one prefab cell at {@code origin + pb} when restoring missing important blocks on a completed plot.
     */
    public static boolean restoreSinglePrefabCell(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PendingBlock pb
    ) {
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        if (isInteractiveBlockEntityOrigin(pb, blockTypeMap)) {
            return placeInteractiveBlockEntityCell(world, origin, pb, blockTypeMap);
        }
        return placeOne(world, origin, pb, true, false, blockTypeMap);
    }

    private static boolean placeInteractiveBlockEntityCell(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PendingBlock pb,
        @Nonnull BlockTypeAssetMap<String, BlockType> blockTypeMap
    ) {
        int bx = origin.x + pb.x();
        int by = origin.y + pb.y();
        int bz = origin.z + pb.z();
        BlockType block = blockTypeMap.getAsset(pb.blockId());
        if (block == null) {
            return false;
        }
        WorldChunk chunk = resolveTickingChunk(world, bx, bz);
        if (chunk == null || ChunkSectionBlockUtil.columnRef(world, chunk) == null) {
            LOGGER.at(Level.WARNING).log(
                "Interactive block placement: ticking chunk unavailable at %d,%d,%d (%s)",
                bx,
                by,
                bz,
                block.getId()
            );
            return false;
        }
        String blockKey = block.getId();
        BlockType worldBlock = ChunkSectionBlockUtil.blockType(world, bx, by, bz);
        boolean needsVoxel =
            worldBlock == null
                || worldBlock == BlockType.EMPTY
                || worldBlock.getId() == null
                || !blockKey.equals(worldBlock.getId());
        if (needsVoxel) {
            RotationTuple rot = RotationTuple.get(pb.blockRotation());
            if (!tryPlaceBlockAt(world, bx, by, bz, block, rot.index(), INTERACTIVE_BLOCK_PLACE_SETTINGS)) {
                LOGGER.at(Level.WARNING).log(
                    "Interactive block placement: placeBlock failed at %d,%d,%d (%s)",
                    bx,
                    by,
                    bz,
                    blockKey
                );
                return false;
            }
        }
        // The origin is set without its other cells (see INTERACTIVE_BLOCK_PLACE_SETTINGS), and the prefab's own
        // entries for those cells are never written as blocks. They are filled here, whether the origin was set just
        // now or stood already, so a bed, a wardrobe or a bench takes up all of its cells.
        ensureFillerCells(world, bx, by, bz, block, RotationTuple.get(pb.blockRotation()).index());
        if (pb.supportValue() != 0 || PrefabSupportUtil.requiresNeighborSupport(block, pb.blockRotation())) {
            Ref<ChunkStore> columnRef = ChunkSectionBlockUtil.columnRef(world, chunk);
            if (columnRef != null) {
                Store<ChunkStore> store = columnRef.getStore();
                Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, bx, by, bz);
                if (section != null) {
                    PrefabSupportUtil.applyEffectiveSupport(
                        store,
                        section,
                        bx,
                        by,
                        bz,
                        pb.supportValue(),
                        block,
                        pb.blockRotation()
                    );
                }
            }
        }
        BlockSection blockSection = ChunkSectionBlockUtil.blockSectionAt(world, bx, by, bz);
        if (blockSection != null) {
            blockSection.setTicking(bx, by, bz, true);
        }
        Ref<ChunkStore> sectionRef = ChunkSectionBlockUtil.sectionRefAt(world, bx, by, bz);
        BlockComponentSection blockComponents = ChunkSectionBlockUtil.blockComponentSectionAt(world, bx, by, bz);
        if (sectionRef == null || blockComponents == null) {
            return false;
        }
        Holder<ChunkStore> entityHolder = null;
        if (pb.holder() != null) {
            entityHolder = pb.holder().clone();
        } else if (block.getBlockEntity() != null) {
            entityHolder = block.getBlockEntity().clone();
        }
        if (entityHolder == null) {
            Ref<ChunkStore> existing = ChunkSectionBlockUtil.blockEntityRefAt(world, bx, by, bz);
            return existing != null && existing.isValid();
        }
        com.hypixel.hytale.server.core.modules.block.BlockEntity.setBlockEntity(
            world.getChunkStore().getStore(),
            sectionRef,
            blockComponents,
            bx,
            by,
            bz,
            block,
            pb.blockRotation(),
            entityHolder
        );
        Ref<ChunkStore> attached = ChunkSectionBlockUtil.blockEntityRefAt(world, bx, by, bz);
        if (attached == null || !attached.isValid()) {
            LOGGER.at(Level.WARNING).log(
                "Interactive block placement: block entity missing after attach at %d,%d,%d (%s)",
                bx,
                by,
                bz,
                blockKey
            );
            return false;
        }
        return true;
    }

    @Nullable
    private static WorldChunk resolveTickingChunk(@Nonnull World world, int bx, int bz) {
        WorldChunk chunk = ChunkSectionBlockUtil.resolveTickingChunk(world, bx, bz);
        if (chunk == null) {
            LOGGER.at(Level.WARNING).log(
                "Failed to load ticking chunk %d for interactive block",
                ChunkUtil.indexChunkFromBlock(bx, bz)
            );
        }
        return chunk;
    }

    /**
     * Before assembly: clear the entire prefab footprint to air (including {@code filler != 0} furniture / multi-block
     * cells) so existing terrain does not float inside the volume until those indices reach the placement frontier.
     * Does not place final prefab solids, fluids, or entities — prefab fluids are written at completion via
     * {@link #finishFluidsAndEntities}.
     */
    /**
     * Clears world fluids in footprint cells whose prefab has no fluid, so interiors are not left flooded after the
     * manual clearing phase. Prefab fluids themselves are applied later in {@link #finishFluidsAndEntities}.
     */
    public static void clearNonPrefabFluidsInFootprint(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull List<PendingBlock> footprint,
        boolean preserveWater,
        @Nonnull BlockTypeAssetMap<String, BlockType> blockTypeMap
    ) {
        for (PendingBlock pb : footprint) {
            if (pb.fluidId() != 0) {
                continue;
            }
            int bx = origin.x + pb.x();
            int by = origin.y + pb.y();
            int bz = origin.z + pb.z();
            if (shouldPreserveWorldWaterAtPrefabCell(preserveWater, pb, world, bx, by, bz)) {
                continue;
            }
            applyPrefabFluidForCell(world, bx, by, bz, 0, 0);
        }
    }

    /**
     * Clears world fluids in every prefab-listed cell, including cells that define prefab fluids (lava, water).
     * Used for sparse teardown (e.g. moving a building) where the old site is not rewritten. Still honors
     * {@link #shouldPreserveWorldWaterAtPrefabCell} for {@code preserveWater} buildings.
     */
    public static void clearAllFluidsInPrefabFootprint(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull List<PendingBlock> footprint,
        boolean preserveWater
    ) {
        for (PendingBlock pb : footprint) {
            int bx = origin.x + pb.x();
            int by = origin.y + pb.y();
            int bz = origin.z + pb.z();
            if (shouldPreserveWorldWaterAtPrefabCell(preserveWater, pb, world, bx, by, bz)) {
                continue;
            }
            applyPrefabFluidForCell(world, bx, by, bz, 0, 0);
        }
    }

    public static void prepAssemblySite(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull List<PendingBlock> pending,
        boolean force,
        boolean preserveWater,
        @Nonnull PrefabRotation prefabRotation,
        @Nonnull IPrefabBuffer bufferAccess,
        @Nonnull BlockTypeAssetMap<String, BlockType> blockTypeMap
    ) {
        for (PendingBlock pb : pending) {
            int bx = origin.x + pb.x;
            int by = origin.y + pb.y;
            int bz = origin.z + pb.z;
            WorldChunk chunk = ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(bx, bz));
            if (chunk == null || ChunkSectionBlockUtil.columnRef(world, chunk) == null) {
                continue;
            }
            if (pb.blockId == 0) {
                if (shouldPreserveWorldWaterAtPrefabCell(preserveWater, pb, world, bx, by, bz)) {
                    continue;
                }
                if (force) {
                    ChunkSectionBlockUtil.setBlockEmpty(world, bx, by, bz, SET_BLOCK_SETTINGS_CLEAR);
                } else {
                    ChunkSectionBlockUtil.breakBlock(world, bx, by, bz, SET_BLOCK_SETTINGS_CLEAR);
                }
            } else {
                ChunkSectionBlockUtil.setBlockEmpty(world, bx, by, bz, SET_BLOCK_SETTINGS_CLEAR);
            }
        }
    }

    /**
     * @return false if the target chunk column is not available (e.g. unloaded mid tick); caller should retry later.
     */
    public static boolean placeOne(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PendingBlock pb,
        boolean force,
        boolean preserveWater,
        @Nonnull BlockTypeAssetMap<String, BlockType> blockTypeMap
    ) {
        int bx = origin.x + pb.x;
        int by = origin.y + pb.y;
        int bz = origin.z + pb.z;
        WorldChunk chunk = ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(bx, bz));
        if (chunk == null || ChunkSectionBlockUtil.columnRef(world, chunk) == null) {
            return false;
        }
        BlockType block = blockTypeMap.getAsset(pb.blockId);
        if (block == null) {
            return false;
        }
        if (pb.filler == FillerBlockUtil.NO_FILLER && pb.blockId != 0 && isInteractiveBlockEntityOrigin(pb, blockTypeMap)) {
            return true;
        }
        String blockKey = block.getId();
        // Multi-block companions: never write a second origin voxel (that floats a duplicate wardrobe/chest).
        if (pb.filler != FillerBlockUtil.NO_FILLER) {
            if (pb.holder != null) {
                setBlockEntityHolder(world, bx, by, bz, block, pb.blockRotation, pb.holder.clone());
            }
            return true;
        }
        if (pb.blockId == 0) {
            if (shouldPreserveWorldWaterAtPrefabCell(preserveWater, pb, world, bx, by, bz)) {
                return true;
            }
            if (force) {
                ChunkSectionBlockUtil.setBlockEmpty(world, bx, by, bz, SET_BLOCK_SETTINGS_CLEAR);
            } else {
                ChunkSectionBlockUtil.breakBlock(world, bx, by, bz, SET_BLOCK_SETTINGS_CLEAR);
            }
            return true;
        }
        if (PrefabFootprintClearUtil.isProductionStorageBlockTypeId(blockKey)) {
            PrefabFootprintClearUtil.forceClearProductionStorageAt(world, bx, by, bz);
        }
        if (force) {
            ChunkSectionBlockUtil.setBlock(
                world,
                bx,
                by,
                bz,
                pb.blockId,
                block,
                pb.blockRotation,
                FillerBlockUtil.NO_FILLER,
                SET_BLOCK_SETTINGS_PLACE
            );
        } else if (!tryPlaceBlockAt(world, bx, by, bz, block, pb.blockRotation, SET_BLOCK_SETTINGS_PLACE)) {
            return false;
        }
        if (PrefabSupportUtil.needsSupportPhysics(block, pb.blockRotation) || pb.supportValue != 0) {
            Store<ChunkStore> store = world.getChunkStore().getStore();
            Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, bx, by, bz);
            if (section != null) {
                if (PrefabSupportUtil.needsSupportPhysics(block, pb.blockRotation)) {
                    PrefabSupportUtil.markDecoForAssemblyPaste(
                        store, section, bx, by, bz, block, pb.blockRotation
                    );
                } else {
                    PrefabSupportUtil.applyEffectiveSupport(
                        store,
                        section,
                        bx,
                        by,
                        bz,
                        pb.supportValue,
                        block,
                        pb.blockRotation
                    );
                }
            }
        }
        if (pb.holder != null) {
            setBlockEntityHolder(world, bx, by, bz, block, pb.blockRotation, pb.holder.clone());
        }
        return true;
    }

    /**
     * Force-writes every non-air prefab solid using {@link ChunkSectionBlockUtil#setBlock}. Rebuilds placement order
     * from {@code buffer} so completion does not depend on the incremental job list.
     * Filler cells only attach holders — never a second origin voxel (avoids floating duplicate furniture).
     */
    public static void forcePasteAllSolids(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull Rotation yaw,
        boolean preserveWater,
        @Nonnull IPrefabBuffer bufferAccess
    ) {
        forcePasteAllSolids(world, origin, yaw, preserveWater, bufferAccess, null);
    }

    public static void forcePasteAllSolids(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull Rotation yaw,
        boolean preserveWater,
        @Nonnull IPrefabBuffer bufferAccess,
        @Nullable Map<String, String> blockPaletteSelections
    ) {
        ConstructionPrefabSequence seq = buildSequence(bufferAccess, yaw, blockPaletteSelections);
        List<PendingBlock> cells = withoutPureAirCells(seq.pendingBlocks());
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        for (int i = 0; i < cells.size(); i++) {
            PendingBlock pb = cells.get(i);
            if (!forceSetSolid(world, origin, pb, preserveWater, blockTypeMap)) {
                forceSetSolid(world, origin, pb, preserveWater, blockTypeMap);
            }
        }
    }

    /**
     * Force-pastes up to {@code maxCells} solids starting at {@code startIndex}. Returns the next index to process
     * ({@code cells.size()} when finished).
     */
    public static int forcePasteSolidsBatch(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        boolean preserveWater,
        @Nonnull IPrefabBuffer bufferAccess,
        @Nonnull List<PendingBlock> cells,
        int startIndex,
        int maxCells
    ) {
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        int end = Math.min(cells.size(), startIndex + Math.max(0, maxCells));
        for (int i = startIndex; i < end; i++) {
            PendingBlock pb = cells.get(i);
            if (!forceSetSolid(world, origin, pb, preserveWater, blockTypeMap)) {
                forceSetSolid(world, origin, pb, preserveWater, blockTypeMap);
            }
        }
        return end;
    }

    private static boolean forceSetSolid(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PendingBlock pb,
        boolean preserveWater,
        @Nonnull BlockTypeAssetMap<String, BlockType> blockTypeMap
    ) {
        int bx = origin.x + pb.x();
        int by = origin.y + pb.y();
        int bz = origin.z + pb.z();
        WorldChunk chunk = ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(bx, bz));
        if (chunk == null || ChunkSectionBlockUtil.columnRef(world, chunk) == null) {
            return false;
        }
        if (pb.blockId() == 0) {
            if (shouldPreserveWorldWaterAtPrefabCell(preserveWater, pb, world, bx, by, bz)) {
                return true;
            }
            ChunkSectionBlockUtil.setBlockEmpty(world, bx, by, bz, SET_BLOCK_SETTINGS_CLEAR);
            return true;
        }
        BlockType block = blockTypeMap.getAsset(pb.blockId());
        if (block == null) {
            return false;
        }
        if (pb.filler() == FillerBlockUtil.NO_FILLER && isInteractiveBlockEntityOrigin(pb, blockTypeMap)) {
            return true;
        }
        if (pb.filler() != FillerBlockUtil.NO_FILLER) {
            if (pb.holder() != null) {
                setBlockEntityHolder(world, bx, by, bz, block, pb.blockRotation(), pb.holder().clone());
            }
            return true;
        }
        String blockKey = block.getId();
        if (PrefabFootprintClearUtil.isProductionStorageBlockTypeId(blockKey)) {
            PrefabFootprintClearUtil.forceClearProductionStorageAt(world, bx, by, bz);
        }
        ChunkSectionBlockUtil.setBlock(
            world,
            bx,
            by,
            bz,
            pb.blockId(),
            block,
            pb.blockRotation(),
            FillerBlockUtil.NO_FILLER,
            SET_BLOCK_SETTINGS_PLACE
        );
        if (pb.supportValue() != 0 || PrefabSupportUtil.requiresNeighborSupport(block, pb.blockRotation())) {
            Ref<ChunkStore> ref = ChunkSectionBlockUtil.columnRef(world, chunk);
            if (ref != null) {
                Store<ChunkStore> store = ref.getStore();
                Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, bx, by, bz);
                if (section != null) {
                    PrefabSupportUtil.applyEffectiveSupport(
                        store,
                        section,
                        bx,
                        by,
                        bz,
                        pb.supportValue(),
                        block,
                        pb.blockRotation()
                    );
                }
            }
        }
        if (pb.holder() != null) {
            setBlockEntityHolder(world, bx, by, bz, block, pb.blockRotation(), pb.holder().clone());
        }
        return true;
    }

    /**
     * Final construction pass: write every prefab fluid cell, then spawn prefab entities. Fluids are deferred here
     * (not written during {@link #placeOne} / {@link #forcePasteAllSolids}) so they appear when the build completes.
     */
    public static void finishFluidsAndEntities(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PrefabRotation prefabRotation,
        int prefabId,
        boolean preserveWater,
        @Nonnull IPrefabBuffer bufferAccess,
        @Nonnull List<Holder<EntityStore>> prefabEntitiesInOrder,
        @Nonnull ComponentAccessor<EntityStore> entityAccessor
    ) {
        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        PrefabBufferCall secondPassCall = new PrefabBufferCall(new Random(PREFAB_BUFFER_ITERATION_SEED), prefabRotation);
        bufferAccess.forEach(
            IPrefabBuffer.iterateAllColumns(),
            (x, y, z, blockId, holder, supportValue, blockRotation, filler, t, fluidId, fluidLevel) -> {
                int bx = origin.x + x;
                int by = origin.y + y;
                int bz = origin.z + z;
                if (fluidId == 0) {
                    PendingBlock pb =
                        new PendingBlock(x, y, z, blockId, holder, supportValue, blockRotation, filler, fluidId, fluidLevel);
                    if (shouldPreserveWorldWaterAtPrefabCell(preserveWater, pb, world, bx, by, bz)) {
                        return;
                    }
                }
                applyPrefabFluidForCell(world, bx, by, bz, fluidId, fluidLevel);
            },
            null,
            null,
            secondPassCall
        );
        for (int i = 0; i < prefabEntitiesInOrder.size(); i++) {
            Holder<EntityStore> source = prefabEntitiesInOrder.get(i);
            try {
                spawnPrefabEntityLikePaste(world, origin, prefabRotation, prefabId, entityAccessor, source);
            } catch (RuntimeException e) {
                // One bad prefab prop must not abort the rest of the completion pass.
                HytaleLogger.forEnclosingClass()
                    .atWarning()
                    .withCause(e)
                    .log("Failed to spawn prefab entity %d for prefabId %s", i, prefabId);
            }
        }
    }

    public static void setBlockEntityHolder(
        @Nonnull World world,
        int bx,
        int by,
        int bz,
        @Nonnull BlockType blockType,
        int rotation,
        @Nonnull Holder<ChunkStore> holder
    ) {
        Ref<ChunkStore> sectionRef = ChunkSectionBlockUtil.sectionRefAt(world, bx, by, bz);
        BlockComponentSection blockComponents = ChunkSectionBlockUtil.blockComponentSectionAt(world, bx, by, bz);
        if (sectionRef == null || blockComponents == null) {
            return;
        }
        com.hypixel.hytale.server.core.modules.block.BlockEntity.setBlockEntity(
            world.getChunkStore().getStore(),
            sectionRef,
            blockComponents,
            bx,
            by,
            bz,
            blockType,
            rotation,
            holder
        );
    }

    /**
     * Whether one cell of a block several cells big should be written as that block's part: only when the cell is
     * free (air or soft growth). A cell that already is the right part is left, and a cell holding anything else is
     * never overwritten.
     *
     * @param worldFiller the part number the cell holds now, 0 for a whole block or air
     */
    public static boolean shouldWriteFillerCell(
        @Nullable String worldBlockId, boolean worldSoft, int worldFiller, @Nonnull String blockId, int wantFiller
    ) {
        if (wantFiller == FillerBlockUtil.NO_FILLER) {
            return false;
        }
        if (worldBlockId == null || "Empty".equals(worldBlockId) || worldSoft) {
            return true;
        }
        return blockId.equals(worldBlockId) && worldFiller != wantFiller && worldFiller != FillerBlockUtil.NO_FILLER;
    }

    /**
     * Fills the cells a block several cells big takes up beside its origin, from its hitbox at this rotation.
     *
     * @return how many cells were written
     */
    public static int ensureFillerCells(
        @Nonnull World world, int bx, int by, int bz, @Nonnull BlockType block, int rotationIndex
    ) {
        String key = block.getId();
        int blockId = key == null ? -1 : BlockType.getAssetMap().getIndex(key);
        com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes boxes =
            com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        if (blockId < 0 || boxes == null) {
            return 0;
        }
        int[] written = {0};
        FillerBlockUtil.forEachFillerBlock(boxes.get(rotationIndex), (dx, dy, dz) -> {
            int want = FillerBlockUtil.pack(dx, dy, dz);
            int x = bx + dx;
            int y = by + dy;
            int z = bz + dz;
            if ((dx == 0 && dy == 0 && dz == 0) || ChunkSectionBlockUtil.sectionRefAt(world, x, y, z) == null) {
                return;
            }
            BlockType here = ChunkSectionBlockUtil.blockType(world, x, y, z);
            String hereId = here == null || here == BlockType.EMPTY ? null : here.getId();
            if (!shouldWriteFillerCell(hereId, AssemblyObstructionUtil.isSoftClearingSkippedBlock(here),
                ChunkSectionBlockUtil.filler(world, x, y, z), key, want)) {
                return;
            }
            if (key.equals(hereId)) {
                // The same block in the cell as the wrong part: the engine skips a write of the same block, so the
                // cell is emptied first, without breaking the block it belongs to.
                ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, FILLER_REWRITE_CLEAR_SETTINGS);
            }
            if (ChunkSectionBlockUtil.setBlock(world, x, y, z, blockId, block, rotationIndex, want, INTERACTIVE_BLOCK_PLACE_SETTINGS)) {
                written[0]++;
            }
        });
        return written[0];
    }

    private static boolean tryPlaceBlockAt(
        @Nonnull World world,
        int bx,
        int by,
        int bz,
        @Nonnull BlockType block,
        int rotationIndex,
        int settings
    ) {
        BlockSection section = ChunkSectionBlockUtil.blockSectionAt(world, bx, by, bz);
        if (section == null) {
            return false;
        }
        Store<ChunkStore> store = world.getChunkStore().getStore();
        if (!BlockOperations.testPlaceBlock(store, section, bx, by, bz, block, rotationIndex)) {
            return false;
        }
        String key = block.getId();
        if (key == null) {
            return false;
        }
        int blockId = BlockType.getAssetMap().getIndex(key);
        if (blockId < 0) {
            return false;
        }
        return ChunkSectionBlockUtil.setBlock(
            world,
            bx,
            by,
            bz,
            blockId,
            block,
            rotationIndex,
            FillerBlockUtil.NO_FILLER,
            settings
        );
    }

    public static void applyPrefabFluidForCell(
        @Nonnull World world,
        int bx,
        int by,
        int bz,
        int fluidId,
        int fluidLevel
    ) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, bx, by, bz);
        if (section == null) {
            return;
        }
        Store<ChunkStore> fluidStore = world.getChunkStore().getStore();
        FluidSection fluidSection = fluidStore.ensureAndGetComponent(section, FluidSection.getComponentType());
        fluidSection.setFluid(bx, by, bz, fluidId, (byte) fluidLevel);
    }

    public static void spawnPrefabEntityLikePaste(
        @Nonnull World world,
        @Nonnull Vector3i origin,
        @Nonnull PrefabRotation prefabRotation,
        int prefabId,
        @Nonnull ComponentAccessor<EntityStore> entityAccessor,
        @Nonnull Holder<EntityStore> entityToAdd
    ) {
        if (PlotCreatorSpotViz.isSpotViz(entityToAdd)) {
            return;
        }
        Holder<EntityStore> clone = entityToAdd.clone();
        TransformComponent transformComp = clone.getComponent(TransformComponent.getComponentType());
        if (transformComp == null) {
            return;
        }
        Vector3d w = new Vector3d(transformComp.getPosition());
        boolean blockEntity = clone.getComponent(BlockEntity.getComponentType()) != null;
        Vector3d centerOffset = blockEntity ? new Vector3d(0.5, 0.0, 0.5) : new Vector3d(0.5, 0.5, 0.5);
        w.sub(centerOffset);
        prefabRotation.rotate(w);
        w.add(centerOffset);
        w.add(origin.x, origin.y, origin.z);
        Vector3d pos = transformComp.getPosition();
        pos.x = w.x;
        pos.y = w.y;
        pos.z = w.z;
        float dyaw = prefabRotation.getYaw();
        if (prefabRotation == PrefabRotation.ROTATION_90 || prefabRotation == PrefabRotation.ROTATION_270) {
            dyaw += (float) Math.PI;
        }
        EntityRotationUtil.setBodyYaw(transformComp.getRotation(), transformComp.getRotation().yaw() + dyaw);
        HeadRotation headRotation = clone.getComponent(HeadRotation.getComponentType());
        if (headRotation != null) {
            EntityRotationUtil.setBodyYaw(headRotation.getRotation(), headRotation.getRotation().yaw() + dyaw);
        }
        PrefabPlaceEntityEvent prefabPlaceEntityEvent = new PrefabPlaceEntityEvent(prefabId, clone);
        entityAccessor.invoke(prefabPlaceEntityEvent);
        if (prefabPlaceEntityEvent.isCancelled()) {
            return;
        }
        clone.ensureComponent(FromPrefab.getComponentType());
        // Decorative prefab props (sign models, bench item props, etc.) are valid melee targets unless marked
        // Invulnerable. NPCs keep role-driven invulnerability; players must never be tagged here.
        if (clone.getComponent(NPCComponent.getComponentType()) == null
            && clone.getComponent(Player.getComponentType()) == null
            && clone.getComponent(Invulnerable.getComponentType()) == null) {
            clone.ensureComponent(Invulnerable.getComponentType());
        }
        BlockEntityScaleMigration.migratePrefabSpawn(clone);
        entityAccessor.addEntity(clone, AddReason.LOAD);
    }
}
