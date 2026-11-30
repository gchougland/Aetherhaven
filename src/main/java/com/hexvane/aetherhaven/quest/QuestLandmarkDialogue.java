package com.hexvane.aetherhaven.quest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarkDiscovery;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkSelector;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarkTokens;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.outpost.OutpostRecord;
import com.hexvane.aetherhaven.plugin.DialogueActionRegistry;
import com.hexvane.aetherhaven.plugin.DialogueConditionRegistry;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.quest.data.QuestObjective;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Landmarks in dialogue (design 14.5): the conditions, actions and text tokens, registered by the base under the
 * {@code aetherhaven.} namespace in the same registries addons use ({@code api/AddonDialogue}).
 *
 * <p>Every condition and action names its landmark one of two ways: {@code "quest"} (and {@code "bind"}, default
 * {@code landmark}) for the landmark a quest is bound to, or, before the quest is taken, the one it would bind; or
 * the selector fields themselves ({@code tag}, {@code state}, {@code near} and so on, {@link LandmarkSelector}).
 *
 * <ul>
 *   <li>{@code aetherhaven.landmark_available} {@code {quest}}: the quest may be offered now (every binding finds a
 *       landmark). Use it on the choice that offers a landmark quest.</li>
 *   <li>{@code aetherhaven.landmark_known}: the player has entered it.</li>
 *   <li>{@code aetherhaven.landmark_cleared}: its guardians are gone (any state past wild).</li>
 *   <li>{@code aetherhaven.landmark_claimed}: the player's town holds it as an outpost.</li>
 *   <li>{@code aetherhaven.town_has_outpost} {@code {repaired?}}: the player's town holds any outpost (repaired).</li>
 *   <li>Action {@code aetherhaven.reveal_landmark}: marks it on the player's map as found (a rumour).</li>
 *   <li>Action {@code aetherhaven.bind_landmark} {@code {quest, bind, selector...}}: binds a landmark to an active
 *       quest that has none under that name.</li>
 * </ul>
 * With Landmarks off every condition is false and every action does nothing.
 */
public final class QuestLandmarkDialogue {
    public static final String AVAILABLE = "aetherhaven.landmark_available";
    public static final String KNOWN = "aetherhaven.landmark_known";
    public static final String CLEARED = "aetherhaven.landmark_cleared";
    public static final String CLAIMED = "aetherhaven.landmark_claimed";
    public static final String TOWN_HAS_OUTPOST = "aetherhaven.town_has_outpost";
    public static final String REVEAL = "aetherhaven.reveal_landmark";
    public static final String BIND = "aetherhaven.bind_landmark";
    public static final List<String> CONDITIONS = List.of(AVAILABLE, KNOWN, CLEARED, CLAIMED, TOWN_HAS_OUTPOST);
    public static final List<String> ACTIONS = List.of(REVEAL, BIND);

    private QuestLandmarkDialogue() {}

