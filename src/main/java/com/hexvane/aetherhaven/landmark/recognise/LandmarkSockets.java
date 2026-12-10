package com.hexvane.aetherhaven.landmark.recognise;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The claim socket of a landmark: the stone footing with an empty pole collar that the mod puts into a recognised
 * ruin, where a Town Standard is later raised. This is what other features read; they need nothing else from the
 * recognition code.
 *
 * <p>The block is {@link #BLOCK_ID}. The cell actually used is saved on the landmark's record (its addon data under
 * {@link #ADDON_NAMESPACE}) together with the block it replaced, and read back with {@link #of}. The cell is normally
 * {@code LandmarkRotation.socketInWorld(type socket, placement)}, but it can sit a few blocks from there when that
 * cell was not a free floor (two of the ruins have a yard of natural ground whose height varies), so always use the
 * saved cell.
 *
 * <p>Using the block (its hint reads "Press [key] to raise a Town Standard") calls the {@link UseHandler} set with
 * {@link #setUseHandler}; while none is set, or when it answers false, the player is told a Town Standard can be
 * raised here once the ruin is cleared.
 */
public final class LandmarkSockets {
    /** The socket block's id. */
    public static final String BLOCK_ID = "Aetherhaven_Landmark_Socket";
    /** The record addon data namespace holding the socket's saved facts. */
    public static final String ADDON_NAMESPACE = "aetherhaven:landmark_socket";
    /** The interaction the socket block runs when it is used. */
    public static final String USE_INTERACTION_ID = "AetherhavenLandmarkSocketUse";

    @Nullable
    private static volatile UseHandler useHandler;

    private LandmarkSockets() {}

    /**
     * A socket as saved on its record.
     *
     * @param yawQuarterTurns the block's yaw, 0 to 3
     * @param socketIndex which of the type's sockets it is
     * @param adopted true when the block was found already standing and only recorded
     * @param replacedBlock the cell the socket replaced (air or a plant; a floor for old sockets), or null when adopted
     * @param clearedAbove a plant cleared above an old socket when it replaced a floor, or null
     * @param placedAt wall clock time, epoch milliseconds
     */
    public record Placed(
        int x, int y, int z, int yawQuarterTurns, int socketIndex, boolean adopted,
        @Nullable String replacedBlock, int replacedRotation, @Nullable String clearedAbove, int clearedAboveRotation,
        long placedAt
    ) {}

    /** The claim handler: what happens when a player uses a socket. Set by the feature that owns claiming. */
    @FunctionalInterface
    public interface UseHandler {
        /**
         * Runs on the world thread.
         *
         * @return true when it dealt with the use (and told the player whatever there was to tell)
         */
        boolean onUse(@Nonnull World world, @Nonnull Ref<EntityStore> player, @Nonnull LandmarkRecord landmark, @Nonnull Placed socket);
    }

    public static void setUseHandler(@Nullable UseHandler handler) {
        useHandler = handler;
    }

    @Nullable
    static UseHandler useHandler() {
        return useHandler;
    }

    /**
     * What pressing the use key on the socket block at this cell does, for the player: the same code the block's
     * interaction runs. World thread only. For admin test commands; a headless test player cannot use a block.
     */
    public static void useAsPlayer(@Nonnull World world, @Nonnull Ref<EntityStore> player, int x, int y, int z) {
        LandmarkSocketUseInteraction.use(world, player, x, y, z);
    }

    /** The socket saved on the record, or null when the ruin has none (not placed yet, or inside a town's land). */
    @Nullable
    public static Placed of(@Nonnull LandmarkRecord record) {
        JsonObject data = record.addonDataView().get(ADDON_NAMESPACE);
        if (data == null || !data.has("cell") || !data.get("cell").isJsonArray()) {
            return null;
        }
        JsonArray cell = data.getAsJsonArray("cell");
        if (cell.size() != 3) {
            return null;
        }
        try {
            return new Placed(
                cell.get(0).getAsInt(), cell.get(1).getAsInt(), cell.get(2).getAsInt(),
                intOr(data, "yaw", 0), intOr(data, "socket", 0), data.has("adopted") && data.get("adopted").getAsBoolean(),
                textOr(data, "replaced"), intOr(data, "replacedRotation", 0),
                textOr(data, "clearedAbove"), intOr(data, "clearedAboveRotation", 0),
                data.has("placedAt") ? data.get("placedAt").getAsLong() : 0L);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Lift a socket or standard placed by an older build, restoring the exact floor it replaced. */
    public static boolean liftFromFloor(@Nonnull World world, @Nonnull LandmarkRecord record, @Nonnull String fixture) {
        Placed p = of(record);
        if (p == null || p.replacedBlock() == null || !SocketPlacer.plainFloorName(p.replacedBlock())) {
            return false;
        }
        SocketPlacer.WorldCells cells = new SocketPlacer.WorldCells(world);
        if (!fixture.equals(cells.blockName(p.x(), p.y(), p.z()))) {
            return false;
        }
        for (int dy = 1; dy <= SocketPlanner.CLEAR_ABOVE; dy++) {
            if (!SocketPlanner.AIR.equals(cells.blockName(p.x(), p.y() + dy, p.z()))) {
                return false;
            }
        }
        int rot = cells.rotationIndex(p.x(), p.y(), p.z());
        if (!ChunkSectionBlockUtil.setBlockByKey(world, p.x(), p.y(), p.z(), p.replacedBlock(), p.replacedRotation(), SocketPlacer.QUIET)) {
            return false;
        }
        if (!ChunkSectionBlockUtil.setBlockByKey(world, p.x(), p.y() + 1, p.z(), fixture, rot, SocketPlacer.QUIET)) {
            ChunkSectionBlockUtil.setBlockByKey(world, p.x(), p.y(), p.z(), fixture, rot, SocketPlacer.QUIET);
            return false;
        }
        Placed lifted = new Placed(p.x(), p.y() + 1, p.z(), p.yawQuarterTurns(), p.socketIndex(), false,
            p.clearedAbove() == null ? SocketPlanner.AIR : p.clearedAbove(), p.clearedAboveRotation(), null, 0, p.placedAt());
        LandmarkRegistry.edit(world, record.id(), edit -> write(edit.addonData(ADDON_NAMESPACE), lifted));
        return true;
    }

    /** Whether the record's saved socket is this cell. */
    public static boolean isSocketCell(@Nonnull LandmarkRecord record, int x, int y, int z) {
        Placed p = of(record);
        return p != null && p.x() == x && p.y() == y && p.z() == z;
    }

    /** The landmark whose saved socket is this cell, or null. World thread only. */
    @Nullable
    public static LandmarkRecord landmarkAt(@Nonnull World world, int x, int y, int z) {
        for (LandmarkRecord r : LandmarkRegistry.at(world, x, y, z)) {
            if (isSocketCell(r, x, y, z)) {
                return r;
            }
        }
        return null;
    }

    /** Writes the socket into a record's addon data object. */
    static void write(@Nonnull JsonObject data, @Nonnull Placed p) {
        JsonArray cell = new JsonArray();
        cell.add(p.x());
        cell.add(p.y());
        cell.add(p.z());
        data.add("cell", cell);
        data.addProperty("yaw", p.yawQuarterTurns());
        data.addProperty("socket", p.socketIndex());
        data.addProperty("adopted", p.adopted());
        if (p.replacedBlock() != null) {
            data.addProperty("replaced", p.replacedBlock());
            data.addProperty("replacedRotation", p.replacedRotation());
        } else {
            data.remove("replaced");
            data.remove("replacedRotation");
        }
        if (p.clearedAbove() != null) {
            data.addProperty("clearedAbove", p.clearedAbove());
            data.addProperty("clearedAboveRotation", p.clearedAboveRotation());
        } else {
            data.remove("clearedAbove");
            data.remove("clearedAboveRotation");
        }
        data.addProperty("placedAt", p.placedAt());
    }

    private static int intOr(@Nonnull JsonObject o, @Nonnull String key, int fallback) {
        return o.has(key) ? o.get(key).getAsInt() : fallback;
    }

    @Nullable
    private static String textOr(@Nonnull JsonObject o, @Nonnull String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }
}
