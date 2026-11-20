package com.hexvane.aetherhaven.lots;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a town remembers about Deeded lots. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 */
public final class TownLots {
    /** Lots by id; the id is the sign's block position. */
    private Map<String, Lot> lots;

    public TownLots() {}

    @Nonnull
    public static String idFor(int signX, int signY, int signZ) {
        return signX + "_" + signY + "_" + signZ;
    }

    @Nonnull
    private Map<String, Lot> map() {
        if (lots == null) {
            lots = new LinkedHashMap<>();
        }
        return lots;
    }

    /** Every lot, oldest first. The list is a copy; the lots are the saved ones. */
    @Nonnull
    public List<Lot> all() {
        List<Lot> out = new ArrayList<>();
        if (lots != null) {
            for (Lot lot : lots.values()) {
                if (lot != null) {
                    out.add(lot);
                }
            }
        }
        return out;
    }

    public int count() {
        return all().size();
    }

    @Nullable
    public Lot get(@Nullable String id) {
        return id == null || lots == null ? null : lots.get(id);
    }

    public void put(@Nonnull Lot lot) {
        map().put(lot.getId(), lot);
    }

    @Nullable
    public Lot remove(@Nullable String id) {
        return id == null || lots == null ? null : lots.remove(id);
    }
}
