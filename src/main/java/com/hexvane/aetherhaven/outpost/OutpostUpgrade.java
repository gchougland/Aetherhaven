package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.town.ClaimedTerritoryChunkRecord;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rules of an outpost upgrade that need no world (design 13): which stage comes next, whether the wider ring is
 * free, how wide it is, and the widening itself. {@link OutpostUpgradeService} reads the world and calls in here, so
 * each rule can be tested alone.
 *
 * <p>The ring widens only when the stage is built ({@link #widen}), never when it is paid for. A widening that another
 * town's land or outpost would block is refused before anything is taken, naming that town.
 */
public final class OutpostUpgrade {
    private OutpostUpgrade() {}

    /** Why an upgrade cannot start. Each has one plain message in {@code aetherhaven_outposts.lang} under {@code upgrade.refuse.}. */
    public enum Refusal {
        FEATURE_OFF,
        /** Nothing else until it is repaired (design 10.0). */
        NOT_REPAIRED,
        /** It is a Stronghold already. */
        LAST_STAGE,
        /** An upgrade is already under way. */
        BUSY,
        /** The next stage's building is not on this server. */
        NO_PLANS,
        NO_PERMISSION,
        /** The wider ring would cover a town's land. */
        BLOCKED_TOWN,
        /** The wider ring would cover another outpost's ring. */
        BLOCKED_OUTPOST,
        NOT_ENOUGH_GOLD,
        /** The fort's ground is not loaded, so the work cannot be laid out. */
        NOT_LOADED
    }

    /** The answer: a refusal (and the town in the way), or the stage to build and the ring it will take. */
    public record Decision(@Nullable Refusal refusal, @Nullable TownRecord other, @Nullable OutpostPlan.Stage next, int newRadius) {
        public boolean ok() {
            return refusal == null;
        }
    }

    /** The outpost record's stage name for a plan stage id: upper case ("hold" is HOLD). */
    @Nonnull
    public static String stageName(@Nonnull String stageId) {
        return stageId.trim().toUpperCase(Locale.ROOT);
    }

    /** The plan stage the outpost stands at (CAMP is the first stage), or -1 before it is repaired. */
    public static int stageIndex(@Nonnull OutpostPlan plan, @Nonnull String outpostStage) {
        if (OutpostRecord.STAGE_RUIN.equals(outpostStage)) {
            return -1;
        }
        for (int i = 0; i < plan.stages().size(); i++) {
            if (stageName(plan.stages().get(i).id()).equals(outpostStage)) {
                return i;
            }
        }
        // An older record that says CAMP for a plan whose first stage has another name.
        return OutpostRecord.STAGE_CAMP.equals(outpostStage) ? 0 : -1;
    }

    /** The stage after the outpost's, or null at the last stage or before repair. */
    @Nullable
    public static OutpostPlan.Stage nextStage(@Nonnull OutpostPlan plan, @Nonnull String outpostStage) {
        int at = stageIndex(plan, outpostStage);
        return at < 0 || at + 1 >= plan.stages().size() ? null : plan.stages().get(at + 1);
    }

    /** The stage the outpost stands at, or null before repair. */
    @Nullable
    public static OutpostPlan.Stage currentStage(@Nonnull OutpostPlan plan, @Nonnull String outpostStage) {
        int at = stageIndex(plan, outpostStage);
        return at < 0 ? null : plan.stages().get(at);
    }

    /**
     * The ring for a stage: the stage's radius, or wider when the stage's building reaches further from the ring's
     * centre (its farthest footprint corner plus {@link OutpostTerritory#FOOTPRINT_MARGIN}), so the ring always covers
     * what the crew builds. Never narrower than the ring the outpost has now.
     */
    public static int ringRadius(int stageRadius, int currentRadius, int centreX, int centreZ, @Nullable PlotFootprintRecord building) {
        int r = Math.max(stageRadius, currentRadius);
        if (building != null) {
            long far = 0;
            for (int x : new int[] {building.getMinX(), building.getMaxX()}) {
                for (int z : new int[] {building.getMinZ(), building.getMaxZ()}) {
                    long dx = (long) x - centreX;
                    long dz = (long) z - centreZ;
                    far = Math.max(far, dx * dx + dz * dz);
                }
            }
            r = Math.max(r, (int) Math.ceil(Math.sqrt(far)) + OutpostTerritory.FOOTPRINT_MARGIN);
        }
        return r;
    }

    /** What stands in the way of a ring: the town, and whether it is that town's land or one of its outposts. */
    public record Block(@Nonnull TownRecord town, boolean outpost) {}

    /**
     * The first town whose land (claimed chunks) or other outpost (the ring it holds, a running upgrade's included) a
     * ring of {@code newRadius} around this outpost would touch, or null when the wider ring is free. The outpost's own
     * town's land does not count (claimed chunks win over a ring where both answer, design 9.4); its other outposts do.
     */
    @Nullable
    public static Block blocker(
        @Nonnull List<TownRecord> townsInWorld, @Nonnull TownRecord own, @Nonnull OutpostRecord outpost, int newRadius
    ) {
        for (TownRecord other : townsInWorld) {
            if (other == own || own.getTownId().equals(other.getTownId())) {
                continue;
            }
            other.migrateTerritoryClaimsIfNeeded();
            for (ClaimedTerritoryChunkRecord c : other.getClaimedTerritoryChunks()) {
                if (OutpostTerritory.ringTouchesChunk(outpost.centreX(), outpost.centreZ(), newRadius, c.getChunkX(), c.getChunkZ())) {
                    return new Block(other, false);
                }
            }
        }
        for (TownRecord other : townsInWorld) {
            List<OutpostRecord> outposts = other.peekOutposts();
            if (outposts == null) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                if (o == outpost || o.id().equalsIgnoreCase(outpost.id())) {
                    continue;
                }
                if (OutpostTerritory.ringsOverlap(outpost.centreX(), outpost.centreZ(), newRadius, o.centreX(), o.centreZ(), o.reservedRadius())) {
                    return new Block(other, true);
                }
            }
        }
        return null;
    }

    /**
     * Everything the decision to start needs.
     *
     * @param busy an upgrade is already under way
     * @param planFound the next stage names a construction whose prefab is on this server
     * @param building the next stage's building footprint at the fort's anchor and turn, or null when unknown
     * @param gold the coins the player could pay (bag, and the treasury when allowed)
     */
    public record Request(
        boolean featureOn, @Nonnull OutpostPlan plan, @Nonnull OutpostRecord outpost, @Nonnull TownRecord town,
        @Nonnull UUID player, boolean busy, boolean planFound, boolean loaded, @Nullable PlotFootprintRecord building,
        long gold, @Nonnull List<TownRecord> townsInWorld
    ) {}

    /**
     * Whether the upgrade may start. Checks run in order and nothing is taken by the decision: the caller takes the gold
     * only after an ok answer, and creates the plot only after the gold is taken.
     */
    @Nonnull
    public static Decision decide(@Nonnull Request r) {
        OutpostRecord o = r.outpost();
        if (!r.featureOn()) {
            return new Decision(Refusal.FEATURE_OFF, null, null, o.radius());
        }
        if (!o.isRepaired()) {
            return new Decision(Refusal.NOT_REPAIRED, null, null, o.radius());
        }
        OutpostPlan.Stage next = nextStage(r.plan(), o.stage());
        if (next == null) {
            return new Decision(Refusal.LAST_STAGE, null, null, o.radius());
        }
        if (r.busy()) {
            return new Decision(Refusal.BUSY, null, next, o.radius());
        }
        if (!r.town().isOwner(r.player()) && !(r.town().hasMemberOrOwner(r.player()) && r.town().playerCanPlacePlots(r.player()))) {
            return new Decision(Refusal.NO_PERMISSION, null, next, o.radius());
        }
        if (!r.planFound() || next.constructionId() == null) {
            return new Decision(Refusal.NO_PLANS, null, next, o.radius());
        }
        if (!r.loaded()) {
            return new Decision(Refusal.NOT_LOADED, null, next, o.radius());
        }
        int radius = ringRadius(next.radius(), o.radius(), o.centreX(), o.centreZ(), r.building());
        Block block = blocker(r.townsInWorld(), r.town(), o, radius);
        if (block != null) {
            return new Decision(block.outpost() ? Refusal.BLOCKED_OUTPOST : Refusal.BLOCKED_TOWN, block.town(), next, radius);
        }
        if (r.gold() < next.gold()) {
            return new Decision(Refusal.NOT_ENOUGH_GOLD, null, next, radius);
        }
        return new Decision(null, null, next, radius);
    }

    /**
     * The finish (design 13.1: the ring widens when the stage completes): the outpost takes the stage and, when the
     * wider ring is still free, the wider ring. Returns the town in the way when it is not; the stage is still taken
     * and the wider ring waits as the outpost's pending radius.
     */
    @Nullable
    public static Block finish(
        @Nonnull OutpostRecord outpost, @Nonnull String stageId, int newRadius, @Nonnull List<TownRecord> townsInWorld,
        @Nonnull TownRecord own
    ) {
        outpost.setStage(stageName(stageId));
        return widen(outpost, newRadius, townsInWorld, own);
    }

    /** Widens the ring when it is free; otherwise holds the wider ring as pending and names the town in the way. */
    @Nullable
    public static Block widen(
        @Nonnull OutpostRecord outpost, int newRadius, @Nonnull List<TownRecord> townsInWorld, @Nonnull TownRecord own
    ) {
        if (newRadius <= outpost.radius()) {
            outpost.setPendingRadius(null);
            return null;
        }
        Block block = blocker(townsInWorld, own, outpost, newRadius);
        if (block != null) {
            outpost.setPendingRadius(newRadius);
            return block;
        }
        outpost.setRadius(newRadius);
        outpost.setPendingRadius(null);
        return null;
    }

    /** Whether a plot kind ("house") may be placed in this outpost's ring at its stage (the stage's {@code plotKinds}). */
    public static boolean allowsPlotKind(@Nullable OutpostPlan plan, @Nonnull OutpostRecord outpost, @Nonnull String kind) {
        if (plan == null || !outpost.isRepaired()) {
            return false;
        }
        OutpostPlan.Stage stage = currentStage(plan, outpost.stage());
        if (stage == null) {
            return false;
        }
        for (String k : stage.plotKinds()) {
            if (k.equalsIgnoreCase(kind)) {
                return true;
            }
        }
        return false;
    }

    /** The plot kinds built so far. Storage, production and guard posts are designed, not built (design 21). */
    public static final List<String> BUILT_PLOT_KINDS = List.of("house");

    /** The tag a construction carries to be placed in an outpost ring as a house. */
    public static final String OUTPOST_HOUSE_TAG = "outpost_house";
}
