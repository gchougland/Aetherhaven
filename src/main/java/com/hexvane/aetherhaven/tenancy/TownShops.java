package com.hexvane.aetherhaven.tenancy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A town's rentable shop buildings, by plot id. Saved inside the town record by Gson. */
public final class TownShops {
    private Map<String, ShopLease> shops;

    public TownShops() {}

    @Nonnull
    private Map<String, ShopLease> map() {
        if (shops == null) {
            shops = new LinkedHashMap<>();
        }
        return shops;
    }

    @Nullable
    public ShopLease get(@Nullable UUID plotId) {
        return plotId == null || shops == null ? null : shops.get(plotId.toString());
    }

    /** The plot's lease record, made the first time the plot is used as a shop. */
    @Nonnull
    public ShopLease getOrCreate(@Nonnull UUID plotId) {
        return map().computeIfAbsent(plotId.toString(), k -> new ShopLease(plotId));
    }

    @Nonnull
    public List<ShopLease> all() {
        List<ShopLease> out = new ArrayList<>();
        if (shops != null) {
            for (ShopLease lease : shops.values()) {
                if (lease != null) {
                    out.add(lease);
                }
            }
        }
        return out;
    }

    /** How many shops a player rents here. */
    public int countFor(@Nonnull UUID player) {
        int n = 0;
        for (ShopLease lease : all()) {
            if (lease.isTenant(player)) {
                n++;
            }
        }
        return n;
    }

    @Nullable
    public ShopLease remove(@Nullable UUID plotId) {
        return plotId == null || shops == null ? null : shops.remove(plotId.toString());
    }
}
