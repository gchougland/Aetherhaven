package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hexvane.aetherhaven.museum.show.ShowFigure;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.tenancy.TenancyDisplays;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.math.util.ChunkUtil;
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
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventItemMerging;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.LinkedHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

public final class ShopSpotDisplayService {
    private static final float DISPLAY_SCALE = 0.85f;
    private static final double Y_OFFSET = 0.22;

    private ShopSpotDisplayService() {}

    /**
     * Runtime-only floating item props spawned above configured stalls; never save these into prefabs.
     * Distinguished from entity-tool item props by {@link Intangible}, which shop displays always have.
     */
    public static boolean isRuntimeShopDisplayProp(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        if (!ref.isValid()) {
            return false;
        }
        return isRuntimeShopDisplayPropHolder(
            store.getComponent(ref, ItemComponent.getComponentType()) != null,
            store.getComponent(ref, PreventPickup.getComponentType()) != null,
            store.getComponent(ref, PreventItemMerging.getComponentType()) != null,
            store.getComponent(ref, Intangible.getComponentType()) != null
        );
    }

    public static boolean isRuntimeShopDisplayProp(@Nonnull Holder<EntityStore> holder) {
        return isRuntimeShopDisplayPropHolder(
            holder.getComponent(ItemComponent.getComponentType()) != null,
            holder.getComponent(PreventPickup.getComponentType()) != null,
            holder.getComponent(PreventItemMerging.getComponentType()) != null,
            holder.getComponent(Intangible.getComponentType()) != null
        );
    }

    static boolean isRuntimeShopDisplayPropHolder(
        boolean hasItem,
        boolean hasPreventPickup,
        boolean hasPreventMerging,
        boolean hasIntangible
    ) {
        return hasItem && hasPreventPickup && hasPreventMerging && hasIntangible;
    }

    public static void syncDisplay(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull ShopSpotRecord record,
        @Nonnull TownRecord town
    ) {
        syncDisplay(world, store, null, plugin, registry, record, town);
    }

    public static void syncDisplay(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nullable CommandBuffer<EntityStore> commandBuffer,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull ShopSpotRecord record,
        @Nonnull TownRecord town
    ) {
        queueUpdate(world, plugin, registry, record, town);
    }

    private static void syncDisplayNow(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull ShopSpotRecord record,
        @Nonnull TownRecord town,
        @Nonnull DisplayBatch batch,
        @Nullable ShopFixtureCatalog.Fixture fixture
    ) {
        EntityWriter writer = new EntityWriter(store);
        if (!isSpotChunkLoaded(world, record)) {
            record.markDisplayReconciled(null);
            removeDisplayNow(world, store, plugin, registry, record, batch);
            return;
        }
        if (fixture != null && ShopFixtureCatalog.SHOW_WORN.equals(fixture.show())) {
            syncArmourFigure(world, store, plugin, registry, record, town, batch, fixture);
            return;
        }
        // Shops for rent: a fixture shows 1 to 3 copies, or a Sold out card. Null: one copy, as always.
        var plan = com.hexvane.aetherhaven.tenancy.TenancyDisplays.plan(world, record, town);
        boolean card = plan != null && plan.soldOut();
        if (!card && !batch.shouldShow(record, town) || plan != null && plan.places().isEmpty()) {
            removeDisplayNow(world, store, plugin, registry, record, batch);
            return;
        }
        String itemId = card ? com.hexvane.aetherhaven.tenancy.TenancyConstants.SOLD_OUT_CARD_ID : record.getItemId();
        if (itemId == null) {
            removeDisplayNow(world, store, plugin, registry, record, batch);
            return;
        }
        reconcileDisplayEntities(world, store, record, batch);
        Vector3d pos = blockCenter(record);
        pos.y += Y_OFFSET;
        if (plan != null) {
            pos = new Vector3d(plan.places().get(0));
        }
        String signature = (card ? "card" : ShopSpotJewelrySupport.listingDisplaySignature(itemId, record))
            + (plan != null ? "#fixture:" + plan.places().hashCode() + ":" + plan.copyScales().hashCode() + ":" + java.util.Arrays.deepHashCode(plan.rotations() == null ? null : plan.rotations().toArray()) : "");
        UUID existing = record.getDisplayEntityUuid();
        double[] turn = plan != null && !card ? plan.rotation(0) : null;
        if (existing != null) {
            Ref<EntityStore> ref = findEntityByUuid(store, existing);
            if (ref != null && ref.isValid() && signature.equals(record.getListingDisplaySignature())) {
                updateTransform(world, store, ref, pos, record, plan != null, turn);
                return;
            }
        }
        removeDisplayNow(world, store, plugin, registry, record, batch);
        float scale = plan != null && !card ? plan.scale() : DISPLAY_SCALE;
        Ref<EntityStore> spawned = spawnDisplay(writer, world, record, itemId, pos, scale, plan != null, card, turn);
        if (spawned != null && spawned.isValid()) {
            record.setListingDisplaySignature(signature);
            UUIDComponent uc = store.getComponent(spawned, UUIDComponent.getComponentType());
            if (uc != null) {
                record.setDisplayEntityUuid(uc.getUuid());
            }
        }
        if (plan != null) {
            for (int i = 1; i < plan.places().size(); i++) {
                Ref<EntityStore> copy = spawnDisplay(writer, world, record, itemId, new Vector3d(plan.places().get(i)), plan.copyScales().get(i), true, card, card ? null : plan.rotation(i));
                UUIDComponent cu = copy != null && copy.isValid() ? store.getComponent(copy, UUIDComponent.getComponentType()) : null;
                if (cu != null) {
                    record.copyDisplayUuids().add(cu.getUuid());
                }
            }
        }
    }