    /** Registers the conditions and actions; registering again (a reload) replaces them. */
    public static void register(@Nonnull DialogueConditionRegistry conditions, @Nonnull DialogueActionRegistry actions) {
        conditions.register(AVAILABLE, QuestLandmarkDialogue::available);
        conditions.register(KNOWN, (c, p, s, n) -> target(c, p, s, n)
            .map(r -> LandmarkDiscovery.knows(s, p, s.getExternalData().getWorld(), r.id())).orElse(false));
        conditions.register(CLEARED, (c, p, s, n) -> target(c, p, s, n)
            .map(r -> r.state() != LandmarkState.WILD).orElse(false));
        conditions.register(CLAIMED, (c, p, s, n) -> {
            TownRecord town = townOf(s, p);
            return town != null && target(c, p, s, n).map(r -> outpostFor(town, r.id()) != null).orElse(false);
        });
        conditions.register(TOWN_HAS_OUTPOST, QuestLandmarkDialogue::townHasOutpost);
        actions.register(REVEAL, (a, p, s, out, n) -> reveal(a, p, s, n));
        actions.register(BIND, (a, p, s, out, n) -> bind(a, p, s, n));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Conditions

    private static boolean available(
        @Nonnull JsonObject c, @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npc
    ) {
        if (!LandmarksFeature.enabled()) {
            return false;
        }
        QuestDefinition def = quest(c);
        TownRecord town = townOf(store, player);
        if (def == null || town == null || !QuestAvailability.isEnabled(def)) {
            return false;
        }
        return QuestLandmarks.canOffer(store.getExternalData().getWorld(), town, def, QuestLandmarks.Asker.of(store, player, npc));
    }

    private static boolean townHasOutpost(
        @Nonnull JsonObject c, @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npc
    ) {
        if (!LandmarksFeature.enabled()) {
            return false;
        }
        TownRecord town = townOf(store, player);
        List<OutpostRecord> outposts = town == null ? null : town.peekOutposts();
        if (outposts == null) {
            return false;
        }
        boolean repaired = c.has("repaired") && c.get("repaired").isJsonPrimitive() && c.get("repaired").getAsBoolean();
        return outposts.stream().anyMatch(o -> o != null && (!repaired || o.isRepaired()));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Actions

    private static void reveal(
        @Nonnull JsonObject a, @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npc
    ) {
        Optional<LandmarkRecord> r = target(a, player, store, npc);
        PlayerRef pr = store.getComponent(player, PlayerRef.getComponentType());
        if (r.isEmpty() || pr == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        if (LandmarkDiscovery.discover(world, player, pr.getUuid(), r.get())) {
            LandmarkType type = Landmarks.typeOf(r.get());
            pr.sendMessage(Message.translation(LandmarkTokens.LANG + "revealed")
                .param(LandmarkTokens.NAME, Message.translation(type == null ? LandmarkTokens.UNKNOWN_PLACE_KEY : type.nameKey())));
        }
    }

    private static void bind(
        @Nonnull JsonObject a, @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npc
    ) {
        QuestDefinition def = quest(a);
        TownRecord town = townOf(store, player);
        if (!LandmarksFeature.enabled() || def == null || town == null || !town.hasQuestActive(def.idOrEmpty())) {
            return;
        }
        String bind = string(a, "bind");
        String b = bind == null ? LandmarkSelector.DEFAULT_BIND : bind;
        if (town.getQuestLandmarkBindings(def.idOrEmpty()).containsKey(b)) {
            return;
        }
        LandmarkSelector selector = LandmarkSelector.parse(a);
        if (!selector.hasCriteria()) {
            selector = QuestLandmarks.selectors(def).get(b);
        }
        if (selector == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Optional<LandmarkRecord> r = QuestLandmarks.pick(world, town, selector, QuestLandmarks.Asker.of(store, player, npc));
        if (r.isPresent()) {
            town.setQuestLandmarkBinding(def.idOrEmpty(), b, r.get().id());
            TownManager tm = AetherhavenWorldRegistries.townManagerForTown(town);
            if (tm != null) {
                tm.updateTown(town);
            }
        }
    }

    /** Lifecycle effect {@code reveal_landmark} {@code {bind}}: marks the bound landmark found for every member online. */
    static void revealToMembers(@Nonnull World world, @Nonnull TownRecord town, @Nonnull QuestDefinition def, @Nonnull JsonObject params) {
        if (!LandmarksFeature.enabled() || !world.getName().equals(town.getWorldName())) {
            return;
        }
        String bind = string(params, "bind");
        UUID id = town.getQuestLandmarkBindings(def.idOrEmpty()).get(bind == null ? LandmarkSelector.DEFAULT_BIND : bind);
        Optional<LandmarkRecord> r = id == null ? Optional.empty() : Landmarks.get(world, id);
        if (r.isEmpty()) {
            return;
        }
        for (PlayerRef pr : world.getPlayerRefs()) {
            Ref<EntityStore> ref = pr.getReference();
            if (ref != null && ref.isValid() && town.hasMemberOrOwner(pr.getUuid())) {
                LandmarkDiscovery.discover(world, ref, pr.getUuid(), r.get());
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Tokens

    /**
     * Fills {@code {landmarkName}}, {@code {landmarkDirection}} and {@code {landmarkDistance}} on a dialogue line
     * whose node names a landmark ({@code "landmark": {"quest": ..., "bind": ...}} or a selector). Direction and
     * distance are from the villager speaking. A line whose landmark cannot be told gets plain stand-ins.
     */
    @Nonnull
    public static Message withTokens(
        @Nonnull Message line, @Nullable JsonObject ref, @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npc
    ) {
        if (ref == null) {
            return line;
        }
        Optional<LandmarkRecord> r = target(ref, player, store, npc);
        if (r.isEmpty()) {
            return LandmarkTokens.applyUnknown(line);
        }
        QuestLandmarks.Asker asker = QuestLandmarks.Asker.of(store, player, npc);
        LandmarkType type = Landmarks.typeOf(r.get());
        double[] c = LandmarkTokens.centre(r.get());
        return LandmarkTokens.apply(line, type == null ? null : type.nameKey(), c[0], c[1], asker.speakerX(), asker.speakerZ());
    }

    /**
     * The same tokens on a quest step's line, measured from the town's charter. Reads the published snapshot, so it
     * is safe from the HUD and the journal on any thread.
     */
    @Nonnull
    static Message objectiveTokens(@Nonnull Message line, @Nonnull TownRecord town, @Nonnull String questId, @Nonnull QuestObjective o) {
        if (!QuestObjectiveKinds.isLandmarkKind(o.kind()) && o.landmark() == null) {
            return line;
        }
        UUID id = QuestLandmarks.boundId(town, questId, o);
        String worldName = town.getWorldName();
        Optional<LandmarkRecord> r = id == null || worldName == null || !LandmarksFeature.enabled()
            ? Optional.empty() : Landmarks.snapshotOf(worldName, id);
        if (r.isEmpty()) {
            return LandmarkTokens.applyUnknown(line);
        }
        LandmarkType type = Landmarks.typeOf(r.get());
        double[] c = LandmarkTokens.centre(r.get());
        return LandmarkTokens.apply(line, type == null ? null : type.nameKey(), c[0], c[1],
            town.getCharterX() + 0.5, town.getCharterZ() + 0.5);
    }

    // ------------------------------------------------------------------------------------------------------------

    /** The landmark a condition, action or node names. World thread. */
    @Nonnull
    static Optional<LandmarkRecord> target(
        @Nonnull JsonObject ref, @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npc
    ) {
        if (!LandmarksFeature.enabled()) {
            return Optional.empty();
        }
        TownRecord town = townOf(store, player);
        if (town == null) {
            return Optional.empty();
        }
        World world = store.getExternalData().getWorld();
        QuestLandmarks.Asker asker = QuestLandmarks.Asker.of(store, player, npc);
        QuestDefinition def = quest(ref);
        if (def != null) {
            if (!QuestAvailability.isEnabled(def)) {
                return Optional.empty();
            }
            return QuestLandmarks.target(world, town, def, string(ref, "bind"), asker);
        }
        if (ref.has("quest")) {
            return Optional.empty(); // names a quest that is not loaded
        }
        return QuestLandmarks.pick(world, town, LandmarkSelector.parse(ref), asker);
    }

    @Nullable
    private static QuestDefinition quest(@Nonnull JsonObject json) {
        String id = string(json, "quest");
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        return id == null || plugin == null ? null : plugin.getQuestCatalog().get(id);
    }

    @Nullable
    static TownRecord townOf(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player) {
        PlayerRef pr = store.getComponent(player, PlayerRef.getComponentType());
        if (pr == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        return AetherhavenWorldRegistries.findTownForPlayerAcrossWorlds(pr.getUuid(),
            AetherhavenWorldRegistries.getTownManagerIfLoaded(world));
    }

    @Nullable
    private static OutpostRecord outpostFor(@Nonnull TownRecord town, @Nonnull UUID landmarkId) {
        List<OutpostRecord> outposts = town.peekOutposts();
        if (outposts == null) {
            return null;
        }
        for (OutpostRecord o : outposts) {
            if (o != null && landmarkId.equals(o.landmarkId())) {
                return o;
            }
        }
        return null;
    }

    @Nullable
    private static String string(@Nonnull JsonObject json, @Nonnull String key) {
        JsonElement e = json.get(key);
        return e != null && e.isJsonPrimitive() && !e.getAsString().isBlank() ? e.getAsString().trim() : null;
    }
}
