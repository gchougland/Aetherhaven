package com.hexvane.aetherhaven.shopdisplay;

import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Which way a display faces and where a customer stands at it, in the same turn the copies on it use
 * ({@link com.hexvane.aetherhaven.tenancy.TenancyDisplays#place}). A display's front is its model's +Z at the default
 * facing (the shipped counter, shelf and stand open that way; the Corner Shop's own shelves face into the room at
 * Ninety and TwoSeventy only under this rule). Pure, so the four facings are proven by a unit test.
 */
public final class ShopDisplayGeometry {
    private ShopDisplayGeometry() {}

    /** The horizontal step from the display to the cell in front of it. */
    @Nonnull
    public static Vector3i front(@Nonnull Rotation yaw) {
        return PrefabLocalOffset.rotate(yaw, 0, 0, 1);
    }

    /**
     * Where a customer may stand, best first: the cell in front, then the cells either side. Never the cell behind,
     * which is the seller's side.
     */
    @Nonnull
    public static List<Vector3i> standOffsets(@Nonnull Rotation yaw) {
        return standOffsets(yaw, List.of(new Vector3i(0, 0, 0)));
    }

    /**
     * Where a customer may stand at a display that covers several cells ({@code footprint}: offsets from its main cell,
     * the main cell included), best first: the free cells along its front, nearest the main cell first, then those
     * along its two ends. Never a cell of the display, never one behind it.
     */
    @Nonnull
    public static List<Vector3i> standOffsets(@Nonnull Rotation yaw, @Nonnull List<Vector3i> footprint) {
        Vector3i f = front(yaw);
        Vector3i side = PrefabLocalOffset.rotate(yaw, 1, 0, 0);
        java.util.Set<Long> covered = new java.util.HashSet<>();
        List<Vector3i> base = new java.util.ArrayList<>();
        for (Vector3i c : footprint) {
            covered.add(key(c.x, c.z));
            if (c.y == 0) {
                base.add(c);
            }
        }
        if (base.isEmpty()) {
            base.add(new Vector3i(0, 0, 0));
            covered.add(key(0, 0));
        }
        base.sort(java.util.Comparator.comparingInt(c -> Math.abs(c.x) + Math.abs(c.z)));
        java.util.LinkedHashSet<Long> seen = new java.util.LinkedHashSet<>();
        List<Vector3i> out = new java.util.ArrayList<>();
        for (Vector3i b : base) {
            add(out, seen, covered, b.x + f.x, b.z + f.z);
        }
        for (Vector3i b : base) {
            add(out, seen, covered, b.x + side.x, b.z + side.z);
            add(out, seen, covered, b.x - side.x, b.z - side.z);
        }
        return out;
    }

    private static void add(List<Vector3i> out, java.util.Set<Long> seen, java.util.Set<Long> covered, int x, int z) {
        long k = key(x, z);
        if (!covered.contains(k) && seen.add(k)) {
            out.add(new Vector3i(x, 0, z));
        }
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    /** The yaw a body at the stand cell turns to face the display, in the convention of the villagers' body yaw. */
    public static float faceYaw(double fromX, double fromZ, double displayX, double displayZ) {
        return (float) (Math.atan2(displayX - fromX, displayZ - fromZ) + Math.PI);
    }
}
