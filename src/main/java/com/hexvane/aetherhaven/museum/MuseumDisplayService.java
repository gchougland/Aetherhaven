package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventItemMerging;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Exhibits standing in a world. This class does not care which world: it is given a world, slots and what the town
 * record shows, and makes the entities match. Everything marked "world thread" must run on that world's thread and
 * never inside a ticking system.
 *
 * <p>A display is an item entity nobody can pick up (the shop stall recipe). After a restart it is recognised by its
 * place and its item ({@link MuseumDisplayPlan}), so no entity id is saved anywhere.
 *
 * <p>Entities of a sleeping chunk section sit in storage and are invisible to a scan. Always {@link #wake} the room
 * and let it {@link #settle} before counting or spawning, or a display still in storage gets a twin.
 */
public final class MuseumDisplayService {
    private static final com.hypixel.hytale.logger.HytaleLogger LOG = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();

    private MuseumDisplayService() {}

    /** What one reconcile did. */
    public record Result(int spawned, int removed, int kept) {}

    /** World thread. Spawns one display. Returns its id, or null when the item is not in this game. */
    @Nullable
    public static UUID spawn(@Nonnull World world, @Nonnull String itemId, @Nonnull Vector3d at, float yawRadians) {
        return spawn(world, itemId, at, yawRadians, 1f);
    }

    /** A plain block (an ore, a bar of soil) is drawn as a cube: this much smaller again, so it never fills a case. */
    static final float BLOCK_ITEM_FACTOR = 0.6f;

    /**
     * The size a display of this item is given for a wanted scale. A plain block item is shrunk further. The result
     * is what the client is told: as the model's scale when the item has a model, else as the entity's scale.
     */
    public static float sizeFor(@Nonnull Item item, float scale) {
        boolean plainBlock = item.getModel() == null && item.hasBlockType();
        if (plainBlock) {
            BlockType blockType = BlockType.getAssetMap().getAsset(item.getId());
            plainBlock = blockType == null || blockType.getCustomModel() == null;
        }
        return plainBlock ? scale * BLOCK_ITEM_FACTOR : scale;
    }

    /** World thread. The scale a display entity carries now: its model's, else its entity scale, else 1. */
    public static float scaleOf(@Nonnull World world, @Nonnull UUID id) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(id);
        if (ref == null || !ref.isValid()) {
            return -1f;
        }
        ModelComponent model = store.getComponent(ref, ModelComponent.getComponentType());
        if (model != null && model.getModel() != null) {
            return model.getModel().getScale();
        }
        EntityScaleComponent scale = store.getComponent(ref, EntityScaleComponent.getComponentType());
        return scale == null ? 1f : scale.getScale();
    }

    /** World thread. Spawns one display at a scale. Returns its id, or null when the item is not in this game. */
    @Nullable
    public static UUID spawn(@Nonnull World world, @Nonnull String itemId, @Nonnull Vector3d at, float yawRadians, float scale) {
        Item item = Item.getAssetMap().getAsset(itemId);
        if (item == null) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Rotation3f rotation = new Rotation3f(0f, yawRadians, 0f);
        Holder<EntityStore> holder = store.getRegistry().newHolder();
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(at), rotation));
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(ItemComponent.getComponentType(), new ItemComponent(new ItemStack(itemId, 1)));
        holder.addComponent(PreventPickup.getComponentType(), PreventPickup.INSTANCE);
        holder.addComponent(PreventItemMerging.getComponentType(), PreventItemMerging.INSTANCE);
        holder.addComponent(HeadRotation.getComponentType(), new HeadRotation(rotation));
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.ensureComponent(UUIDComponent.getComponentType());
        String modelId = item.getModel();
        if (modelId == null && item.hasBlockType()) {
            BlockType blockType = BlockType.getAssetMap().getAsset(item.getId());
            if (blockType != null) {
                modelId = blockType.getCustomModel();
            }
        }
        ModelAsset asset = modelId == null ? null : ModelAsset.getAssetMap().getAsset(modelId);
        float size = sizeFor(item, scale <= 0f ? 1f : scale);
        if (asset != null) {
            // As the shop counters do: the model itself carries the size, and its saved reference too.
            holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createStaticScaledModel(asset, size)));
            holder.addComponent(PersistentModel.getComponentType(), new PersistentModel(new Model.ModelReference(modelId, size, null, true)));
        } else if (Math.abs(size - 1f) > 0.001f) {
            // No model: the item is drawn as a dropped item, and the entity's own scale is what the client is sent.
            holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(size));
        }
        Ref<EntityStore> ref = store.addEntity(holder, AddReason.SPAWN);
        if (ref == null || !ref.isValid()) {
            return null;
        }
        UUIDComponent uuid = store.getComponent(ref, UUIDComponent.getComponentType());
        return uuid == null ? null : uuid.getUuid();
    }

    /** World thread. Every display entity that is in memory now: an item nobody can pick up, intangible, not merging. */
    @Nonnull
    public static List<MuseumDisplayPlan.Found> list(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<MuseumDisplayPlan.Found> found = new ArrayList<>();
        // The live creatures of the Vivarium come first: where a tank holds both a creature and an older item
        // display of the same critter, the creature is the one that is kept.
        try {
            found.addAll(MuseumExhibitCritters.list(world));
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: the caged creatures of %s could not be listed", world.getName());
        }
        store.forEachChunk(
            Query.and(
                ItemComponent.getComponentType(), PreventPickup.getComponentType(), PreventItemMerging.getComponentType(),
                Intangible.getComponentType(), TransformComponent.getComponentType(), UUIDComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    ItemComponent item = chunk.getComponent(index, ItemComponent.getComponentType());
                    TransformComponent transform = chunk.getComponent(index, TransformComponent.getComponentType());
                    UUIDComponent id = chunk.getComponent(index, UUIDComponent.getComponentType());
                    if (item == null || transform == null || id == null || ItemStack.isEmpty(item.getItemStack())) {
                        continue;
                    }
                    Vector3d at = transform.getPosition();
                    found.add(new MuseumDisplayPlan.Found(id.getUuid(), item.getItemStack().getItemId(), at.x, at.y, at.z));
                }
            });
        return found;
    }

    /** World thread. Removes one display by id. False when it is not in memory. */
    public static boolean remove(@Nonnull World world, @Nonnull UUID id) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(id);
        if (ref == null || !ref.isValid()) {
            return false;
        }
        store.removeEntity(ref, RemoveReason.REMOVE);
        return true;
    }

    /**
     * World thread. Makes the displays of these slots match {@code shown} right now: spawns what is missing, removes
     * what should not be there, never leaves two on one slot. The room must be awake and settled.
     */
    @Nonnull
    public static Result reconcileNow(
        @Nonnull World world,
        @Nonnull Collection<MuseumInteriorLayout.Slot> slots,
        @Nonnull Predicate<MuseumInteriorLayout.Slot> shown,
        boolean removeStrays
    ) {
        // A reconcile may come with a picture of the town record taken before the room was woken and settled. An
        // exhibit placed since then is in the record too: never take it for one "the record does not have".
        UUID townId = MuseumInteriorService.townIdOf(world);
        Predicate<MuseumInteriorLayout.Slot> known = townId == null
            ? shown : slot -> shown.test(slot) || MuseumDonations.placedSinceStart(townId, slot.key());
        MuseumDisplayPlan.Plan plan = MuseumDisplayPlan.plan(slots, known, list(world), removeStrays);
        int removed = 0;
        for (UUID id : plan.remove()) {
            if (remove(world, id)) {
                removed++;
            }
        }
        int spawned = 0;
        for (MuseumInteriorLayout.Slot slot : plan.spawn()) {
            Vector3d at = new Vector3d(slot.pointX(), slot.pointY(), slot.pointZ());
            // A critter lives in its tank when this server has its caged role; else its item stands in the glass.
            UUID creature = null;
            if ("tank".equals(slot.kind())) {
                try {
                    creature = MuseumExhibitCritters.spawn(world, slot.itemId(), at, slot.yawRadians());
                } catch (RuntimeException e) {
                    LOG.atWarning().withCause(e).log("Museum: no live creature for %s, its item is shown instead", slot.itemId());
                }
            }
            if (creature != null || spawn(world, slot.itemId(), at, slot.yawRadians(), slot.displayScale()) != null) {
                spawned++;
            }
        }
        return new Result(spawned, removed, plan.kept());
    }

    /** Any thread. Wakes the room, lets stored entities come back, then reconciles on the world's thread. */
    @Nonnull
    public static CompletableFuture<Result> reconcile(
        @Nonnull World world,
        @Nonnull Collection<MuseumInteriorLayout.Slot> slots,
        @Nonnull Predicate<MuseumInteriorLayout.Slot> shown,
        boolean removeStrays
    ) {
        // The stand-in layout (no gallery files could be read) must never be laid over galleries that were really
        // built: it would sweep every exhibit off its display and stand the relics in the rotunda floor.
        UUID townId = MuseumInteriorService.townIdOf(world);
        if (townId != null && removeStrays && MuseumInteriorLayout.current().standIn()) {
            var town = com.hexvane.aetherhaven.town.AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
            TownMuseum museum = town == null ? null : town.peekMuseum();
            if (museum != null && museum.builtInteriorLayout() > 0) {
                LOG.atWarning().log("Museum: the gallery files are missing or unreadable; the displays of town %s (built from layout %s) are left as they are",
                    townId, museum.builtInteriorLayout());
                return CompletableFuture.completedFuture(new Result(0, 0, 0));
            }
        }
        return wake(world, cellsOf(slots))
            .thenCompose(ignored -> settle(world, -1, 6000))
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> reconcileNow(world, slots, shown, removeStrays), world));
    }

    @Nonnull
    public static List<int[]> cellsOf(@Nonnull Collection<MuseumInteriorLayout.Slot> slots) {
        List<int[]> cells = new ArrayList<>();
        for (MuseumInteriorLayout.Slot slot : slots) {
            cells.addAll(slot.cells());
            cells.add(new int[] {slot.x(), slot.y() + 1, slot.z()});
        }
        return cells;
    }

    /** Any thread. Loads every chunk section these cells are in and keeps it ticking. */
    @Nonnull
    public static CompletableFuture<Void> wake(@Nonnull World world, @Nonnull Collection<int[]> cells) {
        Set<Long> seen = new HashSet<>();
        List<CompletableFuture<?>> loads = new ArrayList<>();
        for (int[] cell : cells) {
            int sx = Math.floorDiv(cell[0], 32);
            int sy = Math.floorDiv(cell[1], 32);
            int sz = Math.floorDiv(cell[2], 32);
            if (seen.add(((long) (sx & 0xFFFFF) << 40) | ((long) (sy & 0xFFFFF) << 20) | (sz & 0xFFFFF))) {
                loads.add(world.getChunkStore().getChunkSectionReferenceAsync(sx, sy, sz, GetChunkFlags.SET_TICKING));
            }
        }
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));
    }

    /** Every section between two corners (inclusive), as one cell each, for {@link #wake}. */
    @Nonnull
    public static List<int[]> sectionCells(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        List<int[]> cells = new ArrayList<>();
        for (int sx = Math.floorDiv(minX, 32); sx <= Math.floorDiv(maxX, 32); sx++) {
            for (int sy = Math.floorDiv(minY, 32); sy <= Math.floorDiv(maxY, 32); sy++) {
                for (int sz = Math.floorDiv(minZ, 32); sz <= Math.floorDiv(maxZ, 32); sz++) {
                    cells.add(new int[] {sx * 32, sy * 32, sz * 32});
                }
            }
        }
        return cells;
    }

    /**
     * Any thread. Waits until the number of displays in memory stops changing (three equal looks, a quarter second
     * apart), or until it reaches {@code expected} when that is not negative, or until the time is up. Completes with
     * the displays seen last. Never spawns anything.
     */
    @Nonnull
    public static CompletableFuture<List<MuseumDisplayPlan.Found>> settle(@Nonnull World world, int expected, long timeoutMs) {
        return settle(world, expected, System.currentTimeMillis() + timeoutMs, -1, 0);
    }

    private static CompletableFuture<List<MuseumDisplayPlan.Found>> settle(World world, int expected, long deadline, int last, int same) {
        return CompletableFuture.supplyAsync(() -> list(world), world).thenCompose(found -> {
            int steady = found.size() == last ? same + 1 : 0;
            boolean done = expected >= 0 ? found.size() == expected && steady >= 1 : steady >= 2;
            if (done || System.currentTimeMillis() >= deadline) {
                return CompletableFuture.completedFuture(found);
            }
            return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(250, TimeUnit.MILLISECONDS))
                .thenCompose(ignored -> settle(world, expected, deadline, found.size(), steady));
        });
    }
}
