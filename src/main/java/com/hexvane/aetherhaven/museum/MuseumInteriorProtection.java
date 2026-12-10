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
import com.hypixel.hytale.server.core.event.events.ecs.DropItemEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.component.SystemGroup;
import javax.annotation.Nullable;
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
 *
 * <p>m2-fix-guard (decision D3): the interior's own gameplay config ({@code Aetherhaven_Museum}) turns block placement
 * off for everyone. The engine tests it before the game mode, so since then nobody places a block or pours or scoops a
 * fluid inside, the Creative member included; that member may still break blocks and Use ordinary ones. Whoever may
 * not build cannot Use ordinary blocks either ({@link Picking}).
 */
public final class MuseumInteriorProtection {
    private static final long WARN_EVERY_MS = 3000L;
    private static final com.hypixel.hytale.logger.HytaleLogger LOG = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();
    static final String MUSEUM_BLOCK_PREFIX = "Aetherhaven_Museum_";
    private static final Map<UUID, Long> LAST_WARNED = new ConcurrentHashMap<>();
    /** When a refused Use was last written to the log, per player (review: one line per player every few seconds). */
    private static final Map<UUID, Long> LAST_LOGGED = new ConcurrentHashMap<>();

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

    /** Builder tools can write blocks or entities directly without emitting the ordinary place and break events. */
    public static void onBuilderEdit(PlayerRef player) {
        UUID worldId = player.getWorldUuid();
        World world = worldId == null ? null : com.hypixel.hytale.server.core.universe.Universe.get().getWorld(worldId);
        if (world == null || !MuseumInteriorService.isInterior(world)) {
            return;
        }
        world.execute(() -> {
            Ref<EntityStore> ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore() && !blocked(ref.getStore(), ref)) {
                MuseumGalleryRetention.markEdited(world);
            }
        });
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
            } else if (!event.isCancelled()) {
                MuseumGalleryRetention.markEdited(store.getExternalData().getWorld());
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

    /**
     * Whether Use on this block is a pick or a harvest that would take it out of the galleries (a flower grown on a
     * Planter Bed, a crop, a mushroom). The museum's own blocks (displays, hatch, gate, door, desk, stands) are always
     * used normally.
     */
    static boolean isPick(@Nullable BlockType block) {
        if (block == null || block.isUnknown()) {
            return false;
        }
        String id = block.getId();
        if (id != null && id.startsWith(MUSEUM_BLOCK_PREFIX)) {
            return false;
        }
        BlockGathering gathering = block.getGathering();
        return gathering != null && (gathering.isHarvestable() || gathering.isSoft());
    }

    /** Whether this damage would land on a thing on show: anything in the galleries that is not a player. */
    static boolean protectsTarget(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> target) {
        World world = store.getExternalData().getWorld();
        return world != null && MuseumInteriorService.isInterior(world) && store.getComponent(target, Player.getComponentType()) == null;
    }

    /**
     * Picking or harvesting a planted exhibit by Use. Breaking and digging are already refused above; this closes the
     * other hand: the harvest a plant answers to with an empty hand.
     */
    public static final class Picking extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        public Picking() {
            super(UseBlockEvent.Pre.class);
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
            @Nonnull UseBlockEvent.Pre event
        ) {
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            if (event.isCancelled()) {
                return;
            }
            BlockType block = event.getBlockType();
            boolean pick = isPick(block);
            // m2-fix-guard (hunt2 rules 4, decision D3): whoever may not build here cannot Use the ordinary blocks of
            // the galleries either (lanterns and chandeliers stay lit; the Scarecrow and the Rootstone on show open no
            // page). Quiet: no chat line. Seats stay usable and the museum's own blocks are never touched. A lantern is
            // also a soft block (a "pick" below): it is refused quietly all the same, and only a pick that has no
            // ordinary Use of its own (a flower, a crop) still gets the "do not touch" line.
            boolean ordinary = event.getInteractionType() == com.hypixel.hytale.protocol.InteractionType.Use && !freeToUse(block);
            if ((!pick && !ordinary) || !blocked(store, ref)) {
                return;
            }
            event.setCancelled(true);
            PlayerRef who = store.getComponent(ref, PlayerRef.getComponentType());
            // m2-fix-guard review: at most one line per player every WARN_EVERY_MS, so a held Use key cannot flood the log.
            long nowMs = System.currentTimeMillis();
            UUID whoId = who == null ? null : who.getUuid();
            Long lastLogged = whoId == null ? null : LAST_LOGGED.get(whoId);
            if (whoId != null && lastLogged != null && nowMs - lastLogged < WARN_EVERY_MS) {
                if (!ordinary) {
                    warnTouching(store, ref);
                }
                return;
            }
            if (whoId != null) {
                LAST_LOGGED.put(whoId, nowMs);
            }
            LOG.atInfo().log("Museum interior: Use of %s at %s by %s refused (may not build here; %s)", block == null ? "?" : block.getId(), event.getTargetBlock(),
                who == null ? "?" : who.getUsername(), ordinary ? "an ordinary block, quietly" : "a pick");
            if (!ordinary) {
                warnTouching(store, ref);
            }
        }
    }

    /**
     * Whether Use on this block stays open to everyone in the galleries: a block of the museum's own (by its id, or by
     * a Use that runs one of the museum's own interactions, which is how a pack's fixture block is wired), a seat, or
     * a block with no Use at all. Everything else (a lantern's ChangeState, an OpenCustomUI page, a chest) is ordinary.
     */
    static boolean freeToUse(@Nullable BlockType block) {
        if (block == null || block.isUnknown()) {
            return true;
        }
        String id = block.getId();
        // A block in another state carries an id of its own that starts with '*' and the base block's id.
        if (id != null && (id.startsWith(MUSEUM_BLOCK_PREFIX) || id.startsWith("*" + MUSEUM_BLOCK_PREFIX))) {
            return true;
        }
        Map<com.hypixel.hytale.protocol.InteractionType, String> interactions = block.getInteractions();
        String rootId = interactions == null ? null : interactions.get(com.hypixel.hytale.protocol.InteractionType.Use);
        if (rootId == null) {
            return true;
        }
        var root = com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction.getAssetMap().getAsset(rootId);
        if (root == null || root.getInteractionIds() == null) {
            return false;
        }
        for (String interactionId : root.getInteractionIds()) {
            var interaction = com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction.getAssetMap().getAsset(interactionId);
            if (interaction == null) {
                continue;
            }
            if (interaction instanceof com.hypixel.hytale.builtin.mounts.interactions.SeatingInteraction
                || interaction.getClass().getName().startsWith(MUSEUM_PACKAGE)) {
                return true;
            }
        }
        return false;
    }

    private static final String MUSEUM_PACKAGE = "com.hexvane.aetherhaven.museum.";

    /**
     * Nothing is dropped on the gallery floor: a dropped stack would lie among the exhibits of a world that goes to
     * sleep, and the stray sweep must never have to choose between a visitor's item and a stray.
     */
    // The engine finds an event's systems by the event's EXACT class, so this listens to the player's drop request
    // (raised before the stack leaves the pack; cancelling it is the engine's own Adventure path and loses nothing),
    // never to the plain DropItemEvent (never raised) nor to DropItemEvent.Drop (raised after the stack already left
    // the pack: cancelling that one would destroy the item).
    public static final class Dropping extends EntityEventSystem<EntityStore, DropItemEvent.PlayerRequest> {
        public Dropping() {
            super(DropItemEvent.PlayerRequest.class);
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
            @Nonnull DropItemEvent.PlayerRequest event
        ) {
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            if (!event.isCancelled() && blocked(store, ref)) {
                event.setCancelled(true);
                warn(store, ref);
            }
        }
    }

    /**
     * No harm comes to anything on show, from anyone, Creative included: fish, critters, figures, specimens and
     * displays are not hit, netted, shot or burnt. A net swing or a weapon is a damage on the creature; a creature
     * whose health never drops is never caught or killed. Players inside keep the engine's own rules.
     */
    public static final class Harming extends DamageEventSystem {
        private static final Query<EntityStore> QUERY = Query.not(Player.getComponentType());

        @Nullable
        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return QUERY;
        }

        @Override
        public void handle(
            int index,
            @Nonnull ArchetypeChunk<EntityStore> chunk,
            @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Damage damage
        ) {
            if (!damage.isCancelled() && protectsTarget(store, chunk.getReferenceTo(index))) {
                damage.setCancelled(true);
            }
        }
    }

    static void warnTouching(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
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
        playerRef.sendMessage(Message.translation("aetherhaven_museum_life.noTouching"));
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
            } else if (!event.isCancelled()) {
                MuseumGalleryRetention.markEdited(store.getExternalData().getWorld());
            }
        }
    }
}
