package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.production.ProductionResourceZoneAffinity;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rules of outpost production that need no world (design 12.3, 12.4): how many goods residents make in a span of
 * game time, the cap of the stockpile, the zone factor, the dawn carry and how full the crib looks. The service reads
 * the world and calls in here, so each rule can be tested alone.
 *
 * <p>Production is counted on the world's game clock. Each count takes the work hours (7:00 to 19:00) between the
 * outpost's saved cursor and now, whether or not the outpost is loaded, so a fort nobody is watching makes exactly
 * what a watched one does; and only while a member of the town is online in that world, so absence never builds.
 */
public final class OutpostProduction {
    public static final long DAY = 86_400L;
    public static final int WORK_START_HOUR = 7;
    public static final int WORK_END_HOUR = 19;
    /** Goods are carried home once a day, at this game hour. */
    public static final int DAWN_HOUR = 6;
    /** One count never takes more than this much game time: a clock set far ahead earns three days, not a year. */
    public static final long MAX_SPAN = 3 * DAY;
    /** Skill adds this share of the base rate per level (design 12.3: base times 1 + 0.1 x skill). */
    public static final double SKILL_STEP = 0.1;

    private OutpostProduction() {}

    /** One line of a specialty's table: an item and its share of what is made. */
    public record Line(@Nonnull String item, double share) {}

    /**
     * A specialty as data.
     *
     * @param skill the townsfolk skill that speeds it (by its id, for example {@code mining})
     * @param charter the town charter specialization that doubles it, by id, or null
     * @param look the fill look of the stockpile ({@code Ore}, {@code Logs}, {@code Sacks})
     * @param icon an item id to picture it on pages
     * @param perResidentPerHour goods one untrained resident makes in one work hour
     * @param tables item lines by zone; key 0 is the table for any zone without its own
     */
    public record Specialty(
        @Nonnull String id, @Nonnull String skill, @Nullable String charter, @Nonnull String look, @Nonnull String icon,
        double perResidentPerHour, @Nonnull Map<Integer, List<Line>> tables
    ) {
        public Specialty {
            tables = Map.copyOf(tables);
        }

        /** The table for an adventure zone, or the default one. */
        @Nonnull
        public List<Line> table(@Nullable Integer zone) {
            List<Line> own = zone == null ? null : tables.get(zone);
            List<Line> any = tables.get(0);
            return own != null ? own : any != null ? any : List.of();
        }
    }

    public static double workerRate(Specialty specialty, int skill, String characterId) {
        double rate = residentRate(specialty.perResidentPerHour(), skill);
        if (!com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity.isKweebec(characterId)) return rate;
        return switch (specialty.id()) {
            case "farming" -> rate * 1.1;
            case "mining" -> rate;
            default -> 0;
        };
    }

    /** One resident: who, and their level in the specialty's skill (0 to 10). */
    public record Resident(@Nonnull String npcKey, int skill) {}

    /** Work hours, in game seconds, from game time {@code from} to {@code to}. Never more than {@link #MAX_SPAN} back. */
    public static long workSeconds(long from, long to) {
        if (to <= from) {
            return 0L;
        }
        long start = Math.max(from, to - MAX_SPAN);
        return workBefore(to) - workBefore(start);
    }

    /** Work seconds from game time zero to {@code t}. */
    private static long workBefore(long t) {
        long day = Math.floorDiv(t, DAY);
        long sod = Math.floorMod(t, DAY);
        long perDay = (long) (WORK_END_HOUR - WORK_START_HOUR) * 3600L;
        long today = Math.clamp(sod - WORK_START_HOUR * 3600L, 0L, perDay);
        return day * perDay + today;
    }

    /** Which day it is counted from dawn: it goes up by one at {@link #DAWN_HOUR} every game day. */
    public static long dawnDay(long gameSeconds) {
        return Math.floorDiv(gameSeconds - DAWN_HOUR * 3600L, DAY);
    }

    /**
     * Whether a dawn has come since the last one handled. The first look at an outpost only notes the day.
     *
     * @return true when goods should be carried home now
     */
    public static boolean dawnCame(@Nonnull OutpostRecord.Production p, long nowGameSeconds) {
        long today = dawnDay(nowGameSeconds);
        if (p.dawnDay == null) {
            p.dawnDay = today;
            return false;
        }
        if (today > p.dawnDay) {
            p.dawnDay = today;
            return true;
        }
        return false;
    }

