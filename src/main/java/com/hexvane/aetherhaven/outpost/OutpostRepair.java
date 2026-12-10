package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.workplace.BuildingOrders;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rules of an outpost repair that need no world (design 10.3 to 10.5): how fast a crew works, when progress
 * accrues, how earned blocks are spent, which cells a repair touches, what is salvaged and what is refunded. The
 * services read the world and call in here, so each rule can be tested alone.
 */
public final class OutpostRepair {
    /** Crew work hours in game time: from 7:00 up to, not including, 19:00. */
    public static final int WORK_START_HOUR = 7;
    public static final int WORK_END_HOUR = 19;
    /** An outpost has no Builder's bench, so every worker counts as working at a tier 1 bench. */
    public static final int BENCH_TIER = 1;
    /** Blocks only change while a player is this near the standard and the footprint is loaded. */
    public static final double VISIBLE_RADIUS = 64.0;
    /** The floating list shows to members this near the standard. */
    public static final double LIST_RADIUS = 16.0;
    /** One accrual step never counts more than this much time, so a stall or a clock jump earns nothing extra. */
    public static final double MAX_STEP_SECONDS = 5.0;

    private OutpostRepair() {}

    /** One crew member: who, their building skill (0 to 10) and their profession kit's work multiplier. */
    public record Worker(@Nonnull String npcKey, int buildingSkill, double kitMultiplier) {}

    /** How many townsfolk may work on an outpost at its stage: 4 at a ruin or camp, 6 at a hold, 8 at a stronghold. */
    public static int crewCap(@Nonnull String stage) {
        return switch (stage.toUpperCase(java.util.Locale.ROOT)) {
            case "HOLD" -> 6;
            case "STRONGHOLD" -> 8;
            default -> 4;
        };
    }

    /** Blocks per second for one worker: the building orders duration at bench tier 1, with the kit as in town. */
    public static double workerRate(int buildingSkill, double kitMultiplier) {
        double kit = Double.isFinite(kitMultiplier) ? Math.clamp(kitMultiplier, 0.1, 5.0) : 1.0;
        return kit / BuildingOrders.duration(buildingSkill, BENCH_TIER);
    }

    /**
     * Blocks per second for a crew: the sum of each worker's own rate. Skills are never added together first,
     * because one worker's duration stops improving at skill 10.
     */
    public static double crewRate(@Nonnull Collection<Worker> crew) {
        double rate = 0.0;
        for (Worker w : crew) {
            rate += workerRate(w.buildingSkill(), w.kitMultiplier());
        }
        return rate;
    }

    public static boolean isWorkHour(int gameHour) {
        return gameHour >= WORK_START_HOUR && gameHour < WORK_END_HOUR;
    }

    /**
     * One accrual step. Progress is earned only in work hours, only while a member of the town is online in the
     * outpost's world, and never beyond the work there is. Whether the outpost is loaded plays no part, so a crew
     * nobody is watching earns exactly what a watched crew does.
     *
     * @param earned blocks earned before this step
     * @param crewRate blocks per second, from {@link #crewRate}
     * @param seconds time since the last step
     * @param workTotal the most that can ever be earned
     * @return blocks earned after this step
     */
    public static double accrue(
        double earned, double crewRate, double seconds, int gameHour, boolean memberOnline, int workTotal
    ) {
        if (!memberOnline || !isWorkHour(gameHour) || !(crewRate > 0.0) || !(seconds > 0.0)) {
            return earned;
        }
        double step = Math.min(seconds, MAX_STEP_SECONDS) * crewRate;
        return Math.min(Math.max(workTotal, 0), earned + step);
    }

    /** Whole earned blocks not yet put into the world. */
    public static int owed(double earned, int spent) {
        return Math.max(0, (int) Math.floor(earned + 1e-9) - spent);
    }

    /** Work seconds until the crew has earned everything, or -1 with no crew. */
    public static double secondsToFinish(int workTotal, double earned, double crewRate) {
        if (!(crewRate > 0.0)) {
            return -1.0;
        }
        return Math.max(0.0, workTotal - earned) / crewRate;
    }

