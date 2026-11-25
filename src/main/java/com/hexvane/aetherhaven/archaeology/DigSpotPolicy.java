package com.hexvane.aetherhaven.archaeology;

import java.util.List;
import java.util.Random;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Where and how many dig spots a town gets. No engine types, so the tests need no server. */
public final class DigSpotPolicy {
    /**
     * A town never has more spots than this standing at once. Each mound is now a whole excavation, so a town gets
     * about one a day (his ruling, 2026-11-24): one each morning, and at most two standing so a missed day is not lost.
     */
    public static final int MAX_ACTIVE = 2;
    /** Spots a town gains each morning, whatever its level. */
    public static final int BASE_PER_MORNING = 1;
    /** A spot nobody dug up is taken away after this many game days. */
    public static final int LIFETIME_DAYS = 2;
    /** Two spots keep at least this many blocks between them, so they never sit in a clump. */
    public static final int MIN_SPACING = 6;
    /** A spot keeps this far from the edge of every plot. */
    public static final int PLOT_MARGIN = 1;

    private static final String[] BUILT_WORDS = {
        "Brick", "Cobble", "Smooth", "Stairs", "Half", "Wall", "Beam", "Roof", "Pillar", "Ornate", "Decorative",
        "Stalactite", "Path", "Tilled", "Farmland"
    };

    /** A flat rectangle of blocks, both ends included. */
    public record Box(int minX, int minZ, int maxX, int maxZ) {
        public boolean contains(int x, int z, int margin) {
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
        }
    }

    /** A block column. */
    public record Cell(int x, int z) {}

    private DigSpotPolicy() {}

    /** Spots a town gains on one morning: one, at every town level. */
    public static int morningTarget(int townLevel) {
        return Math.min(MAX_ACTIVE, BASE_PER_MORNING);
    }

    /** How many of the spots still owed can be placed now without passing the limit. */
    public static int roomFor(int pending, int active) {
        return Math.max(0, Math.min(pending, MAX_ACTIVE - Math.max(0, active)));
    }

    /**
     * True when the town has not had its spots for this game day. Days are negative numbers in this game, so "never"
     * is a null and not a zero. A clock that was set back counts as a new day as well.
     */
    public static boolean isNewDay(@Nullable Long lastSpawnDay, long today) {
        return lastSpawnDay == null || lastSpawnDay != today;
    }

    /** True when a spot made on {@code spawnDay} should be gone. A spot from a day that has not come yet is stale too. */
    public static boolean expired(long spawnDay, long today) {
        return today - spawnDay >= LIFETIME_DAYS || spawnDay > today;
    }

    /** Natural earth only: nothing a player laid as a floor, a road or a field. */
    public static boolean diggableGround(@Nullable String blockId) {
        if (blockId == null || !blockId.startsWith("Soil_")) {
            return false;
        }
        for (String word : BUILT_WORDS) {
            if (blockId.contains(word)) {
                return false;
            }
        }
        return true;
    }

    public static boolean clearOfPlots(int x, int z, @Nonnull List<Box> plots) {
        for (Box plot : plots) {
            if (plot != null && plot.contains(x, z, PLOT_MARGIN)) {
                return false;
            }
        }
        return true;
    }

    public static boolean clearOfSpots(int x, int z, @Nonnull List<Cell> spots) {
        for (Cell spot : spots) {
            if (spot != null && Math.max(Math.abs(spot.x() - x), Math.abs(spot.z() - z)) < MIN_SPACING) {
                return false;
            }
        }
        return true;
    }

    /** Everything about a column that can be judged without looking at the world. */
    public static boolean cellAllowed(
        int x, int z, boolean insideTerritory, @Nonnull List<Box> plots, @Nonnull List<Cell> spots
    ) {
        return insideTerritory && clearOfPlots(x, z, plots) && clearOfSpots(x, z, spots);
    }

    /**
     * A random column in the square around the town charter that reaches the farthest edge of its claims. The caller
     * still has to check that the column is really inside the territory.
     */
    @Nonnull
    public static Cell randomCell(@Nonnull Random random, int centerX, int centerZ, int reachBlocks) {
        int reach = Math.max(1, reachBlocks);
        int span = reach * 2 + 1;
        return new Cell(centerX - reach + random.nextInt(span), centerZ - reach + random.nextInt(span));
    }
}
