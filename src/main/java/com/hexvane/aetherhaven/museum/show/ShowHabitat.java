package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.critters.CritterCatalog;
import com.hexvane.aetherhaven.museum.MuseumCatalog;
import com.hexvane.aetherhaven.museum.MuseumHabitat;
import com.hexvane.aetherhaven.museum.MuseumPlanGenerator;
import com.hexvane.aetherhaven.museum.MuseumSeat;
import com.hexvane.aetherhaven.museum.MuseumSettings;
import com.hexvane.aetherhaven.museum.MuseumShows;
import com.hexvane.aetherhaven.museum.MuseumWing;
import com.hexvane.aetherhaven.museum.TownMuseum;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The {@code habitat} way of DESIGN 3.1: one caged NPC per exhibit in a shared volume (swim, walk, leash); also writes
 * the habitat's water and sets leash points. OWNER: m2-habitats.
 *
 * <p>Nothing is stored: a resident is recognised again by its role and by standing inside its habitat's boxes (the
 * spike's proved rule). A resident found outside is a stray: the reconcile spawns it again inside and the sweep removes
 * the one outside. The role of a resident is the exhibit's {@code creature} when the wing names one (a pack's own
 * Variant, proof P7), else it is derived from the item: {@code Fish_<Model>_Item} and the Vivarium's critters (through
 * {@link CritterCatalog}) give the model, the habitat's mode and the model give the template.
 *
 * <p>Everything here does nothing while the plan is empty: the first museum still runs the interior then, and its tank
 * critters are not ours to sweep.
 */
public final class ShowHabitat implements MuseumShow {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    public static final String SWIM_PREFIX = "Aetherhaven_Museum_Swim_";
    public static final String HABITAT_PREFIX = "Aetherhaven_Museum_Habitat_";
    public static final String LEASHED_PREFIX = "Aetherhaven_Museum_Leashed_";
    /** The part of a role id that names its template; a pack's role is {@code <Pack>_Museum_<Swim|Habitat|Leashed>_<Model>}. */
    static final List<String> ROLE_MARKS = List.of("_Museum_Swim_", "_Museum_Habitat_", "_Museum_Leashed_");
    /** Fish models whose vanilla role walks (a Dive role freezes them, the spike's run 1): they walk the tank's sand. */
    public static final Set<String> WATER_WALKERS = Set.of("Crab", "Lobster");
    static final String WATER = "Water_Source";
    /** A spawned resident's hitbox is fitted into its box with this much room to spare on each axis. */
    private static final double FIT_MARGIN = 0.15;

    private static volatile int capOverride = -1;

    @Nonnull
    @Override
    public String word() {
        return MuseumShows.HABITAT;
    }

    // ------------------------------------------------------------------------------------------------ roles

    /** Whether a role id is a museum habitat role (core or pack). */
    public static boolean isHabitatRole(@Nullable String role) {
        if (role == null) {
            return false;
        }
        for (String mark : ROLE_MARKS) {
            if (role.contains(mark)) {
                return true;
            }
        }
        return false;
    }

    /** The model id a habitat role shows (the text after its template mark), or null. */
    @Nullable
    public static String modelOfRole(@Nullable String role) {
        if (role == null) {
            return null;
        }
        for (String mark : ROLE_MARKS) {
            int at = role.lastIndexOf(mark);
            if (at >= 0 && at + mark.length() < role.length()) {
                return role.substring(at + mark.length());
            }
        }
        return null;
    }

    /** The vanilla model behind a fish item ({@code Fish_Pike_Item} gives {@code Pike}), or null. */
    @Nullable
    public static String fishModel(@Nonnull String itemId) {
        if (itemId.startsWith("Fish_") && itemId.endsWith("_Item") && itemId.length() > "Fish__Item".length()) {
            return itemId.substring("Fish_".length(), itemId.length() - "_Item".length());
        }
        return null;
    }

    /**
     * Pure: the role a resident is spawned with. {@code creature} (the exhibit's own, from its wing) always wins.
     * Otherwise the model comes from the fish item or the critter catalogue ({@code critterModel}), and the template
     * from the habitat's mode: leash gives Leashed, walk gives Habitat, swim gives Swim for a fish that swims and
     * Habitat for a walker (Crab, Lobster, any critter) on the tank floor.
     */
    @Nullable
    public static String roleFor(@Nonnull String itemId, @Nullable String critterModel, @Nonnull String mode, @Nullable String creature) {
        if (creature != null && !creature.isBlank()) {
            return creature;
        }
        String fish = fishModel(itemId);
        String model = fish != null ? fish : critterModel;
        if (model == null || model.isBlank()) {
            return null;
        }
        if (MuseumHabitat.LEASH.equals(mode)) {
            return LEASHED_PREFIX + model;
        }
        if (MuseumHabitat.WALK.equals(mode) || fish == null || WATER_WALKERS.contains(model)) {
            return HABITAT_PREFIX + model;
        }
        return SWIM_PREFIX + model;
    }

    /** The exhibit of a seat in the current catalogue, or null. */
    @Nullable
    static MuseumWing.Exhibit exhibit(@Nonnull MuseumSeat seat) {
        if (seat.itemId() == null) {
            return null;
        }
        MuseumWing wing = MuseumCatalog.current().wing(seat.wingId());
        return wing == null ? null : wing.exhibit(seat.itemId());
    }

