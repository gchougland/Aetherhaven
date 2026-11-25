package com.hexvane.aetherhaven.archaeology.excavation.core;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * Where a pit lies: its north-west column and the height of its top dig layer (the old ground surface). Every pit lies
 * within one chunk, so it is always either wholly in memory or wholly not.
 */
public record PitLayout(int x0, int z0, int topY) {
    /** Blocks in a chunk along one side. */
    public static final int CHUNK = 32;

    public int maxX() {
        return x0 + Board.WIDTH - 1;
    }

    public int maxZ() {
        return z0 + Board.LENGTH - 1;
    }

    /** The y of a board row. Row {@link Board#ABOVE_ROW} is one above the old surface. */
    public int y(int row) {
        return topY - row;
    }

    public int minY() {
        return y(Board.BED_ROW);
    }

    public int maxY() {
        return y(Board.ABOVE_ROW);
    }

    /** True when the block is one of the pit's cells. */
    public boolean contains(int x, int y, int z) {
        return x >= x0 && x <= maxX() && z >= z0 && z <= maxZ() && y >= minY() && y <= maxY();
    }

    /** True when the column is one of the pit's. */
    public boolean containsColumn(int x, int z) {
        return x >= x0 && x <= maxX() && z >= z0 && z <= maxZ();
    }

    public int column(int x, int z) {
        return Board.column(x - x0, z - z0);
    }

    public int row(int y) {
        return topY - y;
    }

    public boolean withinOneChunk() {
        return Math.floorDiv(x0, CHUNK) == Math.floorDiv(maxX(), CHUNK) && Math.floorDiv(z0, CHUNK) == Math.floorDiv(maxZ(), CHUNK);
    }

    /** Every cell of the pit, column by column, top row first. */
    @Nonnull
    public List<int[]> cells() {
        List<int[]> out = new ArrayList<>();
        for (int c = 0; c < Board.WIDTH * Board.LENGTH; c++) {
            for (int row = Board.ABOVE_ROW; row <= Board.BED_ROW; row++) {
                out.add(new int[] {x0 + Board.dx(c), y(row), z0 + Board.dz(c), c, row});
            }
        }
        return out;
    }

    /** Steps between this pit and a column outside it (0 when inside). */
    public int distanceTo(int x, int z) {
        int dx = x < x0 ? x0 - x : Math.max(0, x - maxX());
        int dz = z < z0 ? z0 - z : Math.max(0, z - maxZ());
        return Math.max(dx, dz);
    }

    /** Every placement of a pit whose columns include the given column, in a fixed order. */
    @Nonnull
    public static List<PitLayout> around(int x, int z, int topY) {
        List<PitLayout> out = new ArrayList<>();
        for (int oz = 0; oz < Board.LENGTH; oz++) {
            for (int ox = 0; ox < Board.WIDTH; ox++) {
                out.add(new PitLayout(x - ox, z - oz, topY));
            }
        }
        return out;
    }
}
