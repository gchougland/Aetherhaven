package com.hexvane.aetherhaven.tenancy;

import com.google.gson.annotations.SerializedName;
import javax.annotation.Nullable;

/**
 * The {@code tenancy} block of a building JSON: what makes a building a shop that can be let (design A.4). Written by
 * the Plot Creator and the Building Editor from the blocks the author placed; read by the construction catalog.
 * Positions are prefab-local, like {@code shopSafeLocalPos}. A building without this block is never offered for rent.
 */
public final class TenancyDefinition {
    public static final String KIND_SHOP = "shop";

    @SerializedName("kind")
    private String kind = KIND_SHOP;
    @SerializedName("signLocalPos")
    private int[] signLocalPos;
    @SerializedName("stockChestLocalPos")
    private int[] stockChestLocalPos;
    @SerializedName("strongroomDoorLocalPos")
    private int[] strongroomDoorLocalPos;
    @SerializedName("displayCount")
    private int displayCount;

    public TenancyDefinition() {}

    public TenancyDefinition(int[] sign, @Nullable int[] stockChest, @Nullable int[] strongroomDoor, int displayCount) {
        this.signLocalPos = sign;
        this.stockChestLocalPos = stockChest;
        this.strongroomDoorLocalPos = strongroomDoor;
        this.displayCount = displayCount;
    }

    public String getKind() {
        return kind == null ? KIND_SHOP : kind;
    }

    @Nullable
    public int[] getSignLocalPos() {
        return valid(signLocalPos);
    }

    @Nullable
    public int[] getStockChestLocalPos() {
        return valid(stockChestLocalPos);
    }

    @Nullable
    public int[] getStrongroomDoorLocalPos() {
        return valid(strongroomDoorLocalPos);
    }

    public int getDisplayCount() {
        return Math.max(0, displayCount);
    }

    /**
     * True when the shop can be let: it has a sign. Displays are the tenant's own now (they place them), so a shop with
     * an empty floor can be let; {@code displayCount} stays only as a record of what a building shipped with.
     */
    public boolean isComplete() {
        return getSignLocalPos() != null;
    }

    @Nullable
    private static int[] valid(@Nullable int[] p) {
        return p != null && p.length == 3 ? p : null;
    }
}
