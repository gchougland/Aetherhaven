package com.hexvane.aetherhaven.floatinggift;

import com.hypixel.hytale.math.shape.Box;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** Geometry for projectiles striking a floating gift: a moving box swept along one tick of travel. */
public final class FloatingGiftProjectileHits {
    private FloatingGiftProjectileHits() {}

    /**
     * Whether a projectile whose local box is {@code projectileBox} touches {@code giftBox} (world space, already padded)
     * anywhere on its way from {@code from} to {@code to}. A fast shot crosses a gift between two ticks, so testing only
     * where it stops would miss it.
     */
    public static boolean sweptBoxHits(
        @Nonnull Vector3d from,
        @Nonnull Vector3d to,
        @Nonnull Box projectileBox,
        @Nonnull Box giftBox
    ) {
        // Minkowski sum: grow the gift by the projectile's box, then trace the projectile's origin as a point.
        double minX = giftBox.min.x - projectileBox.max.x;
        double minY = giftBox.min.y - projectileBox.max.y;
        double minZ = giftBox.min.z - projectileBox.max.z;
        double maxX = giftBox.max.x - projectileBox.min.x;
        double maxY = giftBox.max.y - projectileBox.min.y;
        double maxZ = giftBox.max.z - projectileBox.min.z;
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            // A negative pad larger than the gift leaves nothing to hit.
            return false;
        }
        double[] t = {0.0, 1.0};
        return clip(from.x, to.x - from.x, minX, maxX, t)
            && clip(from.y, to.y - from.y, minY, maxY, t)
            && clip(from.z, to.z - from.z, minZ, maxZ, t);
    }

    private static boolean clip(double start, double delta, double min, double max, double[] t) {
        if (Math.abs(delta) < 1.0e-12) {
            return start >= min && start <= max;
        }
        double a = (min - start) / delta;
        double b = (max - start) / delta;
        if (a > b) {
            double swap = a;
            a = b;
            b = swap;
        }
        t[0] = Math.max(t[0], a);
        t[1] = Math.min(t[1], b);
        return t[0] <= t[1];
    }

    /** {@code local} moved to {@code origin} and grown by {@code pad} on every side. */
    @Nonnull
    public static Box worldBox(@Nonnull Vector3d origin, @Nonnull Box local, double pad) {
        return new Box(
            origin.x + local.min.x - pad,
            origin.y + local.min.y - pad,
            origin.z + local.min.z - pad,
            origin.x + local.max.x + pad,
            origin.y + local.max.y + pad,
            origin.z + local.max.z + pad
        );
    }
}
