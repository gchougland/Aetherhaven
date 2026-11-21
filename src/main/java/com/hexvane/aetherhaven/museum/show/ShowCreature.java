package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumSeat;
import com.hexvane.aetherhaven.museum.MuseumShows;
import com.hexvane.aetherhaven.museum.MuseumWing;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The {@code creature} way of DESIGN 3.1: one caged NPC in its own Vivarium Tank (the first museum's
 * {@code MuseumExhibitCritters} (retired by m2-glue2), proved in the critter spike, moved here). OWNER: m2-habitats.
 *
 * <p>A creature is recognised by its caged role and by standing at its seat (within {@link #NEAR} across and
 * {@link #NEAR_UP} up), nothing stored. It is the fallback of a critter whose shared habitat failed (P13) and the
 * Receiving Room's place for a creature with no habitat. Past the cap of DESIGN 4.6 the seat is left to
 * {@link ShowSpecimen}. Does nothing while the plan is empty (the first museum's tanks are its own).
 */
public final class ShowCreature implements MuseumShow {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** Every caged role is this prefix plus the critter's vanilla role id, which is also its model id. */
    public static final String CAGED_PREFIX = "Aetherhaven_Museum_Caged_";
    static final double NEAR = 0.75;
    static final double NEAR_UP = 1.5;
    /** Free space inside the tank glass is 0.75 wide and 0.53 tall; a hitbox is fitted into a little less. */
    private static final double FREE_WIDTH = 0.70;
    private static final double FREE_HEIGHT = 0.50;

    @Nonnull
    @Override
    public String word() {
        return MuseumShows.CREATURE;
    }

    static boolean isCagedRole(@Nullable String role) {
        return role != null && role.startsWith(CAGED_PREFIX);
    }

    /** The caged role of a creature seat: the exhibit's {@code creature}, else the caged role of its critter. */
    @Nullable
    public static String roleFor(@Nonnull MuseumSeat seat) {
        if (seat.itemId() == null) {
            return null;
        }
        MuseumWing.Exhibit exhibit = ShowHabitat.exhibit(seat);
        // Review fix: only a caged role is this way's. A wing's habitat role (_Museum_Swim_ ...) here was never listed
        // by listAll, so it was spawned again on every reconcile and swept by the habitat way.
        if (exhibit != null && exhibit.creature() != null && exhibit.creature().contains("_Museum_Caged_")) {
            return exhibit.creature();
        }
        String model = ShowHabitat.critterModel(seat.itemId());
        return model == null ? null : CAGED_PREFIX + model;
    }

    /** The model a caged role shows: the text after the prefix, or after the last {@code _Museum_<Mode>_} of a pack role. */
    @Nullable
    public static String modelOf(@Nullable String role) {
        if (role == null) {
            return null;
        }
        int at = role.lastIndexOf("_Museum_Caged_");
        return at >= 0 ? role.substring(at + "_Museum_Caged_".length()) : ShowHabitat.modelOfRole(role);
    }

    private static boolean near(@Nonnull MuseumSeat seat, @Nonnull ShowHabitat.Found found) {
        return Math.abs(found.x() - seat.x()) <= NEAR && Math.abs(found.z() - seat.z()) <= NEAR && found.y() >= seat.y() - 0.5
            && found.y() <= seat.y() + NEAR_UP;
    }

    /** m2-scale: {@code stale} is a missing seat's creature at another size, removed once its replacement stands. */
    private record Matching(Map<String, ShowHabitat.Found> kept, List<ShowHabitat.Found> twins, List<MuseumSeat> missing,
                            Map<String, ShowHabitat.Found> stale) {}

    /**
     * m2-scale: the Level 2 scale for a caged creature, keyed by its mount's kind and the exhibit's item id, or 0 when
     * no entry sets one. Only the scale is used; the offset and angles are not.
     */
    public static double entryScale(@Nonnull com.hexvane.aetherhaven.museum.MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        com.hexvane.aetherhaven.museum.MuseumMount mount = seat.mountId() == null ? null : plan.mount(seat.roomId(), seat.mountId());
        com.hexvane.aetherhaven.museum.MuseumPoses.Entry entry = mount == null ? null : com.hexvane.aetherhaven.museum.MuseumPoses.entry(mount.kind(), seat.itemId());
        return entry == null ? 0 : entry.scale();
    }

    /** m2-scale, the ONE size rule of a caged creature: the room slot's scale, else the Level 2 entry's, else the tank fit. */
    public static float scaleFor(@Nonnull com.hexvane.aetherhaven.museum.MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat, @Nonnull ModelAsset asset) {
        if (seat.scale() > 0) {
            return (float) seat.scale();
        }
        double entry = entryScale(plan, seat);
        return entry > 0 ? (float) entry : tankScale(asset);
    }

    @Nonnull
    private static Matching match(@Nonnull Context context, @Nonnull List<ShowHabitat.Found> all) {
        Set<String> over = ShowHabitat.overCap(context.plan(), context.record(), ShowHabitat.cap());
        Map<String, ShowHabitat.Found> kept = new LinkedHashMap<>();
        List<ShowHabitat.Found> twins = new ArrayList<>();
        List<MuseumSeat> missing = new ArrayList<>();
        Map<String, ShowHabitat.Found> stale = new LinkedHashMap<>();
        Set<Ref<EntityStore>> claimed = Collections.newSetFromMap(new IdentityHashMap<>());
        List<MuseumSeat> live = new ArrayList<>();
        List<String> liveRoles = new ArrayList<>();
        List<String> missingRoles = new ArrayList<>();
        // Pass 1: one creature per seat at its size; 1b: a missing seat's creature at another size is its stale one;
        // pass 2: what is left of a live seat's role near it is a twin (review fix).
        for (MuseumSeat seat : context.plan().seats()) {
            if (!MuseumShows.CREATURE.equals(seat.show()) || !context.shown(seat) || over.contains(seat.key())) {
                continue;
            }
            String role = roleFor(seat);
            if (!loaded(role)) {
                continue;
            }
            live.add(seat);
            liveRoles.add(role);
            float wanted = scaleFor(context.plan(), seat, ModelAsset.getAssetMap().getAsset(modelOf(role)));
            ShowHabitat.Found first = null;
            for (ShowHabitat.Found found : all) {
                if (found.role().equals(role) && !claimed.contains(found.ref()) && ShowHabitat.sized(found, wanted) && near(seat, found)) {
                    first = found;
                    break;
                }
            }
            if (first != null) {
                claimed.add(first.ref());
                kept.put(seat.key(), first);
            } else {
                missing.add(seat);
                missingRoles.add(role);
            }
        }
        for (int i = 0; i < missing.size(); i++) {
            for (ShowHabitat.Found found : all) {
                if (found.role().equals(missingRoles.get(i)) && !claimed.contains(found.ref()) && near(missing.get(i), found)) {
                    claimed.add(found.ref());
                    stale.put(missing.get(i).key(), found);
                    break;
                }
            }
        }
        for (int i = 0; i < live.size(); i++) {
            for (ShowHabitat.Found found : all) {
                if (found.role().equals(liveRoles.get(i)) && !claimed.contains(found.ref()) && near(live.get(i), found)) {
                    claimed.add(found.ref());
                    twins.add(found);
                }
            }
        }
        return new Matching(kept, twins, missing, stale);
    }

    /** Whether a caged role and the model it shows are both loaded here (a null model is never looked up). */
    private static boolean loaded(@Nullable String role) {
        String model = modelOf(role);
        return role != null && model != null && NPCPlugin.get().getIndex(role) >= 0 && ModelAsset.getAssetMap().getAsset(model) != null;
    }

    private static List<ShowHabitat.Found> listAll(@Nonnull World world) {
        // Core caged roles and a pack's own ({@code <Pack>_Museum_Caged_<Model>}).
        return ShowHabitat.list(world, role -> isCagedRole(role) || role.contains("_Museum_Caged_"));
    }

    /** Scale that makes the model's hitbox fit the tank's free space; never larger than the model's own size. */
    private static float tankScale(@Nonnull ModelAsset asset) {
        Box box = Model.createUnitScaleModel(asset).getBoundingBox();
        if (box == null) {
            return 0.5f;
        }
        double width = Math.max(box.width(), box.depth());
        double scale = Math.min(1.0, Math.min(FREE_WIDTH / width, FREE_HEIGHT / box.height()));
        return (float) Math.max(0.2, scale);
    }

    @Nullable
    private static Ref<EntityStore> spawn(@Nonnull World world, @Nonnull com.hexvane.aetherhaven.museum.MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        String role = roleFor(seat);
        if (!loaded(role)) {
            return null;
        }
        int roleIndex = NPCPlugin.get().getIndex(role);
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(modelOf(role));
        float scale = scaleFor(plan, seat, asset);
        try {
            var spawned = NPCPlugin.get().spawnEntity(world.getEntityStore().getStore(), roleIndex,
                new Vector3d(seat.x(), seat.y() + 0.02, seat.z()), new Rotation3f(0f, (float) Math.toRadians(seat.yawDegrees()), 0f),
                Model.createScaledModel(asset, scale), (npc, ref, store) -> {});
            return spawned == null ? null : spawned.first();
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: the caged creature %s could not be spawned", role);
            return null;
        }
    }

    @Nonnull
    @Override
    public Result reconcile(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return Result.NONE;
        }
        World world = context.interior();
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<ShowHabitat.Found> all = listAll(world);
        Matching matching = match(context, all);
        int removed = 0;
        for (ShowHabitat.Found twin : matching.twins()) {
            if (twin.ref().isValid()) {
                store.removeEntity(twin.ref(), RemoveReason.REMOVE);
                removed++;
            }
        }
        int spawned = 0;
        MuseumSeat placed = context.placed();
        for (MuseumSeat seat : matching.missing()) {
            if (placed != null && !samePlace(seat, placed)) {
                continue;
            }
            if (spawn(world, context.plan(), seat) != null) {
                spawned++;
                // m2-scale: the same creature at its old size goes once the new one stands.
                ShowHabitat.Found old = matching.stale().get(seat.key());
                if (old != null && old.ref().isValid()) {
                    store.removeEntity(old.ref(), RemoveReason.REMOVE);
                    removed++;
                }
            }
        }
        Result result = new Result(spawned, removed, matching.kept().size());
        if (placed != null && MuseumShows.CREATURE.equals(placed.show())) {
            // Review fix: the dispatcher never sweeps after a placing or a take-back, so this seat is finished here.
            if (!context.shown(placed)) {
                Set<Ref<EntityStore>> claimed = Collections.newSetFromMap(new IdentityHashMap<>());
                matching.kept().values().forEach(found -> claimed.add(found.ref()));
                matching.twins().forEach(found -> claimed.add(found.ref()));
                matching.stale().values().forEach(found -> claimed.add(found.ref()));
                String role = roleFor(placed);
                int gone = 0;
                for (ShowHabitat.Found found : all) {
                    if (role != null && found.role().equals(role) && !claimed.contains(found.ref()) && found.ref().isValid() && near(placed, found)) {
                        store.removeEntity(found.ref(), RemoveReason.REMOVE);
                        gone = 1;
                        break;
                    }
                }
                String model = modelOf(role);
                if (model != null) {
                    gone += ShowSpecimen.removeUnclaimed(context, model, placed.x(), placed.y(), placed.z());
                }
                result = result.plus(new Result(0, gone, 0));
            } else if (ShowHabitat.overCap(context.plan(), context.record(), ShowHabitat.cap()).contains(placed.key())) {
                MuseumShow specimen = MuseumShows.of(MuseumShows.SPECIMEN);
                if (specimen != null) {
                    result = result.plus(specimen.reconcile(context));
                }
            }
        }
        return result;
    }

    private static boolean samePlace(@Nonnull MuseumSeat seat, @Nonnull MuseumSeat placed) {
        return seat.wingId().equals(placed.wingId()) && seat.itemId() != null && seat.itemId().equals(placed.itemId());
    }

    @Override
    public int sweep(@Nonnull Context context) {
        if (context.plan().isEmpty() || context.boxes().isEmpty()) {
            return 0;
        }
        World world = context.interior();
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<ShowHabitat.Found> all = listAll(world);
        Set<Ref<EntityStore>> keep = Collections.newSetFromMap(new IdentityHashMap<>());
        Matching matching = match(context, all);
        matching.kept().values().forEach(found -> keep.add(found.ref()));
        matching.stale().values().forEach(found -> keep.add(found.ref()));
        int removed = 0;
        for (ShowHabitat.Found found : all) {
            if (!keep.contains(found.ref()) && found.ref().isValid() && ShowHabitat.inBoxes(context.boxes(), found.x(), found.y(), found.z())) {
                store.removeEntity(found.ref(), RemoveReason.REMOVE);
                removed++;
            }
        }
        return removed;
    }

    @Override
    public int count(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return 0;
        }
        Matching matching = match(context, listAll(context.interior()));
        return matching.kept().size() + matching.stale().size();
    }
}
