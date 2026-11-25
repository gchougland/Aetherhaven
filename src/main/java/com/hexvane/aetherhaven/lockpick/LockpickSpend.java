package com.hexvane.aetherhaven.lockpick;

/**
 * What a broken pick costs. The puzzle, tension and slips are untouched; only the item spent changes: a Fine Lockpick
 * that breaks turns into a plain Lockpick, so one Fine pick lasts two breaks. Plain picks are spent only once the
 * Fine ones are gone.
 */
public final class LockpickSpend {
    public static final String FINE_ITEM = "Aetherhaven_Lockpick_Fine";

    /** The change to the pack for one break: Fine picks taken, plain picks taken, plain picks given back. */
    public record Change(int fineTaken, int plainTaken, int plainGiven) {
        public static final Change NONE = new Change(0, 0, 0);
    }

    private LockpickSpend() {}

    /** Picks the player can work a lock with: plain and Fine together. */
    public static int usable(int plain, int fine) {
        return Math.max(0, plain) + Math.max(0, fine);
    }

    /** One pick breaks. A Fine pick is swapped for a plain one; with none, a plain one is used up. */
    public static Change onBreak(int plain, int fine) {
        if (fine > 0) {
            return new Change(1, 0, 1);
        }
        if (plain > 0) {
            return new Change(0, 1, 0);
        }
        return Change.NONE;
    }
}
