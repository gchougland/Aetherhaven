package com.hexvane.aetherhaven.landmark.recognise;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;

/**
 * Tells {@link RuinRecognition} when a chunk section comes into memory or leaves it. It only reads the section that
 * arrived, writes nothing to the store, and with the Landmarks feature off the call returns at once.
 */
public final class RuinSectionWatchSystem extends RefSystem<ChunkStore> {
    static final Query<ChunkStore> QUERY = Query.and(ChunkSection.getComponentType(), BlockSection.getComponentType());

    @Nonnull
    @Override
    public Query<ChunkStore> getQuery() {
        return QUERY;
    }

    @Override
    public void onEntityAdded(
        @Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        ChunkSection where = store.getComponent(ref, ChunkSection.getComponentType());
        BlockSection blocks = store.getComponent(ref, BlockSection.getComponentType());
        if (where != null && blocks != null) {
            RuinRecognition.sectionLoaded(store.getExternalData().getWorld(), where, blocks);
        }
    }

    @Override
    public void onEntityRemove(
        @Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        ChunkSection where = store.getComponent(ref, ChunkSection.getComponentType());
        if (where != null) {
            RuinRecognition.sectionUnloaded(store.getExternalData().getWorld(), where);
        }
    }
}
