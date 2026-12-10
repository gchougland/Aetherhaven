package com.hexvane.aetherhaven.bridge;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferCall;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.PrefabBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A bridge as a prefab the plot assembly can build, held in memory instead of read from a file. Every cell is a block
 * relative to the plot's anchor (the first marked end), with no rotation of its own: the plot is placed facing north.
 */
public final class BridgePrefabBuffer implements IPrefabBuffer {
    private record Block(int x, int y, int z, int blockId, int rotation) {}

    private static final PrefabBuffer.ChildPrefab[] NO_CHILDREN = new PrefabBuffer.ChildPrefab[0];

    /** Blocks by column, each column bottom to top. */
    private final Map<Long, List<Block>> columns = new LinkedHashMap<>();
    private final Map<Long, Block> byCell = new HashMap<>();
    private int minX;
    private int minY;
    private int minZ;
    private int maxX;
    private int maxY;
    private int maxZ;

    private BridgePrefabBuffer() {}

    /** The rotation a railing block is placed with on a bridge that runs along z. */
    static int railRotation(boolean alongZ) {
        return alongZ ? RotationTuple.index(Rotation.Ninety, Rotation.None, Rotation.None) : RotationTuple.NONE_INDEX;
    }

    @Nonnull
    public static BridgePrefabBuffer of(@Nonnull BridgeSite site, int anchorX, int anchorY, int anchorZ) {
        return of(site, anchorX, anchorY, anchorZ, blockId -> BlockType.getAssetMap().getIndex(blockId));
    }

    @Nonnull
    static BridgePrefabBuffer of(
        @Nonnull BridgeSite site, int anchorX, int anchorY, int anchorZ, @Nonnull java.util.function.ToIntFunction<String> index
    ) {
        BridgePrefabBuffer buffer = new BridgePrefabBuffer();
        boolean first = true;
        for (BridgePlan.Cell cell : site.cells()) {
            int id = index.applyAsInt(site.blockId(cell.part()));
            if (id < 0) {
                continue;
            }
            int rotation = cell.part() == BridgePlan.Part.RAIL ? railRotation(site.alongZ()) : RotationTuple.NONE_INDEX;
            Block block = new Block(cell.x() - anchorX, cell.y() - anchorY, cell.z() - anchorZ, id, rotation);
            if (buffer.byCell.putIfAbsent(key(block.x(), block.y(), block.z()), block) != null) {
                continue;
            }
            buffer.columns.computeIfAbsent(column(block.x(), block.z()), k -> new ArrayList<>()).add(block);
            if (first) {
                buffer.minX = buffer.maxX = block.x();
                buffer.minY = buffer.maxY = block.y();
                buffer.minZ = buffer.maxZ = block.z();
                first = false;
            } else {
                buffer.minX = Math.min(buffer.minX, block.x());
                buffer.minY = Math.min(buffer.minY, block.y());
                buffer.minZ = Math.min(buffer.minZ, block.z());
                buffer.maxX = Math.max(buffer.maxX, block.x());
                buffer.maxY = Math.max(buffer.maxY, block.y());
                buffer.maxZ = Math.max(buffer.maxZ, block.z());
            }
        }
        for (List<Block> blocks : buffer.columns.values()) {
            blocks.sort((a, b) -> Integer.compare(a.y(), b.y()));
        }
        return buffer;
    }

    private static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private static long key(int x, int y, int z) {
        return (((long) x & 0x1fffff) << 42) | (((long) y & 0x1fffff) << 21) | ((long) z & 0x1fffff);
    }

    @Override
    public int getAnchorX() {
        return 0;
    }

    @Override
    public int getAnchorY() {
        return 0;
    }

    @Override
    public int getAnchorZ() {
        return 0;
    }

    @Override
    public int getMinX(@Nonnull PrefabRotation rotation) {
        return Math.min(rotation.getX(minX, minZ), rotation.getX(maxX, maxZ));
    }

    @Override
    public int getMinY() {
        return minY;
    }

    @Override
    public int getMinZ(@Nonnull PrefabRotation rotation) {
        return Math.min(rotation.getZ(minX, minZ), rotation.getZ(maxX, maxZ));
    }

