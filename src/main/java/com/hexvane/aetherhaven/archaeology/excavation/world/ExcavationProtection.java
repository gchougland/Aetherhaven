package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Keeps excavation pits out of reach of ordinary building. Three layers, each covering what the one before cannot:
 *
 * <ol>
 *   <li>The pit blocks have no {@code Gathering} at all. The server's block damage path
 *       ({@code BlockHarvestUtils.damageSingleBlock}) returns before any damage when a block type has none, and the
 *       same path serves tools, hands and explosions, so nothing can wear a pit block down.</li>
 *   <li>These two systems cancel what is left: an instant break (creative mode, or any other route that reaches
 *       {@code BlockHarvestUtils.performBlockBreak} with an entity, which fires a cancellable {@link BreakBlockEvent}
 *       and resends the block when it is cancelled), and placing anything into a cell of an open pit, its empty cells
 *       included.</li>
 *   <li>Every game minute the pit is rewritten from its record wherever it differs ({@code PitLifecycle.reconcile}),
 *       so anything that still slipped through is repaired.</li>
 * </ol>
 */
public final class ExcavationProtection {
    private ExcavationProtection() {}

    /** No player breaks a pit block or anything inside an open pit. */
    public static final class Break extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        public Break() {
            super(BreakBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }

        @Override
        public void handle(
            int index,
            @Nonnull ArchetypeChunk<EntityStore> chunk,
            @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull BreakBlockEvent event
        ) {
            if (event.isCancelled()) {
                return;
            }
            BlockType type = event.getBlockType();
            Vector3i pos = event.getTargetBlock();
            World world = store.getExternalData().getWorld();
            if (ExcavationService.protectedCell(world, pos.x, pos.y, pos.z, type == null ? null : type.getId())) {
                event.setCancelled(true);
            }
        }
    }

    /** No player builds into an open pit. */
    public static final class Place extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        public Place() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }

        @Override
        public void handle(
            int index,
            @Nonnull ArchetypeChunk<EntityStore> chunk,
            @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull PlaceBlockEvent event
        ) {
            if (event.isCancelled()) {
                return;
            }
            Vector3i pos = event.getTargetBlock();
            World world = store.getExternalData().getWorld();
            if (ExcavationService.protectedCell(world, pos.x, pos.y, pos.z, null)) {
                event.setCancelled(true);
            }
        }
    }
}