    /** What one step of a pass did. */
    public enum Step {
        /** A block was cleared or placed: one earned block is spent. */
        WORKED,
        /** The cell already held what the repair wants: nothing changed and nothing is spent. */
        FREE,
        /** Nothing more can be done now (nothing left, a chunk not loaded, somebody standing in the way). */
        STOP
    }

    /** The next cell of a repair in the order the crew works: clearing first, then bottom up. */
    @FunctionalInterface
    public interface Stepper {
        @Nonnull
        Step next();
    }

    /**
     * Spends up to {@code owed} earned blocks: the catch up pass when a footprint loads, and every later visible
     * step. Cells that need nothing are passed over without cost, so exactly the earned blocks are changed.
     *
     * @return blocks spent
     */
    public static int runPass(int owed, @Nonnull Stepper stepper, int maxFreeSteps) {
        int spent = 0;
        int free = 0;
        while (spent < owed) {
            Step step = stepper.next();
            if (step == Step.STOP) {
                break;
            }
            if (step == Step.WORKED) {
                spent++;
            } else if (++free > maxFreeSteps) {
                break;
            }
        }
        return spent;
    }

    /** What the repair does with one cell of the repaired prefab. */
    public enum CellAction {
        /** The world already holds what the prefab wants, or nothing can be told: leave it. */
        LEAVE,
        /** The prefab wants air here and something stands in the way. */
        CLEAR,
        /** The prefab wants a block here and the world holds something else, or nothing. */
        PLACE
    }

    /**
     * Diff aware clearing (design 10.4): a cell is touched only when the world's block differs from the repaired
     * prefab's block. A ruin's standing wall that the repaired prefab keeps is never broken and rebuilt.
     *
     * @param worldBlock the block id in the world, null or "Empty" for air
     * @param worldSoft true for grass and other soft growth, which counts as air
     * @param targetBlock the block id the prefab wants, null or "Empty" for air
     * @param protectedCell true for the standard's cell and the landmark's socket cells, which are never touched
     */
    @Nonnull
    public static CellAction diff(
        @Nullable String worldBlock, int worldRotation, boolean worldSoft,
        @Nullable String targetBlock, int targetRotation, boolean protectedCell
    ) {
        if (protectedCell) {
            return CellAction.LEAVE;
        }
        boolean worldAir = isAir(worldBlock) || worldSoft;
        boolean targetAir = isAir(targetBlock);
        if (targetAir) {
            return worldAir ? CellAction.LEAVE : CellAction.CLEAR;
        }
        if (!isAir(worldBlock) && worldBlock.equals(targetBlock) && worldRotation == targetRotation) {
            return CellAction.LEAVE;
        }
        return CellAction.PLACE;
    }

    /**
     * Whether what stands in a cell a several-cell block of the prefab needs (a bed, a door, a wardrobe) must be cleared
     * first. Those cells are not prefab air and are never written on their own, so anything left in one, a plant
     * included, stops the block being placed at all.
     *
     * @param worldBlock the block standing there, as its base id (a state's own block counts as its base)
     */
    public static boolean blocksFootprint(@Nullable String worldBlock, @Nonnull String prefabBlock) {
        return !isAir(worldBlock) && !worldBlock.equals(prefabBlock);
    }

    public static boolean isAir(@Nullable String blockId) {
        return blockId == null || blockId.isEmpty() || "Empty".equals(blockId);
    }

    /**
     * Whether a block the repair is about to remove goes to the salvage crate. A rebuilt wall replaces hundreds of
     * ragged ruin cells and its footing replaces terrain; none of that was put there by a player. A block a player
     * set cannot be told from the ruin's own when it is of a kind the ruin is made of, so no block of the ruin's own
     * kinds is ever salvaged, nor soil, nor soft growth. Everything else in the way (a chest, planks of another
     * wood, a bench) is kept for its owner.
     *
     * @param ruinTypes every block id the untouched ruin holds, or null when the ruin could not be read: then plain
     *     rock counts as the ruin's own as well
     */
    public static boolean salvages(@Nullable String worldBlock, boolean worldSoft, @Nullable java.util.Set<String> ruinTypes) {
        if (isAir(worldBlock) || worldSoft || worldBlock.startsWith("Soil_")) {
            return false;
        }
        if (ruinTypes == null) {
            return !worldBlock.startsWith("Rock_");
        }
        return !ruinTypes.contains(worldBlock);
    }

