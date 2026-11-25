package com.hexvane.aetherhaven.lots;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rent arithmetic shared by Deeded lots ({@link LotRules}) and rented shop buildings (the tenancy package). Pure:
 * plain numbers in, plain numbers out, no game engine and no lot or shop record, so either can use it.
 *
 * <p>Days are game days, counted the way the caller counts them ({@code today}). A tenancy is paid through a day,
 * inclusive; {@code null} means nothing is paid. A period is the length one payment buys.
 */
public final class RentMath {
    /** What happened when a period's rent came due. */
    public enum Outcome {
        /** Paid: the missed count is cleared and the next period is paid for. */
        PAID,
        /** Not paid, but still under the limit: one more missed period, and the next period runs on credit. */
        MISSED,
        /** Not paid, and the limit is reached: the tenancy ends. */
        ENDED
    }

    /**
     * The result of settling one period.
     *
     * @param outcome what happened
     * @param missedPeriods the missed count to store afterwards (0 after PAID and after ENDED)
     * @param paidThroughDay the paid-through day to store afterwards, or null after ENDED
     */
    public record Settlement(@Nonnull Outcome outcome, int missedPeriods, @Nullable Long paidThroughDay) {}

    private RentMath() {}

    /** The last day paid for when one period starts today: today plus the period, less one (today counts). */
    public static long paidThroughFrom(long today, int periodDays) {
        return today + periodDays - 1;
    }

    /** True when the paid days have run out (or none were ever paid). */
    public static boolean isDue(@Nullable Long paidThroughDay, long today) {
        return paidThroughDay == null || today > paidThroughDay;
    }

    /**
     * What is owed when rent is next collected: this period plus every missed one. A missed period is never forgiven,
     * so skipping every other period cannot halve the rent.
     */
    public static int owed(int pricePerPeriod, int missedPeriods) {
        return pricePerPeriod * (1 + missedPeriods);
    }

    /** Days of paid rent left, counting today; 0 when rent is due or nothing is paid. */
    public static long daysLeft(@Nullable Long paidThroughDay, long today) {
        return paidThroughDay == null ? 0L : Math.max(0L, paidThroughDay - today + 1);
    }

    /**
     * Settles one period that has come due.
     *
     * @param missedPeriods periods missed before this one
     * @param paid whether {@link #owed} was paid in full
     * @param missedBeforeEnd how many missed periods end the tenancy (2 for lots: the second miss ends it)
     */
    @Nonnull
    public static Settlement settle(int missedPeriods, boolean paid, long today, int periodDays, int missedBeforeEnd) {
        if (paid) {
            return new Settlement(Outcome.PAID, 0, paidThroughFrom(today, periodDays));
        }
        int missed = missedPeriods + 1;
        if (missed >= missedBeforeEnd) {
            return new Settlement(Outcome.ENDED, 0, null);
        }
        return new Settlement(Outcome.MISSED, missed, paidThroughFrom(today, periodDays));
    }

    /**
     * Everything a player agrees to when they take an offer, as one comparable key: the parts joined with {@code |}.
     * A page remembers the key it showed; {@link #isAsShown} then refuses a press when anything changed since.
     */
    @Nonnull
    public static String offerKey(@Nonnull Object... parts) {
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                key.append('|');
            }
            key.append(parts[i]);
        }
        return key.toString();
    }

    /** True when the offer now is still the one the player was shown. An empty key (nothing on offer) never matches. */
    public static boolean isAsShown(@Nullable String shownKey, @Nonnull String nowKey) {
        return !nowKey.isEmpty() && nowKey.equals(shownKey);
    }
}
