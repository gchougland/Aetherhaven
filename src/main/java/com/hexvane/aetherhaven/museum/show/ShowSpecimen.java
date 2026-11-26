package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumCatalog;
import com.hexvane.aetherhaven.museum.MuseumHabitat;
import com.hexvane.aetherhaven.museum.MuseumSeat;
import com.hexvane.aetherhaven.museum.MuseumSetPiece;
import com.hexvane.aetherhaven.museum.MuseumShows;
import com.hexvane.aetherhaven.museum.MuseumWing;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The {@code specimen} way of DESIGN 3.1: a still prop with a real ModelAsset kept by {@link PersistentModel} (scale
 * saved, animation sets kept so it holds its Idle pose), frozen, no AI, restored whole by the engine after a reload
 * (proof P5). OWNER: m2-habitats.
 *
 * <p>Shows two kinds of seat: a seat whose way is {@code specimen} (the Catch Board's Snapjaw, the Hoist Winch's whale
 * and shark; the model is the exhibit's {@code specimenModel}), and every living exhibit past the cap of DESIGN 4.6
 * ({@link ShowHabitat#overCap}), as a still model of its own creature at its home point. A specimen is recognised by
 * its model id and its point (within {@link #NEAR}), nothing stored. The sweep removes only still props whose model is
 * one this way could have put there, never a set piece's specimen model, a figure or a posed display.
 */
public final class ShowSpecimen implements MuseumShow {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final double NEAR = 0.6;

    @Nonnull
    @Override
    public String word() {
        return MuseumShows.SPECIMEN;
    }

    /** One still model the plan and record ask for. */
    public record Wanted(@Nonnull String seatKey, @Nonnull String model, double x, double y, double z, float yawDegrees, float scale,
                         float pitchDegrees, float rollDegrees, boolean staticModel) {
        /** m2-game2: the shape every caller had before the specimen way sent pitch and roll (both 0). */
        public Wanted(@Nonnull String seatKey, @Nonnull String model, double x, double y, double z, float yawDegrees, float scale) {
            this(seatKey, model, x, y, z, yawDegrees, scale, 0f, 0f, false);
        }

        /** A still that keeps its creature's animation sets (a living exhibit past the cap). */
        public Wanted(@Nonnull String seatKey, @Nonnull String model, double x, double y, double z, float yawDegrees, float scale,
                      float pitchDegrees, float rollDegrees) {
            this(seatKey, model, x, y, z, yawDegrees, scale, pitchDegrees, rollDegrees, false);
        }
    }

    /** A still prop in memory. */
    record Still(@Nonnull Ref<EntityStore> ref, @Nonnull String model, double x, double y, double z, float yawDegrees, float scale,
                 float pitchDegrees, float rollDegrees, boolean staticModel) {}

    /** m2-poses: below the exhibit editor's rounding, with room for float storage. */
    static final double EXACT_BLOCKS = 1e-3;
    static final double EXACT_DEGREES = 0.01;
    static final double EXACT_SCALE = 1e-3;

    /**
     * m2-poses: a still that stands exactly as wanted (place, yaw and scale), so a pose changed by a Poses file or a
     * kind file, after a reload or a restart, replaces the old still instead of keeping it.
     */
    private static boolean exact(@Nonnull Wanted wanted, @Nonnull Still still) {
        double off = Math.abs((((still.yawDegrees() - wanted.yawDegrees()) % 360.0) + 540.0) % 360.0 - 180.0);
        // m2-game2: the tilt too, so a changed Level 2 pitch or roll stands the still up again.
        double pitchOff = Math.abs((((still.pitchDegrees() - wanted.pitchDegrees()) % 360.0) + 540.0) % 360.0 - 180.0);
        double rollOff = Math.abs((((still.rollDegrees() - wanted.rollDegrees()) % 360.0) + 540.0) % 360.0 - 180.0);
        return still.model().equals(wanted.model()) && Math.abs(still.x() - wanted.x()) <= EXACT_BLOCKS && Math.abs(still.y() - wanted.y()) <= EXACT_BLOCKS
            && Math.abs(still.z() - wanted.z()) <= EXACT_BLOCKS && off <= EXACT_DEGREES && Math.abs(still.scale() - wanted.scale()) <= EXACT_SCALE
            && pitchOff <= EXACT_DEGREES && rollOff <= EXACT_DEGREES
            // m2-play-code: a specimen saved by an older jar with its animation sets (it played Idle) is replaced.
            && still.staticModel() == wanted.staticModel();
    }

    /** A living exhibit past the cap: the slot's scale, else its Level 2 entry's (m2-scale), else the exhibit's, else 1. */
    private static float scaleOf(@Nonnull MuseumSeat seat, double entryScale, @Nullable MuseumWing.Exhibit exhibit) {
        if (seat.scale() > 0) {
            return (float) seat.scale();
        }
        if (entryScale > 0) {
            return (float) entryScale;
        }
        if (exhibit != null && exhibit.scale() > 0) {
            return (float) exhibit.scale();
        }
        return 1f;
    }

    /** Every still model this way should show now, in plan order. */
    @Nonnull
    public static List<Wanted> wanted(@Nonnull Context context) {
        List<Wanted> out = new ArrayList<>();
        Set<String> over = ShowHabitat.overCap(context.plan(), context.record(), ShowHabitat.cap());
        for (MuseumSeat seat : context.plan().seats()) {
            if (!context.shown(seat)) {
                continue;
            }
            MuseumWing.Exhibit exhibit = ShowHabitat.exhibit(seat);
            if (MuseumShows.SPECIMEN.equals(seat.show())) {
                // The wing's specimenModel, else the fish's own creature model (the wings do not name it yet).
                Wanted want = specimenOf(context.plan(), seat);
                if (want != null) {
                    out.add(want);
                }
            } else if (MuseumShows.CREATURE.equals(seat.show()) && over.contains(seat.key())) {
                String model = ShowCreature.modelOf(ShowCreature.roleFor(seat));
                if (model != null) {
                    out.add(new Wanted(seat.key(), model, seat.x(), seat.y(), seat.z(), seat.yawDegrees(),
                        scaleOf(seat, ShowCreature.entryScale(context.plan(), seat), exhibit)));
                }
            }
        }
        for (MuseumHabitat habitat : context.plan().habitats()) {
            for (MuseumSeat seat : habitat.residents()) {
                if (!context.shown(seat) || !over.contains(seat.key())) {
                    continue;
                }
                String model = ShowHabitat.modelOfRole(ShowHabitat.roleFor(seat, habitat));
                if (model != null) {
                    Vector3d home = ShowHabitat.home(habitat, seat);
                    // Past the cap a fish rests on its tank floor rather than hanging in the water.
                    int[] box = ShowHabitat.boxAt(habitat, home.x, home.y, home.z);
                    double y = box == null ? home.y : box[1] + 0.02;
                    out.add(new Wanted(seat.key(), model, home.x, y, home.z, seat.yawDegrees(),
                        scaleOf(seat, ShowHabitat.entryScale(habitat, seat), ShowHabitat.exhibit(seat))));
                }
            }
        }
        return out;
    }

    /** World thread. Every non-NPC entity with a {@link PersistentModel} and a place. */
    @Nonnull
    static List<Still> list(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Still> out = new ArrayList<>();
        store.forEachChunk(Query.and(PersistentModel.getComponentType(), TransformComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    if (chunk.getComponent(index, NPCComponent.getComponentType()) != null) {
                        continue;
                    }
                    PersistentModel persistent = chunk.getComponent(index, PersistentModel.getComponentType());
                    TransformComponent transform = chunk.getComponent(index, TransformComponent.getComponentType());
                    if (persistent == null || transform == null || persistent.getModelReference() == null) {
                        continue;
                    }
                    String model = persistent.getModelReference().getModelAssetId();
                    if (model == null) {
                        continue;
                    }
                    Vector3d at = transform.getPosition();
                    out.add(new Still(chunk.getReferenceTo(index), model, at.x, at.y, at.z, (float) Math.toDegrees(transform.getRotation().yaw()),
                        persistent.getModelReference().getScale(), (float) Math.toDegrees(transform.getRotation().pitch()),
                        (float) Math.toDegrees(transform.getRotation().roll()), persistent.getModelReference().isStaticModel()));
                }
            });
        return out;
    }

    private static boolean near(@Nonnull Wanted wanted, @Nonnull Still still) {
        return still.model().equals(wanted.model()) && Math.abs(still.x() - wanted.x()) <= NEAR && Math.abs(still.z() - wanted.z()) <= NEAR
            && Math.abs(still.y() - wanted.y()) <= NEAR;
    }

    /**
     * World thread. Spawns a still model: a prop with the asset's model at {@code scale}, static, frozen, invulnerable,
     * with no AI and no item, saved by {@link PersistentModel}. Public so a set piece (the Beast Stand's bear) can use
     * the same recipe. Returns the entity, or null when the model is not loaded here.
     */
    @Nullable
    public static Ref<EntityStore> spawnStill(@Nonnull World world, @Nonnull String modelId, double x, double y, double z, float yawDegrees, float scale) {
        return spawnStill(world, modelId, x, y, z, 0f, yawDegrees, 0f, scale);
    }

    /** m2-game2: {@link #spawnStill} at an attitude (degrees): the specimen way sends its pose's pitch and roll too. */
    @Nullable
    public static Ref<EntityStore> spawnStill(
        @Nonnull World world, @Nonnull String modelId, double x, double y, double z, float pitchDegrees, float yawDegrees, float rollDegrees, float scale
    ) {
        return spawnStill(world, modelId, x, y, z, pitchDegrees, yawDegrees, rollDegrees, scale, false);
    }

    /**
     * m2-play-code: the same with the model's animation sets kept ({@code staticModel} false: a patron, a living exhibit
     * past the cap, held in its Idle) or left out ({@code staticModel} true: a specimen on its board or hoist, or a set
     * piece's mounted beast). A static model is what the creative Entity Tool's Model tab places
     * ({@code EntitySpawnPage.spawnModel}: {@code Model.createStaticScaledModel} and a {@code ModelReference} with
     * {@code staticModel} true): the server sends no animation sets, so the client has no animation to play and the
     * model stands in its authored pose. Saved by {@link PersistentModel} with the same flag, so it stays static
     * after a reload.
     */
    @Nullable
    public static Ref<EntityStore> spawnStill(
        @Nonnull World world, @Nonnull String modelId, double x, double y, double z, float pitchDegrees, float yawDegrees, float rollDegrees, float scale,
        boolean staticModel
    ) {
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(modelId);
        if (asset == null) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        // Animated: a creature's bind pose can be broken (the whale's flipper hangs straight down, see
        // pictures/museum2/m2-habitats/whale_static_bindpose.png); with its animation sets the client holds it in its
        // Idle pose. The figure spike: `false` keeps the animation sets through a reload.
        Model model = staticModel ? Model.createStaticScaledModel(asset, scale) : Model.createScaledModel(asset, scale);
        Rotation3f rotation = new Rotation3f((float) Math.toRadians(pitchDegrees), (float) Math.toRadians(yawDegrees), (float) Math.toRadians(rollDegrees));
        Holder<EntityStore> holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(x, y, z), rotation));
        holder.addComponent(HeadRotation.getComponentType(), new HeadRotation(rotation));
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        holder.addComponent(PersistentModel.getComponentType(), new PersistentModel(new Model.ModelReference(modelId, scale, null, staticModel)));
        if (!staticModel) {
            holder.addComponent(ActiveAnimationComponent.getComponentType(), new ActiveAnimationComponent());
        }
        if (model.getBoundingBox() != null) {
            holder.addComponent(BoundingBox.getComponentType(), new BoundingBox(model.getBoundingBox()));
        }
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.putComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.ensureComponent(Frozen.getComponentType());
        holder.putComponent(Invulnerable.getComponentType(), Invulnerable.INSTANCE);
        holder.ensureComponent(UUIDComponent.getComponentType());
        if (!staticModel) {
            MovementStates states = new MovementStates();
            states.idle = true;
            states.horizontalIdle = true;
            states.onGround = true;
            MovementStatesComponent movement = new MovementStatesComponent();
            movement.setMovementStates(states);
            holder.putComponent(MovementStatesComponent.getComponentType(), movement);
        }
        try {
            Ref<EntityStore> ref = store.addEntity(holder, AddReason.SPAWN);
            return ref == null || !ref.isValid() ? null : ref;
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: the still model %s could not be spawned", modelId);
            return null;
        }
    }

    private record Matching(List<Still> kept, List<Still> twins, List<Wanted> missing) {}

    @Nonnull
    private static Matching match(@Nonnull List<Wanted> wanted, @Nonnull List<Still> all) {
        Set<Ref<EntityStore>> claimed = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Still> kept = new ArrayList<>();
        List<Still> twins = new ArrayList<>();
        List<Wanted> missing = new ArrayList<>();
        // Pass 1: one still per wanted point; pass 2: what is left near a wanted point of its model is a twin. Two
        // wanted stills of one model at one point (two residents past the cap sharing a home) must not churn.
        // m2-poses: pass 1 keeps only a still that stands EXACTLY as wanted; one near it but turned, sized or moved
        // otherwise is then a twin, removed, and the wanted still is stood up afresh.
        for (Wanted want : wanted) {
            Still first = null;
            for (Still still : all) {
                if (!claimed.contains(still.ref()) && exact(want, still)) {
                    first = still;
                    break;
                }
            }
            if (first != null) {
                claimed.add(first.ref());
                kept.add(first);
            } else {
                missing.add(want);
            }
        }
        for (Wanted want : wanted) {
            for (Still still : all) {
                if (!claimed.contains(still.ref()) && near(want, still)) {
                    claimed.add(still.ref());
                    twins.add(still);
                }
            }
        }
        return new Matching(kept, twins, missing);
    }

    /**
     * Review fix, for a take-back: removes one still prop of {@code model} near the point that no wanted seat keeps.
     * World thread. Returns how many were removed (0 or 1).
     */
    static int removeUnclaimed(@Nonnull Context context, @Nonnull String model, double x, double y, double z) {
        List<Still> all = list(context.interior());
        Matching matching = match(wanted(context), all);
        Set<Ref<EntityStore>> claimed = Collections.newSetFromMap(new IdentityHashMap<>());
        matching.kept().forEach(still -> claimed.add(still.ref()));
        matching.twins().forEach(still -> claimed.add(still.ref()));
        Wanted at = new Wanted("", model, x, y, z, 0f, 1f);
        for (Still still : all) {
            if (!claimed.contains(still.ref()) && still.ref().isValid() && near(at, still)) {
                context.interior().getEntityStore().getStore().removeEntity(still.ref(), RemoveReason.REMOVE);
                return 1;
            }
        }
        return 0;
    }

    /** The model a specimen seat shows: the wing's specimenModel, else the fish's own creature model; null when none. */
    @Nullable
    public static String modelOf(@Nonnull MuseumSeat seat) {
        MuseumWing.Exhibit exhibit = ShowHabitat.exhibit(seat);
        String model = exhibit == null ? null : exhibit.specimenModel();
        if (model == null && seat.itemId() != null) {
            String fish = ShowHabitat.fishModel(seat.itemId());
            model = fish != null && ModelAsset.getAssetMap().getAsset(fish) != null ? fish : null;
        }
        return model;
    }

    /** The still model and point a specimen seat would show, whether or not it is given; null when none can be named. */
    @Nullable
    private static Wanted specimenOf(@Nonnull com.hexvane.aetherhaven.museum.MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        String model = modelOf(seat);
        if (model == null) {
            return null;
        }
        float[] yawScale = yawScaleOf(plan, seat);
        float[] tilt = tiltOf(plan, seat);
        // m2-play-code (Gibson: "the snapjaw on its plaque is animated, it should just be the static model"): a specimen
        // is the model as authored, with no animation sets, so the client has no Idle to play.
        // p3-rotate: the stored pose was made by eye on the editor's drawing, which shows the root of the Idle clip's
        // frame 0 (the fish models lie on their side there); that turn is folded into what is sent, so the static
        // model hangs as the editor shows it (SpecimenRest). Seat lines keep printing the stored numbers.
        SpecimenRest.Sent sent = SpecimenRest.convert(tilt[0], yawScale[0], tilt[1], seat.x(), seat.y(), seat.z(), yawScale[1], SpecimenRest.of(model));
        return new Wanted(seat.key() == null ? "" : seat.key(), model, sent.x(), sent.y(), sent.z(), sent.yaw(), yawScale[1], sent.pitch(), sent.roll(), true);
    }

    /**
     * The yaw (degrees, 0 to 360) and the scale of a specimen seat's still. m2-glue: the mount's kind turns and sizes
     * its specimen, as the Catch Board and the Hoist Winch were fitted (yaw = the seat's plus pose.yaw; size = the
     * room slot's, else the exhibit's, else pose.scale). m2-poses: a Level 2 entry stands in for the kind's pose
     * (yaw), and its scale comes after the slot's (editor DESIGN 4.4).
     */
    /**
     * m2-game2: the pitch and roll (degrees) of a specimen seat's still, from the same pose as its yaw: P = the Level 2
     * entry, else the kind's pose; P.pitch and P.roll (0 when the kind has no pose).
     */
    @Nonnull
    public static float[] tiltOf(@Nonnull com.hexvane.aetherhaven.museum.MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        com.hexvane.aetherhaven.museum.MuseumPoses.Entry entry = com.hexvane.aetherhaven.museum.MuseumDisplayService.level2Of(plan, seat);
        if (entry != null) {
            return new float[] {(float) entry.pitch(), (float) entry.roll()};
        }
        com.hexvane.aetherhaven.museum.MuseumFixtureKind kind = com.hexvane.aetherhaven.museum.MuseumDisplayService.kindOf(plan, seat);
        com.hexvane.aetherhaven.museum.MuseumFixtureKind.Pose pose = kind == null ? null : kind.pose();
        return pose == null ? new float[] {0f, 0f} : new float[] {(float) pose.pitch(), (float) pose.roll()};
    }

    @Nonnull
    public static float[] yawScaleOf(@Nonnull com.hexvane.aetherhaven.museum.MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        MuseumWing.Exhibit exhibit = ShowHabitat.exhibit(seat);
        com.hexvane.aetherhaven.museum.MuseumFixtureKind kind = com.hexvane.aetherhaven.museum.MuseumDisplayService.kindOf(plan, seat);
        com.hexvane.aetherhaven.museum.MuseumFixtureKind.Pose pose = kind == null || kind.pose() == null ? null : kind.pose();
        com.hexvane.aetherhaven.museum.MuseumPoses.Entry entry = com.hexvane.aetherhaven.museum.MuseumDisplayService.level2Of(plan, seat);
        double turn = entry != null ? entry.yaw() : pose == null ? 0 : pose.yaw();
        float yaw = (float) ((((seat.yawDegrees() + turn) % 360.0) + 360.0) % 360.0);
        float scale = seat.scale() > 0 ? (float) seat.scale()
            : entry != null && entry.scale() > 0 ? (float) entry.scale()
            : exhibit != null && exhibit.scale() > 0 ? (float) exhibit.scale()
            : pose != null && pose.scale() > 0 ? (float) pose.scale() : 1f;
        return new float[] {yaw, scale};
    }

    @Nonnull
    @Override
    public Result reconcile(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return Result.NONE;
        }
        World world = context.interior();
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Wanted> wanted = wanted(context);
        Matching matching = match(wanted, list(world));
        MuseumSeat placed = context.placed();
        // m2-fix-sleep (hunt2_worlds 4): the match runs over every wanted still so the claims stay right, but after a
        // placing only the placed seat's still is acted on, and never a still whose section is parked (NonTicking):
        // it is out of the entity store, so it reads as missing, and a still stood there now would be its twin.
        Wanted placedWant = null;
        if (placed != null) {
            for (Wanted want : wanted) {
                if (want.seatKey().equals(placed.key())) {
                    placedWant = want;
                }
            }
        }
        int removed = 0;
        for (Still twin : matching.twins()) {
            if (placed != null && (placedWant == null || !near(placedWant, twin))) {
                continue;
            }
            if (twin.ref().isValid()) {
                store.removeEntity(twin.ref(), RemoveReason.REMOVE);
                removed++;
            }
        }
        int spawned = 0;
        for (Wanted want : matching.missing()) {
            if (placed != null && !want.seatKey().equals(placed.key())) {
                continue;
            }
            if (!com.hexvane.aetherhaven.museum.MuseumDisplayService.entitiesAwake(world, want.x(), want.y(), want.z())) {
                continue;
            }
            spawned += spawnStill(world, want.model(), want.x(), want.y(), want.z(), want.pitchDegrees(), want.yawDegrees(), want.rollDegrees(), want.scale(),
                want.staticModel()) != null ? 1 : 0;
        }
        // Review fix: a take-back of a specimen seat (no sweep follows a placing) removes its still at once.
        if (placed != null && MuseumShows.SPECIMEN.equals(placed.show()) && !context.shown(placed)) {
            Wanted gone = specimenOf(context.plan(), placed);
            if (gone != null) {
                removed += removeUnclaimed(context, gone.model(), gone.x(), gone.y(), gone.z());
            }
        }
        return new Result(spawned, removed, matching.kept().size());
    }

    /** Models this way could have put into the world: every exhibit's specimen model and every living exhibit's own. */
    @Nonnull
    private static Set<String> ourModels(@Nonnull Context context) {
        Set<String> models = new HashSet<>();
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                if (exhibit.specimenModel() != null) {
                    models.add(exhibit.specimenModel());
                }
            }
        }
        for (MuseumHabitat habitat : context.plan().habitats()) {
            for (MuseumSeat seat : habitat.residents()) {
                String model = ShowHabitat.modelOfRole(ShowHabitat.roleFor(seat, habitat));
                if (model != null) {
                    models.add(model);
                }
            }
        }
        for (MuseumSeat seat : context.plan().seats()) {
            // p3-rotate: a specimen seat's own model (the whale, the hammerhead and the Snapjaw name no specimenModel):
            // the specimen fold moves the sent point up to about 0.65 block, beyond NEAR, so the sideways still an older
            // jar saved is no twin of the new one and must be swept as ours.
            if (MuseumShows.SPECIMEN.equals(seat.show())) {
                String model = modelOf(seat);
                if (model != null) {
                    models.add(model);
                }
            }
            if (MuseumShows.CREATURE.equals(seat.show())) {
                String model = ShowCreature.modelOf(ShowCreature.roleFor(seat));
                if (model != null) {
                    models.add(model);
                }
            }
        }
        for (MuseumSetPiece piece : context.plan().setPieces()) {
            if (piece.specimen() != null) {
                models.remove(piece.specimen().model());
            }
        }
        return models;
    }

    @Override
    public int sweep(@Nonnull Context context) {
        if (context.plan().isEmpty() || context.boxes().isEmpty()) {
            return 0;
        }
        World world = context.interior();
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Still> all = list(world);
        Set<Ref<EntityStore>> keep = Collections.newSetFromMap(new IdentityHashMap<>());
        match(wanted(context), all).kept().forEach(still -> keep.add(still.ref()));
        Set<String> ours = ourModels(context);
        int removed = 0;
        for (Still still : all) {
            if (keep.contains(still.ref()) || !ours.contains(still.model()) || !still.ref().isValid()
                || !ShowHabitat.inBoxes(context.boxes(), still.x(), still.y(), still.z())) {
                continue;
            }
            store.removeEntity(still.ref(), RemoveReason.REMOVE);
            removed++;
        }
        return removed;
    }

    @Override
    public int count(@Nonnull Context context) {
        return context.plan().isEmpty() ? 0 : match(wanted(context), list(context.interior())).kept().size();
    }

    /**
     * m2-play-code. World thread. Removes every still prop of {@code model} within {@link #NEAR} of the point that
     * still carries its animation sets (saved by an older jar), so a set piece's mounted beast is stood up again static.
     */
    public static int removeAnimatedNear(@Nonnull World world, @Nonnull String model, double x, double y, double z) {
        Wanted at = new Wanted("", model, x, y, z, 0f, 1f);
        int removed = 0;
        for (Still still : list(world)) {
            if (!still.staticModel() && still.ref().isValid() && near(at, still)) {
                world.getEntityStore().getStore().removeEntity(still.ref(), RemoveReason.REMOVE);
                removed++;
            }
        }
        return removed;
    }

    /** m2-play-code. For the checks: every still prop in memory as "model@x,y,z static|animated". */
    @Nonnull
    public static List<String> allStillsWithKind(@Nonnull World world) {
        List<String> out = new ArrayList<>();
        for (Still still : list(world)) {
            out.add(String.format(java.util.Locale.ROOT, "%s@%.2f,%.2f,%.2f %s", still.model(), still.x(), still.y(), still.z(),
                still.staticModel() ? "static" : "animated"));
        }
        return out;
    }

    /** For the checks: every still prop in memory as "model@x,y,z". */
    @Nonnull
    public static List<String> allStills(@Nonnull World world) {
        List<String> out = new ArrayList<>();
        for (Still still : list(world)) {
            out.add(String.format(java.util.Locale.ROOT, "%s@%.2f,%.2f,%.2f", still.model(), still.x(), still.y(), still.z()));
        }
        return out;
    }
}
