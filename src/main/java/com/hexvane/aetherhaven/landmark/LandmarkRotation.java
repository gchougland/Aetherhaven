package com.hexvane.aetherhaven.landmark;

import javax.annotation.Nonnull;

/**
 * Prefab rotation arithmetic, in quarter turns (0 to 3 for 0, 90, 180 and 270 degrees of yaw).
 *
 * <p>Measured in the Stage 0 spike S7 on every real outpost site at all four rotations: a cell at {@code local}
 * (prefab cell minus prefab anchor) lands at {@code origin + R(local)}, where R(x, z) is (x, z), (z, -x), (-x, -z)
 * or (-z, x), and y is not turned. A rotatable block inside the prefab ends with yaw {@code authoredYaw + rotation}.
 * So a socket block's position and yaw give back the prefab's origin and rotation, and every socket of one ruin gives
 * the same answer.
 */
public final class LandmarkRotation {
    private LandmarkRotation() {}

    /** A prefab's placement: its origin block (where its anchor landed) and its rotation in quarter turns. */
    public record Placement(int x, int y, int z, int rotation) {}

    public static int normalize(int quarterTurns) {
        return Math.floorMod(quarterTurns, 4);
    }

    /** Degrees (a multiple of 90, negative allowed) to quarter turns; -1 when not a multiple of 90. */
    public static int fromDegrees(int degrees) {
        if (degrees % 90 != 0) {
            return -1;
        }
        return normalize(degrees / 90);
    }

    public static int toDegrees(int quarterTurns) {
        return normalize(quarterTurns) * 90;
    }

    /** {@code local} turned by {@code quarterTurns}. */
    @Nonnull
    public static int[] rotate(int x, int y, int z, int quarterTurns) {
        return switch (normalize(quarterTurns)) {
            case 1 -> new int[] {z, y, -x};
            case 2 -> new int[] {-x, y, -z};
            case 3 -> new int[] {-z, y, x};
            default -> new int[] {x, y, z};
        };
    }

    /** Where a prefab-local cell lands in the world. */
    @Nonnull
    public static int[] toWorld(int originX, int originY, int originZ, int rotation, int localX, int localY, int localZ) {
        int[] r = rotate(localX, localY, localZ, rotation);
        return new int[] {originX + r[0], originY + r[1], originZ + r[2]};
    }

    /**
     * The prefab placement a socket block at {@code (x, y, z)} with block yaw {@code blockQuarterTurns} implies, for
     * a socket authored at {@code socket.localPos} with yaw {@code socket.yaw}.
     */
    @Nonnull
    public static Placement originFromSocket(
        @Nonnull LandmarkType.Socket socket, int x, int y, int z, int blockQuarterTurns
    ) {
        int rotation = normalize(blockQuarterTurns - socket.yawQuarterTurns());
        int[] r = rotate(socket.localX(), socket.localY(), socket.localZ(), rotation);
        return new Placement(x - r[0], y - r[1], z - r[2], rotation);
    }

    /** The socket block's world position and yaw for a prefab placed at {@code placement}: the inverse of the above. */
    @Nonnull
    public static int[] socketInWorld(@Nonnull LandmarkType.Socket socket, @Nonnull Placement placement) {
        int[] at = toWorld(placement.x(), placement.y(), placement.z(), placement.rotation(),
            socket.localX(), socket.localY(), socket.localZ());
        return new int[] {at[0], at[1], at[2], normalize(socket.yawQuarterTurns() + placement.rotation())};
    }
}
