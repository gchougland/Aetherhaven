package com.hexvane.aetherhaven.lots;

import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The rules of Deeded lots, free of the game engine so tests can walk through them. */
public final class LotRules {
    public static final int MIN_SIZE = 5;
    public static final int MAX_SIZE = 25;
    public static final int DEFAULT_SIZE = 9;
    public static final int MIN_UP = 3;
    public static final int MAX_UP = 40;
    public static final int DEFAULT_UP = 12;
    public static final int MIN_DOWN = 0;
    public static final int MAX_DOWN = 20;
    public static final int DEFAULT_DOWN = 3;
    public static final int PRICE_STEP = 5;
    public static final int MIN_PRICE = 5;
    public static final int MAX_PRICE = 100_000;
    public static final int DEFAULT_PRICE = 100;
    public static final int MAX_LOTS_PER_TOWN = 20;
    public static final int RENT_PERIOD_DAYS = 7;
    public static final int MISSED_WEEKS_BEFORE_RETURN = 2;

    /** Why a lot cannot be saved. The page turns each into a sentence. */
    public enum Problem {
        NONE,
        SIZE,
        PRICE,
        TOO_MANY,
        OUTSIDE_TOWN,
        OVERLAPS_PLOT,
        OVERLAPS_LOT,
        HELD
    }

    /** What happened when a week's rent came due. */
    public enum RentOutcome {
        PAID,
        MISSED,
        RETURNED
    }

    /** Answers whether a column of the world belongs to the town. */
    @FunctionalInterface
    public interface ColumnTest {
        boolean test(int x, int z);
    }

    private LotRules() {}

    public static boolean sizeIsValid(@Nonnull Lot lot) {
        return lot.getWidth() >= MIN_SIZE && lot.getWidth() <= MAX_SIZE
            && lot.getDepth() >= MIN_SIZE && lot.getDepth() <= MAX_SIZE
            && lot.getUp() >= MIN_UP && lot.getUp() <= MAX_UP
            && lot.getDown() >= MIN_DOWN && lot.getDown() <= MAX_DOWN;
    }

    public static boolean priceIsValid(int price) {
        return price >= MIN_PRICE && price <= MAX_PRICE && price % PRICE_STEP == 0;
    }

    public static int clampSize(int value) {
        return Math.max(MIN_SIZE, Math.min(MAX_SIZE, value));
    }

    public static int clampUp(int value) {
        return Math.max(MIN_UP, Math.min(MAX_UP, value));
    }

    public static int clampDown(int value) {
        return Math.max(MIN_DOWN, Math.min(MAX_DOWN, value));
    }

    /** Clamps to the allowed range and rounds down to a multiple of five. */
    public static int clampPrice(int value) {
        int clamped = Math.max(MIN_PRICE, Math.min(MAX_PRICE, value));
        return clamped - clamped % PRICE_STEP;
    }

