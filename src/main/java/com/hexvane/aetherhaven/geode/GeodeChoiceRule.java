package com.hexvane.aetherhaven.geode;

import com.hexvane.aetherhaven.town.TownRecord;
import javax.annotation.Nullable;

/**
 * How many insides a cracked geode shows the player of a town.
 *
 * <p>Today every town gets {@link #SINGLE}: one roll, granted at once. Split-and-choose is a later town reward: finishing
 * the Community Center's Basement will turn this to {@link #SPLIT_AND_CHOOSE} for that town, so a cracked geode shows
 * three pockets (three independent rolls of the same loot table) and the player keeps one. Keep this the only place
 * that decides it, so the reward needs one change here and nothing in the page.
 */
public final class GeodeChoiceRule {
    public static final int SINGLE = 1;
    public static final int SPLIT_AND_CHOOSE = 3;

    private GeodeChoiceRule() {}

    /** @return {@link #SINGLE} for every town (and for players without one) until the Basement reward exists */
    public static int choices(@Nullable TownRecord town) {
        return SINGLE;
    }
}
