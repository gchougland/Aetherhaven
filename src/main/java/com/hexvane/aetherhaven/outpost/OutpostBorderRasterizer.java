package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.math.util.ChunkUtil;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * Draws an outpost's ring on the map (design 9.5). The town border overlay paints town edges per map chunk into the
 * tiles it sends each player; this adds the circle to the same tiles: {@code TownBorderMapRenderer} asks
 * {@link #addRingChunks} which chunks the circles cross and {@link #ringPixels} which pixels of one chunk to paint in
 * the town's border colour. Pure arithmetic; nothing to do for a town with no outposts.
 */
public final class OutpostBorderRasterizer {
    /** Half the line's width in blocks, at least; widened when a map pixel covers more than a block. */
    private static final float MIN_HALF_THICKNESS = 0.75f;

    private OutpostBorderRasterizer() {}

    /** Adds every chunk (chunk index) that one of the town's outpost circles passes through. */
    public static void addRingChunks(@Nonnull TownRecord town, @Nonnull LongSet out) {
        List<OutpostRecord> outposts = town.peekOutposts();
        if (outposts == null) {
            return;
        }
        for (OutpostRecord o : outposts) {
            addRingChunks(o.centreX(), o.centreZ(), o.radius(), out);
        }
    }

    static void addRingChunks(int centreX, int centreZ, int radius, @Nonnull LongSet out) {
        int minCx = ChunkUtil.chunkCoordinate(centreX - radius - 1);
        int maxCx = ChunkUtil.chunkCoordinate(centreX + radius + 1);
        int minCz = ChunkUtil.chunkCoordinate(centreZ - radius - 1);
        int maxCz = ChunkUtil.chunkCoordinate(centreZ + radius + 1);
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (circleCrossesChunk(centreX, centreZ, radius, cx, cz)) {
                    out.add(ChunkUtil.indexChunk(cx, cz));
                }
            }
        }
    }

    /** True when the circle's line (not just its inside) passes through the chunk, with a block of slack. */
    static boolean circleCrossesChunk(int centreX, int centreZ, int radius, int chunkX, int chunkZ) {
        int minX = ChunkUtil.minBlock(chunkX);
        int minZ = ChunkUtil.minBlock(chunkZ);
        int maxX = ChunkUtil.maxBlock(chunkX);
        int maxZ = ChunkUtil.maxBlock(chunkZ);
        if (!OutpostTerritory.ringTouchesRect(centreX, centreZ, radius + 1, minX, minZ, maxX, maxZ)) {
            return false; // wholly outside
        }
        // Wholly inside when the farthest corner is well inside the circle.
        long fx = Math.max(Math.abs((long) minX - centreX), Math.abs((long) maxX - centreX));
        long fz = Math.max(Math.abs((long) minZ - centreZ), Math.abs((long) maxZ - centreZ));
        long inner = Math.max(0, radius - 1);
        return fx * fx + fz * fz >= inner * inner;
    }

    /**
     * The pixels of one map chunk that the town's outpost circles pass through, as indices {@code py * width + px}.
     *
     * @param width the tile's width in pixels (one tile shows one 32 block chunk)
     */
    @Nonnull
    public static int[] ringPixels(@Nonnull TownRecord town, int mapChunkX, int mapChunkZ, int width, int height) {
        List<OutpostRecord> outposts = town.peekOutposts();
        if (outposts == null || width <= 0 || height <= 0) {
            return new int[0];
        }
        IntArrayList out = new IntArrayList();
        for (OutpostRecord o : outposts) {
            if (circleCrossesChunk(o.centreX(), o.centreZ(), o.radius(), mapChunkX, mapChunkZ)) {
                ringPixels(o.centreX(), o.centreZ(), o.radius(), mapChunkX, mapChunkZ, width, height, out);
            }
        }
        return out.toIntArray();
    }

    static void ringPixels(
        int centreX, int centreZ, int radius, int mapChunkX, int mapChunkZ, int width, int height, @Nonnull IntArrayList out
    ) {
        float blocksPerPixelX = 32.0f / width;
        float blocksPerPixelZ = 32.0f / height;
        float half = Math.max(MIN_HALF_THICKNESS, Math.max(blocksPerPixelX, blocksPerPixelZ) * 0.75f);
        // The ring's edge runs along the outside of its outermost columns: column centres are at +0.5.
        float cx = centreX + 0.5f;
        float cz = centreZ + 0.5f;
        float edge = radius + 0.5f;
        float originX = ChunkUtil.minBlock(mapChunkX);
        float originZ = ChunkUtil.minBlock(mapChunkZ);
        for (int py = 0; py < height; py++) {
            float wz = originZ + (py + 0.5f) * blocksPerPixelZ;
            float dz = wz - cz;
            for (int px = 0; px < width; px++) {
                float wx = originX + (px + 0.5f) * blocksPerPixelX;
                float dx = wx - cx;
                float d = (float) Math.sqrt(dx * dx + dz * dz);
                if (Math.abs(d - edge) <= half) {
                    out.add(py * width + px);
                }
            }
        }
    }
}
