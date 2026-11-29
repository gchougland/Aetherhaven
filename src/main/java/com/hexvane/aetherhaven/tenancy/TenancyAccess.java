package com.hexvane.aetherhaven.tenancy;

import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Who may use what inside a shop, pure (no engine). The territory guard asks this before it gives a town's own
 * answer: {@link Decision#TOWN} means "this rule has nothing to say, use the town's permissions".
 *
 * <p>Owner's ruling (2026-11-25, Q5): visitors from another town may use every shop, doors and displays, during its
 * opening hours; the town's own shops as well as rented ones. Containers, safes and everything else keep the town's
 * protection. Inside a rented shop the Safe and the Stock Chest are the tenant's alone, so not
 * even the landlord or the town's owner may open them.
 */
public final class TenancyAccess {
    /** A guard's answer. */
    public enum Decision {
        ALLOW,
        DENY,
        TOWN
    }

    /** Who a player is to one shop. */
    public enum Role {
        TENANT,
        LANDLORD,
        CUSTOMER
    }

    /** What kind of block is being used, as the guard sorts it. */
    public enum Use {
        DOOR,
        CONTAINER,
        OTHER
    }

    private TenancyAccess() {}

    public static Decision placedSignUse(ShopLease lease, UUID player, Use use, boolean workstation, boolean townStorage) {
        if (lease.isTenant(player) && !lease.isEnding() && (use == Use.DOOR || workstation)) return Decision.ALLOW;
        if (use == Use.CONTAINER) return townStorage ? Decision.ALLOW : Decision.DENY;
        return Decision.TOWN;
    }

    @Nonnull
    public static Role role(@Nullable ShopLease lease, @Nonnull UUID player, boolean managesTown) {
        if (lease != null && lease.isTenant(player)) {
            return Role.TENANT;
        }
        return managesTown ? Role.LANDLORD : Role.CUSTOMER;
    }

    /**
     * A use inside a rentable shop building.
     *
     * @param open whether the shop is open to customers now ({@link TenancyRules#isOpenAt})
     */
    @Nonnull
    public static Decision inRentableShop(@Nullable String blockId, @Nonnull Use use, @Nullable ShopLease lease,
                                          @Nonnull UUID player, boolean open) {
        if (use == Use.DOOR || TenancyConstants.isBlock(blockId, TenancyConstants.STRONGROOM_DOOR_ID)) {
            return Decision.ALLOW;
        }
        if (TenancyConstants.isSign(blockId)) {
            // Anyone may read the sign; its page decides what each player may do.
            return Decision.ALLOW;
        }
        boolean let = lease != null && lease.hasTenant();
        boolean tenant = let && lease.isTenant(player);
        if (TenancyConstants.isTenantOnly(blockId)) {
            if (!let) {
                return Decision.TOWN;
            }
            return tenant ? Decision.ALLOW : Decision.DENY;
        }
        if (!let) {
            return Decision.TOWN;
        }
        if (tenant) {
            return Decision.ALLOW;
        }
        if (TenancyConstants.isFixture(blockId)) {
            return open ? Decision.ALLOW : Decision.TOWN;
        }
        if (use == Use.CONTAINER) {
            // The tenant's chests are theirs; the landlord does not open them.
            return Decision.DENY;
        }
        return Decision.TOWN;
    }

    /**
     * A use inside one of the town's own shop buildings (Q5): doors and Shop Spots open to everyone while the town's
     * stalls are open (daylight, the band every town stall keeps). Everything else is the town's answer.
     */
    @Nonnull
    public static Decision inTownShop(@Nullable String blockId, @Nonnull Use use, boolean open) {
        if (!open) {
            return Decision.TOWN;
        }
        return TenancyConstants.isFixture(blockId) || use == Use.DOOR ? Decision.ALLOW : Decision.TOWN;
    }

    /** True when the landlord side may act on the sign page: list it, give notice. Never the tenant themself. */
    public static boolean mayManage(@Nonnull Role role) {
        return role == Role.LANDLORD;
    }

    /** True when the player may list goods on a display of this shop: the tenant only, member or not. */
    public static boolean mayList(@Nullable ShopLease lease, @Nonnull UUID player) {
        return lease != null && lease.hasTenant() && !lease.isEnding() && lease.isTenant(player);
    }
}
