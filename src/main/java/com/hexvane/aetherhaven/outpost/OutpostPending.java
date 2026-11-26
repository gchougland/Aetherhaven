package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;

/**
 * Outpost blocks that wait for a chunk to load: boundary posts still to place, and posts or a standard still to take
 * away after an outpost was given up from afar. The chunks with such work are kept per world, so the chunk load hook
 * is one empty-map check for every world without any.
 */
final class OutpostPending {
    /** World name to the chunk indices with waiting work. A world with none has no entry. */
    private static final ConcurrentHashMap<String, Set<Long>> WAITING = new ConcurrentHashMap<>();
    private static final Set<String> SCHEDULED = ConcurrentHashMap.newKeySet();
    /** Worlds where another waiting chunk began loading while a pass was already scheduled: run one more pass. */
    private static final Set<String> AGAIN = ConcurrentHashMap.newKeySet();
    /** A loading chunk is ready to be read a moment after its load event. */
    private static final long SETTLE_MS = 1_500L;

    private OutpostPending() {}

    static boolean anyWaiting(@Nonnull String worldName) {
        return WAITING.containsKey(worldName);
    }

    /** Works out again which chunks have waiting work. World thread. */
    static void refresh(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        Set<Long> chunks = ConcurrentHashMap.newKeySet();
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm != null) {
            for (TownRecord t : tm.allTowns()) {
                List<OutpostRecord> outposts = t.peekOutposts();
                if (outposts == null || !world.getName().equals(t.getWorldName())) {
                    continue;
                }
                for (OutpostRecord o : outposts) {
                    if (o.hasPendingPosts()) {
                        for (int[] column : o.pendingPosts()) {
                            if (column != null && column.length >= 2) {
                                chunks.add(ChunkUtil.indexChunkFromBlock(column[0], column[1]));
                            }
                        }
                    }
                }
            }
        }
        if (LandmarksFeature.enabled()) {
            for (LandmarkRecord r : LandmarkRegistry.all(world)) {
                OutpostClaimService.cleanupChunks(r, chunks);
            }
        }
        if (chunks.isEmpty()) {
            WAITING.remove(world.getName());
        } else {
            WAITING.put(world.getName(), chunks);
        }
    }

    /** A chunk is loading. Any thread; does nothing unless that chunk has waiting work. */
    static void onChunkLoading(@Nonnull World world, long chunkIndex) {
        if (WAITING.isEmpty()) {
            return;
        }
        Set<Long> chunks = WAITING.get(world.getName());
        if (chunks == null || !chunks.contains(chunkIndex)) {
            return;
        }
        if (!SCHEDULED.add(world.getName())) {
            // A pass is on its way but this chunk may not be ready when it runs: ask for one more after it.
            AGAIN.add(world.getName());
            return;
        }
        schedulePass(world);
    }

    private static void schedulePass(@Nonnull World world) {
        var scheduled = ModScheduler.schedule(() -> world.execute(() -> {
            boolean again = AGAIN.remove(world.getName());
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (plugin != null && world.isAlive()) {
                process(world, plugin);
            }
            if (again && world.isAlive() && WAITING.containsKey(world.getName())) {
                schedulePass(world);
            } else {
                SCHEDULED.remove(world.getName());
            }
        }), SETTLE_MS, TimeUnit.MILLISECONDS);
        if (scheduled == null) {
            SCHEDULED.remove(world.getName());
            AGAIN.remove(world.getName());
        }
    }

    /** Does every piece of waiting work whose chunk is loaded now. World thread. */
    static void process(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm != null) {
            for (TownRecord t : tm.allTowns()) {
                List<OutpostRecord> outposts = t.peekOutposts();
                if (outposts == null || !world.getName().equals(t.getWorldName())) {
                    continue;
                }
                boolean changed = false;
                for (OutpostRecord o : outposts) {
                    changed |= OutpostBorderPosts.placePending(world, o);
                }
                if (changed) {
                    tm.updateTown(t);
                }
            }
        }
        if (LandmarksFeature.enabled()) {
            for (LandmarkRecord r : LandmarkRegistry.all(world)) {
                OutpostClaimService.runCleanup(world, r);
            }
        }
        refresh(world, plugin);
    }

    static void forgetWorld(@Nonnull String worldName) {
        WAITING.remove(worldName);
        SCHEDULED.remove(worldName);
        AGAIN.remove(worldName);
    }
}