    private static void syncArmourFigure(World world, Store<EntityStore> store, AetherhavenPlugin plugin,
                                        ShopSpotRegistry registry, ShopSpotRecord record, TownRecord town, DisplayBatch batch,
                                        ShopFixtureCatalog.Fixture fixture) {
        String[] armor = new String[ShowFigure.SLOTS];
        java.util.Arrays.fill(armor, "");
        for (ShopSpotRecord listing : record.slots()) {
            if (!listing.hasStock()) continue;
            int slot = ShowFigure.slotOf(listing.getItemId());
            if (slot >= 0) armor[slot] = listing.getItemId();
        }
        var plan = TenancyDisplays.plan(world, record, town);
        boolean card = plan != null && plan.soldOut();
        float yaw = ShopSpotDisplayRotation.forRecord(world, record).yaw();
        String signature = "figure:" + String.join("|", armor) + ":" + yaw + ":" + card;
        reconcileDisplayEntities(world, store, record, batch);
        UUID existing = record.getDisplayEntityUuid();
        if (signature.equals(record.getListingDisplaySignature()) && existing != null
                && findEntityByUuid(store, existing) != null) return;
        removeDisplayNow(world, store, plugin, registry, record, batch);
        var at = record.getBlockPosition();
        var facing = com.hexvane.aetherhaven.plot.PlotBlockRotationUtil.readBlockYaw(world, at);
        Vector3d feet = TenancyDisplays.place(at, facing, fixture.wearerOrigin());
        var ref = ShowFigure.spawnShopFigure(world, feet, yaw, armor, java.util.Arrays.stream(armor).noneMatch(String::isEmpty));
        if (ref == null || !ref.isValid()) return;
        record.setDisplayEntityUuid(store.getComponent(ref, UUIDComponent.getComponentType()).getUuid());
        record.setListingDisplaySignature(signature);
        if (card) {
            var tag = spawnDisplay(new EntityWriter(store), world, record, com.hexvane.aetherhaven.tenancy.TenancyConstants.SOLD_OUT_CARD_ID,
                plan.places().getFirst(), DISPLAY_SCALE, true, true, null);
            if (tag != null && tag.isValid()) record.copyDisplayUuids().add(store.getComponent(tag, UUIDComponent.getComponentType()).getUuid());
        }
    }

    public static void syncAllInWorld(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ShopSpotRegistry registry
    ) {
        var tm = com.hexvane.aetherhaven.town.AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (ShopSpotRecord record : registry.allRecords()) {
            TownRecord town = tm.getTown(record.getTownId());
            if (town != null) {
                syncDisplay(world, store, plugin, registry, record, town);
            } else {
                removeDisplay(world, store, plugin, registry, record);
            }
        }
    }

    public static void removeDisplay(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull ShopSpotRecord record
    ) {
        removeDisplay(world, store, null, plugin, registry, record);
    }

    public static void removeDisplay(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nullable CommandBuffer<EntityStore> commandBuffer,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull ShopSpotRecord record
    ) {
        queueUpdate(world, plugin, registry, record, null);
    }

