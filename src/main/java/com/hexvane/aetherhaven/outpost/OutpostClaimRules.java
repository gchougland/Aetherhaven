package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.town.ClaimedTerritoryChunkRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Whether a town may claim a landmark (design 8.2 and 8.3), as one pure decision over plain inputs. The caller makes
 * the decision and the write in one step on the world thread, so of two towns raising at once the second is told the
 * place is already claimed.
 */
public final class OutpostClaimRules {
    /** Blocks kept clear between a new ring and any town's land or another outpost (design 8.2, proposed). */
    public static final int DEFAULT_MARGIN = 16;
    /** Outposts a town may hold: 1 from town level 2, 2 from level 4, 3 from level 6 (design 8.2, proposed). */
    private static final int[] CAP_LEVELS = {2, 4, 6};

    private OutpostClaimRules() {}

    /** Why a claim is refused. Each has one plain message in {@code aetherhaven_outposts.lang} under {@code refuse.}. */
    public enum Refusal {
        /** The Landmarks feature is switched off. */
        FEATURE_OFF,
        /** The landmark's type cannot be claimed, or has no outpost plan. */
        NOT_CLAIMABLE,
        /** Another town (or this one) already holds it. */
        ALREADY_CLAIMED,
        /** Its guardians have not been cleared. */
        NOT_CLEARED,
        /** It lies inside a town's land or another outpost's ring. */
        INSIDE_TOWN,
        /** The player belongs to no town in this world. */
        NO_TOWN,
        /** The player is a member without leave to place plots. */
        NO_PERMISSION,
        /** The town is below the first level that may hold an outpost. */
        LEVEL_TOO_LOW,
        /** The town already holds as many outposts as its level allows. */
        CAP_REACHED,
        /** The ring and its margin would touch a town's land. */
        TOO_CLOSE_TOWN,
        /** The ring and its margin would touch another outpost's widest ring. */
        TOO_CLOSE_OUTPOST,
        /** Part of the ring is not loaded. */
        NOT_LOADED
    }

    /**
     * Everything the decision needs.
     *
     * @param claimable the landmark's type is claimable and has an outpost plan
     * @param claimedBy the town that holds the landmark, or null
     * @param town the town the player would claim for, or null when the player has none in this world
     * @param townLevel that town's level, 1 to 6
     * @param centreX the new ring's centre column
     * @param radius the new ring's radius in blocks
     * @param ringLoaded every chunk the ring touches is in memory
     * @param townsInWorld every town of this world, the player's own included
     * @param margin blocks to keep clear around the ring
     */
    public record Request(
        boolean featureOn,
        @Nonnull LandmarkState state,
        boolean claimable,
        boolean insideTown,
        @Nullable UUID claimedBy,
        @Nullable TownRecord town,
        @Nonnull UUID player,
        int townLevel,
        int centreX,
        int centreZ,
        int radius,
        boolean ringLoaded,
        @Nonnull List<TownRecord> townsInWorld,
        int margin
    ) {}

    /**
     * The answer.
     *
     * @param refusal null when the claim may go ahead
     * @param other the town that is in the way (already claimed, too close), or null
     * @param cap the outposts the town may hold at its level
     */
    public record Decision(@Nullable Refusal refusal, @Nullable TownRecord other, int cap, int level) {
        public boolean ok() {
            return refusal == null;
        }
    }

    /** Outposts a town of this level may hold: 0 below level 2, then 1, 1, 2, 2, 3. */
    public static int capFor(int townLevel) {
        int cap = 0;
        for (int level : CAP_LEVELS) {
            if (townLevel >= level) {
                cap++;
            }
        }
        return cap;
    }

    /** The first town level that may hold an outpost. */
    public static int firstOutpostLevel() {
        return CAP_LEVELS[0];
    }

    @Nonnull
    public static Decision decide(@Nonnull Request r) {
        return decide(r, true);
    }

    @Nonnull
    public static Decision decide(@Nonnull Request r, boolean requiresClearing) {
        int cap = capFor(r.townLevel());
        if (!r.featureOn()) {
            return refuse(Refusal.FEATURE_OFF, null, cap, r);
        }
        if (!r.claimable()) {
            return refuse(Refusal.NOT_CLAIMABLE, null, cap, r);
        }
        if (r.state() == LandmarkState.CLAIMED) {
            return refuse(Refusal.ALREADY_CLAIMED, townById(r.townsInWorld(), r.claimedBy()), cap, r);
        }
        if (requiresClearing && r.state() != LandmarkState.CLEARED && r.state() != LandmarkState.ABANDONED) {
            return refuse(Refusal.NOT_CLEARED, null, cap, r);
        }
        if (r.insideTown()) {
            return refuse(Refusal.INSIDE_TOWN, null, cap, r);
        }
        TownRecord town = r.town();
        if (town == null) {
            return refuse(Refusal.NO_TOWN, null, cap, r);
        }
        if (!town.isOwner(r.player()) && !(town.hasMemberOrOwner(r.player()) && town.playerCanPlacePlots(r.player()))) {
            return refuse(Refusal.NO_PERMISSION, null, cap, r);
        }
        if (cap <= 0) {
            return refuse(Refusal.LEVEL_TOO_LOW, null, cap, r);
        }
        List<OutpostRecord> held = town.peekOutposts();
        if (held != null && held.size() >= cap) {
            return refuse(Refusal.CAP_REACHED, null, cap, r);
        }
        int reach = r.radius() + Math.max(0, r.margin());
        for (TownRecord other : r.townsInWorld()) {
            other.migrateTerritoryClaimsIfNeeded();
            for (ClaimedTerritoryChunkRecord c : other.getClaimedTerritoryChunks()) {
                if (OutpostTerritory.ringTouchesChunk(r.centreX(), r.centreZ(), reach, c.getChunkX(), c.getChunkZ())) {
                    return refuse(Refusal.TOO_CLOSE_TOWN, other, cap, r);
                }
            }
        }
        for (TownRecord other : r.townsInWorld()) {
            List<OutpostRecord> outposts = other.peekOutposts();
            if (outposts == null) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                if (OutpostTerritory.ringsOverlap(r.centreX(), r.centreZ(), reach, o.centreX(), o.centreZ(), o.maxRadius())) {
                    return refuse(Refusal.TOO_CLOSE_OUTPOST, other, cap, r);
                }
            }
        }
        if (!r.ringLoaded()) {
            return refuse(Refusal.NOT_LOADED, null, cap, r);
        }
        return new Decision(null, null, cap, r.townLevel());
    }

    @Nonnull
    private static Decision refuse(@Nonnull Refusal why, @Nullable TownRecord other, int cap, @Nonnull Request r) {
        return new Decision(why, other, cap, r.townLevel());
    }

    @Nullable
    private static TownRecord townById(@Nonnull List<TownRecord> towns, @Nullable UUID id) {
        if (id == null) {
            return null;
        }
        for (TownRecord t : towns) {
            if (id.equals(t.getTownId())) {
                return t;
            }
        }
        return null;
    }
}
