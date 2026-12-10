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

    public enum Refusal { NONE, NO_STABLES, HERD_FULL, PADDOCK_NOT_LOADED, NOT_ENOUGH_GOLD }

    /** How many stable names there are (aetherhaven_stables.name.0 ...). */
    public static final int NAME_COUNT = 24;

    private StablesPolicy() {}

    /** The first reason a sale cannot go ahead, in the order the player should hear about them. */
    @Nonnull
    public static Refusal check(boolean hasStables, boolean herdFull, boolean paddockLoaded, boolean canAfford) {
        if (!hasStables) {
            return Refusal.NO_STABLES;
        }
        if (herdFull) {
            return Refusal.HERD_FULL;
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
            case HERD_FULL -> "aetherhaven_stables.buy.herdFull";
            case PADDOCK_NOT_LOADED -> "aetherhaven_stables.buy.notLoaded";
            case NOT_ENOUGH_GOLD -> "aetherhaven_stables.buy.noGold";
        };
    }

    /**
     * What Wren pays for a mount sold back: half its price and half of every lesson its levels cost. A lesson paid for
     * and not yet passed is not counted.
     */
    public static long sellPrice(@Nonnull com.hexvane.aetherhaven.stables.mount.MountType type, @Nonnull java.util.Map<String, Integer> levels) {
        long spent = type.priceGold();
        for (com.hexvane.aetherhaven.stables.mount.MountStat stat : com.hexvane.aetherhaven.stables.mount.MountStat.values()) {
            com.hexvane.aetherhaven.stables.mount.MountType.StatTrack track = type.stat(stat);
            Integer level = levels.get(stat.id());
            if (track == null || level == null) {
                continue;
            }
            for (int i = 0; i < Math.min(level, track.maxLevel()); i++) {
                spent += track.trainingGold(i);
            }
        }
        return spent / 2;
    }

    /** A name for a new mount: the first stable name none of the rider's other mounts has, from a random start. */
    public static int pickName(@Nonnull java.util.Collection<Integer> taken, int start) {
        for (int i = 0; i < NAME_COUNT; i++) {
            int candidate = Math.floorMod(start + i, NAME_COUNT);
            if (!taken.contains(candidate)) {
                return candidate;
            }
        }
        return Math.floorMod(start, NAME_COUNT);
    }
}
