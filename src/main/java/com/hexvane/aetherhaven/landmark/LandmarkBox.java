package com.hexvane.aetherhaven.landmark;

import javax.annotation.Nonnull;

/** An inclusive block box. In a {@link LandmarkType} it is prefab-local; on a {@link LandmarkRecord} it is in world blocks. */
public record LandmarkBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    public LandmarkBox {
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException("box min is above max");
        }
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** This prefab-local box placed at {@code origin} with {@code rotation} quarter turns, in world blocks. */
    @Nonnull
    public LandmarkBox placed(int originX, int originY, int originZ, int rotation) {
        int[] a = LandmarkRotation.toWorld(originX, originY, originZ, rotation, minX, minY, minZ);
        int[] b = LandmarkRotation.toWorld(originX, originY, originZ, rotation, maxX, maxY, maxZ);
        return new LandmarkBox(
            Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
            Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]));
    }
}
