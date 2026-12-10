package com.hexvane.aetherhaven.landmark;

import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a landmark becomes when a town claims it (design 4.2), kept as data on its {@link LandmarkType} under
 * {@code "outpost"}. Claiming, repair and the upgrade stages read it.
 *
 * @param repairedPrefab the prefab the repair builds toward, or null while it is not made
 * @param constructionId the construction the repair plot uses, or null
 * @param beds beds once repaired
 * @param keystone an item the repair also needs, or null
 * @param product a fixed resource the outpost makes, or null when residents choose a specialty
 * @param stages Camp, Hold, Stronghold and so on, in order; never empty
 */
public record OutpostPlan(
    @Nonnull String id,
    @Nullable String repairedPrefab,
    @Nullable String constructionId,
    int beds,
    @Nullable String keystone,
    @Nonnull List<Material> materials,
    @Nullable String product,
    @Nonnull List<String> specialties,
    @Nonnull List<Stage> stages,
    int purchaseGold
) {
    public OutpostPlan(String id, String repairedPrefab, String constructionId, int beds, String keystone,
        List<Material> materials, String product, List<String> specialties, List<Stage> stages) {
        this(id, repairedPrefab, constructionId, beds, keystone, materials, product, specialties, stages, 0);
    }
    public OutpostPlan {
        materials = List.copyOf(materials);
        specialties = List.copyOf(specialties);
        stages = List.copyOf(stages);
    }

    /** One material line: an item id and a count above zero. */
    public record Material(@Nonnull String item, int count) {}

    /**
     * One upgrade stage. The first (the Camp) has no prefab, gold or materials of its own.
     *
     * @param radius the protected ring's radius in blocks
     * @param constructionId the construction (building definition) the stage's crew builds, or null for the Camp
     * @param beds beds once the stage is built, or 0 to keep the plan's own count
     */
    public record Stage(
        @Nonnull String id,
        int radius,
        @Nullable String prefab,
        int gold,
        @Nonnull List<Material> materials,
        @Nonnull List<String> plotKinds,
        @Nullable String constructionId,
        int beds
    ) {
        public Stage {
            materials = List.copyOf(materials);
            plotKinds = List.copyOf(plotKinds);
        }

        /** A stage with no construction or beds of its own (as older type files write them). */
        public Stage(
            @Nonnull String id, int radius, @Nullable String prefab, int gold, @Nonnull List<Material> materials,
            @Nonnull List<String> plotKinds
        ) {
            this(id, radius, prefab, gold, materials, plotKinds, null, 0);
        }
    }

    /** The stage with this id (case ignored), or null. */
    @Nullable
    public Stage stage(@Nullable String stageId) {
        if (stageId == null) {
            return null;
        }
        for (Stage s : stages) {
            if (s.id().equalsIgnoreCase(stageId)) {
                return s;
            }
        }
        return null;
    }
}