    /**
     * What goes back when a standard is lowered or an outpost abandoned: every deposit, less what the crew has
     * already built into the walls (those blocks stay standing in the ruin). Nothing is ever voided.
     */
    @Nonnull
    public static List<MaterialRequirement> refund(
        @Nonnull List<MaterialRequirement> deposited, @Nullable Map<String, Integer> used
    ) {
        Map<String, Integer> left = new LinkedHashMap<>();
        for (MaterialRequirement d : deposited) {
            String item = d.getItemId();
            if (item == null || item.isBlank() || d.getCount() <= 0) {
                continue;
            }
            left.merge(item, d.getCount(), Integer::sum);
        }
        if (used != null) {
            for (Map.Entry<String, Integer> e : used.entrySet()) {
                Integer have = left.get(e.getKey());
                if (have != null) {
                    left.put(e.getKey(), have - Math.max(0, e.getValue()));
                }
            }
        }
        List<MaterialRequirement> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : left.entrySet()) {
            if (e.getValue() > 0) {
                out.add(MaterialRequirement.ofItem(e.getKey(), e.getValue()));
            }
        }
        return out;
    }

    /**
     * The refund when the bill came from the plan and not from the blocks themselves (a plan may ask for logs and
     * cobble where the walls are brick and planks): each deposit goes back less the share of the work already done,
     * rounded in the town's favour for what stays in the walls. The keystone is one piece: it goes back whole until
     * the repair is finished.
     *
     * @param spent blocks the crew has placed or cleared
     * @param workTotal blocks the whole repair takes
     * @param keystone the keystone's item id, or null
     */
    @Nonnull
    public static List<MaterialRequirement> refundByShare(
        @Nonnull List<MaterialRequirement> deposited, int spent, int workTotal, @Nullable String keystone
    ) {
        double done = workTotal <= 0 ? 0.0 : Math.clamp((double) spent / workTotal, 0.0, 1.0);
        List<MaterialRequirement> out = new ArrayList<>();
        for (MaterialRequirement d : deposited) {
            String item = d.getItemId();
            if (item == null || item.isBlank() || d.getCount() <= 0) {
                continue;
            }
            int back = item.equals(keystone) ? d.getCount() : d.getCount() - (int) Math.ceil(d.getCount() * done - 1e-9);
            if (back > 0) {
                out.add(MaterialRequirement.ofItem(item, back));
            }
        }
        return out;
    }

    /**
     * One line of a plan's bill for a ruin that is already part repaired: the share of the work still to do, rounded
     * up, and never more than the plan asks. With nothing known about the whole (0), the line is charged whole.
     */
    public static int shareOfBill(int planCount, int workLeft, int wholeWork) {
        if (wholeWork <= 0 || workLeft >= wholeWork) {
            return planCount;
        }
        if (workLeft <= 0) {
            return 0;
        }
        return Math.min(planCount, (int) Math.ceil((double) planCount * workLeft / wholeWork - 1e-9));
    }

    /** Why a townsfolk cannot be ticked on the crew page, or null when they can. */
    public enum Ineligible {
        NOT_EMPLOYED,
        KWEEBEC,
        GUARD,
        VISITOR,
        POSTED_ELSEWHERE,
        CREW_FULL
    }

    /**
     * Who may be chosen (design 10.3): employed townsfolk of the town who are not guards, not visitors and not
     * posted somewhere else. Somebody already on this crew is always eligible (so they can be unticked).
     */
    @Nullable
    public static Ineligible eligibility(
        boolean employed, boolean guard, boolean member, boolean postedHere, boolean postedElsewhere,
        int crewSize, int crewCap
    ) {
        if (postedHere) {
            return null;
        }
        if (guard) {
            return Ineligible.GUARD;
        }
        if (!member) {
            return Ineligible.VISITOR;
        }
        if (!employed) {
            return Ineligible.NOT_EMPLOYED;
        }
        if (postedElsewhere) {
            return Ineligible.POSTED_ELSEWHERE;
        }
        return crewSize >= crewCap ? Ineligible.CREW_FULL : null;
    }
}