    /** Synchronous display teardown for plot relocation/removal on the world thread. */
    public static void removeDisplayImmediate(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull ShopSpotRecord record
    ) {
        var batch = new DisplayBatch(store, registry);
        for (var slot : record.slots()) {
            registry.displayUpdates.cancel(slot);
            removeDisplayNow(world, store, plugin, registry, slot, batch);
        }
    }

    private static void removeDisplayNow(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull ShopSpotRecord record,
        @Nonnull DisplayBatch batch
    ) {
        EntityWriter writer = new EntityWriter(store);
        reconcileDisplayEntities(world, store, record, batch);
        for (UUID copyId : record.copyDisplayUuids()) {
            Ref<EntityStore> copy = findEntityByUuid(store, copyId);
            if (copy != null && copy.isValid()) {
                writer.removeEntity(copy);
            }
        }
        record.copyDisplayUuids().clear();
        UUID id = record.getDisplayEntityUuid();
        record.setDisplayEntityUuid(null);
        record.setListingDisplaySignature(null);
        if (id == null) {
            return;
        }
        Ref<EntityStore> ref = findEntityByUuid(store, id);
        if (ref != null && ref.isValid()) {
            writer.removeEntity(ref);
        }
    }

    /** Coalesce overlapping tick, clock and purchase requests outside ECS processing. */
    private static void queueUpdate(World world, AetherhavenPlugin plugin, ShopSpotRegistry registry,
                                    ShopSpotRecord record, TownRecord town) {
        if (!registry.displayUpdates.offer(record.fixtureOwner(), town)) return;
        world.execute(() -> {
            var updates = registry.displayUpdates.drain();
            if (!world.isAlive()) return;
            var store = world.getEntityStore().getStore();
            if (store == null) return;
            var batch = new DisplayBatch(store, registry);
            for (var update : updates) {
                if (update.removal()) {
                    for (var slot : update.record().slots()) removeDisplayNow(world, store, plugin, registry, slot, batch);
                } else if (registry.get(update.record().getSpotId()) == update.record()) {
                    // Removed/replaced stalls must never be respawned by stale queued work.
                    var root = update.record();
                    var fixture = ShopFixtureSlots.fixture(world, root);
                    var slots = root.slots();
                    int visible = fixture == null || ShopFixtureCatalog.SHOW_WORN.equals(fixture.show()) ? 1 : fixture.listingSlots();
                    for (int i = 0; i < slots.size(); i++) {
                        var slot = slots.get(i);
                        if (i < visible) {
                            syncDisplayNow(world, store, plugin, registry, slot, update.town(), batch, fixture);
                        } else if (slot.getDisplayEntityUuid() != null || slot.copyDisplayCount() > 0) {
                            removeDisplayNow(world, store, plugin, registry, slot, batch);
                        }
                    }
                }
            }
        });
    }

    /** Removes stale floating item props at this stall (e.g. after server restart). */
    public static void purgeOrphanDisplayEntities(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull ShopSpotRecord record
    ) {
        record.markDisplayReconciled(null);
        reconcileDisplayEntities(world, store, record, new DisplayBatch(store, registry));
    }

    private static void reconcileDisplayEntities(World world, Store<EntityStore> store,
                                                  ShopSpotRecord record, DisplayBatch batch) {
        var chunk = activeDisplaySection(world, record);
        if (chunk == null) {
            record.markDisplayReconciled(null);
            return;
        }
        if (!record.needsDisplayReconciliation(chunk)) return;
        batch.purgeOrphans(record);
        record.markDisplayReconciled(chunk);
    }

    /** Lazy per-batch indexes: at most one villager scan and one display scan, never one per stall. */
    private static final class DisplayBatch {
        private final Store<EntityStore> store;
        private final ShopSpotRegistry registry;
        private Set<ShopSpotOpenService.Assignment> staffing;
        private Map<Long, List<Ref<EntityStore>>> displayCandidates;
        private record Workplace(UUID townId, UUID plotId) {}
        private final Map<Workplace, Boolean> staffedPlots = new HashMap<>();

        DisplayBatch(Store<EntityStore> store, ShopSpotRegistry registry) {
            this.store = store;
            this.registry = registry;
        }

        boolean shouldShow(ShopSpotRecord record, TownRecord town) {
            if (!record.hasStock()) return false;
            // A player's shop keeps its wares on show at night and without a clerk. Only buying needs the shop open.
            if (record.isPlayerControlled()) return true;
            if (!ShopSpotOpenService.isGameDay(store)) return false;
            return staffedPlots.computeIfAbsent(new Workplace(town.getTownId(), record.getPlotId()), key ->
                ShopSpotOpenService.hasStaffedWorkplace(record, town, kind -> {
                    if (staffing == null) staffing = ShopSpotOpenService.captureStaffing(store);
                    return staffing.contains(new ShopSpotOpenService.Assignment(key.townId(), key.plotId(), kind));
                }));
        }

