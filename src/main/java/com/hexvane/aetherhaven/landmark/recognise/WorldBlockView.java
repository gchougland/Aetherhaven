package com.hexvane.aetherhaven.landmark.recognise;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Blocks of a world's loaded chunk sections. It asks the chunk store only for sections already in memory
 * ({@code getChunkSectionReference} answers null for the rest and starts no load), so it never loads or generates
 * anything. Use on the world thread, and throw it away at the end of the tick: it remembers the last section it read.
 */
final class WorldBlockView implements BlockView {
    private final ChunkStore chunks;
    private final Store<ChunkStore> store;
    private int lastX = Integer.MIN_VALUE;
    private int lastY;
    private int lastZ;
    @Nullable
    private BlockSection last;

    WorldBlockView(@Nonnull World world) {
        this.chunks = world.getChunkStore();
        this.store = chunks.getStore();
    }

    @Nullable
    BlockSection section(int sx, int sy, int sz) {
        if (sx == lastX && sy == lastY && sz == lastZ) {
            return last;
        }
        Ref<ChunkStore> ref = chunks.getChunkSectionReference(sx, sy, sz);
        BlockSection section = ref == null || !ref.isValid() ? null : store.getComponent(ref, BlockSection.getComponentType());
        lastX = sx;
        lastY = sy;
        lastZ = sz;
        last = section;
        return section;
    }

    @Override
    public int blockId(int x, int y, int z) {
        BlockSection section = section(x >> 5, y >> 5, z >> 5);
        return section == null ? NOT_LOADED : section.get(x, y, z);
    }

    @Override
    public boolean sectionLoaded(int sectionX, int sectionY, int sectionZ) {
        return section(sectionX, sectionY, sectionZ) != null;
    }
}
