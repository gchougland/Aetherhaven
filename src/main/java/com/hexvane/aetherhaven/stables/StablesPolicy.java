package com.hexvane.aetherhaven.stables;

import javax.annotation.Nonnull;

/** The rules of the horse sale, free of the engine so they can be tested without a server. */
public final class StablesPolicy {
    /** The building a town needs before the Stablemaster sells. */
    public static final String CONSTRUCTION_ID = "plot_stables";
    /** The vanilla role sold: a tamed, mountable horse. It has no owner in the game's rules; anyone may ride it. */
    public static final String HORSE_ROLE = "Tamed_Horse";
    /** The offer id sent with {@code CuriosityEvents.HORSE_BOUGHT}. */
    public static final String OFFER_ID = "town_horse";
    /** Gold coins for one horse. A multiple of five. */
    public static final long PRICE_GOLD = 60L;
    /** Horses one player may buy in one town. */
    public static final int MAX_HORSES_PER_PLAYER = 2;
    /**
     * Where the horse appears, in the Stables prefab's own coordinates: a paddock cell with a clear three by three
     * around it. When that space is not clear in the world (a community Stables on another prefab, or something built
     * there), the horse is handed over beside the Stablemaster instead.
     */
    public static final int PADDOCK_LOCAL_X = 2;
    public static final int PADDOCK_LOCAL_Y = 0;
    public static final int PADDOCK_LOCAL_Z = 3;

    public enum Refusal { NONE, NO_STABLES, LIMIT_REACHED, PADDOCK_NOT_LOADED, NOT_ENOUGH_GOLD }

    private StablesPolicy() {}

    /** The first reason a sale cannot go ahead, in the order the player should hear about them. */
    @Nonnull
    public static Refusal check(boolean hasStables, int alreadyBought, boolean paddockLoaded, boolean canAfford) {
        if (!hasStables) {
            return Refusal.NO_STABLES;
        }
        if (alreadyBought >= MAX_HORSES_PER_PLAYER) {
            return Refusal.LIMIT_REACHED;
        }
        if (!paddockLoaded) {
            return Refusal.PADDOCK_NOT_LOADED;
        }
        return canAfford ? Refusal.NONE : Refusal.NOT_ENOUGH_GOLD;
    }

    /** The chat line for a refusal, as a full lang key. */
    @Nonnull
    public static String messageKey(@Nonnull Refusal refusal) {
        return switch (refusal) {
            case NONE -> "aetherhaven_stables.buy.done";
            case NO_STABLES -> "aetherhaven_stables.buy.noStables";
            case LIMIT_REACHED -> "aetherhaven_stables.buy.limit";
            case PADDOCK_NOT_LOADED -> "aetherhaven_stables.buy.notLoaded";
            case NOT_ENOUGH_GOLD -> "aetherhaven_stables.buy.noGold";
        };
    }
}
