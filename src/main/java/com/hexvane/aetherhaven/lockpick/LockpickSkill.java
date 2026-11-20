package com.hexvane.aetherhaven.lockpick;

import java.util.List;
import javax.annotation.Nonnull;

/**
 * The lockpicking skill: experience turns into five levels, and every level above the first forgives one more wrong
 * probe before a pick breaks. Read by Gson from {@code Server/Aetherhaven/Lockpicking/Skill/skill.json}.
 */
public final class LockpickSkill {
    public static final int MAX_LEVEL = 5;
    private static final List<Integer> DEFAULT_LEVELS = List.of(0, 50, 150, 300, 500);

    /** Total experience at which each level starts; the first is 0. */
    private List<Integer> levelExperience;

    @Nonnull
    public static LockpickSkill defaults() {
        return new LockpickSkill();
    }

    @Nonnull
    public List<Integer> levelExperience() {
        List<Integer> levels = levelExperience;
        if (levels == null || levels.size() != MAX_LEVEL || levels.get(0) == null || levels.get(0) != 0) {
            return DEFAULT_LEVELS;
        }
        for (int i = 1; i < levels.size(); i++) {
            if (levels.get(i) == null || levels.get(i) <= levels.get(i - 1)) return DEFAULT_LEVELS;
        }
        return levels;
    }

    /** Level 1 to 5 for this much experience. */
    public int level(int experience) {
        List<Integer> levels = levelExperience();
        int level = 1;
        for (int i = 1; i < levels.size(); i++) {
            if (experience >= levels.get(i)) level = i + 1;
        }
        return level;
    }

    /** Experience at which the level after {@code level} starts, or -1 at the top level. */
    public int nextLevelAt(int level) {
        List<Integer> levels = levelExperience();
        return level >= levels.size() ? -1 : levels.get(Math.max(1, level));
    }

    /** How far through the current level, 0 to 1; 1 at the top level. */
    public float progress(int experience) {
        int level = level(experience);
        int next = nextLevelAt(level);
        if (next < 0) return 1f;
        int start = levelExperience().get(level - 1);
        return Math.clamp((experience - start) / (float) (next - start), 0f, 1f);
    }
}
