package com.hexvane.aetherhaven.archaeology.excavation.core;

import javax.annotation.Nonnull;

/**
 * The few things a pit needs from the world. The game implements it over loaded chunks only (nothing here ever loads a
 * chunk); the tests implement it over a map.
 */
public interface PitWorld {
    /** The id of an empty cell. */
    String EMPTY = "Empty";

    /** True when the chunk holding this column is in memory. */
    boolean loaded(int x, int z);

    /** True when this cell can be read and written: its column and the section holding it are both in memory. */
    default boolean loaded(int x, int y, int z) {
        return loaded(x, z);
    }

    /** The block id in this cell, {@link #EMPTY} for air. */
    @Nonnull
    String blockKey(int x, int y, int z);

    int rotation(int x, int y, int z);

    /** True when the cell is part of a bigger block (a filler cell of a block standing elsewhere). */
    boolean isFiller(int x, int y, int z);

    boolean hasFluid(int x, int y, int z);

    /** True for blocks that keep their own data: chests, benches, signs, anything with a block entity. */
    boolean hasBlockEntity(int x, int y, int z);

    /** Writes one block. Returns false when the chunk is not in memory or the id is unknown. */
    boolean set(int x, int y, int z, @Nonnull String key, int rotation);

    void clearFluid(int x, int y, int z);

    /** True when a player stands inside this box (inclusive block bounds), so the pit must not be filled on them. */
    boolean playerInside(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);

    /** Moves every player standing inside this box to stand at the given cell (feet). */
    void movePlayersOut(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int toX, int toY, int toZ);
}