    @Override
    public int getMaxX(@Nonnull PrefabRotation rotation) {
        return Math.max(rotation.getX(minX, minZ), rotation.getX(maxX, maxZ));
    }

    @Override
    public int getMaxY() {
        return maxY;
    }

    @Override
    public int getMaxZ(@Nonnull PrefabRotation rotation) {
        return Math.max(rotation.getZ(minX, minZ), rotation.getZ(maxX, maxZ));
    }

    @Override
    public int getMinYAt(@Nonnull PrefabRotation rotation, int x, int z) {
        List<Block> blocks = columns.get(column(rotation.getX(x, z), rotation.getZ(x, z)));
        return blocks == null || blocks.isEmpty() ? -1 : blocks.getFirst().y();
    }

    @Override
    public int getMaxYAt(@Nonnull PrefabRotation rotation, int x, int z) {
        List<Block> blocks = columns.get(column(rotation.getX(x, z), rotation.getZ(x, z)));
        return blocks == null || blocks.isEmpty() ? -1 : blocks.getLast().y();
    }

    @Override
    public int getColumnCount() {
        return columns.size();
    }

    @Nonnull
    @Override
    public PrefabBuffer.ChildPrefab[] getChildPrefabs() {
        return NO_CHILDREN;
    }

    @Override
    public <T extends PrefabBufferCall> void forEach(
        @Nonnull ColumnPredicate<T> columnPredicate,
        @Nonnull BlockConsumer<T> blockConsumer,
        @Nullable EntityConsumer<T> entityConsumer,
        @Nullable ChildConsumer<T> childConsumer,
        @Nonnull T t
    ) {
        for (List<Block> blocks : columns.values()) {
            Block any = blocks.getFirst();
            int x = t.rotation.getX(any.x(), any.z());
            int z = t.rotation.getZ(any.x(), any.z());
            if (!columnPredicate.test(x, z, blocks.size(), t)) {
                continue;
            }
            for (Block block : blocks) {
                blockConsumer.accept(x, block.y(), z, block.blockId(), null, 0, t.rotation.getRotation(block.rotation()), 0, t,
                    Fluid.EMPTY_ID, 0);
            }
        }
    }

    @Override
    public <T> void forEachEntity(@Nonnull EntityConsumer<T> entityConsumer, @Nullable T t) {
        // A bridge has no entities.
    }

    @Override
    public <T> void forEachRaw(
        @Nonnull ColumnPredicate<T> columnPredicate,
        @Nonnull RawBlockConsumer<T> blockConsumer,
        @Nonnull FluidConsumer<T> fluidConsumer,
        @Nullable EntityConsumer<T> entityConsumer,
        @Nullable T t
    ) {
        for (List<Block> blocks : columns.values()) {
            Block any = blocks.getFirst();
            if (!columnPredicate.test(any.x(), any.z(), blocks.size(), t)) {
                continue;
            }
            for (Block block : blocks) {
                blockConsumer.accept(block.x(), block.y(), block.z(), 0, block.blockId(), 1.0f, null, 0, block.rotation(), 0, t);
            }
        }
    }

    @Override
    public <T> boolean forEachRaw(
        @Nonnull ColumnPredicate<T> columnPredicate,
        @Nonnull RawBlockPredicate<T> blockPredicate,
        @Nonnull FluidPredicate<T> fluidPredicate,
        @Nullable EntityPredicate<T> entityPredicate,
        @Nullable T t
    ) {
        for (List<Block> blocks : columns.values()) {
            Block any = blocks.getFirst();
            if (!columnPredicate.test(any.x(), any.z(), blocks.size(), t)) {
                continue;
            }
            for (Block block : blocks) {
                if (!blockPredicate.test(block.x(), block.y(), block.z(), block.blockId(), 1.0f, null, 0, block.rotation(), 0, t)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public int getBlockId(int x, int y, int z) {
        Block block = byCell.get(key(x, y, z));
        return block == null ? 0 : block.blockId();
    }

    @Override
    public int getFiller(int x, int y, int z) {
        return 0;
    }

    @Override
    public int getRotationIndex(int x, int y, int z) {
        Block block = byCell.get(key(x, y, z));
        return block == null ? RotationTuple.NONE_INDEX : block.rotation();
    }
}
