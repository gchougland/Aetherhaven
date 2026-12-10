package com.hexvane.aetherhaven.landmark.roster;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefChangeSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.components.SpawnMarkerReference;
import com.hypixel.hytale.server.npc.systems.SpawnReferenceSystems;
import com.hypixel.hytale.server.spawning.spawnmarkers.SpawnMarkerEntity;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The entity systems behind the rosters. Each only reads what it needs and hands the rest to the world's next task:
 * none writes to the store or to a landmark inside a tick.
 *
 * <ul>
 *   <li>{@link MarkerTracker}: spawn markers as they load and leave (keeps the live map the pass reads).</li>
 *   <li>{@link FreshSpawnTagger}: a fresh marker spawn. The NPC gets its {@code SpawnMarkerReference} after it is added
 *       and the marker UUID inside it is only set later in the same tick (spike S8a), so the read waits one world
 *       task.</li>
 *   <li>{@link LoadedMemberTagger}: an NPC loaded from disk or from its marker's storage, which carries the reference
 *       already; also notes NPCs leaving.</li>
 *   <li>{@link MemberDeathSystem}: a death, ordered before the engine's {@code MarkerDeathSystem}, which removes the
 *       reference (spike S8d).</li>
 * </ul>
 * Ambient world spawns carry no marker reference and are never seen here; beacons are not markers.
 */
final class RosterSystems {
    private RosterSystems() {}

    @Nullable
    static UUID uuidOf(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UUIDComponent u = store.getComponent(ref, UUIDComponent.getComponentType());
        return u == null ? null : u.getUuid();
    }

    @Nullable
    static UUID markerOf(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        SpawnMarkerReference m = store.getComponent(ref, SpawnMarkerReference.getComponentType());
        return m == null || m.getReference() == null ? null : m.getReference().getUuid();
    }

    @Nonnull
    static World worldOf(@Nonnull Store<EntityStore> store) {
        return store.getExternalData().getWorld();
    }

    /** Reads an NPC's marker one world task later and reports it. */
    static void tagLater(@Nonnull Ref<EntityStore> ref, @Nonnull World world) {
        world.execute(() -> {
            if (!ref.isValid()) {
                return;
            }
            Store<EntityStore> s = ref.getStore();
            UUID npc = uuidOf(ref, s);
            UUID marker = markerOf(ref, s);
            if (npc != null && marker != null) {
                LandmarkRosterService.memberSeen(world, npc, marker);
            }
        });
    }

    static final class MarkerTracker extends RefSystem<EntityStore> {
        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return SpawnMarkerEntity.getComponentType();
        }

        @Override
        public void onEntityAdded(
            @Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            if (!com.hexvane.aetherhaven.landmark.LandmarksFeature.enabled()) {
                return;
            }
            World world = worldOf(store);
            UUID uuid = uuidOf(ref, store);
            if (uuid != null) {
                LandmarkRosterService.markerLoaded(world, uuid, ref);
            } else {
                // A marker built without its UUID yet: read it once it is settled.
                world.execute(() -> {
                    if (ref.isValid()) {
                        UUID later = uuidOf(ref, ref.getStore());
                        if (later != null) {
                            LandmarkRosterService.markerLoaded(world, later, ref);
                        }
                    }
                });
            }
        }

        @Override
        public void onEntityRemove(
            @Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            World world = worldOf(store);
            if (LandmarkRosterService.stateIfAny(world) == null) {
                return;
            }
            UUID uuid = uuidOf(ref, store);
            if (uuid != null) {
                LandmarkRoster.MarkerFact failed = reason == RemoveReason.REMOVE
                    ? LandmarkRosterService.terminalFailure(ref, uuid, store) : null;
                world.execute(() -> LandmarkRosterService.markerUnloaded(world, uuid, reason, failed));
            }
        }
    }

    static final class FreshSpawnTagger extends RefChangeSystem<EntityStore, SpawnMarkerReference> {
        @Nonnull
        @Override
        public ComponentType<EntityStore, SpawnMarkerReference> componentType() {
            return SpawnMarkerReference.getComponentType();
        }

        @Override
        public Query<EntityStore> getQuery() {
            return NPCComponent.getComponentType();
        }

        @Override
        public void onComponentAdded(
            @Nonnull Ref<EntityStore> ref, @Nonnull SpawnMarkerReference component, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            World world = worldOf(store);
            if (LandmarkRosterService.listening(world)) {
                tagLater(ref, world);
            }
        }

        @Override
        public void onComponentSet(
            @Nonnull Ref<EntityStore> ref, @Nullable SpawnMarkerReference oldComponent, @Nonnull SpawnMarkerReference newComponent,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            World world = worldOf(store);
            if (LandmarkRosterService.listening(world)) {
                tagLater(ref, world);
            }
        }

        @Override
        public void onComponentRemoved(
            @Nonnull Ref<EntityStore> ref, @Nonnull SpawnMarkerReference component, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {}
    }

    static final class LoadedMemberTagger extends RefSystem<EntityStore> {
        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return NPCComponent.getComponentType();
        }

        @Override
        public void onEntityAdded(
            @Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            if (reason != AddReason.LOAD) {
                return; // fresh spawns arrive without the marker link; FreshSpawnTagger takes them
            }
            World world = worldOf(store);
            if (LandmarkRosterService.listening(world) && store.getComponent(ref, SpawnMarkerReference.getComponentType()) != null) {
                tagLater(ref, world);
            }
        }

        @Override
        public void onEntityRemove(
            @Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            World world = worldOf(store);
            if (!LandmarkRosterService.listening(world)) {
                return;
            }
            UUID npc = uuidOf(ref, store);
            if (npc == null) {
                return;
            }
            // UNLOAD covers chunk unloads and storage in the marker's flock: not a death and not a departure.
            boolean despawned = reason == RemoveReason.REMOVE && store.getComponent(ref, DeathComponent.getComponentType()) == null;
            world.execute(() -> LandmarkRosterService.memberGone(world, npc, despawned));
        }
    }

    static final class MemberDeathSystem extends DeathSystems.OnDeathSystem {
        @Nonnull
        private static final Set<Dependency<EntityStore>> DEPENDENCIES =
            Set.of(new SystemDependency<>(Order.BEFORE, SpawnReferenceSystems.MarkerDeathSystem.class));

        @Nonnull
        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return DEPENDENCIES;
        }

        @Override
        public Query<EntityStore> getQuery() {
            return NPCComponent.getComponentType();
        }

        @Override
        public void onComponentAdded(
            @Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent component, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer
        ) {
            World world = worldOf(store);
            UUID marker = markerOf(ref, store);
            // A player can defeat a tower guard before the block matcher registers this landmark.
            if (!LandmarkRosterService.listening(world)
                && (marker == null || !com.hexvane.aetherhaven.landmark.LandmarksFeature.enabled())) return;
            UUID npc = uuidOf(ref, store);
            if (npc == null) return;
            UUID killer = killerOf(component, store);
            world.execute(() -> LandmarkRosterService.memberDied(world, npc, marker, killer));
        }

        @Nullable
        private static UUID killerOf(@Nonnull DeathComponent death, @Nonnull Store<EntityStore> store) {
            Damage info = death.getDeathInfo();
            if (info == null || !(info.getSource() instanceof Damage.EntitySource source)) {
                return null;
            }
            Ref<EntityStore> attacker = source.getRef();
            if (attacker == null || !attacker.isValid() || store.getComponent(attacker, Player.getComponentType()) == null) {
                return null;
            }
            return uuidOf(attacker, store);
        }
    }
}
