package com.hexvane.aetherhaven.landmark.recognise;

import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Chooses the one cell of a recognised ruin where the claim socket goes. No engine types, so the rules are unit
 * tested as they run.
 *
 * <p>The type lists a first choice and a fallback, each a floor cell in the ruin's local frame. Two of the four ruins
 * have a paved court, so their cells are stone; the other two have a yard of natural ground, whose height differs
 * from ruin to ruin, so a socket may move a few blocks to find the floor:
 * <ol>
 *   <li>If a socket block already stands anywhere a socket could have been put, it is taken as this ruin's socket and
 *       nothing is placed. This is what keeps a ruin at one socket for ever, even when the record was lost.</li>
 *   <li>Otherwise each socket is tried in turn: its own cell first, then cells up to {@link #REACH_UP_DOWN} blocks up
 *       or down and {@link #REACH_SIDEWAYS} blocks sideways, nearest first.</li>
 *   <li>A cell is taken only if it holds a plain floor block ({@link Cells#plainFloor}), has no block data of its
 *       own, is not in a column the ruin's dirt path can pave, and has {@link #CLEAR_ABOVE} cells of air above it. On
 *       a second pass one tuft of grass directly above is allowed and is cleared with the swap.</li>
 * </ol>
 */
public final class SocketPlanner {
    public static final int REACH_SIDEWAYS = 2;
    public static final int REACH_UP_DOWN = 4;
    /** Free cells needed above the footing, so a standard can be raised on it. */
    public static final int CLEAR_ABOVE = 5;
    /** The name a cell of air answers with. */
    public static final String AIR = "Empty";

    private SocketPlanner() {}

    /** The world as the planner needs it. Reads only loaded cells. */
    public interface Cells {
        /** The block's id name, {@link #AIR} for air, or null when the cell's chunk section is not loaded. */
        @Nullable
        String blockName(int x, int y, int z);

        /** The block's rotation index, to put it back the same way. */
        int rotationIndex(int x, int y, int z);

        /** Whether the cell carries block data (a chest, a spawner, a machine, anything with a component). */
        boolean hasBlockData(int x, int y, int z);

        /** Whether the named block is a plain full cube that a floor is made of and that carries no data by type. */
        boolean plainFloor(@Nonnull String blockName);

        /** Whether the named block is a small ground plant that may be cleared from above the footing. */
        boolean smallPlant(@Nonnull String blockName);
    }

    /** Tells which prefab-local columns the ruin's dirt path can pave. */
    @FunctionalInterface
    public interface Avoid {
        boolean column(int localX, int localZ);
    }

    public enum Kind {
        /** Swap the floor block at the cell for the socket. */
        PLACE,
        /** A socket block is already there: record it, place nothing. */
        ADOPT,
        /** No cell fits: place nothing now. */
        NONE,
        /** Part of the search area is not loaded: decide later. */
        NOT_LOADED
    }

    /**
     * @param socketIndex the socket's place in the type's list
     * @param yaw the socket block's yaw in quarter turns
     * @param replaced the floor block the socket takes the place of (null unless {@link Kind#PLACE})
     * @param clearedAbove the grass tuft directly above that is cleared with the swap, or null
     */
    public record Plan(
        @Nonnull Kind kind, int socketIndex, int x, int y, int z, int yaw,
        @Nullable String replaced, int replacedRotation, @Nullable String clearedAbove, int clearedAboveRotation
    ) {
        /** PLACE identifies a supporting floor; ADOPT identifies the socket already standing above it. */
        public int socketY() {
            return kind == Kind.PLACE ? y + 1 : y;
        }

        static Plan of(@Nonnull Kind kind) {
            return new Plan(kind, -1, 0, 0, 0, 0, null, 0, null, 0);
        }
    }

    /** One step of the search around a socket, in the ruin's local frame. */
    private record Step(int dx, int dy, int dz) {}

    private static final List<Step> STEPS = steps();

    private static List<Step> steps() {
        List<Step> out = new ArrayList<>();
        for (int dx = -REACH_SIDEWAYS; dx <= REACH_SIDEWAYS; dx++) {
            for (int dz = -REACH_SIDEWAYS; dz <= REACH_SIDEWAYS; dz++) {
                for (int dy = -REACH_UP_DOWN; dy <= REACH_UP_DOWN; dy++) {
                    out.add(new Step(dx, dy, dz));
                }
            }
        }
        // The socket's own cell first; then the same height before another height (a paved court is level, and a
        // yard of natural ground is nearly so), nearer before farther, up before down.
        out.sort((a, b) -> {
            int c = Integer.compare(Math.abs(a.dy), Math.abs(b.dy));
            if (c != 0) {
                return c;
            }
            c = Integer.compare(a.dx * a.dx + a.dz * a.dz, b.dx * b.dx + b.dz * b.dz);
            if (c != 0) {
                return c;
            }
            c = Integer.compare(b.dy, a.dy);
            if (c != 0) {
                return c;
            }
            c = Integer.compare(a.dx, b.dx);
            return c != 0 ? c : Integer.compare(a.dz, b.dz);
        });
        return List.copyOf(out);
    }

    /**
     * @param sockets the type's sockets, first choice first
     * @param placement the recognised ruin's origin and rotation
     * @param avoid the columns the ruin's dirt path can pave
     * @param socketBlock the socket block's id name
     */
    @Nonnull
    public static Plan plan(
        @Nonnull List<LandmarkType.Socket> sockets,
        @Nonnull LandmarkRotation.Placement placement,
        @Nonnull Avoid avoid,
        @Nonnull String socketBlock,
        @Nonnull Cells cells
    ) {
        // 1. A socket that is already there, anywhere one could have been put.
        boolean unloaded = false;
        for (int s = 0; s < sockets.size(); s++) {
            LandmarkType.Socket socket = sockets.get(s);
            for (Step step : STEPS) {
                int[] w = world(placement, socket, step);
                // Include the cell above the upper limit where a new socket may stand.
                if (step.dy == REACH_UP_DOWN && socketBlock.equals(cells.blockName(w[0], w[1] + 1, w[2]))) {
                    return new Plan(Kind.ADOPT, s, w[0], w[1] + 1, w[2], yaw(socket, placement), null, 0, null, 0);
                }
                String name = cells.blockName(w[0], w[1], w[2]);
                if (name == null) {
                    unloaded = true;
                } else if (name.equals(socketBlock)) {
                    return new Plan(Kind.ADOPT, s, w[0], w[1], w[2], yaw(socket, placement), null, 0, null, 0);
                }
            }
        }
        if (unloaded) {
            return Plan.of(Kind.NOT_LOADED);
        }
        // 2. The first cell that fits, strict pass before the pass that may clear a tuft of grass.
        for (int s = 0; s < sockets.size(); s++) {
            LandmarkType.Socket socket = sockets.get(s);
            for (int pass = 0; pass < 2; pass++) {
                for (Step step : STEPS) {
                    if (avoid.column(socket.localX() + step.dx, socket.localZ() + step.dz)) {
                        continue;
                    }
                    int[] w = world(placement, socket, step);
                    Plan plan = tryCell(cells, s, socket, placement, w[0], w[1], w[2], pass == 1);
                    if (plan != null) {
                        return plan;
                    }
                }
            }
        }
        return Plan.of(Kind.NONE);
    }

    @Nullable
    private static Plan tryCell(
        @Nonnull Cells cells, int index, @Nonnull LandmarkType.Socket socket, @Nonnull LandmarkRotation.Placement placement,
        int x, int y, int z, boolean mayClearPlant
    ) {
        String floor = cells.blockName(x, y, z);
        if (floor == null || floor.equals(AIR) || !cells.plainFloor(floor) || cells.hasBlockData(x, y, z)) {
            return null;
        }
        String cleared = null;
        int clearedRotation = 0;
        for (int up = 1; up <= CLEAR_ABOVE; up++) {
            String above = cells.blockName(x, y + up, z);
            if (above == null) {
                return null;
            }
            if (above.equals(AIR)) {
                continue;
            }
            if (up == 1 && mayClearPlant && cells.smallPlant(above) && !cells.hasBlockData(x, y + 1, z)) {
                cleared = above;
                clearedRotation = cells.rotationIndex(x, y + 1, z);
                continue;
            }
            return null;
        }
        return new Plan(Kind.PLACE, index, x, y, z, yaw(socket, placement), floor, cells.rotationIndex(x, y, z), cleared, clearedRotation);
    }

    private static int[] world(@Nonnull LandmarkRotation.Placement p, @Nonnull LandmarkType.Socket socket, @Nonnull Step step) {
        return LandmarkRotation.toWorld(p.x(), p.y(), p.z(), p.rotation(),
            socket.localX() + step.dx, socket.localY() + step.dy, socket.localZ() + step.dz);
    }

    private static int yaw(@Nonnull LandmarkType.Socket socket, @Nonnull LandmarkRotation.Placement placement) {
        return LandmarkRotation.normalize(socket.yawQuarterTurns() + placement.rotation());
    }
}
