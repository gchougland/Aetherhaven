package com.hexvane.aetherhaven.landmark.recognise;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import javax.annotation.Nonnull;

/**
 * Read only blocks for ruin recognition. An implementation over a world must only ever look at chunk sections that
 * are already in memory and must never ask for one to be loaded: a cell in a section that is not loaded answers
 * {@link #NOT_LOADED}, never air, so missing data is not mistaken for damage.
 */
public interface BlockView {
    /** The answer for a cell whose chunk section is not in memory. */
    int NOT_LOADED = Integer.MIN_VALUE;

    /** The block id at the cell, or {@link #NOT_LOADED}. */
    int blockId(int x, int y, int z);

    /** Whether the 32 block section with these section coordinates is in memory. */
    boolean sectionLoaded(int sectionX, int sectionY, int sectionZ);

    /** Whether every section the box touches is in memory. */
    default boolean boxLoaded(@Nonnull LandmarkBox box) {
        for (int sx = box.minX() >> 5; sx <= box.maxX() >> 5; sx++) {
            for (int sy = box.minY() >> 5; sy <= box.maxY() >> 5; sy++) {
                for (int sz = box.minZ() >> 5; sz <= box.maxZ() >> 5; sz++) {
                    if (!sectionLoaded(sx, sy, sz)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
