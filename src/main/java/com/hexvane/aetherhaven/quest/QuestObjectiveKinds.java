package com.hexvane.aetherhaven.quest;

import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.quest.data.QuestObjective;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every quest objective kind the mod knows, with what each one means to quest progress (design 14.4). It replaces the
 * hardcoded switch in {@code QuestCatalog} and the kind branches in {@link QuestProgressionService}: the kinds that
 * existed before are registered first, with the very rules they had, so their behaviour does not change
 * ({@code QuestObjectiveKindsTest} holds them to it). The landmark kinds follow.
 *
 * <p>A kind counted by an addon still goes through the one addon door, {@code kind: addon}
 * ({@link com.hexvane.aetherhaven.api.AddonQuestObjectives}); this registry is the base's own table.
 *
 * <p>Two lookups, as before: {@link #isKnown} compares the trimmed kind exactly (it is what the quest loader warns
 * about), while progress looks a kind up ignoring case ({@link #forObjective}), as {@code isKind} always did.
 */
public final class QuestObjectiveKinds {
    /** What one kind means to quest progress. Every method has the meaning a plain step has by default. */
    public interface Kind {
        @Nonnull
        String id();

        /**
         * True when the town's saved state (and, for landmark kinds, the landmark's saved record) proves the step,
         * with no event and no world. Never writes.
         */
        default boolean stateComplete(@Nonnull Proof proof) {
            return false;
        }

        /** True when the proof lies in the world, where only loaded chunks can be read. */
        default boolean needsWorld() {
            return false;
        }

        /** Whether a later step being done may tick this one too. */
        default boolean mayImpute(@Nonnull QuestDefinition def, @Nonnull QuestObjective objective) {
            return true;
        }

        /** True for the kinds that name a landmark and need a binding. */
        default boolean landmark() {
            return false;
        }
    }

    /** What a state proof may read. */
    public record Proof(
        @Nonnull ConstructionCatalog catalog,
        @Nonnull TownRecord town,
        @Nonnull QuestDefinition def,
        @Nonnull QuestObjective objective
    ) {}

    /** A predicate over {@link Proof}, for kinds written as one line. */
    @FunctionalInterface
    interface StateRule {
        boolean test(@Nonnull Proof proof);
    }

    /** A kind built from its rules. */
    record Simple(
        @Nonnull String id,
        @Nullable StateRule state,
        boolean needsWorld,
        boolean imputable,
        boolean landmark,
        @Nullable java.util.function.BiPredicate<QuestDefinition, QuestObjective> imputeRule
    ) implements Kind {
        @Override
        public boolean stateComplete(@Nonnull Proof proof) {
            return state != null && state.test(proof);
        }

        @Override
        public boolean needsWorld() {
            return needsWorld;
        }

        @Override
        public boolean mayImpute(@Nonnull QuestDefinition def, @Nonnull QuestObjective objective) {
            if (imputeRule != null) {
                return imputeRule.test(def, objective);
            }
            return imputable;
        }

        @Override
        public boolean landmark() {
            return landmark;
        }
    }

    public static final String LANDMARK_DISCOVERED = "landmark_discovered";
    public static final String LANDMARK_ENTERED = "landmark_entered";
    public static final String LANDMARK_CLEARED = "landmark_cleared";
    public static final String LANDMARK_CLAIMED = "landmark_claimed";
    public static final String OUTPOST_REPAIRED = "outpost_repaired";
    public static final String OUTPOST_STAGE = "outpost_stage";

    private static final Map<String, Kind> BY_ID = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final List<String> BUILT_IN;

    static {
        // The kinds the old switch knew, in its order, each with the rules QuestProgressionService gave it.
        builtIn("journal", null);
        builtIn(QuestProgressionService.PLOT_TOKEN_RECEIVED, null, false, true,
            (def, o) -> !QuestProgressionService.deferPlotTokenOnQuestStart(def));
        builtIn(QuestProgressionService.PLOT_BLUEPRINT_RECEIVED, null);
        builtIn(QuestProgressionService.PLOT_BLUEPRINT_LEARNED, null);
        builtIn(QuestProgressionService.CONSTRUCTION_PLACED, QuestProgressionService::constructionPlacedProof);
        builtIn(QuestProgressionService.CONSTRUCTION_BUILT, QuestProgressionService::constructionBuiltProof);
        builtIn(QuestProgressionService.DIALOGUE_TURN_IN, null);
        builtIn(QuestProgressionService.ASSIGN_HOUSE_RESIDENT, QuestProgressionService::residentAssignedProof);
        builtIn(QuestProgressionService.TOURIST_MOVE_IN_ITEMS, null, false, false, null);
        builtIn(QuestProgressionService.ITEM_CRAFTED, null);
        builtIn(QuestProgressionService.CHARTER_PLACED, null);
        builtIn(QuestProgressionService.WORKPLACE_TYPE_UNLOCKED, QuestProgressionService::workplaceUnlockedProof, false, false, null);
        builtIn(QuestProgressionService.WORKPLACE_MARKED, QuestProgressionService::workplaceSiteProof, false, false, null);
        builtIn(QuestProgressionService.WORKPLACE_TYPE_CHOSEN, QuestProgressionService::workplaceSiteProof, false, false, null);
        builtIn(QuestProgressionService.WORKPLACE_BENCH_PLACED, null, true, false, null);
        builtIn(QuestProgressionService.WORKPLACE_FOOD_TENDED, QuestProgressionService::workplaceFoodProof, false, false, null);
        builtIn("custom", null);
        builtIn(com.hexvane.aetherhaven.api.AddonQuestObjectives.KIND, null, false, false, null);
        builtIn("entity_kills", QuestProgressionService::killProof);
        BUILT_IN = List.copyOf(BY_ID.keySet());

        // Landmark kinds (design 14.4). Finding and entering are written down by events; clearing, claiming and
        // repair are read from the records that hold them, so they count even while the place is not loaded.
        landmark(LANDMARK_DISCOVERED, null);
        landmark(LANDMARK_ENTERED, null);
        landmark(LANDMARK_CLEARED, QuestLandmarks::clearedProof);
        landmark(LANDMARK_CLAIMED, QuestLandmarks::claimedProof);
        landmark(OUTPOST_REPAIRED, QuestLandmarks::repairedProof);
        landmark(OUTPOST_STAGE, QuestLandmarks::stageProof);
    }

    private QuestObjectiveKinds() {}

    private static void builtIn(@Nonnull String id, @Nullable StateRule state) {
        builtIn(id, state, false, true, null);
    }

    private static void builtIn(
        @Nonnull String id,
        @Nullable StateRule state,
        boolean needsWorld,
        boolean imputable,
        @Nullable java.util.function.BiPredicate<QuestDefinition, QuestObjective> imputeRule
    ) {
        BY_ID.put(id, new Simple(id, state, needsWorld, imputable, false, imputeRule));
    }

    private static void landmark(@Nonnull String id, @Nullable StateRule state) {
        BY_ID.put(id, new Simple(id, state, false, true, true, null));
    }

    /**
     * Adds a kind of the base's own. Kinds are lower case and may not replace one already registered.
     *
     * @throws IllegalStateException when the id is taken
     */
    public static void register(@Nonnull Kind kind) {
        String id = Objects.requireNonNull(kind, "kind").id().trim();
        if (id.isEmpty() || !id.equals(id.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Objective kinds are lower case: " + id);
        }
        synchronized (BY_ID) {
            if (BY_ID.containsKey(id)) {
                throw new IllegalStateException("Objective kind " + id + " is already registered");
            }
            BY_ID.put(id, kind);
        }
    }

    /** Whether the quest loader knows this kind: the trimmed text, compared exactly. */
    public static boolean isKnown(@Nullable String kind) {
        return kind != null && BY_ID.containsKey(kind.trim());
    }

    /** The kind of an objective for progress, ignoring case; null for a kind nobody registered. */
    @Nullable
    public static Kind forObjective(@Nullable QuestObjective objective) {
        if (objective == null || objective.kind() == null) {
            return null;
        }
        return BY_ID.get(objective.kind().trim().toLowerCase(Locale.ROOT));
    }

    /** True for the landmark kinds. */
    public static boolean isLandmarkKind(@Nullable String kind) {
        if (kind == null) {
            return false;
        }
        Kind k = BY_ID.get(kind.trim().toLowerCase(Locale.ROOT));
        return k != null && k.landmark();
    }

    /** The kinds that existed before the registry, in the old switch's order. */
    @Nonnull
    public static List<String> builtInKinds() {
        return BUILT_IN;
    }

    /** Every registered kind id, in registration order. */
    @Nonnull
    public static List<String> all() {
        synchronized (BY_ID) {
            return new ArrayList<>(BY_ID.keySet());
        }
    }
}
