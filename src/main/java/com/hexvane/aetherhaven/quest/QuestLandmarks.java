package com.hexvane.aetherhaven.quest;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarkDiscovery;
import com.hexvane.aetherhaven.landmark.LandmarkEntryHooks;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkSelector;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.outpost.OutpostRecord;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.quest.data.QuestObjective;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Landmarks in town quests (design 14.2 to 14.6): which landmark each step means, binding it when the quest is
 * offered and taken, the state proofs of the landmark kinds, and the events that write the event-driven ones down.
 *
 * <p><b>Late binding.</b> A step names its landmark by a {@link LandmarkSelector}. The selectors of a quest are
 * resolved when it is offered; when any finds nothing the quest is not offered, and it cannot be started. When it is
 * taken the chosen ids are saved on the town ({@code questLandmarkBindings}), one per binding name, so several steps
 * ("find the fort, clear it, claim it") share one landmark.
 *
 * <p><b>Threads.</b> Proofs read the landmark from the published snapshot ({@link Landmarks#snapshotOf}) or from the
 * town's own outpost list, so quest progress may be reconciled from any thread and for a town in another world.
 * Resolving a selector queries the world and runs on that world's thread.
 *
 * <p><b>Feature switch.</b> With Landmarks off, a quest with a landmark step is not available at all
 * ({@link QuestAvailability}), every selector finds nothing and every dialogue condition is false.
 *
 * <p>Town quests only. In a player quest or a world quest a landmark step never completes.
 */
public final class QuestLandmarks {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** How a proof reads a landmark record. Test seam; the game reads the published snapshot. */
    @FunctionalInterface
    interface Records {
        @Nonnull
        Optional<LandmarkRecord> find(@Nonnull String worldName, @Nonnull UUID id);
    }

    @Nonnull
    private static volatile Records records = Landmarks::snapshotOf;

    /** The order outposts move through (design 9.1). A stage not listed counts only when named exactly. */
    static final List<String> STAGES = List.of("RUIN", "REPAIRING", "CAMP", "HOLD", "STRONGHOLD");

    private QuestLandmarks() {}

    static void setRecordsForTests(@Nullable Records r) {
        records = r != null ? r : Landmarks::snapshotOf;
    }

    // ------------------------------------------------------------------------------------------------------------
    // The definition

    /** True when any step names a landmark: such a quest needs the Landmarks feature and a binding. */
    public static boolean usesLandmarks(@Nullable QuestDefinition def) {
        if (def == null) {
            return false;
        }
        for (QuestObjective o : def.objectivesOrEmpty()) {
            if (QuestObjectiveKinds.isLandmarkKind(o.kind()) || o.landmark() != null) {
                return true;
            }
        }
        return false;
    }

    /** The binding name a step uses. */
    @Nonnull
    public static String bindOf(@Nonnull QuestObjective objective) {
        return LandmarkSelector.parse(objective.landmark()).bind();
    }

    /**
     * Each binding the quest needs, with the selector that chooses it: the first step of that binding that gives
     * criteria. A binding no step gives criteria for maps to a selector without any (it then matches anything near
     * the town).
     */
    @Nonnull
    public static Map<String, LandmarkSelector> selectors(@Nonnull QuestDefinition def) {
        Map<String, LandmarkSelector> out = new LinkedHashMap<>();
        for (QuestObjective o : def.objectivesOrEmpty()) {
            if (!QuestObjectiveKinds.isLandmarkKind(o.kind()) && o.landmark() == null) {
                continue;
            }
            LandmarkSelector s = LandmarkSelector.parse(o.landmark());
            LandmarkSelector had = out.get(s.bind());
            if (had == null || (!had.hasCriteria() && s.hasCriteria())) {
                out.put(s.bind(), s);
            }
        }
        return out;
    }

    /** A loader warning for one step, or null when it reads well. */
    @Nullable
    static String validate(@Nonnull QuestDefinition def, @Nonnull QuestObjective objective) {
        if (objective.id() == null || objective.id().isBlank()) {
            return "a landmark step needs an id";
        }
        LandmarkSelector s = LandmarkSelector.parse(objective.landmark());
        if (!s.problems().isEmpty()) {
            return String.join(", ", s.problems());
        }
        if (!selectors(def).get(s.bind()).hasCriteria()) {
            return "no step says which landmark \"" + s.bind() + "\" is; it will be the nearest of any kind";
        }
        if (QuestObjectiveKinds.OUTPOST_STAGE.equalsIgnoreCase(objective.kind() == null ? "" : objective.kind().trim())
            && objective.stage() == null) {
            return "outpost_stage needs a stage";
        }
        return null;
    }

    /**
     * Resolves every binding of a quest. Pure: {@code resolver} answers one selector.
     *
     * @return the chosen id per binding, or empty when any binding finds nothing
     */
    @Nonnull
    public static Optional<Map<String, UUID>> resolveAll(
        @Nonnull QuestDefinition def, @Nonnull Function<LandmarkSelector, Optional<UUID>> resolver
    ) {
        Map<String, UUID> out = new LinkedHashMap<>();
        for (Map.Entry<String, LandmarkSelector> e : selectors(def).entrySet()) {
            Optional<UUID> id = resolver.apply(e.getValue());
            if (id.isEmpty()) {
                return Optional.empty();
            }
            out.put(e.getKey(), id.get());
        }
        return Optional.of(out);
    }

    /** The landmark bound to this step of an active quest, or null. */
    @Nullable
    public static UUID boundId(@Nonnull TownRecord town, @Nonnull String questId, @Nonnull QuestObjective objective) {
        return town.getQuestLandmarkBindings(questId).get(bindOf(objective));
    }

    /** Every landmark bound to the town's active quests: the quest markers its members see (design 14.6). */
    @Nonnull
    public static Set<UUID> activeTargets(@Nonnull TownRecord town) {
        Set<UUID> out = new HashSet<>();
        for (String questId : town.getActiveQuestIdsSnapshot()) {
            out.addAll(town.getQuestLandmarkBindings(questId).values());
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------
    // State proofs (registered in QuestObjectiveKinds)

    @Nonnull
    private static Optional<LandmarkRecord> boundRecord(@Nonnull QuestObjectiveKinds.Proof p) {
        if (!LandmarksFeature.enabled()) {
            return Optional.empty();
        }
        UUID id = boundId(p.town(), p.def().idOrEmpty(), p.objective());
        String world = p.town().getWorldName();
        return id == null || world == null ? Optional.empty() : records.find(world, id);
    }

    @Nullable
    private static OutpostRecord boundOutpost(@Nonnull QuestObjectiveKinds.Proof p) {
        if (!LandmarksFeature.enabled()) {
            return null;
        }
        UUID id = boundId(p.town(), p.def().idOrEmpty(), p.objective());
        List<OutpostRecord> outposts = p.town().peekOutposts();
        if (id == null || outposts == null) {
            return null;
        }
        for (OutpostRecord o : outposts) {
            if (o != null && id.equals(o.landmarkId())) {
                return o;
            }
        }
        return null;
    }

    /**
     * Cleared once its guardians are gone: any state past wild. A landmark that refills later (design 7.3) goes back
     * to wild, but a step once written down stays done.
     */
    static boolean clearedProof(@Nonnull QuestObjectiveKinds.Proof p) {
        return boundRecord(p).map(r -> r.state() != LandmarkState.WILD).orElse(false);
    }

    /** Claimed by this town. The town's outpost list is the authority (design 8.4). */
    static boolean claimedProof(@Nonnull QuestObjectiveKinds.Proof p) {
        return boundOutpost(p) != null;
    }

    static boolean repairedProof(@Nonnull QuestObjectiveKinds.Proof p) {
        OutpostRecord o = boundOutpost(p);
        return o != null && o.isRepaired();
    }

    static boolean stageProof(@Nonnull QuestObjectiveKinds.Proof p) {
        OutpostRecord o = boundOutpost(p);
        String wanted = p.objective().stage();
        return o != null && wanted != null && stageReached(o.stage(), wanted);
    }

    static boolean stageReached(@Nonnull String actual, @Nonnull String wanted) {
        String a = actual.trim().toUpperCase(Locale.ROOT);
        String w = wanted.trim().toUpperCase(Locale.ROOT);
        int ai = STAGES.indexOf(a);
        int wi = STAGES.indexOf(w);
        return ai >= 0 && wi >= 0 ? ai >= wi : a.equals(w);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Resolving in the world (world thread)

    /** Who is asking, and from where, for selectors that measure from the player or the speaker. */
    public record Asker(@Nullable UUID player, double playerX, double playerZ, double speakerX, double speakerZ) {
        @Nonnull
        public static Asker of(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nullable Ref<EntityStore> npc) {
            PlayerRef pr = store.getComponent(player, PlayerRef.getComponentType());
            double[] p = xz(store, player);
            double[] s = npc != null && npc.isValid() ? xz(store, npc) : p;
            return new Asker(pr == null ? null : pr.getUuid(), p[0], p[1], s[0], s[1]);
        }

        @Nonnull
        private static double[] xz(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
            TransformComponent t = ref.isValid() ? store.getComponent(ref, TransformComponent.getComponentType()) : null;
            return t == null ? new double[] {0, 0} : new double[] {t.getPosition().x, t.getPosition().z};
        }
    }

    /** The landmark one selector picks for this town and asker, now. World thread; empty when the feature is off. */
    @Nonnull
    public static Optional<LandmarkRecord> pick(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull LandmarkSelector selector, @Nonnull Asker asker
    ) {
        if (!LandmarksFeature.enabled() || !world.getName().equals(town.getWorldName())) {
            return Optional.empty();
        }
        double x;
        double z;
        switch (selector.near()) {
            case PLAYER -> {
                x = asker.playerX();
                z = asker.playerZ();
            }
            case SPEAKER -> {
                x = asker.speakerX();
                z = asker.speakerZ();
            }
            default -> {
                x = town.getCharterX() + 0.5;
                z = town.getCharterZ() + 0.5;
            }
        }
        return selector.pick(Landmarks.in(world), x, z, asker.player(), town.getTownId());
    }

    /**
     * Whether the quest may be offered to this asker now (design 14.2): the feature is on and every binding finds a
     * landmark, or the quest is already active with its bindings. Quests without landmark steps always may. World
     * thread.
     */
    public static boolean canOffer(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull QuestDefinition def, @Nonnull Asker asker
    ) {
        return offerable(def, town, s -> pick(world, town, s, asker).map(LandmarkRecord::id));
    }

    /** {@link #canOffer} with the world replaced by {@code resolver}. Pure. */
    static boolean offerable(
        @Nonnull QuestDefinition def, @Nonnull TownRecord town, @Nonnull Function<LandmarkSelector, Optional<UUID>> resolver
    ) {
        if (!usesLandmarks(def)) {
            return true;
        }
        if (!LandmarksFeature.enabled()) {
            return false;
        }
        String qid = def.idOrEmpty();
        if (town.hasQuestActive(qid) && town.getQuestLandmarkBindings(qid).keySet().containsAll(selectors(def).keySet())) {
            return true;
        }
        return resolveAll(def, resolver).isPresent();
    }

    /**
     * Binds every landmark of a quest that is being taken, keeping any binding it already has. Call before the quest
     * is added. World thread; the caller saves the town.
     *
     * @return false when a binding finds nothing: the quest must not start
     */
    public static boolean bindOnStart(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull QuestDefinition def, @Nonnull Asker asker
    ) {
        return bindWith(def, town, s -> pick(world, town, s, asker).map(LandmarkRecord::id));
    }

    /** {@link #bindOnStart} with the world replaced by {@code resolver}. Pure but for the log line. */
    static boolean bindWith(
        @Nonnull QuestDefinition def, @Nonnull TownRecord town, @Nonnull Function<LandmarkSelector, Optional<UUID>> resolver
    ) {
        if (!usesLandmarks(def)) {
            return true;
        }
        if (!LandmarksFeature.enabled()) {
            return false;
        }
        String qid = def.idOrEmpty();
        Map<String, UUID> had = town.getQuestLandmarkBindings(qid);
        Optional<Map<String, UUID>> chosen = resolveAll(def, s -> had.containsKey(s.bind())
            ? Optional.of(had.get(s.bind()))
            : resolver.apply(s));
        if (chosen.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, UUID> e : chosen.get().entrySet()) {
            town.setQuestLandmarkBinding(qid, e.getKey(), e.getValue());
        }
        LOG.atInfo().log("Quest %s of town %s bound to landmarks %s", qid, town.getTownId(), chosen.get());
        return true;
    }

    /**
     * After the quest is added: writes down the find steps the starting player has already done (they knew the place
     * before they were asked to find it). World thread; the caller saves the town.
     */
    public static boolean catchUpOnStart(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull QuestDefinition def,
        @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player
    ) {
        if (!usesLandmarks(def) || !LandmarksFeature.enabled()) {
            return false;
        }
        Set<UUID> known = LandmarkDiscovery.knownIn(store, player, world.getName());
        boolean changed = false;
        String qid = def.idOrEmpty();
        for (QuestObjective o : def.objectivesOrEmpty()) {
            UUID id = boundId(town, qid, o);
            if (id != null && known.contains(id) && isKind(o, QuestObjectiveKinds.LANDMARK_DISCOVERED) && o.id() != null) {
                changed |= town.completeQuestObjective(qid, o.id());
            }
        }
        return changed;
    }

    /**
     * The landmark a dialogue line or condition means: the one bound to the quest under {@code bind}, or, before the
     * quest is taken, the one its selector would bind now. World thread.
     */
    @Nonnull
    public static Optional<LandmarkRecord> target(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull QuestDefinition def, @Nullable String bind,
        @Nonnull Asker asker
    ) {
        if (!LandmarksFeature.enabled()) {
            return Optional.empty();
        }
        String b = bind == null || bind.isBlank() ? LandmarkSelector.DEFAULT_BIND : bind.trim();
        UUID bound = town.getQuestLandmarkBindings(def.idOrEmpty()).get(b);
        if (bound != null) {
            return Landmarks.get(world, bound);
        }
        LandmarkSelector s = selectors(def).get(b);
        return s == null ? Optional.empty() : pick(world, town, s, asker);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Events

    /** Subscribes to the landmark events and the entry hook. Called once per feature registration. */
    public static void install() {
        LandmarkEntryHooks.add(QuestLandmarks::onEntered);
        CuriosityEvents.subscribe(CuriosityEvents.LANDMARK_DISCOVERED, QuestLandmarks::onDiscovered);
        for (String type : new String[] {
            CuriosityEvents.LANDMARK_CLEARED,
            CuriosityEvents.LANDMARK_CLAIMED,
            CuriosityEvents.LANDMARK_ABANDONED,
            CuriosityEvents.OUTPOST_REPAIRED,
            CuriosityEvents.OUTPOST_UPGRADED
        }) {
            CuriosityEvents.subscribe(type, QuestLandmarks::onStateChanged);
        }
    }

    /** A player walked into a landmark: entering, and finding, steps bound to it count. */
    private static void onEntered(
        @Nonnull World world, @Nonnull Ref<EntityStore> player, @Nonnull UUID playerUuid, @Nonnull LandmarkRecord landmark
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.findTownForPlayerAcrossWorlds(playerUuid,
            AetherhavenWorldRegistries.getTownManagerIfLoaded(world));
        if (town == null || !activeTargets(town).contains(landmark.id())) {
            return; // the cheap answer: called often while a player stands inside
        }
        UUID id = landmark.id();
        world.execute(() -> completeEventSteps(world, plugin, town, playerUuid, id,
            Set.of(QuestObjectiveKinds.LANDMARK_ENTERED, QuestObjectiveKinds.LANDMARK_DISCOVERED)));
    }

    private static void onDiscovered(@Nonnull CuriosityEvents.Event e) {
        UUID player = e.playerUuid();
        UUID id = parse(e.get("landmarkId"));
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (player == null || id == null || plugin == null) {
            return;
        }
        World world = worldOfPlayer(player);
        if (world == null) {
            return;
        }
        world.execute(() -> {
            TownRecord town = AetherhavenWorldRegistries.findTownForPlayerAcrossWorlds(player,
                AetherhavenWorldRegistries.getTownManagerIfLoaded(world));
            if (town != null && activeTargets(town).contains(id)) {
                completeEventSteps(world, plugin, town, player, id, Set.of(QuestObjectiveKinds.LANDMARK_DISCOVERED));
            }
        });
    }

    private static void completeEventSteps(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull UUID player,
        @Nonnull UUID landmarkId, @Nonnull Set<String> kinds
    ) {
        if (!town.playerCanCompleteQuests(player)) {
            return;
        }
        boolean changed = false;
        for (String questId : town.getActiveQuestIdsSnapshot()) {
            QuestDefinition def = plugin.getQuestCatalog().get(questId);
            if (def != null) {
                changed |= completeBound(def, town, questId, landmarkId, kinds);
            }
        }
        if (changed) {
            save(world, town);
        }
    }

    /**
     * Writes down every step of one of {@code kinds} bound to the landmark, wherever it stands in the quest: a
     * player who walks in before a "talk first" step is done still found the place. Pure.
     */
    static boolean completeBound(
        @Nonnull QuestDefinition def, @Nonnull TownRecord town, @Nonnull String questId, @Nonnull UUID landmarkId,
        @Nonnull Set<String> kinds
    ) {
        boolean changed = false;
        for (QuestObjective o : def.objectivesOrEmpty()) {
            if (o.id() == null || o.id().isBlank() || o.kind() == null) {
                continue;
            }
            if (!kinds.contains(o.kind().trim().toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (landmarkId.equals(boundId(town, questId, o))) {
                changed |= town.completeQuestObjective(questId, o.id());
            }
        }
        return changed;
    }

    /** Cleared, claimed, abandoned, repaired or upgraded: read every quest bound to it again, in every world. */
    private static void onStateChanged(@Nonnull CuriosityEvents.Event e) {
        UUID id = parse(e.get("landmarkId"));
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Universe u = Universe.get();
        if (id == null || plugin == null || u == null) {
            return;
        }
        for (World world : u.getWorlds().values()) {
            world.execute(() -> {
                TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
                if (tm == null) {
                    return;
                }
                for (TownRecord town : tm.allTowns()) {
                    if (!activeTargets(town).contains(id)) {
                        continue;
                    }
                    boolean changed = false;
                    for (String questId : town.getActiveQuestIdsSnapshot()) {
                        if (town.getQuestLandmarkBindings(questId).containsValue(id)) {
                            changed |= QuestProgressionService.reconcile(plugin, town, questId);
                        }
                    }
                    if (changed) {
                        save(world, town);
                    }
                }
            });
        }
    }

    private static void save(@Nonnull World world, @Nonnull TownRecord town) {
        TownManager owning = AetherhavenWorldRegistries.townManagerForTown(town);
        if (owning != null) {
            owning.updateTown(town);
        }
        com.hexvane.aetherhaven.hud.AetherhavenHudRefreshSystem.requestRefresh(world);
    }

    @Nullable
    private static World worldOfPlayer(@Nonnull UUID player) {
        Universe u = Universe.get();
        if (u == null) {
            return null;
        }
        for (World w : u.getWorlds().values()) {
            for (PlayerRef pr : w.getPlayerRefs()) {
                if (player.equals(pr.getUuid())) {
                    return w;
                }
            }
        }
        return null;
    }

    @Nullable
    private static UUID parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean isKind(@Nonnull QuestObjective o, @Nonnull String kind) {
        return o.kind() != null && o.kind().trim().equalsIgnoreCase(kind);
    }

    /** The type of a landmark, for names. */
    @Nullable
    static LandmarkType typeOf(@Nonnull LandmarkRecord r) {
        return Landmarks.typeOf(r);
    }
}
