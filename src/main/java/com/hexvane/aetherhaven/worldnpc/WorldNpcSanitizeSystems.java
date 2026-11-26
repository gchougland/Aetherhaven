package com.hexvane.aetherhaven.worldnpc;

import com.hexvane.aetherhaven.villager.TownVillagerNpcWorldSpawnSanitizeUtil;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.NPCPreTickSystem;
import java.util.Set;
import javax.annotation.Nonnull;

/** Clears ambient despawn linkage for world NPCs (same rules as town villagers). */
public final class WorldNpcSanitizeSystems {
    private WorldNpcSanitizeSystems() {}

    public static final class OnAdd extends RefSystem<EntityStore> {
        @Nonnull
        private final Set<Dependency<EntityStore>> dependencies =
            Set.of(new SystemDependency<>(Order.BEFORE, NPCPreTickSystem.class));
        @Nonnull
        private final Query<EntityStore> query = Query.and(WorldNpcBinding.getComponentType(), NPCComponent.getComponentType());

        @Nonnull
        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return dependencies;
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Override
        public void onEntityAdded(
            @Nonnull Ref<EntityStore> ref,
            @Nonnull AddReason reason,
            @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
            if (npc == null) {
                return;
            }
            if (!TownVillagerNpcWorldSpawnSanitizeUtil.needsSanitize(ref, npc, store)) {
                return;
            }
            TownVillagerNpcWorldSpawnSanitizeUtil.sanitize(ref, npc, store, commandBuffer);
        }

        @Override
        public void onEntityRemove(
            @Nonnull Ref<EntityStore> ref,
            @Nonnull RemoveReason reason,
            @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {}
    }

    public static final class EachTick extends EntityTickingSystem<EntityStore> {
        @Nonnull
        private final Set<Dependency<EntityStore>> dependencies =
            Set.of(new SystemDependency<>(Order.BEFORE, NPCPreTickSystem.class));
        @Nonnull
        private final Query<EntityStore> query = Query.and(WorldNpcBinding.getComponentType(), NPCComponent.getComponentType());

        @Nonnull
        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return dependencies;
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Override
        public void tick(
            float dt,
            int index,
            @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
            @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            NPCComponent npc = archetypeChunk.getComponent(index, NPCComponent.getComponentType());
            if (npc == null) {
                return;
            }
            if (!TownVillagerNpcWorldSpawnSanitizeUtil.needsSanitize(ref, npc, store)) {
                return;
            }
            TownVillagerNpcWorldSpawnSanitizeUtil.sanitize(ref, npc, store, commandBuffer);
        }
    }
}
