package com.hexvane.aetherhaven.lots;

import javax.annotation.Nonnull;

/** An axis-aligned box of block cells with inclusive bounds. */
public record LotBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** True when the two boxes share at least one column, whatever their heights. */
    public boolean sharesColumnWith(@Nonnull LotBox o) {
        return sharesColumnWith(o.minX, o.minZ, o.maxX, o.maxZ);
    }

    public boolean sharesColumnWith(int oMinX, int oMinZ, int oMaxX, int oMaxZ) {
        return minX <= oMaxX && maxX >= oMinX && minZ <= oMaxZ && maxZ >= oMinZ;
    }

    public int height() {
        return maxY - minY + 1;
    }
}
