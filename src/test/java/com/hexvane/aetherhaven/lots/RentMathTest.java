package com.hexvane.aetherhaven.lots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The rent arithmetic shared by lots and rented shops, with the numbers lots have always used. */
final class RentMathTest {
    @Test
    void periodsDueAndOwed() {
        assertEquals(106, RentMath.paidThroughFrom(100, 7));
        assertTrue(RentMath.isDue(null, 1));
        assertFalse(RentMath.isDue(106L, 106));
        assertTrue(RentMath.isDue(106L, 107));
        assertEquals(50, RentMath.owed(50, 0));
        assertEquals(150, RentMath.owed(50, 2));
        assertEquals(7, RentMath.daysLeft(106L, 100));
        assertEquals(0, RentMath.daysLeft(106L, 200));
        assertEquals(0, RentMath.daysLeft(null, 100));
    }

    @Test
    void settleWithTheLotLimitOfTwoMisses() {
        RentMath.Settlement paid = RentMath.settle(1, true, 100, 7, 2);
        assertEquals(RentMath.Outcome.PAID, paid.outcome());
        assertEquals(0, paid.missedPeriods());
        assertEquals(106L, paid.paidThroughDay());

        RentMath.Settlement missed = RentMath.settle(0, false, 100, 7, 2);
        assertEquals(RentMath.Outcome.MISSED, missed.outcome());
        assertEquals(1, missed.missedPeriods());
        assertEquals(106L, missed.paidThroughDay());

        RentMath.Settlement ended = RentMath.settle(1, false, 107, 7, 2);
        assertEquals(RentMath.Outcome.ENDED, ended.outcome());
        assertNull(ended.paidThroughDay());
    }

    @Test
    void lotsStillSettleAsBefore() {
        Lot lot = new Lot();
        lot.setOffer(Lot.OFFER_RENT);
        lot.setPrice(50);
        lot.setHolder(java.util.UUID.randomUUID(), "Pip");
        lot.setRented(true);
        lot.setPaidThroughDay(106L);
        assertFalse(LotRules.rentIsDue(lot, 106));
        assertEquals(LotRules.RentOutcome.MISSED, LotRules.settleRent(lot, 107, false));
        assertEquals(100, LotRules.rentOwed(lot));
        assertEquals(113L, lot.getPaidThroughDay());
        assertEquals(LotRules.RentOutcome.PAID, LotRules.settleRent(lot, 114, true));
        assertEquals(0, lot.getMissedWeeks());
        assertEquals(120L, lot.getPaidThroughDay());
        assertEquals(LotRules.RentOutcome.MISSED, LotRules.settleRent(lot, 121, false));
        assertEquals(LotRules.RentOutcome.RETURNED, LotRules.settleRent(lot, 128, false));
        assertFalse(lot.hasHolder());
        assertNull(lot.getPaidThroughDay());
        assertEquals(0, lot.getMissedWeeks());
    }

    @Test
    void offerKeysCompareAsBefore() {
        assertEquals("rent|50|9|9|12|3|0", RentMath.offerKey("rent", 50, 9, 9, 12, 3, 0));
        assertTrue(RentMath.isAsShown("a|1", "a|1"));
        assertFalse(RentMath.isAsShown("a|1", "a|2"));
        assertFalse(RentMath.isAsShown("", ""));
        assertFalse(RentMath.isAsShown(null, "a"));
    }
}
