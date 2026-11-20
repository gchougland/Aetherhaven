package com.hexvane.aetherhaven.lockpick;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * What a town remembers about Lockpicking. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 */
public final class TownLockpicking {
    /** Lockpicking experience of each member, by player UUID. */
    private Map<String, Integer> experience;
    /** Strongboxes each member has opened, by player UUID. */
    private Map<String, Integer> opened;

    public int experienceOf(@Nonnull UUID player) {
        Integer value = experience == null ? null : experience.get(player.toString());
        return value == null ? 0 : Math.max(0, value);
    }

    public int openedBy(@Nonnull UUID player) {
        Integer value = opened == null ? null : opened.get(player.toString());
        return value == null ? 0 : Math.max(0, value);
    }

    /** Never lowers what the town already remembers. */
    public void setExperience(@Nonnull UUID player, int total) {
        if (experience == null) experience = new LinkedHashMap<>();
        experience.put(player.toString(), Math.max(experienceOf(player), total));
    }

    public void countOpened(@Nonnull UUID player) {
        if (opened == null) opened = new LinkedHashMap<>();
        opened.merge(player.toString(), 1, Integer::sum);
    }
}
