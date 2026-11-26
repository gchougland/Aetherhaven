package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;

/**
 * The boundary posts of an outpost (design 9.5): one post about every {@link #SPACING} blocks around the ring, on
 * the ground, just inside the ring so it is protected land. A spot where a post cannot stand (water, no ground, an
 * occupied cell) is skipped. A column whose chunk is not loaded waits in the outpost's {@code pendingPosts} and is
 * tried again when that chunk loads. World thread; blocks are only read and written in loaded chunks.
 */
public final class OutpostBorderPosts {
    public static final String POST_BLOCK = "Aetherhaven_Boundary_Post";
    /** Blocks between posts along the ring. */
    public static final int SPACING = 8;
    /** How far below the highest opaque block the ground is looked for (under a tree's crown, say). */
    private static final int GROUND_SEARCH_DEPTH = 24;

    private OutpostBorderPosts() {}

    /** What became of one column. */
    public enum Placed {
        PLACED,
        SKIPPED,
        NOT_LOADED
    }

    /** The columns {@code [x, z]} posts are tried at: evenly spaced around the ring, every one inside it. */
    @Nonnull
    public static List<int[]> ringColumns(int centreX, int centreZ, int radius, int spacing) {
        int count = Math.max(8, (int) Math.round(2.0 * Math.PI * radius / Math.max(1, spacing)));
        Set<Long> seen = new LinkedHashSet<>();
        List<int[]> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double angle = 2.0 * Math.PI * i / count;
            int x = centreX + (int) Math.round(radius * Math.cos(angle));
            int z = centreZ + (int) Math.round(radius * Math.sin(angle));
            // Rounding can push a column just outside; step it back toward the centre.
            for (int guard = 0; guard < 4 && !OutpostTerritory.inRing(centreX, centreZ, radius, x, z); guard++) {
                x -= Integer.signum(x - centreX);
                if (!OutpostTerritory.inRing(centreX, centreZ, radius, x, z)) {
                    z -= Integer.signum(z - centreZ);
                }
            }
            if (OutpostTerritory.inRing(centreX, centreZ, radius, x, z) && seen.add(ChunkUtil.indexChunk(x, z))) {
                out.add(new int[] {x, z});
            }
        }
        return out;
    }

    /**
     * Places the outpost's posts for the first time. Columns in unloaded chunks go to {@code pendingPosts}.
     *
     * @return how many posts now stand
     */
    public static int placeAll(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        for (int[] column : ringColumns(outpost.centreX(), outpost.centreZ(), outpost.radius(), SPACING)) {
            tryColumn(world, outpost, column, true);
        }
        outpost.trim();
        return outpost.posts().size();
    }

    /**
     * Tries the pending columns again.
     *
     * @return true when anything changed (the town then needs saving)
     */
    public static boolean placePending(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        if (!outpost.hasPendingPosts()) {
            return false;
        }
        boolean changed = false;
        Iterator<int[]> it = outpost.pendingPosts().iterator();
        List<int[]> stillPending = new ArrayList<>();
        while (it.hasNext()) {
            int[] column = it.next();
            it.remove();
            if (column == null || column.length < 2) {
                changed = true;
                continue;
            }
            Placed placed = tryColumn(world, outpost, column, false);
            if (placed == Placed.NOT_LOADED) {
                stillPending.add(column);
            } else {
                changed = true;
            }
        }
        outpost.pendingPosts().addAll(stillPending);
        outpost.trim();
        return changed;
    }

    @Nonnull
    private static Placed tryColumn(@Nonnull World world, @Nonnull OutpostRecord outpost, @Nonnull int[] column, boolean queue) {
        int x = column[0];
        int z = column[1];
        if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
            if (queue) {
                outpost.pendingPosts().add(new int[] {x, z});
            }
            return Placed.NOT_LOADED;
        }
        int y = standingCell(world, x, z);
        if (y == Integer.MIN_VALUE || !ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, POST_BLOCK, 0)) {
            return Placed.SKIPPED;
        }
        outpost.posts().add(new int[] {x, y, z});
        return Placed.PLACED;
    }

    /**
     * The cell a post can stand in at this column: the empty, dry cell on top of the highest solid ground block, or
     * {@link Integer#MIN_VALUE} when there is none (water, no ground, something already there). Loaded chunks only.
     */
    static int standingCell(@Nonnull World world, int x, int z) {
        int top = ChunkSectionBlockUtil.surfaceHeightIfInMemory(world, x, z);
        if (top == ChunkSectionBlockUtil.NO_SURFACE) {
            return Integer.MIN_VALUE;
        }
        for (int y = top; y >= Math.max(ChunkSectionBlockUtil.MIN_Y, top - GROUND_SEARCH_DEPTH); y--) {
            BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
            if (!isGround(type)) {
                continue;
            }
            int cell = y + 1;
            if (!isFree(world, x, cell, z) || !isFree(world, x, cell + 1, z) || hasFluid(world, x, cell, z)) {
                return Integer.MIN_VALUE;
            }
            return cell;
        }
        return Integer.MIN_VALUE;
    }

    /** Ground a post can stand on: a full, solid, opaque cube (soil, rock, planks), not leaves, glass or a model. */
    private static boolean isGround(BlockType type) {
        return type != null && type != BlockType.EMPTY && type.getMaterial() == BlockMaterial.Solid
            && type.getDrawType() == DrawType.Cube && type.getOpacity() == Opacity.Solid;
    }

    /**
     * A cell a post may take: air, or a loose plant with no body of its own (grass tufts, flowers), which the post
     * replaces. Anything solid, and any part of a block that spans several cells, counts as occupied.
     */
    private static boolean isFree(@Nonnull World world, int x, int y, int z) {
        if (ChunkSectionBlockUtil.blockId(world, x, y, z) == BlockType.EMPTY_ID) {
            return true;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type != null && type.getMaterial() != BlockMaterial.Solid && ChunkSectionBlockUtil.filler(world, x, y, z) == 0;
    }

    /** For the admin dry run: where a post would stand at each ring column around a centre, without placing any. */
    @Nonnull
    static List<String> dryRun(@Nonnull World world, int centreX, int centreZ, int radius) {
        List<String> out = new ArrayList<>();
        for (int[] column : ringColumns(centreX, centreZ, radius, SPACING)) {
            int x = column[0];
            int z = column[1];
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
                out.add(x + "," + z + " not loaded");
                continue;
            }
            int top = ChunkSectionBlockUtil.surfaceHeightIfInMemory(world, x, z);
            int cell = standingCell(world, x, z);
            StringBuilder line = new StringBuilder(x + "," + z + " top=" + top + " ");
            if (cell == Integer.MIN_VALUE) {
                line.append("SKIP");
            } else {
                line.append("post at y=").append(cell).append(" on ").append(idAt(world, x, cell - 1, z))
                    .append(" replacing ").append(idAt(world, x, cell, z));
            }
            line.append(" [top ").append(idAt(world, x, top, z)).append(", above ").append(idAt(world, x, top + 1, z)).append(']');
            out.add(line.toString());
        }
        return out;
    }

    @Nonnull
    private static String idAt(@Nonnull World world, int x, int y, int z) {
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type == null || type.getId() == null ? "Empty" : type.getId();
    }

    private static boolean hasFluid(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null || !section.isValid()) {
            return false;
        }
        FluidSection fluids = world.getChunkStore().getStore().getComponent(section, FluidSection.getComponentType());
        return fluids != null && fluids.getFluidId(x, y, z) != 0;
    }

    /** True when the cell is loaded and holds a boundary post. */
    public static boolean isPostAt(@Nonnull World world, int x, int y, int z) {
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type != null && POST_BLOCK.equals(type.getId());
    }

    /**
     * Removes the outpost's posts from loaded chunks: only recorded cells, and only where a post still stands.
     *
     * @return the recorded cells in chunks that are not loaded, to be cleaned up when they load
     */
    @Nonnull
    public static List<int[]> removeAll(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        List<int[]> unloaded = new ArrayList<>();
        for (int[] cell : outpost.posts()) {
            if (cell == null || cell.length < 3) {
                continue;
            }
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, cell[0], cell[2])) {
                unloaded.add(cell.clone());
                continue;
            }
            if (isPostAt(world, cell[0], cell[1], cell[2])) {
                ChunkSectionBlockUtil.setBlockEmpty(world, cell[0], cell[1], cell[2], 0);
            }
        }
        outpost.posts().clear();
        outpost.pendingPosts().clear();
        outpost.trim();
        return unloaded;
    }
}