        void purgeOrphans(ShopSpotRecord record) {
            if (displayCandidates == null) {
                displayCandidates = new HashMap<>();
                Set<UUID> protectedIds = collectDisplayEntityIds(registry);
                store.forEachChunk(Query.and(ItemComponent.getComponentType(), PreventPickup.getComponentType(),
                        PreventItemMerging.getComponentType(), Intangible.getComponentType(),
                        UUIDComponent.getComponentType(), TransformComponent.getComponentType()),
                    (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> ignored) -> {
                        for (int i = 0; i < chunk.size(); i++) {
                            var ref = chunk.getReferenceTo(i);
                            if (!ref.isValid() || protectedIds.contains(chunk.getComponent(i, UUIDComponent.getComponentType()).getUuid())) continue;
                            var p = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                            long key = ChunkUtil.indexChunkFromBlock((int)Math.floor(p.x), (int)Math.floor(p.z));
                            displayCandidates.computeIfAbsent(key, k -> new ArrayList<>()).add(ref);
                        }
                    });
            }
            // Include neighboring columns for stalls placed against a chunk edge.
            Set<Long> columns = new LinkedHashSet<>();
            for (int dx : new int[]{-2, 0, 2}) for (int dz : new int[]{-2, 0, 2})
                columns.add(ChunkUtil.indexChunkFromBlock(record.getBlockX()+dx, record.getBlockZ()+dz));
            for (long column : columns) for (var ref : displayCandidates.getOrDefault(column, List.of())) {
                if (!ref.isValid()) continue;
                var transform = store.getComponent(ref, TransformComponent.getComponentType());
                if (transform != null && isOrphanAtSpot(record, transform.getPosition()))
                    new EntityWriter(store).removeEntity(ref);
            }
        }
    }

    static boolean isOrphanAtSpot(ShopSpotRecord record, Vector3d position) {
        // As far as a display's copies may reach: displays may span several cells (a wardrobe-sized shelf).
        double reach = com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog.MAX_REACH + 0.25;
        return Math.abs(position.x - (record.getBlockX() + .5)) <= reach
            && Math.abs(position.y - record.getBlockY()) <= com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog.MAX_HEIGHT
            && Math.abs(position.z - (record.getBlockZ() + .5)) <= reach;
    }

