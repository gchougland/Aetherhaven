package com.hexvane.aetherhaven.placement;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock;
import com.hexvane.aetherhaven.construction.ConstructionPrefabSequence;
import com.hexvane.aetherhaven.entity.OwnCreatures;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorSpotPreview;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import org.joml.Vector3i;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.util.ChunkUtil;
import org.joml.Vector3d;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.FromPrefab;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import javax.annotation.Nonnull;

/**
 * Clears an axis-aligned footprint: removes non-town entities inside the volume, force-clears blocks, and clears
 * fluid cells (liquids are not always removed by block clears alone).
 */
public final class PrefabFootprintClearUtil {
    private static final UUID NIL_UUID = new UUID(0L, 0L);
    /** Wardrobe props can extend slightly above the stored plot AABB. */
    private static final int PRODUCTION_STORAGE_Y_PAD = 1;
    /**
     * Teardown clear must update block-entity state. Assembly's {@code SET_BLOCK_SETTINGS_CLEAR} (value 10) sets
     * {@link SetBlockSettings#NO_UPDATE_STATE}, which leaves aquariums/chests ticking and restoring fluids/props.
     */
    private static final int FORCE_CLEAR_SETTINGS =
        SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_DROP_ITEMS;

    private PrefabFootprintClearUtil() {}

    /**
     * Removes what a building left inside {@code fp} so the old site can be cleared: the decoration its prefab placed
     * and this mod's own creatures. Nothing else is touched. It used to take out every entity standing in the box, so
     * a player's pet, a mount, wildlife or dropped loot inside a plot vanished when the building was moved, a town was
     * dissolved or a festival changed the square. Trigger volumes are not entities once pasted, so they are cleared
     * through {@link PrefabTriggerVolumeCleanup}.
     *
     * <p>Never removed: {@link Player}s, entities with {@link TownVillagerBinding}, UUIDs listed by
     * {@link TownRecord#collectTrackedNpcEntityUuids}, and anything {@link #belongsToBuilding} does not name.
     */
    /** @return how many entities were removed */
    public static int removePrefabOnlyEntitiesInFootprint(
        @Nonnull Store<EntityStore> store,
        @Nonnull PlotFootprintRecord fp,
        @Nonnull TownRecord townForNpcAllowlist
    ) {
        Set<UUID> npcAllowlist = new HashSet<>();
        townForNpcAllowlist.collectTrackedNpcEntityUuids(npcAllowlist);
        return removeEntitiesInFootprint(store, fp, npcAllowlist);
    }

    /**
     * Same as {@link #removePrefabOnlyEntitiesInFootprint(Store, PlotFootprintRecord, TownRecord)} but with no town
     * NPC allowlist (players and town-bound NPCs are still spared). For temporary pastes such as building editor.
     *
     * @return how many entities were removed
     */
    public static int removeEntitiesInFootprint(
        @Nonnull Store<EntityStore> store,
        @Nonnull PlotFootprintRecord fp
    ) {
        return removeEntitiesInFootprint(store, fp, Set.of());
    }

    private static int removeEntitiesInFootprint(
        @Nonnull Store<EntityStore> store,
        @Nonnull PlotFootprintRecord fp,
        @Nonnull Set<UUID> npcAllowlist
    ) {
        List<Ref<EntityStore>> toRemove = new ArrayList<>();
        BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>> collectFootprintEntities =
            (archetypeChunk, commandBuffer) -> {
                for (int i = 0; i < archetypeChunk.size(); i++) {
                    Ref<EntityStore> r = archetypeChunk.getReferenceTo(i);
                    if (r == null || !r.isValid()) {
                        continue;
                    }
                    if (store.getComponent(r, Player.getComponentType()) != null) {
                        continue;
                    }
                    if (store.getComponent(r, TownVillagerBinding.getComponentType()) != null) {
                        continue;
                    }
                    if (store.getComponent(r, PlotCreatorSpotPreview.getComponentType()) != null) {
                        continue;
                    }
                    UUIDComponent uuidComp = store.getComponent(r, UUIDComponent.getComponentType());
                    if (uuidComp != null) {
                        UUID id = uuidComp.getUuid();
                        if (id != null && !NIL_UUID.equals(id) && npcAllowlist.contains(id)) {
                            continue;
                        }
                    }
                    TransformComponent tc = archetypeChunk.getComponent(i, TransformComponent.getComponentType());
                    if (tc == null) {
                        continue;
                    }
                    Vector3d p = tc.getPosition();
                    if (!footprintContainsEntityBlockColumn(fp, p.x, p.y, p.z)) {
                        continue;
                    }
                    if (!belongsToBuilding(store, r)) {
                        continue;
                    }
                    toRemove.add(r);
                }
            };
        store.forEachChunk(Query.and(TransformComponent.getComponentType()), collectFootprintEntities);
        int removed = 0;
        for (Ref<EntityStore> r : toRemove) {
            if (r.isValid()) {
                store.removeEntity(r, RemoveReason.REMOVE);
                removed++;
            }
        }
        PrefabTriggerVolumeCleanup.removeVolumesInFootprint(store, fp);
        return removed;
    }

