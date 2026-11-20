package com.hexvane.aetherhaven.lots;

import com.hexvane.aetherhaven.town.TownRecord;
import java.util.UUID;
import javax.annotation.Nullable;

/**
 * The one decision about what a lot adds to town protection. It can only ever turn a refusal into a permission for
 * the lot's own holder inside the lot's own box; every other answer is the town's answer, unchanged.
 */
public final class LotAccessPolicy {
    private LotAccessPolicy() {}

    /**
     * @param townAllows what the town's own rules already decided for this player and block
     * @param lots the town's lots, or null when it has none
     * @param player who is editing or using the block
     * @param insidePlot true when the block stands inside a building plot; a lot never opens those
     * @return whether the edit or use may go ahead
     */
    public static boolean mayEdit(
        boolean townAllows, @Nullable TownLots lots, @Nullable UUID player, int x, int y, int z, boolean insidePlot
    ) {
        if (townAllows) {
            return true;
        }
        return !insidePlot && holdsLotAt(lots, player, x, y, z);
    }

    /**
     * Who may set a lot up, change it, remove it, evict its holder or break its sign: the town's owner, or a member
     * of the town who may manage its constructions. Being a member is asked first and separately, because the town
     * answers "may manage constructions" with yes for a player it has never heard of.
     */
    public static boolean mayManage(boolean owner, boolean member, boolean managesConstructions) {
        return owner || (member && managesConstructions);
    }

    /** {@link #mayManage(boolean, boolean, boolean)} asked of a real town. Nobody manages a missing town. */
    public static boolean mayManage(@Nullable TownRecord town, @Nullable UUID player) {
        if (town == null || player == null) {
            return false;
        }
        return mayManage(
            town.isOwner(player), town.hasMemberOrOwner(player), town.playerCanManageConstructions(player));
    }

    /** True when the player holds a lot whose box contains this block. */
    public static boolean holdsLotAt(@Nullable TownLots lots, @Nullable UUID player, int x, int y, int z) {
        if (lots == null || player == null) {
            return false;
        }
        for (Lot lot : lots.all()) {
            UUID holder = lot.getHolder();
            if (holder != null && holder.equals(player) && LotRules.sizeIsValid(lot) && lot.box().contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }
}