    @Nonnull
    private static Set<UUID> collectDisplayEntityIds(@Nonnull ShopSpotRegistry registry) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (var root : registry.allRecords()) for (var r : root.slots()) {
            UUID displayId = r.getDisplayEntityUuid();
            if (displayId != null) {
                ids.add(displayId);
            }
            // A neighbour's live copies are not orphans of this display (displays stand side by side).
            ids.addAll(r.copyDisplayUuids());
        }
        return ids;
    }

    /** Non-ticking sections immediately unload spawned items; never recreate displays in them every refresh. */
    public static boolean isSpotChunkLoaded(@Nonnull World world, @Nonnull ShopSpotRecord record) {
        return activeDisplaySection(world, record) != null;
    }

    @Nullable
    private static Ref<ChunkStore> activeDisplaySection(World world, ShopSpotRecord record) {
        var chunks = world.getChunkStore();
        var section = chunks.getChunkSectionReferenceAtBlock(record.getBlockX(), record.getBlockY(), record.getBlockZ());
        if (section == null || !section.isValid() || ChunkSectionBlockUtil.blockSectionAt(world, record.getBlockX(), record.getBlockY(), record.getBlockZ()) == null) return null;
        return chunks.getStore().getArchetype(section).contains(ChunkStore.REGISTRY.getNonTickingComponentType())
            ? null : section;
    }

    @Nonnull
    private static Vector3d blockCenter(@Nonnull ShopSpotRecord record) {
        return new Vector3d(record.getBlockX() + 0.5, record.getBlockY(), record.getBlockZ() + 0.5);
    }

    private static void updateTransform(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Vector3d pos,
        @Nonnull ShopSpotRecord record,
        boolean fixture,
        @Nullable double[] turn
    ) {
        Rotation3f rot = displayRotation(world, record, fixture, turn);
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (tc != null) {
            tc.getPosition().set(pos);
            tc.getRotation().set(rot);
        }
        HeadRotation hr = store.getComponent(ref, HeadRotation.getComponentType());
        if (hr != null) {
            hr.getRotation().set(rot);
        }
    }

    @Nullable
    private static Ref<EntityStore> spawnDisplay(
        @Nonnull EntityWriter writer,
        @Nonnull World world,
        @Nonnull ShopSpotRecord record,
        @Nonnull String itemId,
        @Nonnull Vector3d pos,
        float scale,
        boolean fixture,
        boolean card,
        @Nullable double[] turn
    ) {
        Item item = Item.getAssetMap().getAsset(itemId);
        if (item == null) {
            return null;
        }
        Rotation3f rot = displayRotation(world, record, fixture, turn);
        Model model = fixture ? null : resolveItemModel(item, scale);
        Store<EntityStore> store = writer.store;
        Holder<EntityStore> holder = store.getRegistry().newHolder();
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(pos, rot));
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        ItemStack stack = card ? new ItemStack(itemId, 1) : ShopSpotJewelrySupport.buildDisplayStack(itemId, record);
        // A listing is persisted in shop_spots.json. Its rendered copies are rebuilt when the section ticks again.
        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
        holder.addComponent(ItemComponent.getComponentType(), new ItemComponent(stack));
        holder.addComponent(PreventPickup.getComponentType(), PreventPickup.INSTANCE);
        holder.addComponent(PreventItemMerging.getComponentType(), PreventItemMerging.INSTANCE);
        holder.addComponent(HeadRotation.getComponentType(), new HeadRotation(rot));
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.ensureComponent(UUIDComponent.getComponentType());
        if (model != null) {
            String modelId = resolveItemModelId(item);
            if (modelId != null) {
                holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
                holder.addComponent(
                    PersistentModel.getComponentType(),
                    new PersistentModel(new Model.ModelReference(modelId, scale, null, true))
                );
            }
        }
        if (fixture && model == null && !card) {
            holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(scale));
        }
        return writer.addEntity(holder);
    }

    private static Rotation3f displayRotation(World world, ShopSpotRecord record, boolean fixture, @Nullable double[] turn) {
        Rotation3f base = fixture
            ? new Rotation3f(0, ShopSpotDisplayRotation.yawFromBlockAt(world, record.getBlockPosition()), 0)
            : ShopSpotDisplayRotation.forRecord(world, record);
        return turned(base, turn);
    }

    /** A display's facing with a fixture's extra [pitch, yaw, roll] in degrees (an upright sword, a hung tool). */
    @Nonnull
    static Rotation3f turned(@Nonnull Rotation3f base, @Nullable double[] turnDegrees) {
        if (turnDegrees == null || turnDegrees.length != 3) {
            return base;
        }
        return new Rotation3f(
            base.pitch() + (float) Math.toRadians(turnDegrees[0]),
            base.yaw() + (float) Math.toRadians(turnDegrees[1]),
            base.roll() + (float) Math.toRadians(turnDegrees[2])
        );
    }

    @Nullable
    private static String resolveItemModelId(@Nonnull Item item) {
        String modelId = item.getModel();
        if (modelId == null && item.hasBlockType()) {
            BlockType blockType = BlockType.getAssetMap().getAsset(item.getId());
            if (blockType != null && blockType.getCustomModel() != null) {
                modelId = blockType.getCustomModel();
            }
        }
        return modelId;
    }

    @Nullable
    private static Model resolveItemModel(@Nonnull Item item, float scale) {
        String modelId = resolveItemModelId(item);
        if (modelId == null) {
            return null;
        }
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(modelId);
        return asset != null ? Model.createStaticScaledModel(asset, scale) : null;
    }

    @Nullable
    private static Ref<EntityStore> findEntityByUuid(@Nonnull Store<EntityStore> store, @Nonnull UUID uuid) {
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(uuid);
        return ref != null && ref.isValid() ? ref : null;
    }

    private static final class EntityWriter {
        private final Store<EntityStore> store;

        private EntityWriter(@Nonnull Store<EntityStore> store) {
            this.store = store;
        }

        void removeEntity(@Nonnull Ref<EntityStore> ref) {
            if (!ref.isValid()) {
                return;
            }
            store.removeEntity(ref, RemoveReason.REMOVE);
        }

        @Nullable
        Ref<EntityStore> addEntity(@Nonnull Holder<EntityStore> holder) {
            return store.addEntity(holder, AddReason.SPAWN);
        }
    }
}
