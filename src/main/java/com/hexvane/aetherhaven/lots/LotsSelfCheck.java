package com.hexvane.aetherhaven.lots;

import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * A walk through the whole life of a lot on throwaway state: create, sell, check access, rent and lapse. It touches
 * no town and no world, so it is safe to run on a live server ({@code /ah test lots}) and in a unit test.
 */
public final class LotsSelfCheck {
    private LotsSelfCheck() {}

    /** @return exactly one line: "Lots check: PASS. ..." or "Lots check: FAIL at stage: cause" */
    @Nonnull
    public static String run() {
        String stage = "create";
        try {
            TownLots lots = new TownLots();
            LotRules.ColumnTest town = (x, z) -> x >= -64 && x <= 64 && z >= -64 && z <= 64;
            List<LotBox> plots = List.of(new LotBox(20, 60, 20, 30, 80, 30));
            UUID buyer = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
            UUID stranger = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
            long today = -719_000L;

            Lot lot = new Lot(0, 64, 0, 0);
            lot.setOffer(Lot.OFFER_SALE);
            lot.setPrice(250);
            if (LotRules.validate(lots, lot, town, plots) != LotRules.Problem.NONE) {
                return fail(stage, "a plain lot inside town was refused");
            }
            lots.put(lot);
            LotBox box = lot.box();
            if (box.minZ() != 1 || box.maxZ() != 9 || box.minX() != -4 || box.maxX() != 4 || box.contains(0, 64, 0)) {
                return fail(stage, "the box is not the nine by nine in front of the sign: " + box);
            }
            Lot overlapping = new Lot(3, 64, 0, 0);
            if (LotRules.validate(lots, overlapping, town, plots) != LotRules.Problem.OVERLAPS_LOT) {
                return fail(stage, "a lot overlapping another lot was accepted");
            }
            Lot onPlot = new Lot(25, 64, 12, 0);
            if (LotRules.validate(lots, onPlot, town, plots) != LotRules.Problem.OVERLAPS_PLOT) {
                return fail(stage, "a lot overlapping a building plot was accepted");
            }
            Lot outside = new Lot(0, 64, 60, 0);
            if (LotRules.validate(lots, outside, town, plots) != LotRules.Problem.OUTSIDE_TOWN) {
                return fail(stage, "a lot reaching outside the town was accepted");
            }

            stage = "access before sale";
            if (LotAccessPolicy.mayEdit(false, lots, buyer, 0, 64, 5, false)) {
                return fail(stage, "a lot with no holder let someone build");
            }

            stage = "sell";
            if (!LotRules.take(lot, buyer, "Check Buyer", today) || lot.isRented() || !LotRules.isHolder(lot, buyer)) {
                return fail(stage, "the sale did not make the buyer the holder");
            }
            if (LotRules.take(lot, stranger, "Check Stranger", today)) {
                return fail(stage, "a held lot was sold a second time");
            }

            stage = "access";
            if (!LotAccessPolicy.mayEdit(false, lots, buyer, 4, 64, 9, false)) {
                return fail(stage, "the holder was refused inside the lot");
            }
            if (LotAccessPolicy.mayEdit(false, lots, buyer, 5, 64, 9, false)
                || LotAccessPolicy.mayEdit(false, lots, buyer, 0, 64, 0, false)
                || LotAccessPolicy.mayEdit(false, lots, buyer, 0, 64 + LotRules.DEFAULT_UP + 1, 5, false)) {
                return fail(stage, "the holder was allowed one block outside the lot");
            }
            if (LotAccessPolicy.mayEdit(false, lots, stranger, 0, 64, 5, false)) {
                return fail(stage, "a player who holds nothing was allowed inside the lot");
            }
            if (LotAccessPolicy.mayEdit(false, lots, buyer, 0, 64, 5, true)) {
                return fail(stage, "the holder was allowed inside a building plot");
            }

            stage = "give back";
            LotRules.release(lot, true);
            if (lot.hasHolder() || LotAccessPolicy.mayEdit(false, lots, buyer, 0, 64, 5, false)) {
                return fail(stage, "the old holder kept access after giving the lot back");
            }

            stage = "rent";
            lot.setOffer(Lot.OFFER_RENT);
            lot.setPrice(25);
            if (!LotRules.take(lot, buyer, "Check Buyer", today) || !lot.isRented()) {
                return fail(stage, "the lot was not rented");
            }
            if (LotRules.rentIsDue(lot, today + 6) || !LotRules.rentIsDue(lot, today + 7)) {
                return fail(stage, "rent is not due exactly one game week later");
            }
            if (LotRules.settleRent(lot, today + 7, true) != LotRules.RentOutcome.PAID
                || LotRules.rentIsDue(lot, today + 13)) {
                return fail(stage, "a paid week did not buy seven more days");
            }

            stage = "rent lapse";
            if (LotRules.settleRent(lot, today + 14, false) != LotRules.RentOutcome.MISSED || !lot.hasHolder()) {
                return fail(stage, "one missed week already took the lot away");
            }
            if (LotRules.settleRent(lot, today + 21, false) != LotRules.RentOutcome.RETURNED || lot.hasHolder()) {
                return fail(stage, "two missed weeks did not return the lot");
            }
            if (LotAccessPolicy.mayEdit(false, lots, buyer, 0, 64, 5, false) || !LotRules.isOnOffer(lot)) {
                return fail(stage, "the lapsed lot is not back on offer and closed to the old holder");
            }
            return "Lots check: PASS. One lot created, sold, given back, rented and lapsed; access held to the box.";
        } catch (RuntimeException e) {
            return fail(stage, e.toString());
        }
    }

    @Nonnull
    private static String fail(@Nonnull String stage, @Nonnull String cause) {
        return "Lots check: FAIL at " + stage + ": " + cause;
    }
}