    /**
     * Checks a lot before it is saved.
     *
     * @param lots the town's saved lots
     * @param candidate the lot as it would be saved
     * @param inTown whether a column lies inside the town's territory
     * @param plots every building plot's footprint
     */
    @Nonnull
    public static Problem validate(
        @Nonnull TownLots lots, @Nonnull Lot candidate, @Nonnull ColumnTest inTown, @Nonnull List<LotBox> plots
    ) {
        Lot saved = lots.get(candidate.getId());
        if ((saved != null && saved.hasHolder()) || candidate.hasHolder()) {
            return Problem.HELD;
        }
        if (!sizeIsValid(candidate)) {
            return Problem.SIZE;
        }
        if (!priceIsValid(candidate.getPrice())) {
            return Problem.PRICE;
        }
        if (saved == null && lots.count() >= MAX_LOTS_PER_TOWN) {
            return Problem.TOO_MANY;
        }
        LotBox box = candidate.box();
        if (!inTown.test(candidate.getSignX(), candidate.getSignZ())) {
            return Problem.OUTSIDE_TOWN;
        }
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (!inTown.test(x, z)) {
                    return Problem.OUTSIDE_TOWN;
                }
            }
        }
        for (LotBox plot : plots) {
            if (plot != null && box.sharesColumnWith(plot)) {
                return Problem.OVERLAPS_PLOT;
            }
        }
        for (Lot other : lots.all()) {
            if (!other.getId().equals(candidate.getId()) && box.sharesColumnWith(other.box())) {
                return Problem.OVERLAPS_LOT;
            }
        }
        return Problem.NONE;
    }

    /**
     * A copy for a manager to edit: the same sign, shape and offer, and never a holder. Saving a draft must not be able
     * to hand a lot to anyone, so the holder is dropped here rather than trusted to be absent.
     */
    @Nonnull
    public static Lot draftOf(@Nonnull Lot lot) {
        Lot draft = lot.copy();
        release(draft, true);
        return draft;
    }

    /** True when a player could take this lot now. */
    public static boolean isOnOffer(@Nonnull Lot lot) {
        return !lot.hasHolder() && !Lot.OFFER_PRIVATE.equals(lot.getOffer()) && priceIsValid(lot.getPrice())
            && sizeIsValid(lot);
    }

    /**
     * Everything a player agrees to when they take a lot: the kind of offer, the price and the box. Empty when the
     * lot is not on offer. The sign page remembers this for the offer it showed.
     */
    @Nonnull
    public static String offerKey(@Nullable Lot lot) {
        if (lot == null || !isOnOffer(lot)) {
            return "";
        }
        return lot.getOffer() + "|" + lot.getPrice() + "|" + lot.getWidth() + "|" + lot.getDepth() + "|" + lot.getUp()
            + "|" + lot.getDown() + "|" + lot.getFacing();
    }

    /**
     * True when the saved lot is still the offer the player was shown. Gold may only be charged for an offer the
     * player has read, so a price, size or direction changed since then refuses the press.
     */
    public static boolean offerIsAsShown(@Nullable String shownKey, @Nullable Lot saved) {
        String now = offerKey(saved);
        return !now.isEmpty() && now.equals(shownKey);
    }

    /**
     * Hands the lot to a player who has just paid its price. A rental is paid through the next seven game days.
     *
     * @return false when the lot was not on offer, in which case nothing changed and nothing may be charged
     */
    public static boolean take(@Nonnull Lot lot, @Nonnull UUID player, @Nonnull String name, long today) {
        if (!isOnOffer(lot)) {
            return false;
        }
        boolean rent = Lot.OFFER_RENT.equals(lot.getOffer());
        lot.setHolder(player, name);
        lot.setRented(rent);
        lot.setMissedWeeks(0);
        lot.setPaidThroughDay(rent ? today + RENT_PERIOD_DAYS - 1 : null);
        return true;
    }

    /**
     * Returns the lot to the town. The blocks stay; only the holder is forgotten.
     *
     * @param keepOffer true to put it back on the market as it was listed, false to make it private
     */
    public static void release(@Nonnull Lot lot, boolean keepOffer) {
        lot.setHolder(null, null);
        lot.setRented(false);
        lot.setMissedWeeks(0);
        lot.setPaidThroughDay(null);
        if (!keepOffer) {
            lot.setOffer(Lot.OFFER_PRIVATE);
        }
    }

    /** True when a rented lot's paid days have run out. */
    public static boolean rentIsDue(@Nonnull Lot lot, long today) {
        if (!lot.isRented()) {
            return false;
        }
        Long paid = lot.getPaidThroughDay();
        return paid == null || today > paid;
    }

    /**
     * What the holder owes when rent is next collected: this week, plus any week they missed. A missed week is not
     * forgiven, so skipping every other week cannot halve the rent.
     */
    public static int rentOwed(@Nonnull Lot lot) {
        return lot.getPrice() * (1 + lot.getMissedWeeks());
    }

    /**
     * Settles a week of rent that is due while the holder is online.
     *
     * @param paid whether the holder's gold covered {@link #rentOwed}
     */
    @Nonnull
    public static RentOutcome settleRent(@Nonnull Lot lot, long today, boolean paid) {
        if (paid) {
            lot.setMissedWeeks(0);
            lot.setPaidThroughDay(today + RENT_PERIOD_DAYS - 1);
            return RentOutcome.PAID;
        }
        int missed = lot.getMissedWeeks() + 1;
        if (missed >= MISSED_WEEKS_BEFORE_RETURN) {
            release(lot, true);
            return RentOutcome.RETURNED;
        }
        lot.setMissedWeeks(missed);
        lot.setPaidThroughDay(today + RENT_PERIOD_DAYS - 1);
        return RentOutcome.MISSED;
    }

    /** Days of paid rent left, counting today; 0 when rent is due. */
    public static long paidDaysLeft(@Nonnull Lot lot, long today) {
        Long paid = lot.getPaidThroughDay();
        return paid == null ? 0L : Math.max(0L, paid - today + 1);
    }

    /** True when this player holds the lot. */
    public static boolean isHolder(@Nonnull Lot lot, @Nullable UUID player) {
        UUID holder = lot.getHolder();
        return holder != null && holder.equals(player);
    }
}
