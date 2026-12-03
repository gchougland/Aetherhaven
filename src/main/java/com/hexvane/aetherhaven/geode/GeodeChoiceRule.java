package com.hexvane.aetherhaven.geode;

import com.hexvane.aetherhaven.town.TownRecord;
import javax.annotation.Nullable;

/**
 * How many insides a cracked geode shows the player of a town.
 *
 * <p>A town gets {@link #SINGLE} (one roll, granted at once) until it restores the Community Center's Basement; then
 * {@link #SPLIT_AND_CHOOSE}: a cracked geode shows three pockets (three independent rolls of the same loot table) and
 * the player keeps one. Keep this the only place that decides it.
 */
public final class GeodeChoiceRule {
    public static final int SINGLE = 1;
    public static final int SPLIT_AND_CHOOSE = 3;

    private GeodeChoiceRule() {}

    /** @return {@link #SPLIT_AND_CHOOSE} once the town has restored its Community Center Basement, else {@link #SINGLE} */
    public static int choices(@Nullable TownRecord town) {
        if (town == null) return SINGLE;
        var rooms = com.hexvane.aetherhaven.communitycenter.CommunityCenterCatalog.get().rooms();
        return com.hexvane.aetherhaven.communitycenter.CommunityCenterRules.geodeChoiceUnlocked(town.peekProjects(), rooms)
            ? SPLIT_AND_CHOOSE : SINGLE;
    }
}
