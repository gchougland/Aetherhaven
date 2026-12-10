package com.hexvane.aetherhaven.bridge;

/**
 * Who may raise a bridge where, and from how far away. Engine-free, so the rules can be tested without a server.
 */
public final class BridgeAccess {
    /**
     * How far from the player a marked end may be: the tool's longest use distance (110 in Creative) plus slack for
     * the eye height and a moving player.
     */
    public static final double MAX_MARK_DISTANCE = 118.0;

    private BridgeAccess() {}

    /**
     * May this player put a bridge cell inside a town? Only a member (or the owner) who may place plots. Membership
     * is asked first on purpose: a town's permission lookup answers with a full member's rights for a player it has
     * never heard of, so the permission alone would let a stranger build.
     */
    public static boolean mayBuildInTown(boolean memberOrOwner, boolean mayPlacePlots) {
        return memberOrOwner && mayPlacePlots;
    }

    /**
     * Is the pressed block close enough to the player to have been pressed with the tool? The block comes from the
     * client, so it is never trusted on its own.
     */
    public static boolean withinMarkDistance(double playerX, double playerY, double playerZ, int blockX, int blockY, int blockZ) {
        double dx = blockX + 0.5 - playerX;
        double dy = blockY + 0.5 - playerY;
        double dz = blockZ + 0.5 - playerZ;
        return dx * dx + dy * dy + dz * dz <= MAX_MARK_DISTANCE * MAX_MARK_DISTANCE;
    }
}
