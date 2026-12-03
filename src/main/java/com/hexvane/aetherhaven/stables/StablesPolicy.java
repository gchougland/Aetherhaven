package com.hexvane.aetherhaven.stables;

import javax.annotation.Nonnull;

/** The rules of the horse sale, free of the engine so they can be tested without a server. */
public final class StablesPolicy {
    /** The building a town needs before the Stablemaster sells. */
    public static final String CONSTRUCTION_ID = "plot_stables";
    /** The mount type sold (Server/Aetherhaven/Mounts/horse.json): its role, price, whistle and training. */
    public static final String MOUNT_TYPE = "horse";
    /** The offer id sent with {@code CuriosityEvents.HORSE_BOUGHT}. */
    public static final String OFFER_ID = "owned_horse";
    /**
     * Where the horse appears, in the Stables prefab's own coordinates: a paddock cell with a clear three by three
     * around it. When that space is not clear in the world (a community Stables on another prefab, or something built
     * there), the horse is handed over beside the Stablemaster instead.
     */
    public static final int PADDOCK_LOCAL_X = 2;
    public static final int PADDOCK_LOCAL_Y = 0;
    public static final int PADDOCK_LOCAL_Z = 3;

    public enum Refusal { NONE, NO_STABLES, ALREADY_OWNED, PADDOCK_NOT_LOADED, NOT_ENOUGH_GOLD }

    private StablesPolicy() {}

    /** The first reason a sale cannot go ahead, in the order the player should hear about them. */
    @Nonnull
    public static Refusal check(boolean hasStables, boolean alreadyOwned, boolean paddockLoaded, boolean canAfford) {
        if (!hasStables) {
            return Refusal.NO_STABLES;
        }
        if (alreadyOwned) {
            return Refusal.ALREADY_OWNED;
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
            case ALREADY_OWNED -> "aetherhaven_stables.buy.owned";
            case PADDOCK_NOT_LOADED -> "aetherhaven_stables.buy.notLoaded";
            case NOT_ENOUGH_GOLD -> "aetherhaven_stables.buy.noGold";
        };
    }
}
