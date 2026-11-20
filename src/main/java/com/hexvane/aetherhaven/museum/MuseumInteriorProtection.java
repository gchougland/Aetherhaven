package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

/**
 * Nobody may dig, break or build inside a town's galleries, except a player in Creative who belongs to that town or
 * may change any town's claim. Displays, the crate and the door are used, never broken. Only cancels events; it
 * writes nothing to the Store.
 */
public final class MuseumInteriorProtection {
    private static final long WARN_EVERY_MS = 3000L;
    private static final Map<UUID, Long> LAST_WARNED = new ConcurrentHashMap<>();

    private MuseumInteriorProtection() {}

    /** True when this player may not change blocks in this world. */
    static boolean blocked(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        World world = store.getExternalData().getWorld();
        if (world == null || !MuseumInteriorService.isInterior(world)) {
            return false;
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null || player.getGameMode() != GameMode.Creative) {
            return true;
        }
        // Creative alone is not enough: a visitor in Creative must not rearrange another town's galleries.
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) {
            return true;
        }
        if (com.hexvane.aetherhaven.town.TownTerritoryBypassAccess.canModifyAnyTownClaim(playerRef, player)) {
            return false;
        }
        UUID townId = MuseumInteriorService.townIdOf(world);
        var town = townId == null ? null : com.hexvane.aetherhaven.town.AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
        return town == null || !town.hasMemberOrOwner(playerRef.getUuid());
    }

    static void warn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = LAST_WARNED.get(playerRef.getUuid());
        if (last != null && now - last < WARN_EVERY_MS) {
            return;
        }
        LAST_WARNED.put(playerRef.getUuid(), now);
        playerRef.sendMessage(Message.translation(MuseumService.LANG + "interior.noBuilding"));
    }

    public static final class Breaking extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        public Breaking() {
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
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            if (!event.isCancelled() && blocked(store, ref)) {
                event.setCancelled(true);
                warn(store, ref);
            }
        }
    }

    public static final class Damaging extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        public Damaging() {
            super(DamageBlockEvent.class);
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
            @Nonnull DamageBlockEvent event
        ) {
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            if (!event.isCancelled() && blocked(store, ref)) {
                event.setCancelled(true);
                warn(store, ref);
            }
        }
    }

    public static final class Placing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        public Placing() {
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
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            if (!event.isCancelled() && blocked(store, ref)) {
                event.setCancelled(true);
                warn(store, ref);
            }
        }
    }
}