    /** Goods per work hour for one resident at this skill. */
    public static double residentRate(double base, int skill) {
        return Math.max(0.0, base) * (1.0 + SKILL_STEP * Math.clamp(skill, 0, 10));
    }

    /**
     * The zone factor for an item at an outpost: the inverse of the workplaces' own time multiplier, so a resource
     * outside its home zone comes slower by the same measure. With no zone known (no zone world generator) it is 1.
     */
    public static double zoneFactor(@Nonnull String item, @Nullable Integer zone, double mismatchTimeMultiplier) {
        if (zone == null) {
            return 1.0;
        }
        double t = ProductionResourceZoneAffinity.timeMultiplier(
            ProductionResourceZoneAffinity.preferredZone(item), zone, mismatchTimeMultiplier);
        return t <= 0.0 ? 1.0 : 1.0 / t;
    }

    /** Stockpile room in stacks: {@code stacksPerResident} for each resident (design 12.4: four). */
    public static int capacity(int residents, int stacksPerResident) {
        return Math.max(0, residents) * Math.max(0, stacksPerResident);
    }

    /** Stacks the goods take up. */
    public static int stacksUsed(@Nullable Map<String, Integer> stock, @Nonnull ToIntFunction<String> maxStack) {
        int used = 0;
        if (stock != null) {
            for (Map.Entry<String, Integer> e : stock.entrySet()) {
                int n = Math.max(0, e.getValue());
                int per = Math.max(1, maxStack.applyAsInt(e.getKey()));
                used += (n + per - 1) / per;
            }
        }
        return used;
    }

    /** Whether one more of {@code item} still fits. */
    public static boolean fits(
        @Nonnull Map<String, Integer> stock, @Nonnull String item, int capacity, @Nonnull ToIntFunction<String> maxStack
    ) {
        int have = Math.max(0, stock.getOrDefault(item, 0));
        int per = Math.max(1, maxStack.applyAsInt(item));
        boolean newStack = have % per == 0;
        return !newStack || stacksUsed(stock, maxStack) + 1 <= capacity;
    }

    /** What one count did. */
    public record Step(int made, long workSeconds, boolean full) {}

    /** Everything a count needs to know about the outpost's world, as plain values. */
    public record Conditions(
        boolean memberOnline, @Nullable Integer zone, double mismatchTimeMultiplier, double charterMultiplier,
        int stacksPerResident, @Nonnull ToIntFunction<String> maxStack
    ) {}

    /**
     * Counts production from the saved cursor up to {@code now} and moves the cursor to {@code now}, whatever
     * happens: nothing is owed for time with no member online, a full stockpile, no residents or no specialty.
     */
    @Nonnull
    public static Step advance(
        @Nonnull OutpostRecord.Production p, @Nullable Specialty specialty, @Nonnull List<Resident> residents,
        long now, @Nonnull Conditions c
    ) {
        long from = p.cursor == null ? now : p.cursor;
        p.cursor = Math.max(from, now);
        if (p.idleUntil != null) {
            if (now <= p.idleUntil) {
                return new Step(0, 0L, false);
            }
            from = Math.max(from, p.idleUntil);
            p.idleUntil = null;
        }
        long seconds = workSeconds(from, now);
        if (specialty == null || residents.isEmpty() || !c.memberOnline() || seconds <= 0L) {
            return new Step(0, seconds, isFull(p, specialty, residents.size(), c));
        }
        return earn(p, specialty, residents, seconds, c);
    }

