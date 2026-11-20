package com.hexvane.aetherhaven.projects;

import javax.annotation.Nullable;

/**
 * Lasting perks of a town's finished projects, summed from what each project stored when it was finished. Every
 * method gives back exactly the input for a town with no projects (state null), so older saves behave as before.
 */
public final class TownPerks {
    /** Caps, so packs that add many projects cannot run away with the economy. */
    public static final int MAX_FOOD = 50, MAX_TITHE_PERCENT = 50, MAX_PRODUCTION_PERCENT = 25;

    private TownPerks() {}

    static int sum(@Nullable TownProjects state, ProjectDefinition.PerkType type) {
        if (state == null) return 0;
        int total = 0;
        for (TownProjects.Progress p : state.byProject().values()) {
            if (p != null && p.isCompleted() && type.name().equals(p.getPerkType())) total += Math.max(0, p.getPerkAmount());
        }
        return total;
    }

    /** Food points the town's projects add. */
    public static int foodBonus(@Nullable TownProjects state) {
        return Math.min(MAX_FOOD, sum(state, ProjectDefinition.PerkType.FOOD));
    }

    public static int tithePercent(@Nullable TownProjects state) {
        return Math.min(MAX_TITHE_PERCENT, sum(state, ProjectDefinition.PerkType.TITHE));
    }

    public static int productionPercent(@Nullable TownProjects state) {
        return Math.min(MAX_PRODUCTION_PERCENT, sum(state, ProjectDefinition.PerkType.PRODUCTION));
    }

    /** The morning tithe after the projects' bonus, rounded down. Unchanged when there is no bonus. */
    public static long tithe(@Nullable TownProjects state, long tithe) {
        int percent = tithePercent(state);
        if (percent <= 0 || tithe <= 0L) return tithe;
        return tithe + tithe * percent / 100L;
    }

    /** Multiplies a workplace's speed: 1.05 makes production 5 percent faster. Exactly 1.0 with no bonus. */
    public static double productionSpeed(@Nullable TownProjects state) {
        int percent = productionPercent(state);
        return percent <= 0 ? 1.0 : 1.0 + percent / 100.0;
    }
}
