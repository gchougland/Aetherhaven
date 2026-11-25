package com.hexvane.aetherhaven.archaeology.excavation.core;

import java.util.List;
import java.util.function.IntBinaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Where a pit may open. A pit only ever replaces natural ground, never anything a player built, kept or planted:
 * no plot (with a margin), not near the charter, no block that keeps data (a chest, a bench), no fluid in or beside it,
 * no block that is part of a bigger one, and only soil and rock that nobody shaped. Everything it replaces is stored
 * and put back.
 */
public final class PitRules {
    /** Keep this many blocks between a pit and the edge of every plot. */
    public static final int PLOT_MARGIN = 2;
    /** Keep this many blocks between a pit and the town charter. */
    public static final int CHARTER_CLEARANCE = 6;
    /** Keep this many blocks between two pits. */
    public static final int PIT_SPACING = 3;

    private static final String[] BUILT_WORDS = {
        "Brick", "Cobble", "Smooth", "Stairs", "Half", "Wall", "Beam", "Roof", "Pillar", "Ornate", "Decorative",
        "Stalactite", "Path", "Tilled", "Farmland", "Polished", "Slab", "Tile", "Fence", "Carved", "Paved", "Planks"
    };

    /** Why a place was refused, or {@link #OK}. */
    public enum Refusal {
        OK,
        NOT_LOADED,
        CROSSES_CHUNK,
        OUTSIDE_TERRITORY,
        PLOT,
        CHARTER,
        OTHER_PIT,
        NOT_LEVEL,
        BUILT_BLOCK,
        BLOCK_ENTITY,
        FLUID,
        NOT_CLEAR_ABOVE
    }

    /** What a place is judged against, besides the blocks. */
    public record Context(
        @Nonnull List<DigBox> plots,
        int charterX,
        int charterZ,
        @Nonnull List<PitLayout> otherPits,
        @Nonnull IntBinaryOperator territory
    ) {
        /** True when the column is inside the town's territory. */
        boolean inTerritory(int x, int z) {
            return territory.applyAsInt(x, z) != 0;
        }
    }

    /** A plot footprint, both ends included. */
    public record DigBox(int minX, int minZ, int maxX, int maxZ) {
        boolean near(@Nonnull PitLayout pit, int margin) {
            return pit.maxX() >= minX - margin && pit.x0() <= maxX + margin && pit.maxZ() >= minZ - margin
                && pit.z0() <= maxZ + margin;
        }
    }

    private PitRules() {}

    /** Natural soil or rock that nobody shaped: may become part of a pit and is put back afterwards. */
    public static boolean naturalGround(@Nullable String blockId) {
        if (blockId == null || !(blockId.startsWith("Soil_") || blockId.startsWith("Rock_"))) {
            return false;
        }
        for (String word : BUILT_WORDS) {
            if (blockId.contains(word)) {
                return false;
            }
        }
        return true;
    }

    /** A wild plant that may stand on a pit's ground: recorded, cleared and put back. Crops are never touched. */
    public static boolean wildPlant(@Nullable String blockId) {
        return blockId != null && blockId.startsWith("Plant_") && !blockId.contains("Crop") && !blockId.contains("Sapling");
    }

    /**
     * Judges one place. {@code moundKey} is the dig spot's block id, allowed in the one cell above the ground where the
     * mound stands (or null when no mound is placed yet).
     */
    @Nonnull
    public static Refusal check(@Nonnull PitWorld world, @Nonnull PitLayout pit, @Nonnull Context context, @Nullable String moundKey) {
        if (!pit.withinOneChunk()) {
            return Refusal.CROSSES_CHUNK;
        }
        if (!world.loaded(pit.x0(), pit.z0())) {
            return Refusal.NOT_LOADED;
        }
        for (int x = pit.x0(); x <= pit.maxX(); x++) {
            for (int z = pit.z0(); z <= pit.maxZ(); z++) {
                if (!context.inTerritory(x, z)) {
                    return Refusal.OUTSIDE_TERRITORY;
                }
            }
        }
        for (DigBox plot : context.plots()) {
            if (plot != null && plot.near(pit, PLOT_MARGIN)) {
                return Refusal.PLOT;
            }
        }
        if (pit.distanceTo(context.charterX(), context.charterZ()) < CHARTER_CLEARANCE) {
            return Refusal.CHARTER;
        }
        for (PitLayout other : context.otherPits()) {
            if (other != null && !other.equals(pit) && distance(pit, other) < PIT_SPACING) {
                return Refusal.OTHER_PIT;
            }
        }
        for (int[] cell : pit.cells()) {
            int x = cell[0];
            int y = cell[1];
            int z = cell[2];
            int row = cell[4];
            String key = world.blockKey(x, y, z);
            if (world.hasBlockEntity(x, y, z)) {
                return Refusal.BLOCK_ENTITY;
            }
            if (world.isFiller(x, y, z)) {
                return row == Board.ABOVE_ROW ? Refusal.NOT_CLEAR_ABOVE : Refusal.BUILT_BLOCK;
            }
            if (world.hasFluid(x, y, z)) {
                return Refusal.FLUID;
            }
            if (row == Board.ABOVE_ROW) {
                boolean mound = moundKey != null && moundKey.equals(key);
                if (!mound && !PitWorld.EMPTY.equals(key) && !wildPlant(key)) {
                    return Refusal.NOT_CLEAR_ABOVE;
                }
                // Nothing tall may stand over a pit cell: a two-cell plant or anything else would be cut in half.
                if (!PitWorld.EMPTY.equals(world.blockKey(x, y + 1, z))) {
                    return Refusal.NOT_CLEAR_ABOVE;
                }
            } else if (PitWorld.EMPTY.equals(key)) {
                return row == 0 ? Refusal.NOT_LEVEL : Refusal.BUILT_BLOCK;
            } else if (!naturalGround(key)) {
                return Refusal.BUILT_BLOCK;
            }
        }
        // No fluid beside the pit either, so nothing can flow in once it is dug.
        for (int x = pit.x0() - 1; x <= pit.maxX() + 1; x++) {
            for (int z = pit.z0() - 1; z <= pit.maxZ() + 1; z++) {
                if (pit.containsColumn(x, z)) {
                    continue;
                }
                for (int y = pit.minY(); y <= pit.maxY(); y++) {
                    if (world.hasFluid(x, y, z)) {
                        return Refusal.FLUID;
                    }
                }
            }
        }
        return Refusal.OK;
    }

    static int distance(@Nonnull PitLayout a, @Nonnull PitLayout b) {
        int dx = Math.max(0, Math.max(a.x0() - b.maxX(), b.x0() - a.maxX()));
        int dz = Math.max(0, Math.max(a.z0() - b.maxZ(), b.z0() - a.maxZ()));
        return Math.max(dx, dz);
    }
}
