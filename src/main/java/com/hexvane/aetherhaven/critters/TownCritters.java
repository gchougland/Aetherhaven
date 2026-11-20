package com.hexvane.aetherhaven.critters;

import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.Nonnull;

/**
 * What a town remembers about Critter catching. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 */
public final class TownCritters {
    /** How many of each critter item town members have caught inside the town, by item id. */
    private Map<String, Integer> caughtByItem;

    public TownCritters() {}

    @Nonnull
    public Map<String, Integer> getCaughtByItem() {
        if (caughtByItem == null) {
            caughtByItem = new LinkedHashMap<>();
        }
        return caughtByItem;
    }

    public void recordCatch(@Nonnull String itemId) {
        getCaughtByItem().merge(itemId, 1, Integer::sum);
    }

    public int caught(@Nonnull String itemId) {
        Integer n = caughtByItem == null ? null : caughtByItem.get(itemId);
        return n == null ? 0 : n;
    }
}
