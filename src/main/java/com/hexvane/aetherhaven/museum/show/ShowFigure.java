package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumDisplayService;
import com.hexvane.aetherhaven.museum.MuseumMount;
import com.hexvane.aetherhaven.museum.MuseumSeat;
import com.hexvane.aetherhaven.museum.MuseumShows;
import com.hexvane.aetherhaven.monument.FounderMonumentStatueSkin;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The {@code figure} way of DESIGN 3.1: one prop entity on the player skeleton wearing the recorded armour; removed and
 * spawned again on every wake and on any armour difference. OWNER: m2-figures.
 *
 * <p>The recipe is the figure spike's (spike_figure.md part A, proved on 0.7.7): a plain entity, no NPC, with
 * {@link PropComponent} (so a figure loaded from disk is given a NetworkId again), a {@link PersistentModel} with a
 * real model asset id saved NON-static (so the pose held by the asset's {@code Idle} clip comes back),
 * {@code InventoryComponent.Armor} with {@code setOutdatedEquipment(true)}, yaw in both transform and head.
 *
 * <p>What a figure is, read back from the world with nothing stored: an entity with armour slots, {@link Frozen},
 * {@link PropComponent} and a saved model whose id starts with {@link #MODEL_PREFIX}, that is no NPC and no founder
 * statue. Which mount it belongs to: the mount whose stand point is within half a block of it.
 *
 * <p>When it is respawned: a figure with the wrong pose model, the wrong armour or the wrong place is removed and spawned
 * again; so is a figure without {@link MovementStatesComponent}, which is exactly a figure loaded from disk (that
 * component is not saved, spike run 2), so every wake from disk gives the client the first-spawn packet, the only one
 * proved to carry model, armour, pose and movement states together. A second reconcile right after finds every
 * figure right and does nothing.
 *
 * <p>The bare figure stands on its dais from the first visit (DESIGN 3.2: the undressed figure is the empty state);
 * an exhibit whose item no longer exists (a removed pack) is left off the figure, never written as an unknown id.
 */
public final class ShowFigure implements MuseumShow {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** Every museum figure's model asset id starts with this; the pose is the rest of the id. */
    public static final String MODEL_PREFIX = "Aetherhaven_Museum_Figure_";
    public static final String REST = "Rest";
    public static final String PROUD = "Proud";
    public static final String TAILOR = "Tailor";
    public static final String BOW = "Bow";
    /** Fixture kind of the Atelier's form; its poses default to Tailor and Bow. Every other figure kind: Rest and Proud. */
    public static final String TAILOR_FORM = "tailor_form";
    /** Armour slots of the engine's {@code ItemArmorSlot} order: Head, Chest, Hands, Legs. */
    public static final int SLOTS = 4;
    private static final double MATCH_RADIUS = 0.5;
    private static final double MATCH_HEIGHT = 1.0;
    // m2-poses: below the exhibit editor's rounding (0.01 degree, 1e-4 block) with room for float storage, so a figure
    // moved or turned by a Poses entry or a kind's seat point is stood up again; it was 0.02 rad and 0.05 block.
    private static final float YAW_TOLERANCE = (float) Math.toRadians(0.01);
    private static final double POSITION_TOLERANCE = 1e-3;

    @Nonnull
    @Override
    public String word() {
        return MuseumShows.FIGURE;
    }

    /** What one figure mount must show right now, worked out from plan + record only. */
    public record Wanted(@Nonnull MuseumMount mount, @Nonnull String modelId, @Nonnull String[] armor, double x, double y, double z, float yawRadians,
                         int pieces, boolean complete) {
        @Nonnull
        public String armorKey() {
            return String.join("|", armor);
        }
    }

    /** One museum figure found in the world. */
    public record Found(@Nonnull Ref<EntityStore> ref, @Nonnull String modelId, @Nonnull String armor, double x, double y, double z, float yaw, boolean moving) {
        public int pieces() {
            int n = 0;
            for (String id : armor.split("\\|", -1)) {
                n += id.isEmpty() ? 0 : 1;
            }
            return n;
        }

        boolean at(double wx, double wy, double wz) {
            return Math.abs(x - wx) <= MATCH_RADIUS && Math.abs(z - wz) <= MATCH_RADIUS && Math.abs(y - wy) <= MATCH_HEIGHT;
        }
    }

    // ------------------------------------------------------------------------------------------- plan + record

    /** Whether a mount is shown as a figure: any of its seats says {@code figure}. */
    public static boolean isFigureMount(@Nonnull MuseumMount mount) {
        for (MuseumSeat seat : mount.seats()) {
            if (MuseumShows.FIGURE.equals(seat.show())) {
                return true;
            }
        }
        return false;
    }

    /** The armour slot an item is worn in (0 Head, 1 Chest, 2 Hands, 3 Legs), or -1: no such item, or not armour. */
    public static int slotOf(@Nullable String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return -1;
        }
        Item item = Item.getAssetMap().getAsset(itemId);
        if (item == null || item.getArmor() == null || item.getArmor().getArmorSlot() == null) {
            return -1;
        }
        int slot = item.getArmor().getArmorSlot().ordinal();
        return slot >= 0 && slot < SLOTS ? slot : -1;
    }

    /** The pose model id: the mount's own pose name, else the kind's default; an unknown asset falls back to the default. */
    @Nonnull
    public static String modelFor(@Nonnull MuseumMount mount, boolean complete) {
        boolean tailor = TAILOR_FORM.equals(mount.kind());
        String fallback = complete ? (tailor ? BOW : PROUD) : (tailor ? TAILOR : REST);
        String named = complete ? mount.poseComplete() : mount.pose();
        if (named != null && !named.isBlank()) {
            String id = MODEL_PREFIX + named.trim();
            if (ModelAsset.getAssetMap().getAsset(id) != null) {
                return id;
            }
            LOGGER.atFine().log("Museum figure: pose %s of %s is not a model asset; %s is used", id, mount.key(), fallback);
        }
        return MODEL_PREFIX + fallback;
    }

    /** What the mount must show. Pure: reads the plan's mount and the record snapshot. */
    @Nonnull
    public static Wanted wanted(@Nonnull MuseumMount mount, @Nonnull Context context) {
        String[] armor = new String[SLOTS];
        java.util.Arrays.fill(armor, "");
        int bound = 0;
        int shown = 0;
        int pieces = 0;
        MuseumSeat first = null;
        for (MuseumSeat seat : mount.seats()) {
            if (first == null) {
                first = seat;
            }
            if (seat.itemId() == null) {
                continue;
            }
            bound++;
            if (!context.shown(seat)) {
                continue;
            }
            shown++;
            int slot = slotOf(seat.itemId());
            if (slot < 0) {
                LOGGER.atFine().log("Museum figure: %s on %s is no armour this server knows; left off the figure", seat.itemId(), mount.key());
                continue;
            }
            if (armor[slot].isEmpty()) {
                armor[slot] = seat.itemId();
                pieces++;
            }
        }
        boolean complete = bound > 0 && shown == bound;
        double x = first != null ? first.x() : mount.x() + 0.5;
        double y = first != null ? first.y() : mount.y() + 1.0;
        double z = first != null ? first.z() : mount.z() + 0.5;
        float yaw = first != null ? (float) Math.toRadians(yawDegreesOf(mount, first)) : 0f;
        return new Wanted(mount, modelFor(mount, complete), armor, x, y, z, yaw, pieces, complete);
    }

    /**
     * The yaw of a figure in degrees: its mount's first seat's. m2-poses: plus the yaw of the Level 2 entry of that
     * seat's exhibit on the mount's kind (editor DESIGN 4.4, figure; the offset is already in the seat point).
     */
    public static double yawDegreesOf(@Nonnull MuseumMount mount, @Nonnull MuseumSeat first) {
        com.hexvane.aetherhaven.museum.MuseumPoses.Entry entry = com.hexvane.aetherhaven.museum.MuseumPoses.entry(mount.kind(), first.itemId());
        return entry == null ? first.yawDegrees() : first.yawDegrees() + entry.yaw();
    }

    @Nonnull
    static List<Wanted> wantedAll(@Nonnull Context context) {
        List<Wanted> all = new ArrayList<>();
        for (MuseumMount mount : context.plan().mounts()) {
            if (isFigureMount(mount)) {
                all.add(wanted(mount, context));
            }
        }
        return all;
    }

    // ------------------------------------------------------------------------------------------- the world

    /**
     * Every museum figure in the world inside the boxes. With no boxes this finds NOTHING, so a sweep or count on a
     * save with no recorded bounds removes nothing; the reconcile matches figures by mount position and uses
     * {@link #findAll}.
     */
    @Nonnull
    public static List<Found> find(@Nonnull World world, @Nonnull List<int[]> boxes) {
        return boxes.isEmpty() ? List.of() : scan(world, boxes);
    }

    /** Every museum figure in the loaded world, wherever it stands. */
    @Nonnull
    public static List<Found> findAll(@Nonnull World world) {
        return scan(world, List.of());
    }

    @Nonnull
    private static List<Found> scan(@Nonnull World world, @Nonnull List<int[]> boxes) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Found> found = new ArrayList<>();
        store.forEachChunk(
            Query.and(InventoryComponent.Armor.getComponentType(), Frozen.getComponentType(), PropComponent.getComponentType(), TransformComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    if (chunk.getComponent(i, NPCComponent.getComponentType()) != null || chunk.getComponent(i, FounderMonumentStatueSkin.getComponentType()) != null) {
                        continue;
                    }
                    PersistentModel saved = chunk.getComponent(i, PersistentModel.getComponentType());
                    String id = saved == null || saved.getModelReference() == null ? null : saved.getModelReference().getModelAssetId();
                    if (id == null || !id.startsWith(MODEL_PREFIX)) {
                        continue;
                    }
                    TransformComponent transform = chunk.getComponent(i, TransformComponent.getComponentType());
                    Vector3d at = transform.getPosition();
                    if (!inside(boxes, at.x, at.y, at.z)) {
                        continue;
                    }
                    found.add(new Found(chunk.getReferenceTo(i), id, armorOf(chunk.getComponent(i, InventoryComponent.Armor.getComponentType())),
                        at.x, at.y, at.z, transform.getRotation().yaw(), chunk.getComponent(i, MovementStatesComponent.getComponentType()) != null));
                }
            });
        return found;
    }

    static boolean inside(@Nonnull List<int[]> boxes, double x, double y, double z) {
        if (boxes.isEmpty()) {
            return true;
        }
        for (int[] b : boxes) {
            if (b != null && b.length == 6 && x >= b[0] && x < b[3] + 1 && y >= b[1] && y < b[4] + 1 && z >= b[2] && z < b[5] + 1) {
                return true;
            }
        }
        return false;
    }

    /** The armour ids in slot order joined with {@code |}, an empty slot as an empty string. */
    @Nonnull
    public static String armorOf(@Nullable InventoryComponent.Armor worn) {
        if (worn == null) {
            return "";
        }
        ItemContainer shown = worn.getInventory();
        String[] ids = new String[SLOTS];
        for (short i = 0; i < SLOTS; i++) {
            ItemStack stack = i < shown.getCapacity() ? shown.getItemStack(i) : null;
            ids[i] = ItemStack.isEmpty(stack) ? "" : stack.getItemId();
        }
        return String.join("|", ids);
    }

    /** Spawns one figure. World thread. Returns false when the pose model is not loaded. */
    public static boolean spawn(@Nonnull World world, @Nonnull Wanted wanted) {
        return spawnRaw(world, wanted.modelId(), wanted.x(), wanted.y(), wanted.z(), wanted.yawRadians(), wanted.armor());
    }

    /** Spawns a figure with exactly these armour ids (an id the server does not know is written as given; checks only). */
    public static boolean spawnRaw(@Nonnull World world, @Nonnull String modelId, double x, double y, double z, float yaw, @Nonnull String[] armor) {
        Ref<EntityStore> ref = spawnFigure(world, modelId, x, y, z, yaw, armor, true);
        return ref != null && ref.isValid();
    }

    /** Shop figures are derived from their listings. Only the museum owns saved pose entities. */
    @Nullable
    public static Ref<EntityStore> spawnShopFigure(World world, Vector3d feet, float yaw, String[] armor, boolean complete) {
        return spawnFigure(world, MODEL_PREFIX + (complete ? PROUD : REST), feet.x, feet.y, feet.z, yaw, armor, false);
    }

    @Nullable
    private static Ref<EntityStore> spawnFigure(World world, String modelId, double x, double y, double z, float yaw,
                                               String[] armor, boolean persistent) {
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(modelId);
        if (asset == null) {
            LOGGER.atWarning().log("Museum figure: model asset %s is missing; no figure spawned", modelId);
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Model model = Model.createScaledModel(asset, 1.0f);
        Rotation3f rotation = new Rotation3f(0f, yaw, 0f);
        Holder<EntityStore> holder = store.getRegistry().newHolder();
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(x, y, z), rotation));
        holder.addComponent(HeadRotation.getComponentType(), new HeadRotation(rotation));
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        // false = not a static model: the animation sets come back after a load, so the pose held by Idle survives.
        if (persistent) {
            holder.addComponent(PersistentModel.getComponentType(), new PersistentModel(new Model.ModelReference(modelId, 1.0f, null, false)));
        } else {
            holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
            holder.ensureComponent(com.hypixel.hytale.server.core.modules.entity.component.Intangible.getComponentType());
        }
        holder.addComponent(ActiveAnimationComponent.getComponentType(), new ActiveAnimationComponent());
        holder.addComponent(BoundingBox.getComponentType(), new BoundingBox(Box.horizontallyCentered(0.8, 2.0, 0.8)));
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.ensureComponent(Frozen.getComponentType());
        holder.putComponent(Invulnerable.getComponentType(), Invulnerable.INSTANCE);
        holder.ensureComponent(UUIDComponent.getComponentType());
        MovementStates states = new MovementStates();
        states.idle = true;
        states.horizontalIdle = true;
        states.onGround = true;
        MovementStatesComponent movement = new MovementStatesComponent();
        movement.setMovementStates(states);
        holder.putComponent(MovementStatesComponent.getComponentType(), movement);
        InventoryComponent.Armor worn = new InventoryComponent.Armor(InventoryComponent.DEFAULT_ARMOR_CAPACITY);
        ItemContainer slots = worn.getInventory();
        for (short i = 0; i < armor.length && i < slots.getCapacity(); i++) {
            if (armor[i] != null && !armor[i].isEmpty()) {
                slots.setItemStackForSlot(i, new ItemStack(armor[i], 1));
            }
        }
        worn.setOutdatedEquipment(true);
        holder.putComponent(InventoryComponent.Armor.getComponentType(), worn);
        return store.addEntity(holder, AddReason.SPAWN);
    }

    private static boolean right(@Nonnull Found found, @Nonnull Wanted wanted) {
        // Matched within half a block, but kept only where it should stand: a seat point that moved (a fixture's new
        // height, a re-laid room) respawns the figure instead of leaving it floating or sunk until the next wake.
        return found.moving() && found.modelId().equals(wanted.modelId()) && found.armor().equals(wanted.armorKey())
            && Math.abs(angle(found.yaw() - wanted.yawRadians())) <= YAW_TOLERANCE
            && Math.abs(found.x() - wanted.x()) <= POSITION_TOLERANCE && Math.abs(found.y() - wanted.y()) <= POSITION_TOLERANCE
            && Math.abs(found.z() - wanted.z()) <= POSITION_TOLERANCE;
    }

    private static float angle(float radians) {
        double a = radians % (2 * Math.PI);
        if (a > Math.PI) {
            a -= 2 * Math.PI;
        } else if (a < -Math.PI) {
            a += 2 * Math.PI;
        }
        return (float) a;
    }

    // ------------------------------------------------------------------------------------------- the show

    @Nonnull
    @Override
    public Result reconcile(@Nonnull Context context) {
        List<Wanted> wanted = wantedAll(context);
        if (wanted.isEmpty()) {
            return Result.NONE;
        }
        World world = context.interior();
        Store<EntityStore> store = world.getEntityStore().getStore();
        // By position, not by box: a figure mount is matched wherever the boxes say the build is.
        List<Found> found = findAll(world);
        int spawned = 0;
        int removed = 0;
        int kept = 0;
        MuseumSeat placed = context.placed();
        MuseumMount placedMount = placed == null || placed.mountId() == null ? null : context.plan().mount(placed.roomId(), placed.mountId());
        for (Wanted want : wanted) {
            // m2-fix-sleep (hunt2_worlds 4): after a placing only the placed seat's own mount is looked at, and never a
            // mount whose section is parked (NonTicking): its figure is out of the entity store, so the scan cannot see
            // it, and a figure stood there now would be parked beside it and saved, two on one dais after the wake.
            // Review (m2-fix-sleep): keyed on the placing itself, not on its mount. A placing on a seat without a mount
            // (a habitat resident) touches no figure: its snapshot may be older than an armour placing on another dais.
            if (placed != null && (placedMount == null || !want.mount().key().equals(placedMount.key()))) {
                continue;
            }
            if (!MuseumDisplayService.entitiesAwake(world, want.x(), want.y(), want.z())) {
                continue;
            }
            boolean keep = false;
            for (Found figure : found) {
                if (!figure.at(want.x(), want.y(), want.z()) || !figure.ref().isValid()) {
                    continue;
                }
                if (!keep && right(figure, want)) {
                    keep = true;
                } else {
                    store.removeEntity(figure.ref(), RemoveReason.REMOVE);
                    removed++;
                }
            }
            if (keep) {
                kept++;
            } else if (spawn(world, want)) {
                spawned++;
            }
        }
        if (spawned > 0 || removed > 0) {
            LOGGER.atFine().log("Museum figures %s: %d spawned, %d removed, %d kept", context.townId(), spawned, removed, kept);
        }
        return new Result(spawned, removed, kept);
    }

    /** Removes every museum figure inside the boxes that stands on no figure mount of the plan. */
    @Override
    public int sweep(@Nonnull Context context) {
        List<Wanted> wanted = wantedAll(context);
        Store<EntityStore> store = context.interior().getEntityStore().getStore();
        int removed = 0;
        for (Found figure : find(context.interior(), context.boxes())) {
            boolean owned = false;
            for (Wanted want : wanted) {
                if (figure.at(want.x(), want.y(), want.z())) {
                    owned = true;
                    break;
                }
            }
            if (!owned && figure.ref().isValid()) {
                store.removeEntity(figure.ref(), RemoveReason.REMOVE);
                removed++;
            }
        }
        return removed;
    }

    /** Armour pieces worn by figures standing on figure mounts of the plan, read from the world. */
    @Override
    public int count(@Nonnull Context context) {
        List<Wanted> wanted = wantedAll(context);
        int pieces = 0;
        for (Found figure : find(context.interior(), context.boxes())) {
            for (Wanted want : wanted) {
                if (figure.at(want.x(), want.y(), want.z())) {
                    pieces += figure.pieces();
                    break;
                }
            }
        }
        return pieces;
    }

    /** One line for logs and checks. */
    @Nonnull
    public static String describe(@Nonnull Found figure) {
        return String.format(Locale.ROOT, "%s [%s] at %.2f,%.2f,%.2f yaw %.3f%s", figure.modelId(), figure.armor(), figure.x(), figure.y(), figure.z(), figure.yaw(),
            figure.moving() ? "" : " (loaded, no movement state)");
    }

    /**
     * Called once from MuseumBootstrap.register during plugin setup. Nothing to register: a figure uses only engine
     * components, and the pose model assets load with the asset pack.
     */
    public static void register(@Nonnull com.hexvane.aetherhaven.AetherhavenPlugin core, @Nonnull com.hypixel.hytale.server.core.plugin.JavaPlugin host) {}
}
