package com.hexvane.aetherhaven.shopdisplay;

import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Who may place and break shop displays, and where they become working displays. Pure: the world facts are gathered by
 * {@link ShopDisplays} and the rules proven by unit tests.
 */
public final class ShopDisplayAccess {
    /** The kind of shop a block stands in. */
    public enum ShopKind {
        /** Not inside a shop plot: a display placed here is plain furniture. */
        NONE,
        /** A shop for rent (its building has a complete {@code tenancy} block). */
        RENTED,
        /** The town's player shop ({@code plot_player_shop} or a building that counts as it). */
        PLAYER_SHOP
    }

    /** What happens to a display placed by hand. */
    public enum Verdict {
        /** It becomes a working display of the shop, with its own record. */
        RECORD,
        /** It places as plain furniture, and the player is told it only sells inside a shop. */
        FURNITURE,
        /** It places as plain furniture without a word (building a shop in the Plot Creator). */
        SILENT,
        /** Refused: this player may not set up displays here. */
        REFUSE_WHO,
        /** Refused: the shop has no tenant yet. */
        REFUSE_NOT_LET,
        /** Refused: the shop already has as many displays as it takes. */
        REFUSE_CAP
    }

    /**
     * The facts about one placing or breaking player.
     *
     * @param tenant the rented shop's tenant, or null when it is not let
     * @param mayManagePlayerShop the town owner, or a member with the shop permission
     */
    public record Who(@Nullable UUID player, boolean creative, boolean plotCreatorBounds, @Nullable UUID tenant,
                      boolean leaseEnding, boolean mayManagePlayerShop) {
        boolean isTenant() {
            return player != null && tenant != null && !leaseEnding && player.equals(tenant);
        }
    }

    private ShopDisplayAccess() {}

    /** May this player set up displays in this kind of shop at all (before the cap)? */
    public static boolean mayArrange(@Nonnull ShopKind kind, @Nonnull Who who) {
        return switch (kind) {
            case NONE -> false;
            case RENTED -> who.creative() || who.isTenant();
            case PLAYER_SHOP -> who.creative() || who.mayManagePlayerShop();
        };
    }

    /** What placing a display does. */
    @Nonnull
    public static Verdict place(@Nonnull ShopKind kind, @Nonnull Who who, int displaysNow, int cap) {
        if (who.plotCreatorBounds()) {
            return Verdict.SILENT;
        }
        if (kind == ShopKind.NONE) {
            return Verdict.FURNITURE;
        }
        if (kind == ShopKind.RENTED && !who.creative() && (who.tenant() == null || who.leaseEnding())) {
            return Verdict.REFUSE_NOT_LET;
        }
        if (!mayArrange(kind, who)) {
            return Verdict.REFUSE_WHO;
        }
        return displaysNow >= cap ? Verdict.REFUSE_CAP : Verdict.RECORD;
    }

    /**
     * May this player break a working display? In a rented shop the tenant may move only displays they placed: the
     * displays a building came with stay with the building.
     */
    public static boolean mayBreak(@Nonnull ShopKind kind, @Nonnull Who who, @Nullable UUID placedBy) {
        if (who.creative() || who.plotCreatorBounds()) {
            return true;
        }
        return switch (kind) {
            case NONE -> false;
            case RENTED -> who.isTenant() && who.player().equals(placedBy);
            case PLAYER_SHOP -> who.mayManagePlayerShop();
        };
    }
}
