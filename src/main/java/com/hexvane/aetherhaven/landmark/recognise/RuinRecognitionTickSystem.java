package com.hexvane.aetherhaven.landmark.recognise;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;

/**
 * Gives {@link RuinRecognition} its slice of each world tick. The recognition changes blocks and landmark records,
 * which a store system must not do while the store is being processed, so the slice runs as the world's next task.
 */
public final class RuinRecognitionTickSystem extends TickingSystem<ChunkStore> {
    @Override
    public void tick(float dt, int systemIndex, @Nonnull Store<ChunkStore> store) {
        World world = store.getExternalData().getWorld();
        if (RuinRecognition.wantsTick(world)) {
            world.execute(() -> RuinRecognition.tick(world, store));
        }
    }
}
