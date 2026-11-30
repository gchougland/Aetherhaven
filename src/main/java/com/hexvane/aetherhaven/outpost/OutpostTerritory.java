package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.math.util.ChunkUtil;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Outpost land: rings of block columns (design 9.4). Pure arithmetic over {@link TownRecord#peekOutposts()}; every
 * method answers "no" at once for a town with no outposts.
 *
 * <p>{@code TownTerritoryClaims} asks these from its three lookups, so everything that asks "whose land is this"
 * knows outpost land. An outpost is never added to the town's claimed chunk list (design 9.3).
 */
public final class OutpostTerritory {
    /** Extra blocks added to a footprint's half diagonal, so the ring always covers the building. */
    public static final int FOOTPRINT_MARGIN = 4;
    /** The region name of the town's own claimed chunks, for {@link #regionOf}. */
    public static final String REGION_TOWN = "town";

    private OutpostTerritory() {}

    // ---- geometry ----

    /** Inside when {@code (x - cx)^2 + (z - cz)^2 <= r^2}. */
    public static boolean inRing(int centreX, int centreZ, int radius, int blockX, int blockZ) {
        long dx = (long) blockX - centreX;
        long dz = (long) blockZ - centreZ;
        return dx * dx + dz * dz <= (long) radius * radius;
    }

    /** True when any block column of the inclusive rectangle lies inside the ring. */
    public static boolean ringTouchesRect(
        int centreX, int centreZ, int radius, int minX, int minZ, int maxX, int maxZ
    ) {
        long nx = Math.max(minX, Math.min(centreX, maxX));
        long nz = Math.max(minZ, Math.min(centreZ, maxZ));
        long dx = nx - centreX;
        long dz = nz - centreZ;
        return dx * dx + dz * dz <= (long) radius * radius;
    }

    /** True when any block column of the chunk lies inside the ring. */
    public static boolean ringTouchesChunk(int centreX, int centreZ, int radius, int chunkX, int chunkZ) {
        return ringTouchesRect(centreX, centreZ, radius,
            ChunkUtil.minBlock(chunkX), ChunkUtil.minBlock(chunkZ), ChunkUtil.maxBlock(chunkX), ChunkUtil.maxBlock(chunkZ));
    }

    /** True when two rings share a block column (their centres are no farther apart than both radii). */
    public static boolean ringsOverlap(int ax, int az, int ar, int bx, int bz, int br) {
        long dx = (long) ax - bx;
        long dz = (long) az - bz;
        long reach = (long) ar + br;
        return dx * dx + dz * dz <= reach * reach;
    }

    /** The footprint's centre column: {@code [x, z]}. */
    @Nonnull
    public static int[] centreOf(@Nonnull LandmarkBox bounds) {
        return new int[] {Math.floorDiv(bounds.minX() + bounds.maxX(), 2), Math.floorDiv(bounds.minZ() + bounds.maxZ(), 2)};
    }

    /**
     * The ring's radius for a stage radius and a footprint: {@code max(stage radius, half diagonal + 4)}, so the ring
     * always covers the building (design 9.1).
     */
    public static int radiusFor(int stageRadius, @Nonnull LandmarkBox bounds) {
        double halfX = (bounds.maxX() - bounds.minX() + 1) / 2.0;
        double halfZ = (bounds.maxZ() - bounds.minZ() + 1) / 2.0;
        int cover = (int) Math.ceil(Math.sqrt(halfX * halfX + halfZ * halfZ)) + FOOTPRINT_MARGIN;
        return Math.max(stageRadius, cover);
    }

    /** The first stage's radius (the Camp), or 0 for a plan with no stages. */
    public static int campRadius(@Nonnull OutpostPlan plan) {
        return plan.stages().isEmpty() ? 0 : plan.stages().get(0).radius();
    }

    /** The widest stage's radius. */
    public static int largestRadius(@Nonnull OutpostPlan plan) {
        int max = 0;
        for (OutpostPlan.Stage stage : plan.stages()) {
            max = Math.max(max, stage.radius());
        }
        return max;
    }

    // ---- one town ----

    /** The town's outpost whose ring holds the block column, or null. */
    @Nullable
    public static OutpostRecord outpostAtBlock(@Nonnull TownRecord town, int blockX, int blockZ) {
        List<OutpostRecord> outposts = town.peekOutposts();
        if (outposts == null) {
            return null;
        }
        for (int i = 0; i < outposts.size(); i++) {
            OutpostRecord o = outposts.get(i);
            if (o.containsColumn(blockX, blockZ)) {
                return o;
            }
        }
        return null;
    }

    public static boolean containsBlock(@Nonnull TownRecord town, int blockX, int blockZ) {
        return town.peekOutposts() != null && outpostAtBlock(town, blockX, blockZ) != null;
    }

    /** The town's outpost with any column in the chunk, or null. */
    @Nullable
    public static OutpostRecord outpostTouchingChunk(@Nonnull TownRecord town, int chunkX, int chunkZ) {
        List<OutpostRecord> outposts = town.peekOutposts();
        if (outposts == null) {
            return null;
        }
        for (int i = 0; i < outposts.size(); i++) {
            OutpostRecord o = outposts.get(i);
            if (o.touchesChunk(chunkX, chunkZ)) {
                return o;
            }
        }
        return null;
    }

    public static boolean touchesChunk(@Nonnull TownRecord town, int chunkX, int chunkZ) {
        return town.peekOutposts() != null && outpostTouchingChunk(town, chunkX, chunkZ) != null;
    }

    /** True when any of the chunks (chunk indices) has a column inside one of the town's rings. */
    public static boolean touchesAnyChunk(@Nonnull TownRecord town, @Nonnull LongSet chunkIndices) {
        if (town.peekOutposts() == null) {
            return false;
        }
        for (long key : chunkIndices) {
            if (outpostTouchingChunk(town, ChunkUtil.xOfChunkIndex(key), ChunkUtil.zOfChunkIndex(key)) != null) {
                return true;
            }
        }
        return false;
    }

    // ---- regions (design 9.4: a plot must lie wholly inside one) ----

    /**
     * Which of the town's regions holds the column: {@link #REGION_TOWN} for its claimed chunks, an outpost's id for
     * a ring, or null for land that is not the town's. Claimed chunks win where both would answer.
     */
    @Nullable
    public static String regionOf(@Nonnull TownRecord town, int blockX, int blockZ) {
        if (com.hexvane.aetherhaven.town.TownTerritoryClaims.containsClaimedChunk(
            town, ChunkUtil.chunkCoordinate(blockX), ChunkUtil.chunkCoordinate(blockZ))) {
            return REGION_TOWN;
        }
        OutpostRecord o = outpostAtBlock(town, blockX, blockZ);
        return o == null ? null : o.id();
    }

    /**
     * The one region that holds every column of the inclusive rectangle, or null when any column is outside the
     * town's land or the rectangle straddles two regions (the town and an outpost, or two outposts).
     */
    @Nullable
    public static String singleRegionOf(@Nonnull TownRecord town, int minX, int minZ, int maxX, int maxZ) {
        String region = null;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                String here = regionOf(town, x, z);
                if (here == null) {
                    return null;
                }
                if (region == null) {
                    region = here;
                } else if (!region.equals(here)) {
                    return null;
                }
            }
        }
        return region;
    }

    // ---- across towns ----

    /** A ring found by {@link #findRingTouching}: its town and outpost. */
    public record Hit(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {}

    /**
     * The first outpost in {@code worldName} with a column inside any of the chunks, or null. Tests every town's
     * rings, the asking town's own included: land may never grow over an outpost.
     */
    @Nullable
    public static Hit findRingTouching(
        @Nonnull Iterable<TownRecord> towns, @Nonnull String worldName, @Nonnull LongSet chunkIndices
    ) {
        for (TownRecord t : towns) {
            List<OutpostRecord> outposts = t.peekOutposts();
            if (outposts == null || !worldName.equals(t.getWorldName())) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                for (long key : chunkIndices) {
                    // The ring a running upgrade will take is held too: land may not grow into it meanwhile.
                    if (o.reservesChunk(ChunkUtil.xOfChunkIndex(key), ChunkUtil.zOfChunkIndex(key))) {
                        return new Hit(t, o);
                    }
                }
            }
        }
        return null;
    }
}
