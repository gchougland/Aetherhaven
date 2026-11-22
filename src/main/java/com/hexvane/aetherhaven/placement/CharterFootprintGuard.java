package com.hexvane.aetherhaven.placement;

import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.math.util.FastRandom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferCall;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Keeps buildings off the town charter. The charter model stands more than three blocks tall, so the block and its
 * filler cells above are all protected, plus the block it stands on. A building is checked against its footprint and
 * against every cell its prefab lists, air included, because the paste clears those cells too.
 */
public final class CharterFootprintGuard {
    /** Cells the charter occupies from its own block upward (its model is 3.32 blocks tall). */
    public static final int CHARTER_HEIGHT = 4;

    /** Listed-cell extent of a prefab per rotation, relative to its origin: {minX, minY, minZ, maxX, maxY, maxZ}. */
    private static final Map<IPrefabBuffer, int[][]> PASTE_EXTENT = new WeakHashMap<>();

    private CharterFootprintGuard() {}

    /** True when the box touches the charter at {@code (x, y, z)}: its column, from the block below to its top. */
    public static boolean boxCoversCharter(@Nonnull PlotFootprintRecord box, int x, int y, int z) {
        return x >= box.getMinX() && x <= box.getMaxX()
            && z >= box.getMinZ() && z <= box.getMaxZ()
            && box.getMaxY() >= y - 1 && box.getMinY() <= y + CHARTER_HEIGHT - 1;
    }

    /** True when the box touches this town's charter. */
    public static boolean boxCoversCharter(@Nonnull PlotFootprintRecord box, @Nonnull TownRecord town) {
        return boxCoversCharter(box, town.getCharterX(), town.getCharterY(), town.getCharterZ());
    }

    /**
     * True when a building with this footprint, pasted from {@code buffer} at {@code origin}, would touch the town's
     * charter.
     */
    public static boolean buildingCoversCharter(
        @Nonnull TownRecord town,
        @Nonnull PlotFootprintRecord footprint,
        @Nullable IPrefabBuffer buffer,
        @Nonnull Vector3i origin,
        @Nonnull Rotation yaw
    ) {
        if (boxCoversCharter(footprint, town)) {
            return true;
        }
        PlotFootprintRecord paste = buffer == null ? null : pasteBox(buffer, origin, yaw);
        return paste != null && boxCoversCharter(paste, town);
    }

    /** True when any cell of a charter standing at {@code (x, y, z)} would be inside one of the town's plots. */
    public static boolean charterInsideAnyPlot(@Nonnull TownRecord town, int x, int y, int z) {
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot != null && boxCoversCharter(plot.toFootprint(), x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /** World box of every cell the prefab lists at this origin and rotation, or null for an empty prefab. */
    @Nullable
    static PlotFootprintRecord pasteBox(@Nonnull IPrefabBuffer buffer, @Nonnull Vector3i origin, @Nonnull Rotation yaw) {
        int[] local = localExtent(buffer, yaw);
        if (local == null) {
            return null;
        }
        return new PlotFootprintRecord(
            origin.x + local[0], origin.y + local[1], origin.z + local[2],
            origin.x + local[3], origin.y + local[4], origin.z + local[5]
        );
    }

    @Nullable
    private static int[] localExtent(@Nonnull IPrefabBuffer buffer, @Nonnull Rotation yaw) {
        int index = yaw.ordinal();
        synchronized (PASTE_EXTENT) {
            int[][] byYaw = PASTE_EXTENT.get(buffer);
            if (byYaw != null && byYaw[index] != null) {
                return byYaw[index][0] == Integer.MAX_VALUE ? null : byYaw[index];
            }
        }
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        PrefabBufferCall call = new PrefabBufferCall(new FastRandom(), PrefabRotation.fromRotation(yaw));
        buffer.forEach(
            IPrefabBuffer.iterateAllColumns(),
            (x, y, z, blockId, holder, supportValue, blockRotation, filler, t, fluidId, fluidLevel) -> {
                b[0] = Math.min(b[0], x);
                b[1] = Math.min(b[1], y);
                b[2] = Math.min(b[2], z);
                b[3] = Math.max(b[3], x);
                b[4] = Math.max(b[4], y);
                b[5] = Math.max(b[5], z);
            },
            null,
            null,
            call
        );
        synchronized (PASTE_EXTENT) {
            int[][] byYaw = PASTE_EXTENT.computeIfAbsent(buffer, k -> new int[Rotation.values().length][]);
            byYaw[index] = b;
        }
        return b[0] == Integer.MAX_VALUE ? null : b;
    }
}