    /** Reads what {@link #belongsToBuilding(boolean, boolean, boolean, boolean, boolean, boolean, boolean)} needs. */
    private static boolean belongsToBuilding(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        var archetype = store.getArchetype(ref);
        boolean npc = archetype.contains(NPCComponent.getComponentType());
        return belongsToBuilding(
            npc,
            npc && OwnCreatures.isOwnNpc(ref, store),
            archetype.contains(FromPrefab.getComponentType()),
            archetype.contains(BlockEntity.getComponentType()),
            archetype.contains(PropComponent.getComponentType()),
            archetype.contains(ItemComponent.getComponentType()) && archetype.contains(Invulnerable.getComponentType()),
            !npc && OwnCreatures.carriesModComponent(archetype)
        );
    }

    /**
     * Whether clearing a building site may take an entity out.
     *
     * @param npc              it is a creature
     * @param ownNpc           it is one of this mod's own creatures ({@link OwnCreatures})
     * @param pastedWithPrefab it still carries the mark the game puts on what a prefab placed (lost when its chunk
     *                         is saved and loaded again)
     * @param blockEntity      it is a block shown as an entity, which is how prefabs hold loose decoration
     * @param prop             it is a prop
     * @param displayItem      it is an item made invulnerable, which this mod does to every item its prefabs lay
     *                         out. An item a player dropped can still be destroyed, so it never matches
     * @param modEntity        it is not a creature and carries a component this mod registered (a place marker, a
     *                         festival piece, a display)
     */
    static boolean belongsToBuilding(boolean npc, boolean ownNpc, boolean pastedWithPrefab, boolean blockEntity, boolean prop,
                                     boolean displayItem, boolean modEntity) {
        if (pastedWithPrefab || modEntity) {
            return true;
        }
        if (npc) {
            return ownNpc;
        }
        return blockEntity || prop || displayItem;
    }

