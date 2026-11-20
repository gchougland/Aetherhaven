package com.hexvane.aetherhaven.projects;

import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The rules of contributing, with no engine types so they can be tested on their own. */
public final class TownProjectRules {
    private TownProjectRules() {}

    /** How many more of this row the project needs. Zero when the row is full, unknown or the project is done. */
    public static int remaining(@Nullable TownProjects state, @Nonnull ProjectDefinition def, @Nonnull String key) {
        Integer need = def.needs().get(key);
        if (need == null) return 0;
        if (state == null) return need;
        TownProjects.Progress p = state.peek(def.id);
        if (p == null) return need;
        if (p.isCompleted()) return 0;
        return Math.max(0, need - p.delivered().getOrDefault(key, 0));
    }

    /** How many of {@code offered} the project would take for this row: never more than it still needs. */
    public static int acceptable(@Nullable TownProjects state, @Nonnull ProjectDefinition def, @Nonnull String key, int offered) {
        return Math.max(0, Math.min(offered, remaining(state, def, key)));
    }

    /**
     * Records a contribution that has already been taken from the player. Returns the amount recorded, which the
     * caller must have checked with {@link #acceptable} first.
     */
    public static int record(
        @Nonnull TownProjects state, @Nonnull ProjectDefinition def, @Nonnull String key, @Nonnull String playerUuid, int amount
    ) {
        int take = acceptable(state, def, key, amount);
        if (take <= 0) return 0;
        TownProjects.Progress p = state.progress(def.id);
        p.delivered().merge(key, take, Integer::sum);
        p.contributors().merge(playerUuid, take, Integer::sum);
        return take;
    }

    /** True when every row is full and the project is not yet marked done. */
    public static boolean isReady(@Nullable TownProjects state, @Nonnull ProjectDefinition def) {
        if (state == null || state.isCompleted(def.id)) return false;
        TownProjects.Progress p = state.peek(def.id);
        if (p == null) return false;
        for (Map.Entry<String, Integer> need : def.needs().entrySet()) {
            if (p.delivered().getOrDefault(need.getKey(), 0) < need.getValue()) return false;
        }
        return true;
    }

    /** Marks the project done when it is ready. True only the first time, so its rewards are given once. */
    public static boolean completeIfReady(@Nonnull TownProjects state, @Nonnull ProjectDefinition def) {
        if (!isReady(state, def)) return false;
        ProjectDefinition.PerkType type = def.perk == null ? null : def.perk.parsed();
        state.progress(def.id).complete(type == null ? null : type.name(), def.perk == null ? 0 : def.perk.amount);
        return true;
    }

    /** Share of everything delivered, from 0 to 1. */
    public static float fraction(@Nullable TownProjects state, @Nonnull ProjectDefinition def) {
        if (state != null && state.isCompleted(def.id)) return 1f;
        int need = 0, have = 0;
        TownProjects.Progress p = state == null ? null : state.peek(def.id);
        for (Map.Entry<String, Integer> row : def.needs().entrySet()) {
            need += row.getValue();
            if (p != null) have += Math.min(row.getValue(), p.delivered().getOrDefault(row.getKey(), 0));
        }
        return need <= 0 ? 0f : Math.clamp((float) have / need, 0f, 1f);
    }

    /** Why a player cannot work on this project, or null. */
    @Nullable
    public static String lockedReason(@Nonnull ProjectDefinition def, int townLevel) {
        return townLevel < def.minimumTownLevel ? "Opens at town level " + def.minimumTownLevel : null;
    }
}