    /** The critter catalogue's role id (= its model id) for a critter item, or null. */
    @Nullable
    static String critterModel(@Nonnull String itemId) {
        try {
            CritterCatalog.Entry entry = CritterCatalog.get().byItem(itemId);
            return entry == null ? null : entry.roleId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The role a resident of this habitat is spawned with, or null when none can be named. */
    @Nullable
    public static String roleFor(@Nonnull MuseumSeat seat, @Nonnull MuseumHabitat habitat) {
        if (seat.itemId() == null) {
            return null;
        }
        MuseumWing.Exhibit exhibit = exhibit(seat);
        return roleFor(seat.itemId(), critterModel(seat.itemId()), habitat.mode(), exhibit == null ? null : exhibit.creature());
    }

    /** Whether the role and the model it shows are both loaded here; a missing one leaves the resident unshown. */
    public static boolean loaded(@Nullable String role) {
        String model = modelOfRole(role);
        return role != null && model != null && NPCPlugin.get().getIndex(role) >= 0 && ModelAsset.getAssetMap().getAsset(model) != null;
    }

    // ------------------------------------------------------------------------------------------------ the cap

    /** The check only: a lower cap than the setting, to prove what happens past it. Negative: the setting. */
    public static void capOverride(int cap) {
        capOverride = cap;
    }

    public static int cap() {
        int override = capOverride;
        return override >= 0 ? override : MuseumSettings.maxLiveCreatures();
    }

    /**
     * DESIGN 4.6, one budget for the whole interior: every shown {@code habitat} and {@code creature} seat in plan
     * order ({@link MuseumPlanGenerator.Plan#seats()}: mounts first, then habitats), the first {@code cap} live, the
     * rest returned here by slot key and shown as specimens by {@link ShowSpecimen}. Same input, same seats overflow.
     */
    @Nonnull
    public static Set<String> overCap(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull TownMuseum record, int cap) {
        Set<String> over = new LinkedHashSet<>();
        int live = 0;
        for (MuseumSeat seat : plan.seats()) {
            if (seat.itemId() == null || record.donation(seat.wingId(), seat.itemId()) == null) {
                continue;
            }
            if (!MuseumShows.HABITAT.equals(seat.show()) && !MuseumShows.CREATURE.equals(seat.show())) {
                continue;
            }
            if (live < cap) {
                live++;
            } else {
                over.add(seat.key());
            }
        }
        return over;
    }

    // ------------------------------------------------------------------------------------------------ the world

    /**
     * A museum creature in memory. {@code scale} is its model's scale (the {@link ModelComponent}'s model, which the
     * spawn sets with {@link Model#createScaledModel} and the engine saves in the entity's {@code PersistentModel}); 1
     * when it has no model.
     */
    record Found(@Nonnull Ref<EntityStore> ref, @Nonnull NPCComponent npc, @Nonnull String role, double x, double y, double z, float scale) {}

    /** World thread. Every NPC in memory whose role passes the filter. */
    @Nonnull
    static List<Found> list(@Nonnull World world, @Nonnull Predicate<String> roleFilter) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Found> found = new ArrayList<>();
        store.forEachChunk(Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    NPCComponent npc = chunk.getComponent(index, NPCComponent.getComponentType());
                    TransformComponent transform = chunk.getComponent(index, TransformComponent.getComponentType());
                    String role = npc == null ? null : npc.getRoleName();
                    if (transform == null || role == null || !roleFilter.test(role)) {
                        continue;
                    }
                    ModelComponent model = chunk.getComponent(index, ModelComponent.getComponentType());
                    float scale = model == null || model.getModel() == null ? 1f : model.getModel().getScale();
                    Vector3d at = transform.getPosition();
                    found.add(new Found(chunk.getReferenceTo(index), npc, role, at.x, at.y, at.z, scale));
                }
            });
        return found;
    }

    // ------------------------------------------------------------------------------------------------ the size

    /** m2-scale: a resident whose model scale is this close to the wanted one is the right size. */
    static final double SCALE_TOLERANCE = 1e-3;

    /** Whether a creature in memory is at the wanted size. */
    static boolean sized(@Nonnull Found found, float wanted) {
        return Math.abs(found.scale() - wanted) <= SCALE_TOLERANCE;
    }

    /**
     * m2-scale: the fixture kind a habitat's Level 2 entries are keyed by: its Keeper's Hatch or Release Gate (where a
     * resident is given; every core habitat has one), else {@code resident_board} when it has only a board, else the
     * kind a habitat of its mode is given at ({@code keepers_hatch} for swim, {@code release_gate} for walk and leash),
     * which the exhibit editor also uses.
     */
    @Nonnull
    public static String kindOf(@Nonnull MuseumHabitat habitat) {
        if (habitat.use() != null) {
            return habitat.use().kind();
        }
        if (habitat.board() != null) {
            return "resident_board";
        }
        return MuseumHabitat.SWIM.equals(habitat.mode()) ? "keepers_hatch" : "release_gate";
    }

    /**
     * m2-scale: the Level 2 scale for a resident (the editor's "This item" scale, keyed by {@link #kindOf} and the
     * exhibit's item id), or 0 when no entry sets one. Only the scale of an entry is used for a live creature; its
     * offset and angles are not (the game places and turns living things itself).
     */
    public static double entryScale(@Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat seat) {
        com.hexvane.aetherhaven.museum.MuseumPoses.Entry entry = com.hexvane.aetherhaven.museum.MuseumPoses.entry(kindOf(habitat), seat.itemId());
        return entry == null ? 0 : entry.scale();
    }

    /**
     * m2-scale, the ONE size rule of a habitat resident: the room slot's own scale, else the Level 2 entry's, else the
     * fit of today ({@link #fitScale} in the box of its home point). Spawning and matching both use it.
     */
    public static float scaleFor(@Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat seat, @Nonnull ModelAsset asset) {
        if (seat.scale() > 0) {
            return (float) seat.scale();
        }
        double entry = entryScale(habitat, seat);
        if (entry > 0) {
            return (float) entry;
        }
        // p3-rotate: fitted in the box of the planner's point, as before the swimmers were spread (no size change, no respawn)
        Vector3d home = seatHome(habitat, seat);
        return fitScale(asset, boxAt(habitat, home.x, home.y, home.z));
    }

    /** {@link #scaleFor} for a role's model; 1 when the model is not loaded. */
    public static float scaleFor(@Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat seat, @Nullable String role) {
        ModelAsset asset = role == null ? null : ModelAsset.getAssetMap().getAsset(modelOfRole(role));
        return asset == null ? 1f : scaleFor(habitat, seat, asset);
    }

    static boolean inBoxes(@Nonnull List<int[]> boxes, double x, double y, double z) {
        int cx = (int) Math.floor(x);
        int cy = (int) Math.floor(y);
        int cz = (int) Math.floor(z);
        for (int[] box : boxes) {
            if (cx >= box[0] && cx <= box[3] && cy >= box[1] && cy <= box[4] && cz >= box[2] && cz <= box[5]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a creature at this point is in the habitat. m2-glue2 (found in the Glasshouse pond: the Blue Frog stood
     * at y 128.88 over a bed whose top is a little under the cell line, and was replaced at every reconcile): feet up
     * to half a cell under the lowest layer (a sunken bed, a wader) or half a cell over the top (a fish at the
     * surface) are still inside. Sideways the box is exact.
     */
    static boolean inside(@Nonnull MuseumHabitat habitat, double x, double y, double z) {
        int cx = (int) Math.floor(x);
        int cz = (int) Math.floor(z);
        return habitat.contains(cx, (int) Math.floor(y), cz) || habitat.contains(cx, (int) Math.floor(y + 0.5), cz) || habitat.contains(cx, (int) Math.floor(y - 0.5), cz);
    }

    /**
     * What the world holds against the plan: the resident kept for each live seat, twins, and seats with none. m2-scale:
     * {@code stale} is the resident of a missing seat that has the right role and stands inside but is at another size
     * (a Poses entry came, changed or went): it is removed only once its replacement at the wanted size is spawned, so
     * a placing elsewhere (which spawns only its own seat) never leaves that seat empty.
     */
    record Matching(Map<String, Found> kept, List<Found> twins, List<Seated> missing, Map<String, Found> stale) {}

    /** A live resident seat of a habitat, with its role and the size it is wanted at ({@link #scaleFor}). */
    record Seated(@Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat seat, @Nonnull String role, float scale) {}

    @Nonnull
    private static Matching match(@Nonnull MuseumShow.Context context, @Nonnull List<Found> all) {
        Set<String> over = overCap(context.plan(), context.record(), cap());
        Map<String, Found> kept = new LinkedHashMap<>();
        List<Found> twins = new ArrayList<>();
        List<Seated> missing = new ArrayList<>();
        Map<String, Found> stale = new LinkedHashMap<>();
        Set<Ref<EntityStore>> claimed = new HashSet<>();
        List<Seated> live = new ArrayList<>();
        // Pass 1: each live seat claims ONE resident of its role inside its habitat. Two seats of one habitat may share
        // a role (a pack exhibit naming a core role); claiming all at the first seat would leave the second "missing"
        // and churn one creature on every reconcile (review fix). m2-scale: only a resident at the wanted size counts.
        for (MuseumHabitat habitat : context.plan().habitats()) {
            for (MuseumSeat seat : habitat.residents()) {
                if (!context.shown(seat) || over.contains(seat.key())) {
                    continue;
                }
                String role = roleFor(seat, habitat);
                if (role == null || !loaded(role)) {
                    LOG.atFine().log("Museum: %s in %s has no loaded creature role (%s); not shown", seat.itemId(), habitat.key(), role);
                    continue;
                }
                Seated seated = new Seated(habitat, seat, role, scaleFor(habitat, seat, role));
                live.add(seated);
                Found first = null;
                for (Found found : all) {
                    if (found.role().equals(role) && !claimed.contains(found.ref()) && sized(found, seated.scale())
                        && inside(habitat, found.x(), found.y(), found.z())) {
                        first = found;
                        break;
                    }
                }
                if (first != null) {
                    claimed.add(first.ref());
                    kept.put(seat.key(), first);
                } else {
                    missing.add(seated);
                }
            }
        }
        // Pass 1b (m2-scale): a missing seat takes one resident of its role inside at another size as its stale one.
        for (Seated seated : missing) {
            for (Found found : all) {
                if (found.role().equals(seated.role()) && !claimed.contains(found.ref()) && inside(seated.habitat(), found.x(), found.y(), found.z())) {
                    claimed.add(found.ref());
                    stale.put(seated.seat().key(), found);
                    break;
                }
            }
        }
        // Pass 2: what is left of a live seat's role inside its habitat is a twin.
        for (Seated seated : live) {
            for (Found found : all) {
                if (found.role().equals(seated.role()) && !claimed.contains(found.ref()) && inside(seated.habitat(), found.x(), found.y(), found.z())) {
                    claimed.add(found.ref());
                    twins.add(found);
                }
            }
        }
        return new Matching(kept, twins, missing, stale);
    }

    /** The habitat a resident seat belongs to in the plan, or null. */
    @Nullable
    static MuseumHabitat habitatOf(@Nonnull MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        for (MuseumHabitat habitat : plan.habitats()) {
            for (MuseumSeat resident : habitat.residents()) {
                if (sameSeat(resident, seat)) {
                    return habitat;
                }
            }
        }
        return null;
    }

    /** Scale so the model's hitbox fits the box it stands in with a margin; never above 1 (the spike's rule). */
    static float fitScale(@Nonnull ModelAsset asset, @Nullable int[] box) {
        Box hit = box == null ? null : Model.createUnitScaleModel(asset).getBoundingBox();
        if (hit == null) {
            return 1f;
        }
        double w = box[3] - box[0] + 1;
        double h = box[4] - box[1] + 1;
        double d = box[5] - box[2] + 1;
        double scale = Math.min(1.0, Math.min((Math.min(w, d) - FIT_MARGIN) / Math.max(hit.width(), hit.depth()), (h - FIT_MARGIN) / hit.height()));
        return (float) Math.max(0.15, scale);
    }

    @Nullable
    static int[] boxAt(@Nonnull MuseumHabitat habitat, double x, double y, double z) {
        int cx = (int) Math.floor(x);
        int cy = (int) Math.floor(y);
        int cz = (int) Math.floor(z);
        for (int[] box : habitat.boxes()) {
            if (cx >= box[0] && cx <= box[3] && cy >= box[1] && cy <= box[4] && cz >= box[2] && cz <= box[5]) {
                return box;
            }
        }
        return null;
    }

    /**
     * The resident's home point. p3-rotate (Gibson: the tropical fish "just kind of sit on one big clump"): every
     * swimmer without a home of its own in the room file had the planner's one point, the middle of the first box, and
     * a wander of 0.8 around it. A swimmer now gets its own point spread through its water ({@link #swimHome}); others
     * keep the seat's point ({@link #seatHome}).
     */
    @Nonnull
    public static Vector3d home(@Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat seat) {
        if (MuseumHabitat.SWIM.equals(habitat.mode()) && (seat.itemId() == null || !habitat.homes().containsKey(seat.itemId()))) {
            Vector3d spread = swimHome(habitat, seat);
            if (spread != null) {
                return spread;
            }
        }
        return seatHome(habitat, seat);
    }

    /** p3-rotate: a swimmer farther than this from its home at a wake is put back at its home (the role's Seek starts at 2). */
    static final double SWIM_RESEAT = 3.0;

    /** Height of water kept clear above a swimmer's home point (its body and the Dive controller's depth below the surface). */
    static final double SWIM_TOP_CLEAR = 0.8;
    /** Height kept clear under a swimmer's home point. */
    static final double SWIM_FLOOR_CLEAR = 0.3;
    /** Kept clear from a side wall where the box allows. */
    static final double SWIM_SIDE_CLEAR = 0.5;

    /**
     * p3-rotate. A swimmer's own home point, spread through the volume of its habitat at different depths and fixed by
     * the plan alone (so a reconcile never moves it): the residents of the habitat are ranked by a hash of their item
     * id (a new donation does not reshuffle the others' order much) and the resident of rank r takes the r-th point of
     * a Halton sequence (bases 2, 3, 5) over the boxes, each box weighted by its volume. Home points go in boxes
     * at least two cells high when available. Returns null when the habitat has no box.
     */
    @Nullable
    public static Vector3d swimHome(@Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat seat) {
        List<int[]> boxes = new ArrayList<>();
        for (int[] box : habitat.boxes()) {
            if (box[4] - box[1] + 1 >= 2) {
                boxes.add(box);
            }
        }
        if (boxes.isEmpty()) {
            boxes.addAll(habitat.boxes());
        }
        if (boxes.isEmpty()) {
            return null;
        }
        List<MuseumSeat> ranked = new ArrayList<>(habitat.residents());
        ranked.sort(java.util.Comparator.comparingInt((MuseumSeat s) -> mix(s.itemId())).thenComparing(s -> s.itemId() == null ? "" : s.itemId())
            .thenComparingInt(MuseumSeat::seat));
        int rank = 0;
        for (int i = 0; i < ranked.size(); i++) {
            MuseumSeat other = ranked.get(i);
            if (java.util.Objects.equals(other.itemId(), seat.itemId()) && other.seat() == seat.seat()) {
                rank = i;
                break;
            }
        }
        return spreadPoint(boxes, rank);
    }

    /** The r-th spread point (r from 0) over the boxes, as {@link #swimHome} describes. */
    @Nonnull
    static Vector3d spreadPoint(@Nonnull List<int[]> boxes, int rank) {
        int index = rank + 1;
        double total = 0;
        for (int[] box : boxes) {
            total += (double) (box[3] - box[0] + 1) * (box[4] - box[1] + 1) * (box[5] - box[2] + 1);
        }
        double u = halton(index, 2) * total;
        int[] box = boxes.get(boxes.size() - 1);
        double within = 1;
        double start = 0;
        for (int[] b : boxes) {
            double volume = (double) (b[3] - b[0] + 1) * (b[4] - b[1] + 1) * (b[5] - b[2] + 1);
            if (u < start + volume) {
                box = b;
                within = (u - start) / volume;
                break;
            }
            start += volume;
        }
        double x = along(box[0], box[3] - box[0] + 1, within, SWIM_SIDE_CLEAR, SWIM_SIDE_CLEAR);
        double z = along(box[2], box[5] - box[2] + 1, halton(index, 5), SWIM_SIDE_CLEAR, SWIM_SIDE_CLEAR);
        double y = along(box[1], box[4] - box[1] + 1, halton(index, 3), SWIM_FLOOR_CLEAR, SWIM_TOP_CLEAR);
        return new Vector3d(x, y, z);
    }

    /** A point at fraction t of a run of cells from {@code min}, keeping the clearances where the run allows. */
    private static double along(int min, int cells, double t, double lowClear, double highClear) {
        double lo = min + lowClear;
        double hi = min + cells - highClear;
        if (hi <= lo) {
            return min + cells / 2.0;
        }
        return lo + t * (hi - lo);
    }

    static double halton(int index, int base) {
        double f = 1;
        double r = 0;
        for (int i = index; i > 0; i /= base) {
            f /= base;
            r += f * (i % base);
        }
        return r;
    }

    private static int mix(@Nullable String s) {
        int h = s == null ? 0 : s.hashCode();
        h ^= h >>> 16;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return h;
    }

    /** The planner's point: the seat's point when it lies inside the habitat, else the middle of the first box's floor. */
    @Nonnull
    static Vector3d seatHome(@Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat seat) {
        if (inside(habitat, seat.x(), seat.y(), seat.z())) {
            return new Vector3d(seat.x(), seat.y(), seat.z());
        }
        int[] box = habitat.boxes().isEmpty() ? null : habitat.boxes().get(0);
        if (box == null) {
            return new Vector3d(seat.x(), seat.y(), seat.z());
        }
        return new Vector3d((box[0] + box[3] + 1) / 2.0, box[1], (box[2] + box[5] + 1) / 2.0);
    }

    @Nullable
    private static Ref<EntityStore> spawn(@Nonnull World world, @Nonnull Seated seated) {
        String role = seated.role();
        int roleIndex = NPCPlugin.get().getIndex(role);
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(modelOfRole(role));
        if (roleIndex < 0 || asset == null) {
            return null;
        }
        MuseumHabitat habitat = seated.habitat();
        Vector3d home = home(habitat, seated.seat());
        int[] box = boxAt(habitat, home.x, home.y, home.z);
        float scale = seated.scale();
        Vector3d at = new Vector3d(home);
        boolean swims = role.contains("_Museum_Swim_");
        boolean spread = swims && MuseumHabitat.SWIM.equals(habitat.mode());
        // An authored airborne or raised home is also the release point inside an open habitat.
        boolean raisedHome = box != null && home.y > box[1] + 0.02 && MuseumHabitat.LEASH.equals(habitat.mode())
            && habitat.homes().containsKey(seated.seat().itemId());
        if (box != null && !spread && !raisedHome) {
            Box hit = Model.createUnitScaleModel(asset).getBoundingBox();
            double height = (hit == null ? 1.0 : hit.height()) * scale;
            // A swimmer starts in the middle of its water, a walker on the floor of its box.
            at.y = swims ? box[1] + Math.max(0.05, (box[4] - box[1] + 1 - height) / 2) : box[1] + 0.02;
        }
        // p3-rotate: a swimmer starts at its own spread home point and is leashed there (its wander circles the leash point)
        boolean leashed = MuseumHabitat.LEASH.equals(habitat.mode()) || spread;
        try {
            var spawned = NPCPlugin.get().spawnEntity(world.getEntityStore().getStore(), roleIndex, at,
                new Rotation3f(0f, (float) Math.toRadians(seated.seat().yawDegrees()), 0f), Model.createScaledModel(asset, scale),
                (npc, ref, store) -> {
                    if (leashed) {
                        npc.setLeashPoint(new Vector3d(home));
                    } else if (MuseumHabitat.WALK.equals(habitat.mode()) && flies(npc)) {
                        // hkmuseum: a flyer of a walk habitat (a Variant of Template_Aetherhaven_Museum_Habitat_Fly) circles
                        // the middle of its box in the air; a walker's leash point stays where it was spawned.
                        npc.setLeashPoint(flyHome(habitat, seated.seat()));
                    }
                });
            return spawned == null ? null : spawned.first();
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: the habitat creature %s could not be spawned in %s", role, habitat.key());
            return null;
        }
    }

    private static boolean sameSeat(@Nullable MuseumSeat a, @Nonnull MuseumSeat b) {
        return a != null && a.itemId() != null && a.itemId().equals(b.itemId()) && a.wingId().equals(b.wingId());
    }

    // ------------------------------------------------------------------------------------------------ the show

    @Nonnull
    @Override
    public Result reconcile(@Nonnull Context context) {
        if (context.plan().isEmpty() || context.plan().habitats().isEmpty()) {
            return Result.NONE;
        }
        World world = context.interior();
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Found> all = list(world, ShowHabitat::isHabitatRole);
        Matching matching = match(context, all);
        int removed = 0;
        for (Found twin : matching.twins()) {
            if (twin.ref().isValid()) {
                store.removeEntity(twin.ref(), RemoveReason.REMOVE);
                removed++;
            }
        }
        int spawned = 0;
        for (Seated seated : matching.missing()) {
            if (context.placed() != null && !sameSeat(context.placed(), seated.seat())) {
                continue;
            }
            if (spawn(world, seated) != null) {
                spawned++;
                // m2-scale: the same creature at its old size goes once the new one stands.
                Found old = matching.stale().get(seated.seat().key());
                if (old != null && old.ref().isValid()) {
                    store.removeEntity(old.ref(), RemoveReason.REMOVE);
                    removed++;
                }
            }
        }
        Result result = new Result(spawned, removed, matching.kept().size());
        MuseumSeat placed = context.placed();
        MuseumHabitat placedHabitat = placed == null ? null : habitatOf(context.plan(), placed);
        if (placedHabitat != null) {
            result = result.plus(placedSeat(context, placedHabitat, placed, all, matching));
        }
        return result;
    }

    /**
     * Review fix. The dispatcher runs only this way for a placing or a take-back and never sweeps then, so this way
     * finishes that one seat itself: a seat emptied by a take-back loses its creature (and its still model, had it been
     * past the cap) at once, and a seat placed past the cap of DESIGN 4.6 stands as its still model at once instead of
     * at the next wake.
     */
    @Nonnull
    private static Result placedSeat(@Nonnull Context context, @Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat placed, @Nonnull List<Found> all,
        @Nonnull Matching matching) {
        String role = roleFor(placed, habitat);
        if (!context.shown(placed)) {
            int removed = 0;
            Set<Ref<EntityStore>> claimed = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            matching.kept().values().forEach(found -> claimed.add(found.ref()));
            matching.twins().forEach(found -> claimed.add(found.ref()));
            matching.stale().values().forEach(found -> claimed.add(found.ref()));
            for (Found found : all) {
                if (role != null && found.role().equals(role) && !claimed.contains(found.ref()) && found.ref().isValid()
                    && inside(habitat, found.x(), found.y(), found.z())) {
                    context.interior().getEntityStore().getStore().removeEntity(found.ref(), RemoveReason.REMOVE);
                    removed++;
                    break;
                }
            }
            String model = modelOfRole(role);
            if (model != null) {
                Vector3d home = home(habitat, placed);
                int[] box = boxAt(habitat, home.x, home.y, home.z);
                removed += ShowSpecimen.removeUnclaimed(context, model, home.x, box == null ? home.y : box[1] + 0.02, home.z);
            }
            return new Result(0, removed, 0);
        }
        if (overCap(context.plan(), context.record(), cap()).contains(placed.key())) {
            MuseumShow specimen = MuseumShows.of(MuseumShows.SPECIMEN);
            return specimen == null ? Result.NONE : specimen.reconcile(context);
        }
        return Result.NONE;
    }

    @Override
    public int sweep(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return 0;
        }
        World world = context.interior();
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Found> all = list(world, ShowHabitat::isHabitatRole);
        Matching matching = match(context, all);
        Set<Ref<EntityStore>> keep = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        matching.kept().values().forEach(found -> keep.add(found.ref()));
        // m2-scale: a resident at its old size is replaced by the reconcile (which spawns first), never swept bare.
        matching.stale().values().forEach(found -> keep.add(found.ref()));
        int removed = 0;
        for (Found found : all) {
            if (keep.contains(found.ref()) || !found.ref().isValid() || !inSweepArea(context, found)) {
                continue;
            }
            store.removeEntity(found.ref(), RemoveReason.REMOVE);
            removed++;
        }
        // m2-fix-guard (hunt2 worlds 2B, decision D9): any creature that is not the museum's own goes too, wherever
        // it stands in the interior (one let out of a Capture Crate in the hall, a pen or a room).
        removed += com.hexvane.aetherhaven.museum.MuseumForeignCreatures.sweep(world);
        return removed;
    }

    /** Strays are swept inside the recorded boxes; with none recorded, inside any habitat of the plan and a cell round it. */
    private static boolean inSweepArea(@Nonnull Context context, @Nonnull Found found) {
        if (!context.boxes().isEmpty()) {
            return inBoxes(context.boxes(), found.x(), found.y(), found.z());
        }
        for (MuseumHabitat habitat : context.plan().habitats()) {
            for (int[] box : habitat.boxes()) {
                if (found.x() >= box[0] - 2 && found.x() < box[3] + 3 && found.y() >= box[1] - 2 && found.y() < box[4] + 3
                    && found.z() >= box[2] - 2 && found.z() < box[5] + 3) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public int count(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return 0;
        }
        Matching matching = match(context, list(context.interior(), ShowHabitat::isHabitatRole));
        // m2-scale: a resident at its old size is still shown (until the next full reconcile resizes it).
        return matching.kept().size() + matching.stale().size();
    }

    // ------------------------------------------------------------------------------------------------ water

    /** How many residents of a habitat the record shows (whatever the cap). */
    static int shownResidents(@Nonnull Context context, @Nonnull MuseumHabitat habitat) {
        int n = 0;
        for (MuseumSeat seat : habitat.residents()) {
            n += context.shown(seat) ? 1 : 0;
        }
        return n;
    }

    /**
     * Pure: whether a habitat holds water with this many residents. A swim habitat: once {@code fillAt} are in (0: from
     * the start). A walk or leash habitat holds water only when it asks for it with {@code fillAt} above 0 (the Pond:
     * written when the first frog arrives), and then only in the lowest layer of each box.
     */
    public static boolean wantsWater(@Nonnull MuseumHabitat habitat, int shown) {
        if (MuseumHabitat.SWIM.equals(habitat.mode())) {
            return shown >= habitat.fillAt();
        }
        return habitat.fillAt() > 0 && shown >= habitat.fillAt();
    }

    /** Pure: whether a cell of a box is a water cell of this habitat when it holds water. */
    public static boolean waterLayer(@Nonnull MuseumHabitat habitat, @Nonnull int[] box, int y) {
        return MuseumHabitat.SWIM.equals(habitat.mode()) || y == box[1];
    }

    public static boolean hasWater(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null) {
            return false;
        }
        FluidSection fluids = world.getChunkStore().getStore().getComponent(section, FluidSection.getComponentType());
        return fluids != null && fluids.getFluidId(x, y, z) == Fluid.getAssetMap().getIndex(WATER);
    }

    static void setWater(@Nonnull World world, int x, int y, int z, boolean on) {
        int id = on ? Fluid.getAssetMap().getIndex(WATER) : 0;
        ConstructionPasteOps.applyPrefabFluidForCell(world, x, y, z, id, on ? 1 : 0);
    }

    /**
     * DESIGN 4.2 step 6, part 1: writes (or clears) the water of every habitat from its boxes, by its {@code fillAt}
     * (see {@link #wantsWater}). Water is written straight into the fluid section (the spike: it never flows in the
     * void interior and is saved with the chunk). World thread, synchronous, idempotent. Returns the cells changed.
     */
    public int water(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return 0;
        }
        World world = context.interior();
        int changed = 0;
        for (MuseumHabitat habitat : context.plan().habitats()) {
            boolean want = wantsWater(habitat, shownResidents(context, habitat));
            for (int[] box : habitat.boxes()) {
                for (int x = box[0]; x <= box[3]; x++) {
                    for (int y = box[1]; y <= box[4]; y++) {
                        for (int z = box[2]; z <= box[5]; z++) {
                            boolean wet = want && waterLayer(habitat, box, y);
                            if (hasWater(world, x, y, z) != wet) {
                                setWater(world, x, y, z, wet);
                                changed++;
                            }
                        }
                    }
                }
            }
        }
        return changed;
    }

    /** Water cells a habitat holds now and should hold, for the checks: {held, wanted}. */
    @Nonnull
    public static int[] waterCount(@Nonnull Context context, @Nonnull MuseumHabitat habitat) {
        boolean want = wantsWater(habitat, shownResidents(context, habitat));
        int held = 0;
        int wanted = 0;
        for (int[] box : habitat.boxes()) {
            for (int x = box[0]; x <= box[3]; x++) {
                for (int y = box[1]; y <= box[4]; y++) {
                    for (int z = box[2]; z <= box[5]; z++) {
                        held += hasWater(context.interior(), x, y, z) ? 1 : 0;
                        wanted += want && waterLayer(habitat, box, y) ? 1 : 0;
                    }
                }
            }
        }
        return new int[] {held, wanted};
    }

    // ------------------------------------------------------------------------------------------------ leash

    /**
     * Sets the leash point of every leashed resident to its home point from Java (the spike could not tell whether a
     * reloaded creature keeps its saved point). Called by the dispatcher on every wake, after {@link #reconcile}; a
     * spawn sets it too. Returns how many residents were given their point.
     */
    public int leash(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return 0;
        }
        Matching matching = match(context, list(context.interior(), ShowHabitat::isHabitatRole));
        int given = 0;
        for (MuseumHabitat habitat : context.plan().habitats()) {
            // p3-rotate: swimmers too, so a fish saved by an older jar (leashed at the one shared spawn point) swims
            // back to its own spread home and wanders there; never respawned for it
            if (MuseumHabitat.WALK.equals(habitat.mode())) {
                // hkmuseum: only the flyers of a walk habitat are given a point (the middle of their box, in the air).
                for (MuseumSeat seat : habitat.residents()) {
                    Found found = seat.key() == null ? null : matching.kept().getOrDefault(seat.key(), matching.stale().get(seat.key()));
                    if (found != null && flies(found.npc())) {
                        found.npc().setLeashPoint(flyHome(habitat, seat));
                        given++;
                    }
                }
                continue;
            }
            if (!MuseumHabitat.LEASH.equals(habitat.mode()) && !MuseumHabitat.SWIM.equals(habitat.mode())) {
                continue;
            }
            for (MuseumSeat seat : habitat.residents()) {
                Found found = seat.key() == null ? null : matching.kept().getOrDefault(seat.key(), matching.stale().get(seat.key()));
                if (found != null && (MuseumHabitat.LEASH.equals(habitat.mode()) || found.role().contains("_Museum_Swim_"))) {
                    Vector3d home = home(habitat, seat);
                    found.npc().setLeashPoint(home);
                    // p3-rotate: a swimmer far from its home (saved by an older jar at the one shared point, possibly in
                    // the other tank of a two-tank habitat, reachable only over a trough) is put at its home once, as the
                    // reconcile would spawn it; its wander and its seek back then keep it there.
                    double dx = found.x() - home.x, dy = found.y() - home.y, dz = found.z() - home.z;
                    if (MuseumHabitat.SWIM.equals(habitat.mode()) && dx * dx + dy * dy + dz * dz > SWIM_RESEAT * SWIM_RESEAT && found.ref().isValid()) {
                        context.interior().getEntityStore().getStore().putComponent(found.ref(), Teleport.getComponentType(),
                            Teleport.createExact(new Vector3d(home), new Rotation3f(0f, (float) Math.toRadians(seat.yawDegrees()), 0f)));
                    }
                    given++;
                }
            }
        }
        return given;
    }

    // ------------------------------------------------------------------------------------------------ flyers

    /** hkmuseum: the type name of the engine's flying motion controller. */
    public static final String FLY_CONTROLLER = "Fly";
    /** hkmuseum: a flyer's home is this high over the floor of its box, or the middle of a lower box. */
    static final double FLY_HOME_HEIGHT = 0.9;

    /**
     * hkmuseum: whether a museum creature flies: its role has the Fly motion controller (the habitat flyer template), or
     * the engine reports Fly as its active controller. A walker answers false, so its leash point is never touched.
     */
    public static boolean flies(@Nullable NPCComponent npc) {
        if (npc == null) {
            return false;
        }
        if (FLY_CONTROLLER.equals(npc.getActiveMotionControllerName())) {
            return true;
        }
        var role = npc.getRole();
        return role != null && role.hasMotionController(FLY_CONTROLLER);
    }

    /**
     * hkmuseum. Pure: a flyer's home, the point its leash and its wander circle round: the middle of the box its planner
     * point lies in (the habitat's first box when none), {@link #FLY_HOME_HEIGHT} over that box's floor (half the box
     * when the box is lower). Always inside the box, so a flyer at home counts as inside its habitat.
     */
    @Nonnull
    public static Vector3d flyHome(@Nonnull MuseumHabitat habitat, @Nonnull MuseumSeat seat) {
        Vector3d floor = seatHome(habitat, seat);
        int[] box = boxAt(habitat, floor.x, floor.y, floor.z);
        if (box == null) {
            box = habitat.boxes().isEmpty() ? null : habitat.boxes().get(0);
        }
        if (box == null) {
            return new Vector3d(floor.x, floor.y + FLY_HOME_HEIGHT, floor.z);
        }
        double tall = box[4] - box[1] + 1;
        return new Vector3d((box[0] + box[3] + 1) / 2.0, box[1] + Math.min(FLY_HOME_HEIGHT, tall / 2.0), (box[2] + box[5] + 1) / 2.0);
    }

    /** For the checks: the leash point of the resident kept for a seat, or null. */
    @Nullable
    public static Vector3d leashPointOf(@Nonnull Context context, @Nonnull MuseumSeat seat) {
        Found found = seat.key() == null ? null : match(context, list(context.interior(), ShowHabitat::isHabitatRole)).kept().get(seat.key());
        return found == null ? null : found.npc().getLeashPoint();
    }

    /** For the checks: where the resident kept for each live seat stands, by slot key. */
    @Nonnull
    public static Map<String, double[]> residentsAt(@Nonnull Context context) {
        Map<String, double[]> out = new LinkedHashMap<>();
        match(context, list(context.interior(), ShowHabitat::isHabitatRole)).kept()
            .forEach((key, found) -> out.put(key, new double[] {found.x(), found.y(), found.z()}));
        return out;
    }

    /**
     * For the checks (m2-scale): one habitat-role NPC as the engine holds it: its place, the scale of its model (what
     * the client is sent), the scale saved in its {@code PersistentModel} (what a reload rebuilds it from), and its
     * hitbox ({@code BoundingBox} component: size and its own scale factor, -1 when it has none).
     */
    public record Seen(@Nonnull String role, double x, double y, double z, float scale, float savedScale, double boxWidth, double boxHeight,
                       double boxDepth, float boxScale) {}

    /** World thread. Every habitat-role and caged NPC in memory as a {@link Seen}. */
    @Nonnull
    public static List<Seen> seen(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Seen> out = new ArrayList<>();
        store.forEachChunk(Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    NPCComponent npc = chunk.getComponent(index, NPCComponent.getComponentType());
                    String role = npc == null ? null : npc.getRoleName();
                    if (role == null || !(isHabitatRole(role) || role.contains("_Museum_Caged_"))) {
                        continue;
                    }
                    Vector3d at = chunk.getComponent(index, TransformComponent.getComponentType()).getPosition();
                    ModelComponent model = chunk.getComponent(index, ModelComponent.getComponentType());
                    var persistent = chunk.getComponent(index, com.hypixel.hytale.server.core.modules.entity.component.PersistentModel.getComponentType());
                    var bounds = chunk.getComponent(index, com.hypixel.hytale.server.core.modules.entity.component.BoundingBox.getComponentType());
                    Box box = bounds == null ? null : bounds.getBoundingBox();
                    out.add(new Seen(role, at.x, at.y, at.z, model == null || model.getModel() == null ? -1f : model.getModel().getScale(),
                        persistent == null || persistent.getModelReference() == null ? -1f : persistent.getModelReference().getScale(),
                        box == null ? -1 : box.width(), box == null ? -1 : box.height(), box == null ? -1 : box.depth(),
                        bounds == null ? -1f : bounds.getScale()));
                }
            });
        return out;
    }

    /** For the checks: every habitat-role NPC in memory, with where it stands, as "role@x,y,z". */
    @Nonnull
    public static List<String> allHabitatCreatures(@Nonnull World world) {
        List<String> out = new ArrayList<>();
        for (Found found : list(world, ShowHabitat::isHabitatRole)) {
            out.add(String.format(java.util.Locale.ROOT, "%s@%.2f,%.2f,%.2f", found.role(), found.x(), found.y(), found.z()));
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------ refusals

    /**
     * The habitat refusals of DESIGN 4.1, owned by m2-habitats and called by m2-plan's plan-time readback (DESIGN 4.2
     * step 2) for every habitat of a room: {@code walk} is refused unless every edge cell of the box has a solid wall
     * {@code MuseumHabitat.WALK_WALL_HEIGHT} high; {@code leash} is refused if a home point is closer than
     * {@code MuseumHabitat.LEASH_MARGIN} to the box edge. {@code solidAt} answers for a cell {x, y, z} in the same
     * coordinates as {@code habitat.boxes()}, read from the PREFAB (not the world). Pure, any thread.
     *
     * <p>"Edge cell" is read as: every cell just outside the union of the boxes, beside a floor cell of a box (its
     * lowest layer), on the floor layer and the layers above it up to the wall height. A swim habitat is never refused
     * here (the spike: water written by code stays put in the void interior; the glass is for looks).
     *
     * @return null when the habitat is accepted, else the reason, written after "room &lt;id&gt; refused: "
     */
    @Nullable
    public static String refusal(@Nonnull MuseumHabitat habitat, @Nonnull Predicate<int[]> solidAt) {
        if (habitat.boxes().isEmpty()) {
            return "habitat " + habitat.id() + " has no box";
        }
        if (MuseumHabitat.WALK.equals(habitat.mode())) {
            int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] box : habitat.boxes()) {
                int y = box[1];
                for (int x = box[0]; x <= box[3]; x++) {
                    for (int z = box[2]; z <= box[5]; z++) {
                        for (int[] side : sides) {
                            int nx = x + side[0];
                            int nz = z + side[1];
                            if (habitat.contains(nx, y, nz)) {
                                continue;
                            }
                            for (int up = 0; up < MuseumHabitat.WALK_WALL_HEIGHT; up++) {
                                if (!solidAt.test(new int[] {nx, y + up, nz})) {
                                    return "walk habitat " + habitat.id() + " needs a wall " + MuseumHabitat.WALK_WALL_HEIGHT
                                        + " high: " + nx + "," + (y + up) + "," + nz + " is open";
                                }
                            }
                        }
                    }
                }
            }
        }
        if (MuseumHabitat.LEASH.equals(habitat.mode())) {
            for (Map.Entry<String, double[]> home : habitat.homes().entrySet()) {
                double[] p = home.getValue();
                if (p == null || p.length < 3) {
                    return "leash habitat " + habitat.id() + ": home of " + home.getKey() + " has no point";
                }
                double margin = edgeDistance(habitat, p[0], p[1], p[2]);
                if (margin < MuseumHabitat.LEASH_MARGIN) {
                    return String.format(java.util.Locale.ROOT, "leash habitat %s: home of %s is %.2f from the edge, needs %.1f",
                        habitat.id(), home.getKey(), Math.max(0, margin), MuseumHabitat.LEASH_MARGIN);
                }
            }
        }
        return null;
    }

    /**
     * Pure: how far a point is from leaving the union of the boxes horizontally (a box covers its cells, so its edge is
     * at min and max + 1); negative when it is outside every box. A neighbouring box of the union extends the room.
     */
    public static double edgeDistance(@Nonnull MuseumHabitat habitat, double x, double y, double z) {
        // Walk cell by cell outwards in the four directions until the first cell outside the union.
        int cx = (int) Math.floor(x);
        int cy = (int) Math.floor(y);
        int cz = (int) Math.floor(z);
        if (!habitat.contains(cx, cy, cz)) {
            return -1;
        }
        int east = cx + 1;
        while (east - cx < 256 && habitat.contains(east, cy, cz)) {
            east++;
        }
        int west = cx - 1;
        while (cx - west < 256 && habitat.contains(west, cy, cz)) {
            west--;
        }
        int south = cz + 1;
        while (south - cz < 256 && habitat.contains(cx, cy, south)) {
            south++;
        }
        int north = cz - 1;
        while (cz - north < 256 && habitat.contains(cx, cy, north)) {
            north--;
        }
        return Math.min(Math.min(east - x, x - (west + 1)), Math.min(south - z, z - (north + 1)));
    }

    /**
     * Called once from MuseumBootstrap.register during plugin setup. Nothing to register: the roles are assets and
     * the components used are the engine's own.
     */
    public static void register(@Nonnull com.hexvane.aetherhaven.AetherhavenPlugin core, @Nonnull com.hypixel.hytale.server.core.plugin.JavaPlugin host) {}
}
