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

    /**
     * m2-play-code (Gibson's first play: "you placed item pickups instead of entity tool item entities"). The stack an
     * exhibit entity carries. The creative Entity Tool places an item as a still entity by setting
     * {@code ItemStack.setOverrideDroppedItemAnimation(true)} on the stack of every item entity it spawns
     * ({@code EntitySpawnPage.spawnItem}, all three branches, read with javap on the 0.7.7 jar; also
     * {@code BuilderToolsPacketHandler} keeps it when the tool swaps an entity's item), as this mod's own shop
     * counters do ({@code ShopSpotJewelrySupport.buildDisplayStack}). Without it the client draws the entity as a
     * dropped item, with the drop animation. The flag is part of the stack's codec, so a saved display keeps it, and
     * {@link #right} replaces a display saved without it.
     */
    @Nonnull
    static ItemStack stillStack(@Nonnull String itemId) {
        ItemStack stack = new ItemStack(itemId, 1);
        stack.setOverrideDroppedItemAnimation(true);
        return stack;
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
        return spawnSized(world, itemId, at, 0f, yawRadians, 0f, sizeFor(item, scale <= 0f ? 1f : scale));
    }

    /**
     * m2-game2: how much larger a dropped block item must be drawn to stand as large as the same block placed. The
     * client draws an item entity at 1/64 block per model unit times {@code Item.Scale x ModelScale x EntityScale}, and a
     * placed block's model at 1/32 times its {@code ModelScale}; a cube block's item look is a 32-unit box (read from
     * the client, research {@code client-blocks.md} sections 4 and 11). So the entity scale is 2 / {@code Item.Scale}.
     */
    public static final float BLOCK_ENTITY_FACTOR = 2f;

    /** m2-game2: the entity scale at which a block item drawn as an item display is as large as its placed block, at {@code scale} 1. */
    public static float blockSize(@Nonnull Item item, float scale) {
        float own = item.getScale() > 0f ? item.getScale() : 1f;
        return (scale > 0f ? scale : 1f) * BLOCK_ENTITY_FACTOR / own;
    }

    /**
     * World thread. Spawns one display at an attitude (radians) and with the size the client is sent, already worked
     * out ({@link #sizeFor} or {@link #blockSize}). Returns its id, or null when the item is not in this game.
     */
    @Nullable
    public static UUID spawnSized(
        @Nonnull World world, @Nonnull String itemId, @Nonnull Vector3d at, float pitchRadians, float yawRadians, float rollRadians, float size
    ) {
        Item item = Item.getAssetMap().getAsset(itemId);
        if (item == null) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Rotation3f rotation = new Rotation3f(pitchRadians, yawRadians, rollRadians);
        Holder<EntityStore> holder = store.getRegistry().newHolder();
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(at), rotation));
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(ItemComponent.getComponentType(), new ItemComponent(stillStack(itemId)));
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
        // m2-glue2: the first museum's caged creatures (MuseumExhibitCritters) are retired with its one-file layout;
        // a living exhibit is ShowCreature's or ShowHabitat's under the generated plan.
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
            // The fixed stand-in layout only (no room file could be read): every exhibit stands as its item.
            if (spawn(world, slot.itemId(), at, slot.yawRadians(), slot.displayScale()) != null) {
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
        List<CompletableFuture<Ref<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore>>> loads = new ArrayList<>();
        for (int[] cell : cells) {
            int sx = Math.floorDiv(cell[0], 32);
            int sy = Math.floorDiv(cell[1], 32);
            int sz = Math.floorDiv(cell[2], 32);
            if (seen.add(((long) (sx & 0xFFFFF) << 40) | ((long) (sy & 0xFFFFF) << 20) | (sz & 0xFFFFF))) {
                loads.add(world.getChunkStore().getChunkSectionReferenceAsync(sx, sy, sz, GetChunkFlags.SET_TICKING));
            }
        }
        // m2-glue (the cause of "0 display entities against 28", m2-life's finding, and of m2-mounts' twins): a section
        // nobody is near stops ticking when its ACTIVE TIMER runs out, a few seconds after it was loaded
        // (SectionUnloadingSystem.tryUnload, read with javap on the 0.7.7 jar: not HOT, then ticking and
        // pollActiveTimer <= 0 puts the NonTicking marker on). Its entities are then parked in the section, out of
        // the entity store. Asking for a section that is already in memory with SET_TICKING hands back its reference
        // and changes nothing, so a room that had sat for a few seconds stayed parked through every wake. Here the
        // timers are started again and the marker is taken off, on the world's thread: the section ticks for
        // another window and its entities come back into the store.
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).thenCompose(ignored -> CompletableFuture.runAsync(() -> {
            var chunks = world.getChunkStore().getStore();
            var marker = com.hypixel.hytale.server.core.universe.world.storage.ChunkStore.REGISTRY.getNonTickingComponentType();
            for (var load : loads) {
                Ref<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore> section = load.getNow(null);
                if (section == null || !section.isValid()) {
                    continue;
                }
                var state = chunks.getComponent(section, com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection.getComponentType());
                if (state != null) {
                    state.resetActiveTimer();
                    state.resetKeepAlive();
                    // m2-glue2 (found on the real rooms, 150 cells across): the chunk COLUMN has its own keep-alive
                    // and active timers (WorldChunk, polled by ChunkUnloadingSystem, read with javap on 0.7.7). A
                    // column nobody is near is unloaded when its keep-alive runs out, sections and all, even though
                    // its sections' timers were just started again: a reconcile five seconds after a wake then read
                    // the far end of the Seam and the Reading Room as not in memory. The column's timers are started
                    // again with its sections'.
                    Ref<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore> column = state.getChunkColumnReference();
                    if (column != null && column.isValid()) {
                        var chunk = chunks.getComponent(column, com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk.getComponentType());
                        if (chunk != null) {
                            // 0.8: a column now ticks while any of its sections does; there is no column active timer to restart.
                            chunk.resetKeepAlive();
                        }
                        if (chunks.getArchetype(column).contains(marker)) {
                            chunks.tryRemoveComponent(column, marker);
                        }
                    }
                }
                if (chunks.getArchetype(section).contains(marker)) {
                    chunks.tryRemoveComponent(section, marker);
                }
            }
        }, world));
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

    // ================================================================================================ Museum 2
    // What the four ways of m2-mounts (item, posed, block, stage) share. Everything below works on a generated plan
    // (MuseumPlanGenerator.Plan) and a SNAPSHOT of the town record, on the interior's thread.

    /** The sparkle of every placing once m2-sense ships it; until then the vanilla one. */
    public static final String PLACE_SPARKLE = "Aetherhaven_Museum_Place_Sparkle";

    /** A display entity as the Museum 2 shows see it: its item, its place, its yaw and whether it carries a model. */
    public record Display(@Nonnull UUID id, @Nonnull String itemId, double x, double y, double z, float yawDegrees, boolean model,
                          float pitchDegrees, float rollDegrees, float scale, boolean still) {
        /** m2-poses: the shape every caller had before the attitude and the scale were read too (those read as unknown). */
        public Display(@Nonnull UUID id, @Nonnull String itemId, double x, double y, double z, float yawDegrees, boolean model) {
            this(id, itemId, x, y, z, yawDegrees, model, 0f, 0f, -1f, true);
        }

        /** m2-play-code: the shape before {@code still} (the stack's override of the dropped-item animation) was read. */
        public Display(@Nonnull UUID id, @Nonnull String itemId, double x, double y, double z, float yawDegrees, boolean model,
                       float pitchDegrees, float rollDegrees, float scale) {
            this(id, itemId, x, y, z, yawDegrees, model, pitchDegrees, rollDegrees, scale, true);
        }
    }

    /** World thread. Every display entity in memory now, with its yaw and whether a model is on it. */
    @Nonnull
    public static List<Display> displays(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Display> plain = new ArrayList<>();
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
                    Rotation3f rotation = transform.getRotation();
                    float yaw = (float) Math.toDegrees(rotation.yaw());
                    plain.add(new Display(id.getUuid(), item.getItemStack().getItemId(), at.x, at.y, at.z, yaw, false,
                        (float) Math.toDegrees(rotation.pitch()), (float) Math.toDegrees(rotation.roll()), -1f,
                        item.getItemStack().getOverrideDroppedItemAnimation()));
                }
            });
        // Whether a model is on it, and the scale the client is sent, are read after the walk: a component that is not
        // part of the query is asked by ref.
        List<Display> found = new ArrayList<>(plain.size());
        for (Display display : plain) {
            Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(display.id());
            boolean valid = ref != null && ref.isValid();
            ModelComponent model = !valid ? null : store.getComponent(ref, ModelComponent.getComponentType());
            boolean hasModel = model != null && model.getModel() != null;
            EntityScaleComponent entityScale = !valid || hasModel ? null : store.getComponent(ref, EntityScaleComponent.getComponentType());
            float scale = !valid ? -1f : hasModel ? model.getModel().getScale() : entityScale == null ? 1f : entityScale.getScale();
            found.add(new Display(display.id(), display.itemId(), display.x(), display.y(), display.z(), display.yawDegrees(), hasModel,
                display.pitchDegrees(), display.rollDegrees(), scale, display.still()));
        }
        return found;
    }

    /** The item id a seat's record really holds (an alias may have been given), else the exhibit's own id. */
    @Nullable
    public static String shownItemId(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull MuseumSeat seat) {
        if (seat.itemId() == null) {
            return null;
        }
        if (seat.alsoAccepts().isEmpty()) {
            // Nothing but the exhibit itself fills this seat: no saved stack has to be read to know what stands here.
            return seat.itemId();
        }
        TownMuseum.Donation donation = context.record().donation(seat.wingId(), seat.itemId());
        String given = donation == null ? null : MuseumStacks.itemIdOf(donation.stack());
        return given != null && seat.takes(given) && Item.getAssetMap().getAsset(given) != null ? given : seat.itemId();
    }

    /**
     * The block that stands for an exhibit: the exhibit's {@code showBlock}, else the item's own block. Null when the
     * item cannot be placed as a block on this server.
     */
    @Nullable
    public static String blockOf(@Nonnull String wingId, @Nonnull String exhibitId, @Nonnull String itemId) {
        MuseumWing wing = MuseumCatalog.current().wing(wingId);
        MuseumWing.Exhibit exhibit = wing == null ? null : wing.exhibit(exhibitId);
        String block = exhibit == null ? null : exhibit.showBlock();
        if (block == null) {
            Item item = Item.getAssetMap().getAsset(itemId);
            block = item != null && item.hasBlockType() ? item.getBlockId() : null;
        }
        return block != null && BlockType.getAssetMap().getIndex(block) >= 0 ? block : null;
    }

    /**
     * How a seat is REALLY shown here, after the fallbacks of DESIGN 3.1 that depend on the item: a {@code posed}
     * seat whose item has no model file of its own (a relic or a trophy is a block item) stands as its real block
     * when it is placeable, else as its item; a {@code block} seat whose item is no block is shown as its item.
     * Every other word is returned as the plan wrote it.
     */
    @Nonnull
    public static String wayOf(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull MuseumSeat seat) {
        String way = blockOrOwnWayOf(context, seat);
        // m2-game2: a placed block fills its cell and cannot be moved, turned or sized; a seat that would stand as a
        // block but has a Level 2 entry (the exhibit editor's pose for this item on this kind) is shown as an item
        // display instead, at the entry's offset, attitude and size (blockSize). Without an entry it stays a block.
        return MuseumShows.BLOCK.equals(way) && level2Of(context.plan(), seat) != null ? MuseumShows.ITEM : way;
    }

    /** m2-game2: whether a seat that would stand as a real block is shown as an item display (it has a Level 2 entry). */
    public static boolean blockAsItem(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull MuseumSeat seat) {
        return seat.itemId() != null && level2Of(context.plan(), seat) != null && MuseumShows.BLOCK.equals(blockOrOwnWayOf(context, seat));
    }

    /** {@link #wayOf} before a Level 2 entry turns a block into an item display. */
    @Nonnull
    private static String blockOrOwnWayOf(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull MuseumSeat seat) {
        String show = seat.show();
        if (seat.itemId() == null || !(MuseumShows.POSED.equals(show) || MuseumShows.BLOCK.equals(show))) {
            return show;
        }
        String itemId = shownItemId(context, seat);
        if (MuseumShows.POSED.equals(show)) {
            Item item = Item.getAssetMap().getAsset(itemId);
            if (item != null && item.getModel() != null && item.getTexture() != null) {
                return MuseumShows.POSED;
            }
        }
        return blockOf(seat.wingId(), seat.itemId(), itemId) != null ? MuseumShows.BLOCK : MuseumShows.ITEM;
    }

    /** Every bound seat of the plan that is really shown this way; after a placing, only the placed seat. */
    @Nonnull
    public static List<MuseumSeat> seatsOf(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull String way) {
        List<MuseumSeat> seats = new ArrayList<>();
        if (context.placed() != null) {
            if (context.placed().itemId() != null && way.equals(wayOf(context, context.placed()))) {
                seats.add(context.placed());
            }
            return seats;
        }
        for (MuseumSeat seat : context.plan().seats()) {
            if (seat.itemId() != null && way.equals(wayOf(context, seat))) {
                seats.add(seat);
            }
        }
        return seats;
    }

    /** The kind of the mount a seat belongs to, or null (a habitat seat, or a kind this server does not know). */
    @Nullable
    public static MuseumFixtureKind kindOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        MuseumMount mount = seat.mountId() == null ? null : plan.mount(seat.roomId(), seat.mountId());
        return mount == null ? null : MuseumFixtureKinds.of(mount.kind());
    }

    /** The weapon or tool family of an item id: the word after {@code Weapon_} or {@code Tool_}, else null. */
    @Nullable
    public static String familyOf(@Nonnull String itemId) {
        String[] parts = itemId.split("_");
        return parts.length >= 2 && ("Weapon".equals(parts[0]) || "Tool".equals(parts[0])) ? parts[1] : null;
    }

    private static MuseumFixtureKind.Pose poseOf(MuseumPlanGenerator.Plan plan, MuseumSeat seat, String itemId) {
        MuseumFixtureKind kind = kindOf(plan, seat);
        return kind == null ? MuseumFixtureKind.Pose.NONE : kind.poseFor(familyOf(itemId));
    }

    /**
     * The attitude (pitch, yaw, roll) of a posed seat: its Level 2 entry ({@link MuseumPoses}, keyed on the kind and
     * the exhibit's own item id) in place of the kind's pose for the family, whole. Its scale is NOT the scale shown:
     * that is {@link #scaleOf}.
     */
    @Nonnull
    public static MuseumFixtureKind.Pose anglesOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat, @Nonnull String itemId) {
        MuseumPoses.Entry entry = level2Of(plan, seat);
        return entry != null ? entry.pose() : poseOf(plan, seat, itemId);
    }

    /** The Level 2 entry of a seat's own exhibit on its mount's kind, or null (editor DESIGN 4.8). */
    @Nullable
    public static MuseumPoses.Entry level2Of(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        MuseumMount mount = seat.mountId() == null ? null : plan.mount(seat.roomId(), seat.mountId());
        return mount == null ? null : MuseumPoses.entry(mount.kind(), seat.itemId());
    }

    /**
     * The yaw a seat's display must have in the world, in degrees from 0 to 360: the seat's own plus, posed, the
     * attitude's yaw ({@link #anglesOf}); for the item way, plus its Level 2 entry's yaw only (the kind's pose yaw is
     * not used by this way).
     */
    public static float yawOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat, @Nonnull String itemId, boolean posed) {
        MuseumPoses.Entry entry = posed ? null : level2Of(plan, seat);
        double yaw = seat.yawDegrees() + (posed ? anglesOf(plan, seat, itemId).yaw() : entry != null ? entry.yaw() : 0);
        return (float) (((yaw % 360.0) + 360.0) % 360.0);
    }

    /**
     * m2-game2: the pitch and roll (degrees) of an item-way display: its Level 2 entry's, else 0 and 0 (the kind's
     * pose is not read by this way, so every exhibit without an entry stands as before).
     */
    @Nonnull
    public static float[] itemTiltOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        MuseumPoses.Entry entry = level2Of(plan, seat);
        return entry == null ? new float[] {0f, 0f} : new float[] {(float) entry.pitch(), (float) entry.roll()};
    }

    /**
     * m2-game2: the DATA scale of an item display (before the 0.6 of a plain block and the block factor): for a block
     * seat shown as an item, the entry's scale when set, else 1; otherwise {@link #scaleOf}.
     */
    public static float itemScaleOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat, @Nonnull String itemId, boolean fromBlock) {
        if (fromBlock) {
            MuseumPoses.Entry entry = level2Of(plan, seat);
            return entry != null && entry.scale() > 0 ? (float) entry.scale() : 1f;
        }
        return scaleOf(plan, seat, itemId);
    }

    /**
     * m2-game2: the item a block seat shown as an item display carries: the block that would stand there (the
     * exhibit's {@code showBlock}, e.g. {@code Ore_Iron_Stone} or {@code Rock_Crystal_Red_Medium}, else the item's own
     * block) when that block is also an item, so the display looks like the placed block; else the exhibit's item.
     */
    @Nullable
    public static String displayItemOf(@Nonnull MuseumSeat seat, @Nullable String itemId) {
        if (itemId == null || seat.itemId() == null) {
            return itemId;
        }
        String block = blockOf(seat.wingId(), seat.itemId(), itemId);
        return block != null && Item.getAssetMap().getAsset(block) != null ? block : itemId;
    }

    /** m2-game2: the size an item display is sent with: a block seat's at the placed block's size times its scale, else {@link #sizeFor}. */
    public static float itemSizeOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat, @Nonnull Item item, boolean fromBlock) {
        float scale = itemScaleOf(plan, seat, item.getId(), fromBlock);
        return fromBlock ? blockSize(item, scale) : sizeFor(item, scale <= 0f ? 1f : scale);
    }

    /**
     * The size a seat's exhibit is shown at, before the item's own {@code Scale}: the room slot's, else the
     * exhibit's, else the kind's pose for the item's family, else 1.
     */
    public static float scaleOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat, @Nonnull String itemId) {
        if (seat.scale() > 0) {
            return (float) seat.scale();
        }
        MuseumPoses.Entry entry = level2Of(plan, seat);
        if (entry != null && entry.scale() > 0) {
            // m2-poses: the Level 2 scale comes after the room slot's and before the exhibit's (editor DESIGN 4.4).
            return (float) entry.scale();
        }
        MuseumWing wing = MuseumCatalog.current().wing(seat.wingId());
        MuseumWing.Exhibit exhibit = wing == null || seat.itemId() == null ? null : wing.exhibit(seat.itemId());
        if (exhibit != null && exhibit.scale() > 0) {
            return (float) exhibit.scale();
        }
        double pose = poseOf(plan, seat, itemId).scale();
        return pose > 0 ? (float) pose : 1f;
    }

    private static <T> T none(T sample) {
        return null;
    }

    /**
     * A Model made from the item's OWN model file and texture (a weapon has no ModelAsset), at {@code scale} times the
     * item's own {@code Scale} (spellbooks 1.2 to 1.3, the Doomed shield 1.2: the pose survey measured them "in
     * game"). Null when the item has no model file. The 22-argument constructor is the one in the 0.7.7 jar (javap).
     */
    @Nullable
    public static Model itemModel(@Nonnull Item item, float scale) {
        if (item.getModel() == null || item.getTexture() == null) {
            return null;
        }
        ModelAsset player = ModelAsset.getAssetMap().getAsset("Player");
        if (player == null) {
            return null;
        }
        Model t = Model.createUnitScaleModel(player);
        float own = item.getScale() > 0f ? item.getScale() : 1f;
        return new Model(
            "Aetherhaven_Exhibit_" + item.getId(), scale * own, none(t.getRandomAttachmentIds()), none(t.getAttachments()),
            com.hypixel.hytale.math.shape.Box.horizontallyCentered(0.5, 0.5, 0.5), item.getModel(), item.getTexture(),
            none(t.getGradientSet()), none(t.getGradientId()), 0f, 0f, 0f, 0f, java.util.Map.of(), none(t.getCamera()), none(t.getLight()),
            none(t.getParticles()), none(t.getTrails()), none(t.getBlockCollisionEffects()), none(t.getPhysicsValues()), none(t.getDetailBoxes()), none(t.getPhobia()),
            none(t.getPhobiaModelAssetId()));
    }

    /**
     * World thread. A posed display: today's display entity (the item, so it is saved and recognised by item and
     * place) carrying the item's own model at an attitude. Angles in degrees. Null when the item has no model file.
     * The model is NOT saved by the engine; {@link #reconcileSeats} stands the display up again after a reload.
     */
    @Nullable
    public static UUID spawnPosed(
        @Nonnull World world, @Nonnull String itemId, @Nonnull Vector3d at, float pitchDegrees, float yawDegrees, float rollDegrees, float scale
    ) {
        Item item = Item.getAssetMap().getAsset(itemId);
        Model model = item == null ? null : itemModel(item, scale <= 0f ? 1f : scale);
        if (model == null) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Rotation3f rotation = new Rotation3f((float) Math.toRadians(pitchDegrees), (float) Math.toRadians(yawDegrees), (float) Math.toRadians(rollDegrees));
        Holder<EntityStore> holder = store.getRegistry().newHolder();
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(at), rotation));
        holder.addComponent(HeadRotation.getComponentType(), new HeadRotation(rotation));
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.ensureComponent(UUIDComponent.getComponentType());
        holder.addComponent(ItemComponent.getComponentType(), new ItemComponent(stillStack(itemId)));
        holder.addComponent(PreventPickup.getComponentType(), PreventPickup.INSTANCE);
        holder.addComponent(PreventItemMerging.getComponentType(), PreventItemMerging.INSTANCE);
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        Ref<EntityStore> ref = store.addEntity(holder, AddReason.SPAWN);
        UUIDComponent id = ref == null || !ref.isValid() ? null : store.getComponent(ref, UUIDComponent.getComponentType());
        return id == null ? null : id.getUuid();
    }

    /**
     * Whether this display stands on this seat: the seat is the NEAREST display seat of the plan to it, within the
     * tolerance. Nearest, because the seats of one tray or mantel may be closer together than the tolerance.
     */
    private static boolean on(MuseumSeat seat, Display display, List<MuseumSeat> displaySeats) {
        return seat.equals(seatUnder(displaySeats, display));
    }

    @Nullable
    private static MuseumSeat seatUnder(List<MuseumSeat> displaySeats, Display display) {
        MuseumSeat best = null;
        double bestDistance = MuseumDisplayPlan.TOLERANCE * MuseumDisplayPlan.TOLERANCE;
        for (MuseumSeat seat : displaySeats) {
            double dx = seat.x() - display.x();
            double dy = seat.y() - display.y();
            double dz = seat.z() - display.z();
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance <= bestDistance) {
                best = seat;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Every bound seat of the plan that is really shown as a display entity (the item and the posed way). */
    @Nonnull
    private static List<MuseumSeat> displaySeats(com.hexvane.aetherhaven.museum.show.MuseumShow.Context context) {
        List<MuseumSeat> seats = new ArrayList<>();
        for (MuseumSeat seat : context.plan().seats()) {
            if (seat.itemId() != null) {
                String way = wayOf(context, seat);
                if (MuseumShows.ITEM.equals(way) || MuseumShows.POSED.equals(way)) {
                    seats.add(seat);
                }
            }
        }
        return seats;
    }

    private static boolean sameYaw(float a, float b) {
        double off = Math.abs((((a - b) % 360.0) + 540.0) % 360.0 - 180.0);
        return off < 1.0;
    }

    private static boolean right(MuseumPlanGenerator.Plan plan, MuseumSeat seat, Display display, String itemId, boolean posed, boolean fromBlock) {
        // A posed display that came back from disk has lost its model (the engine saves the item, not a code-built
        // model): it is not right, and is stood up again. So is one whose room was turned under it.
        if (!display.itemId().equals(itemId) || (posed && !(display.model() && sameYaw(display.yawDegrees(), yawOf(plan, seat, itemId, true))))) {
            return false;
        }
        // m2-play-code: a display saved by an older jar was drawn as a dropped item (no animation override); it is not
        // right, and is replaced by a still one in the same pass (removed, then spawned: never two on one seat).
        if (!display.still()) {
            return false;
        }
        return exact(plan, seat, display, itemId, posed, fromBlock);
    }

    /** Below the exhibit editor's rounding (1e-4 block, 0.01 degree, 1e-4 scale) with room for float storage. */
    static final double EXACT_BLOCKS = 1e-3;
    static final double EXACT_DEGREES = 0.01;
    static final double EXACT_SCALE = 1e-3;

    private static double degreesOff(double a, double b) {
        return Math.abs((((a - b) % 360.0) + 540.0) % 360.0 - 180.0);
    }

    /**
     * m2-poses: whether a display carries exactly the transform its seat asks for now (place, yaw, for posed the tilt,
     * and the scale the client is sent), so a pose changed by a Poses file or a kind file, after a reload or a restart,
     * stands the display up again instead of leaving the old one. An unknown scale (-1) is not compared.
     */
    private static boolean exact(MuseumPlanGenerator.Plan plan, MuseumSeat seat, Display display, String itemId, boolean posed, boolean fromBlock) {
        if (Math.abs(display.x() - seat.x()) > EXACT_BLOCKS || Math.abs(display.y() - seat.y()) > EXACT_BLOCKS
            || Math.abs(display.z() - seat.z()) > EXACT_BLOCKS) {
            return false;
        }
        if (degreesOff(display.yawDegrees(), yawOf(plan, seat, itemId, posed)) > EXACT_DEGREES) {
            return false;
        }
        float wanted = scaleOf(plan, seat, itemId);
        Item item = Item.getAssetMap().getAsset(itemId);
        if (posed) {
            MuseumFixtureKind.Pose angles = anglesOf(plan, seat, itemId);
            if (degreesOff(display.pitchDegrees(), angles.pitch()) > EXACT_DEGREES || degreesOff(display.rollDegrees(), angles.roll()) > EXACT_DEGREES) {
                return false;
            }
            float own = item != null && item.getScale() > 0f ? item.getScale() : 1f;
            return display.scale() < 0f || Math.abs(display.scale() - wanted * own) <= EXACT_SCALE;
        }
        // m2-game2: the item way's tilt is its Level 2 entry's (0 and 0 without one).
        float[] tilt = itemTiltOf(plan, seat);
        if (degreesOff(display.pitchDegrees(), tilt[0]) > EXACT_DEGREES || degreesOff(display.rollDegrees(), tilt[1]) > EXACT_DEGREES) {
            return false;
        }
        // An item drawn through a ModelAsset carries the size inside its model; only a dropped-item drawing is compared.
        if (display.model() || item == null || display.scale() < 0f) {
            return true;
        }
        return Math.abs(display.scale() - itemSizeOf(plan, seat, item, fromBlock)) <= EXACT_SCALE;
    }

    /**
     * World thread. THE reconcile of the {@code item} and the {@code posed} way: one right display on every shown
     * seat of that way, none on a seat the record does not have. Idempotent. After a placing only the placed seat is
     * touched, and its placing effect is played.
     */
    @Nonnull
    public static com.hexvane.aetherhaven.museum.show.MuseumShow.Result reconcileSeats(
        @Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull String way
    ) {
        if (context.plan().isEmpty()) {
            return com.hexvane.aetherhaven.museum.show.MuseumShow.Result.NONE;
        }
        boolean posed = MuseumShows.POSED.equals(way);
        World world = context.interior();
        List<MuseumSeat> seats = seatsOf(context, way);
        if (seats.isEmpty()) {
            return com.hexvane.aetherhaven.museum.show.MuseumShow.Result.NONE;
        }
        List<Display> found = displays(world);
        List<MuseumSeat> all = displaySeats(context);
        int spawned = 0;
        int removed = 0;
        int kept = 0;
        for (MuseumSeat seat : seats) {
            if (!entitiesAwake(world, seat.x(), seat.y(), seat.z())) {
                // Review fix (the twins of THE OPEN FINDING): a display in a section with the NonTicking marker is
                // parked in the section, not in the entity store, so the scan above cannot see it; and an entity
                // added there is parked at once (UpdateLocationSystems.updateEntityInChunk removes it with
                // UNLOAD), so spawn() hands back no id while a second display is saved. Such a seat is left alone
                // until a reconcile finds its section awake.
                continue;
            }
            boolean wanted = context.shown(seat);
            boolean fromBlock = !posed && blockAsItem(context, seat);
            String itemId = fromBlock ? displayItemOf(seat, shownItemId(context, seat)) : shownItemId(context, seat);
            boolean have = false;
            for (Display display : found) {
                if (!on(seat, display, all)) {
                    continue;
                }
                if (wanted && !have && itemId != null && right(context.plan(), seat, display, itemId, posed, fromBlock)) {
                    have = true;
                } else if (remove(world, display.id())) {
                    removed++;
                }
            }
            if (!wanted || itemId == null) {
                continue;
            }
            if (have) {
                kept++;
                continue;
            }
            Vector3d at = new Vector3d(seat.x(), seat.y(), seat.z());
            float scale = scaleOf(context.plan(), seat, itemId);
            UUID made;
            if (posed) {
                MuseumFixtureKind.Pose pose = anglesOf(context.plan(), seat, itemId);
                made = spawnPosed(world, itemId, at, (float) pose.pitch(), yawOf(context.plan(), seat, itemId, true), (float) pose.roll(), scale);
            } else {
                // m2-game2: the item way also sends its Level 2 entry's pitch and roll, and a block seat shown as an
                // item is sized to its placed block.
                Item item = Item.getAssetMap().getAsset(itemId);
                float[] tilt = itemTiltOf(context.plan(), seat);
                made = item == null ? null : spawnSized(world, itemId, at, (float) Math.toRadians(tilt[0]),
                    (float) Math.toRadians(yawOf(context.plan(), seat, itemId, false)), (float) Math.toRadians(tilt[1]),
                    itemSizeOf(context.plan(), seat, item, fromBlock));
            }
            if (made != null) {
                spawned++;
                if (seat.equals(context.placed())) {
                    placingEffect(context, seat);
                }
            }
        }
        return new com.hexvane.aetherhaven.museum.show.MuseumShow.Result(spawned, removed, kept);
    }

    /**
     * World thread. Whether the entities of the chunk section holding this point are in the entity store now: the
     * section is in memory and does not carry the engine's {@code NonTicking} marker. Only then can a scan see a
     * display there, and only then does a spawned display stay in the store instead of being parked in the section.
     */
    public static boolean entitiesAwake(@Nonnull World world, double x, double y, double z) {
        com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore> section =
            com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.sectionRefAt(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        return section != null
            && !world.getChunkStore().getStore().getArchetype(section)
                .contains(com.hypixel.hytale.server.core.universe.world.storage.ChunkStore.REGISTRY.getNonTickingComponentType());
    }

    /** World thread. How many seats of this way hold their right display now. */
    public static int countSeats(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull String way) {
        if (context.plan().isEmpty()) {
            return 0;
        }
        boolean posed = MuseumShows.POSED.equals(way);
        List<Display> found = displays(context.interior());
        List<MuseumSeat> all = displaySeats(context);
        int count = 0;
        for (MuseumSeat seat : all) {
            if (!way.equals(wayOf(context, seat))) {
                continue;
            }
            boolean fromBlock = !posed && blockAsItem(context, seat);
            String itemId = fromBlock ? displayItemOf(seat, shownItemId(context, seat)) : shownItemId(context, seat);
            for (Display display : found) {
                if (itemId != null && on(seat, display, all) && right(context.plan(), seat, display, itemId, posed, fromBlock)) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    /**
     * World thread. Removes every display entity inside the recorded boxes that stands on no {@code item} or
     * {@code posed} seat of the plan. Both ways own the same kind of entity, so it is swept once (by the item way).
     */
    public static int sweepDisplays(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context) {
        if (context.plan().isEmpty() || context.boxes().isEmpty()) {
            return 0;
        }
        List<MuseumSeat> seats = displaySeats(context);
        int removed = 0;
        for (Display display : displays(context.interior())) {
            if (!inBoxes(context.boxes(), display.x(), display.y(), display.z())) {
                continue;
            }
            if (seatUnder(seats, display) == null && remove(context.interior(), display.id())) {
                removed++;
            }
        }
        return removed;
    }

    private static boolean inBoxes(List<int[]> boxes, double x, double y, double z) {
        for (int[] box : boxes) {
            if (box != null && box.length == 6 && x >= box[0] && x < box[3] + 1 && y >= box[1] && y < box[4] + 1 && z >= box[2] && z < box[5] + 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * World thread, right after {@code MuseumShows.reconcile} with {@code placed} set (m2-glue; m2-figures REQUEST 2,
     * m2-habitats REQUEST 8, m2-sense REQUEST 3). The item, posed and block ways play the placing effect themselves
     * when they stand the thing up; a figure, a stage block, a caged creature, a still specimen and a habitat resident
     * are played here, so every one of the eight ways is seen and heard. A habitat's effect is at its hatch or gate:
     * the splash (or the leaves) and that kind's own sound.
     */
    public static void placingEffectAfter(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull MuseumSeat seat) {
        String way = seat.show();
        if (!context.shown(seat) || MuseumShows.ITEM.equals(way) || MuseumShows.POSED.equals(way) || MuseumShows.BLOCK.equals(way)) {
            return;
        }
        MuseumHabitat habitat = MuseumShows.HABITAT.equals(way) && seat.habitatId() != null ? context.plan().habitat(seat.roomId(), seat.habitatId()) : null;
        MuseumHabitat.Use use = habitat == null ? null : habitat.use();
        if (use == null) {
            placingEffect(context, seat);
            return;
        }
        Store<EntityStore> store = context.interior().getEntityStore().getStore();
        Vector3d at = new Vector3d(use.x() + 0.5, use.y() + 0.9, use.z() + 0.5);
        MuseumFixtureKind kind = MuseumFixtureKinds.of(use.kind());
        String burst = burstFor(use.kind(), kind == null ? null : kind.burst(), MuseumDisplayService::particleLoaded);
        try {
            if (particleLoaded(burst)) {
                com.hypixel.hytale.server.core.universe.world.ParticleUtil.spawnParticleEffect(burst, at, store);
            }
        } catch (RuntimeException noBurst) {
            LOG.atFine().log("Museum: no %s in this game", burst);
        }
        String sound = kind == null ? null : kind.sound();
        if (sound == null) {
            return;
        }
        try {
            int index = com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent.getAssetMap().getIndex(sound);
            if (index != Integer.MIN_VALUE && index != com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent.EMPTY_ID) {
                com.hypixel.hytale.server.core.universe.world.SoundUtil.playSoundEvent3d(
                    index, com.hypixel.hytale.protocol.SoundCategory.SFX, at.x, at.y, at.z, 1f, 1f, store);
            }
        } catch (RuntimeException noSound) {
            LOG.atFine().log("Museum: placing sound %s is not in this game", sound);
        }
    }

    /** Today's burst at a habitat gate: the leaves at a Release Gate, the splash at any other kind. */
    static String defaultBurst(@Nullable String useKind) {
        return "release_gate".equals(useKind) ? "Aetherhaven_Museum_Leaves" : "Aetherhaven_Museum_Splash";
    }

    /** The burst ids a fixture kind named that are not in this game, each logged once. */
    private static final java.util.Set<String> UNKNOWN_BURSTS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * hkmuseum. Pure, apart from the one log line: the particle system played at a habitat gate of this kind. The
     * kind's own {@code burst} when it names one this game has; else today's ({@link #defaultBurst}). An id that is not
     * loaded falls back and is logged once per id.
     */
    @Nonnull
    static String burstFor(@Nullable String useKind, @Nullable String chosen, @Nonnull java.util.function.Predicate<String> loaded) {
        String fallback = defaultBurst(useKind);
        if (chosen == null || chosen.isBlank()) {
            return fallback;
        }
        if (loaded.test(chosen)) {
            return chosen;
        }
        if (UNKNOWN_BURSTS.add(chosen)) {
            LOG.atWarning().log("Museum: fixture kind %s names burst %s, which is not a particle system in this game; %s plays instead",
                useKind, chosen, fallback);
        }
        return fallback;
    }

    private static boolean particleLoaded(@Nullable String id) {
        try {
            return id != null && com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem.getAssetMap().getAsset(id) != null;
        } catch (RuntimeException | LinkageError none) {
            return false;
        }
    }

    /**
     * World thread. What a placing looks and sounds like at a seat (DESIGN 3.1): the sparkle and the kind's own
     * sound. An id that is not in this game yet (m2-sense ships them) is skipped without a word.
     */
    public static void placingEffect(@Nonnull com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, @Nonnull MuseumSeat seat) {
        Store<EntityStore> store = context.interior().getEntityStore().getStore();
        try {
            String sparkle = com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem.getAssetMap().getAsset(PLACE_SPARKLE) != null
                ? PLACE_SPARKLE : MuseumDonations.SPARKLE;
            com.hypixel.hytale.server.core.universe.world.ParticleUtil.spawnParticleEffect(sparkle, new Vector3d(seat.x(), seat.y() + 0.2, seat.z()), store);
        } catch (RuntimeException noSparkle) {
            LOG.atFine().log("Museum: no placing sparkle in this game");
        }
        MuseumFixtureKind kind = kindOf(context.plan(), seat);
        String sound = kind == null ? null : kind.sound();
        if (sound == null) {
            return;
        }
        try {
            int index = com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent.getAssetMap().getIndex(sound);
            if (index != Integer.MIN_VALUE && index != com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent.EMPTY_ID) {
                com.hypixel.hytale.server.core.universe.world.SoundUtil.playSoundEvent3d(
                    index, com.hypixel.hytale.protocol.SoundCategory.SFX, seat.x(), seat.y(), seat.z(), 1f, 1f, store);
            }
        } catch (RuntimeException noSound) {
            LOG.atFine().log("Museum: placing sound %s is not in this game", sound);
        }
    }
}