    /** Adds what residents make in {@code workSeconds} of work, up to the stockpile's cap. */
    @Nonnull
    public static Step earn(
        @Nonnull OutpostRecord.Production p, @Nonnull Specialty specialty, @Nonnull List<Resident> residents,
        long workSeconds, @Nonnull Conditions c
    ) {
        int capacity = capacity(residents.size(), c.stacksPerResident());
        if (isFull(p, specialty, residents.size(), c)) {
            return new Step(0, workSeconds, true);
        }
        double perHour = 0.0;
        for (Resident r : residents) {
            perHour += workerRate(specialty, r.skill(), com.hexvane.aetherhaven.posting.Postings.idOf(r.npcKey()));
        }
        perHour *= Math.max(0.0, c.charterMultiplier());
        double hours = workSeconds / 3600.0;
        List<Line> table = specialty.table(c.zone());
        Map<String, Integer> stock = p.stock();
        Map<String, Double> part = p.part();
        int made = 0;
        boolean full = false;
        for (Line line : table) {
            double add = perHour * hours * Math.max(0.0, line.share())
                * zoneFactor(line.item(), c.zone(), c.mismatchTimeMultiplier());
            double have = part.getOrDefault(line.item(), 0.0) + add;
            while (have >= 1.0 - 1e-9) {
                if (!fits(stock, line.item(), capacity, c.maxStack())) {
                    // Full: production pauses. Nothing beyond the cap is banked.
                    full = true;
                    have = Math.min(have, 0.999);
                    break;
                }
                stock.merge(line.item(), 1, Integer::sum);
                have -= 1.0;
                made++;
            }
            part.put(line.item(), Math.max(0.0, have));
        }
        return new Step(made, workSeconds, full || isFull(p, specialty, residents.size(), c));
    }

    /** True when not one more good of any line of the table fits. */
    public static boolean isFull(
        @Nonnull OutpostRecord.Production p, @Nullable Specialty specialty, int residents, @Nonnull Conditions c
    ) {
        if (specialty == null || residents <= 0) {
            return false;
        }
        int capacity = capacity(residents, c.stacksPerResident());
        for (Line line : specialty.table(c.zone())) {
            if (fits(p.stock(), line.item(), capacity, c.maxStack())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Chooses a specialty. The first choice starts at once; changing to another later costs a day of output (design
     * 12.3), and goods already made stay in the stockpile.
     *
     * @return true when the specialty changed
     */
    public static boolean choose(@Nonnull OutpostRecord.Production p, @Nonnull String specialty, long now) {
        if (specialty.equalsIgnoreCase(p.specialty == null ? "" : p.specialty)) {
            return false;
        }
        if (p.specialty != null) {
            p.idleUntil = now + DAY;
        }
        p.specialty = specialty;
        p.part = null;
        if (p.cursor == null) {
            p.cursor = now;
        }
        return true;
    }

    /** How full the crib looks. */
    public enum Fill {
        EMPTY,
        LOW,
        HALF,
        FULL
    }

    /**
     * How much of the stockpile's room the goods fill, in stacks: each good counts as one part of its own stack, so
     * three ores of three kinds fill three hundredths of a stack each, not three whole stacks.
     */
    public static double stacksFilled(@Nullable Map<String, Integer> stock, @Nonnull ToIntFunction<String> maxStack) {
        double filled = 0.0;
        if (stock != null) {
            for (Map.Entry<String, Integer> e : stock.entrySet()) {
                filled += Math.max(0, e.getValue()) / (double) Math.max(1, maxStack.applyAsInt(e.getKey()));
            }
        }
        return filled;
    }

    /**
     * The look for goods filling this many stacks of room out of this capacity: a third or less is low, two thirds
     * or less half, then full.
     */
    @Nonnull
    public static Fill fill(double stacksFilled, int capacity) {
        if (stacksFilled <= 0.0) {
            return Fill.EMPTY;
        }
        if (capacity <= 0) {
            return Fill.FULL;
        }
        double share = stacksFilled / capacity;
        return share <= 1.0 / 3.0 ? Fill.LOW : share <= 2.0 / 3.0 ? Fill.HALF : Fill.FULL;
    }

    /**
     * The crib's block state for a look and a fill ({@code Ore_Half}), or null for the empty crib. Goods of a
     * specialty no longer chosen keep the look of what they are.
     */
    @Nullable
    public static String stateFor(@Nullable String look, @Nonnull Fill fill) {
        if (fill == Fill.EMPTY || look == null || look.isBlank()) {
            return null;
        }
        String level = switch (fill) {
            case LOW -> "Low";
            case HALF -> "Half";
            default -> "Full";
        };
        return look + "_" + level;
    }
}
