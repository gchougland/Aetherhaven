package com.hexvane.aetherhaven.stables;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * What a town remembers about Horse Stables. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 */
public final class TownStables {
    /** Horses each player has bought in this town, by player UUID. A lifetime count: it never goes down. */
    private Map<String, Integer> horsesByPlayer;

    public TownStables() {}

    /** How many horses this player has bought in this town. */
    public int horsesBought(@Nonnull UUID player) {
        if (horsesByPlayer == null) {
            return 0;
        }
        Integer count = horsesByPlayer.get(player.toString());
        return count == null ? 0 : Math.max(0, count);
    }

    /** Records one more horse for this player and returns their new count. */
    public int recordHorse(@Nonnull UUID player) {
        if (horsesByPlayer == null) {
            horsesByPlayer = new LinkedHashMap<>();
        }
        int next = horsesBought(player) + 1;
        horsesByPlayer.put(player.toString(), next);
        return next;
    }

    /** Every horse sold in this town. */
    public int totalHorses() {
        if (horsesByPlayer == null) {
            return 0;
        }
        int total = 0;
        for (Integer count : horsesByPlayer.values()) {
            total += count == null ? 0 : Math.max(0, count);
        }
        return total;
    }
}