    private static boolean footprintContainsEntityBlockColumn(
        @Nonnull PlotFootprintRecord fp,
        double x,
        double y,
        double z
    ) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        // Pad Y slightly: aquarium display props can sit just above the stored AABB.
        return bx >= fp.getMinX()
            && bx <= fp.getMaxX()
            && by >= fp.getMinY() - 1
            && by <= fp.getMaxY() + 2
            && bz >= fp.getMinZ()
            && bz <= fp.getMaxZ();
    }

    /**
     * Clears fluid at (block coords) the same way {@link com.hexvane.aetherhaven.prefab.ConstructionAnimator} writes
     * prefab fluids: {@link FluidSection#setFluid} with id/level 0.
     */
    private static void clearFluidAtColumn(
        @Nonnull Store<ChunkStore> fluidStore,
        @Nonnull World world,
        int x,
        int y,
        int z
    ) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null) {
            return;
        }
        FluidSection fluidSection = fluidStore.ensureAndGetComponent(section, FluidSection.getComponentType());
        fluidSection.setFluid(x, y, z, 0, (byte) 0);
    }

    /**
     * Clears only cells defined in the prefab buffer (solids, filler, prefab fluids, and explicit air/carve markers).
     * Omitted cells inside the footprint AABB are left untouched.
     */
    public static void clearPrefabCellsAtAnchor(
        @Nonnull World world,
        @Nonnull Vector3i anchor,
        @Nonnull Rotation yaw,
        @Nonnull IPrefabBuffer buffer,
        boolean preserveWater
    ) {
        ConstructionPrefabSequence seq = ConstructionPasteOps.buildSequence(buffer, yaw);
        for (PendingBlock pb : seq.pendingBlocks()) {
            int bx = anchor.x + pb.x();
            int by = anchor.y + pb.y();
            int bz = anchor.z + pb.z();
            if (ConstructionPasteOps.shouldPreserveWorldWaterAtPrefabCell(
                preserveWater, pb, world, bx, by, bz
            )) {
                continue;
            }
            forceClearBlockCell(world, bx, by, bz, false);
            forceClearProductionStorageAt(world, bx, by, bz);
        }
        ConstructionPasteOps.clearAllFluidsInPrefabFootprint(
            world,
            anchor,
            seq.pendingBlocks(),
            preserveWater
        );
        PrefabTriggerVolumeCleanup.removeVolumesInPrefabBox(world, anchor, yaw, buffer);
    }

    /** Cells listed in a prefab buffer (including air markers), for sparse vs AABB comparisons. */
    public static int prefabListedCellCount(@Nonnull Rotation yaw, @Nonnull IPrefabBuffer buffer) {
        return ConstructionPasteOps.buildSequence(buffer, yaw).pendingBlocks().size();
    }

    /** Block cells in a footprint AABB (what {@link #clearFootprint} would wipe). */
    public static int footprintAabbBlockCount(@Nonnull PlotFootprintRecord fp) {
        long dx = (long) fp.getMaxX() - fp.getMinX() + 1L;
        long dy = (long) fp.getMaxY() - fp.getMinY() + 1L;
        long dz = (long) fp.getMaxZ() - fp.getMinZ() + 1L;
        long product = dx * dy * dz;
        if (product > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) product;
    }

    public static void clearFootprint(@Nonnull World world, @Nonnull PlotFootprintRecord fp) {
        clearFootprint(world, fp, false);
    }

    /**
     * @param discardContainerContents when true, chests and other item containers are emptied before the block entity
     *     is removed so contents are not spilled on the ground. Festival swaps use this so maze secret chests stay
     *     secret. Town teardown leaves this false so players can still recover stored items.
     */
    public static void clearFootprint(
        @Nonnull World world,
        @Nonnull PlotFootprintRecord fp,
        boolean discardContainerContents
    ) {
        Store<ChunkStore> fluidStore = world.getChunkStore().getStore();
        for (int x = fp.getMinX(); x <= fp.getMaxX(); x++) {
            for (int y = fp.getMinY(); y <= fp.getMaxY(); y++) {
                for (int z = fp.getMinZ(); z <= fp.getMaxZ(); z++) {
                    // Prefer setBlock over breakBlock so multi-block furniture (aquariums, etc.) always loses its
                    // block-entity. Orphan block entities keep ticking and can restore fluids/props after teardown.
                    forceClearBlockCell(world, x, y, z, discardContainerContents);
                    clearFluidAtColumn(fluidStore, world, x, y, z);
                }
            }
        }
        scrubProductionStorageInFootprint(world, fp);
    }

    /**
     * Force-clears exactly the given prefab cells at {@code anchor}: the block, its block entity and its fluid, the
     * way {@link #clearFootprint(World, PlotFootprintRecord, boolean)} does for a whole box. For ground a paste is
     * about to overwrite without owning the box around it (a festival layout's foundation under the square): cells the
     * prefab does not list are not touched.
     */
    public static void clearListedCells(
        @Nonnull World world,
        @Nonnull Vector3i anchor,
        @Nonnull List<PendingBlock> cells,
        boolean discardContainerContents
    ) {
        if (cells.isEmpty()) {
            return;
        }
        Store<ChunkStore> fluidStore = world.getChunkStore().getStore();
        for (PendingBlock cell : cells) {
            int x = anchor.x + cell.x();
            int y = anchor.y + cell.y();
            int z = anchor.z + cell.z();
            forceClearBlockCell(world, x, y, z, discardContainerContents);
            clearFluidAtColumn(fluidStore, world, x, y, z);
        }
    }

    /**
     * Force-clears multi-block {@link AetherhavenConstants#BLOCK_PRODUCTION_STORAGE} props by base cell so filler voxels
     * do not survive plot teardown.
     */
    public static void scrubProductionStorageInFootprint(@Nonnull World world, @Nonnull PlotFootprintRecord fp) {
        Set<Long> clearedBases = new HashSet<>();
        int minY = Math.max(0, fp.getMinY() - PRODUCTION_STORAGE_Y_PAD);
        int maxY = Math.min(319, fp.getMaxY() + PRODUCTION_STORAGE_Y_PAD);
        for (int x = fp.getMinX(); x <= fp.getMaxX(); x++) {
            for (int z = fp.getMinZ(); z <= fp.getMaxZ(); z++) {
                for (int y = minY; y <= maxY; y++) {
                    BlockType bt = getBlockTypeIfChunkInMemory(world, x, y, z);
                    if (bt == null || !isProductionStorageBlockTypeId(bt.getId())) {
                        continue;
                    }
                    BlockPosition base = productionStorageBaseBlock(world, x, y, z);
                    long key = packBlockPos(base.x, base.y, base.z);
                    if (!clearedBases.add(key)) {
                        continue;
                    }
                    forceClearBlockCell(world, base.x, base.y, base.z, false);
                }
            }
        }
    }

    /** Clears the wardrobe base (and attached filler voxels) at a world cell, if any production storage is present. */
    public static void forceClearProductionStorageAt(@Nonnull World world, int wx, int wy, int wz) {
        BlockType bt = getBlockTypeIfChunkInMemory(world, wx, wy, wz);
        if (bt == null || !isProductionStorageBlockTypeId(bt.getId())) {
            return;
        }
        BlockPosition base = productionStorageBaseBlock(world, wx, wy, wz);
        forceClearBlockCell(world, base.x, base.y, base.z, false);
    }

    /**
     * Reads block type without promoting chunks to ticking. {@link World#getBlockType} uses {@code getChunk()}, which
     * calls {@code loadChunkIfInMemory} and must not run from entity tick systems.
     */
    @Nullable
    private static BlockType getBlockTypeIfChunkInMemory(@Nonnull World world, int x, int y, int z) {
        if (y < 0 || y >= 320) {
            return null;
        }
        if (ChunkSectionBlockUtil.sectionRefAt(world, x, y, z) == null) {
            return null;
        }
        return ChunkSectionBlockUtil.blockType(world, x, y, z);
    }

    public static boolean isProductionStorageBlockTypeId(@Nonnull String blockTypeId) {
        return blockTypeIdMatches(AetherhavenConstants.BLOCK_PRODUCTION_STORAGE, blockTypeId);
    }

    private static boolean blockTypeIdMatches(@Nonnull String expectedId, @Nonnull String actualId) {
        if (expectedId.equals(actualId) || expectedId.equalsIgnoreCase(actualId)) {
            return true;
        }
        BlockTypeAssetMap<String, BlockType> map = BlockType.getAssetMap();
        int expectedIndex = map.getIndex(expectedId);
        if (expectedIndex < 0) {
            return false;
        }
        return expectedIndex == map.getIndex(actualId);
    }

    @Nonnull
    private static BlockPosition productionStorageBaseBlock(@Nonnull World world, int wx, int y, int wz) {
        BlockPosition position = new BlockPosition(wx, y, wz);
        if (y < ChunkUtil.MIN_Y) {
            return position;
        }
        Ref<ChunkStore> sectionRef = world.getChunkStore().getChunkSectionReferenceAtBlock(wx, y, wz);
        if (sectionRef == null || !sectionRef.isValid()) {
            return position;
        }
        BlockSection section = world.getChunkStore().getStore().getComponent(sectionRef, BlockSection.getComponentType());
        if (section == null) {
            return position;
        }
        int filler = section.getFiller(wx, y, wz);
        if (filler == FillerBlockUtil.NO_FILLER) {
            return position;
        }
        return new BlockPosition(
            wx - FillerBlockUtil.unpackX(filler),
            y - FillerBlockUtil.unpackY(filler),
            wz - FillerBlockUtil.unpackZ(filler)
        );
    }

    private static long packBlockPos(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) y & 0xFFFL) << 26 | (long) z & 0x3FFFFFFL;
    }

    private static void forceClearBlockCell(
        @Nonnull World world,
        int x,
        int y,
        int z,
        boolean discardContainerContents
    ) {
        if (ChunkSectionBlockUtil.sectionRefAt(world, x, y, z) == null) {
            return;
        }
        // Grab any block-entity before setBlock; some clears leave the chunk-store entity alive (aquarium heartbeat
        // then restores fluid/fish after teardown).
        Ref<ChunkStore> blockEntityRef = ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z);
        if (discardContainerContents && blockEntityRef != null && blockEntityRef.isValid()) {
            discardItemContainerContents(world, blockEntityRef);
        }
        ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, FORCE_CLEAR_SETTINGS);
        if (blockEntityRef != null && blockEntityRef.isValid()) {
            world.getChunkStore().getStore().removeEntity(blockEntityRef, RemoveReason.REMOVE);
        }
    }

    /**
     * Item containers dump their stacks when the block entity is removed. Empty them first so festival teardown does
     * not spill chest loot onto the square.
     */
    private static void discardItemContainerContents(
        @Nonnull World world,
        @Nonnull Ref<ChunkStore> blockEntityRef
    ) {
        ItemContainerBlock containerBlock =
            world.getChunkStore().getStore().getComponent(blockEntityRef, ItemContainerBlock.getComponentType());
        if (containerBlock == null || containerBlock.getItemContainer() == null) {
            return;
        }
        containerBlock.getItemContainer().dropAllItemStacks();
    }
}
