package com.hexvane.aetherhaven.archaeology.excavation.core;

import javax.annotation.Nonnull;

/**
 * How well a find came out of the ground, 0 to 100. A find is never destroyed: damage only lowers its condition, and
 * the condition sets what a shop pays for it.
 */
public final class Condition {
    public static final int PERFECT = 100;
    /** Damage never takes a find below this. */
    public static final int FLOOR = 5;
    /** The best a find pried loose without a single cell uncovered can be. */
    public static final int PRIED_BLIND_CAP = 69;
    public static final int TROWEL_SCRATCH = 15;
    public static final int PRY_PER_COVERED_CELL = 10;

    /** The four names a player sees. */
    public enum Grade {
        PRISTINE(90, 100),
        FINE(70, 80),
        WORN(40, 60),
        CHIPPED(0, 40);

        private final int from;
        private final int pricePercent;

        Grade(int from, int pricePercent) {
            this.from = from;
            this.pricePercent = pricePercent;
        }

        /** Percent of the full shop price a find of this grade sells for. */
        public int pricePercent() {
            return pricePercent;
        }

        /** Lowercase id used in lang keys: pristine, fine, worn, chipped. */
        @Nonnull
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private Condition() {}

    public static int clamp(int condition) {
        return Math.max(FLOOR, Math.min(PERFECT, condition));
    }

    @Nonnull
    public static Grade grade(int condition) {
        int c = Math.max(0, Math.min(PERFECT, condition));
        for (Grade grade : Grade.values()) {
            if (c >= grade.from) {
                return grade;
            }
        }
        return Grade.CHIPPED;
    }

    /** What a shop pays for a find in this condition, given the full price. Never below one coin. */
    public static long scalePrice(long fullPrice, int condition) {
        if (fullPrice <= 0L) {
            return fullPrice;
        }
        return Math.max(1L, Math.round(fullPrice * grade(condition).pricePercent() / 100.0));
    }

    /**
     * A stackable find (coins, clay, bones) carries no condition on the stack, so it can still merge with others of its
     * kind; a careful dig gives more of it instead. Never less than one.
     */
    public static int scaleCount(int count, int condition) {
        if (count <= 1) {
            return Math.max(1, count);
        }
        return Math.max(1, (int) Math.round(count * grade(condition).pricePercent() / 100.0));
    }
}
