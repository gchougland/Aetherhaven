package com.hexvane.aetherhaven.tenancy;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.lots.RentMath;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class TenancyRulesTest {
    private static final UUID PIP = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final UUID BO = UUID.fromString("00000000-0000-4000-8000-0000000000c3");
    private static final long DAY = -719_000L;

    private static ShopLease offered(int price) {
        ShopLease lease = new ShopLease(UUID.randomUUID());
        lease.setOffer(ShopLease.OFFER_RENT);
        lease.setPrice(price);
        return lease;
    }

    private static ShopLease rented(int price) {
        ShopLease lease = offered(price);
        assertEquals(TenancyRules.Problem.NONE, TenancyRules.canTake(lease, PIP, false, 0, TenancyRules.offerKey(lease)));
        TenancyRules.take(lease, PIP, "Pip", DAY);
        return lease;
    }

    @Test
    void anyoneButTheTownOwnerMayRentAtTheOfferTheyWereShown() {
        ShopLease lease = offered(25);
        String shown = TenancyRules.offerKey(lease);
        assertEquals(TenancyRules.Problem.TOWN_OWNER, TenancyRules.canTake(lease, PIP, true, 0, shown));
        assertEquals(TenancyRules.Problem.ALREADY_RENTS_HERE, TenancyRules.canTake(lease, PIP, false, 1, shown));
        lease.setPrice(30);
        assertEquals(TenancyRules.Problem.OFFER_CHANGED, TenancyRules.canTake(lease, PIP, false, 0, shown));
        lease.setPrice(31);
        assertEquals(TenancyRules.Problem.BAD_PRICE, TenancyRules.canTake(lease, PIP, false, 0, TenancyRules.offerKey(lease)));
        lease.setOffer(ShopLease.OFFER_PRIVATE);
        assertEquals(TenancyRules.Problem.NOT_ON_OFFER, TenancyRules.canTake(lease, PIP, false, 0, shown));
        ShopLease taken = rented(25);
        assertEquals(TenancyRules.Problem.TAKEN, TenancyRules.canTake(taken, BO, false, 0, TenancyRules.offerKey(offered(25))));
        assertEquals("", TenancyRules.offerKey(taken), "a let shop offers nothing");
    }

    @Test
    void salesGoWholeToTheSafeAndThereIsNoSalesTax() {
        ShopLease lease = rented(25);
        assertEquals(0L, TenancyRules.salesTax(1000));
        assertEquals(0L, TenancyRules.creditSale(lease, 120), "nothing of a sale goes to the town");
        assertEquals(120L, lease.getSafeGold());
        assertEquals(1, lease.getSales());
    }

    @Test
    void rentIsTakenFromTheSafeWithTheTenantAwayAndHeldRentGoesToTheTreasury() {
        ShopLease lease = rented(25);
        assertEquals(25L, lease.getHeldRent(), "the first week, paid from the pack, is held");
        assertFalse(TenancyRules.rentIsDue(lease, DAY + 6));
        assertTrue(TenancyRules.rentIsDue(lease, DAY + 7));
        TenancyRules.creditSale(lease, 40);
        TenancyRules.Settlement s = TenancyRules.settle(lease, DAY + 7);
        assertEquals(RentMath.Outcome.PAID, s.outcome());
        assertEquals(25L, s.toTreasury(), "the week that ended goes to the treasury");
        assertEquals(15L, lease.getSafeGold(), "the next week came out of the takings");
        assertEquals(25L, lease.getHeldRent());
        assertNull(s.ends());
        assertFalse(TenancyRules.rentIsDue(lease, DAY + 13));
    }

    @Test
    void prepaidCreditPaysWhenTheSafeFallsShortAndIsCappedAtFourWeeks() {
        ShopLease lease = rented(25);
        for (int i = 0; i < 6; i++) {
            TenancyRules.prepay(lease);
        }
        assertEquals(100L, lease.getRentCredit(), "at most four weeks ahead");
        TenancyRules.creditSale(lease, 10);
        TenancyRules.settle(lease, DAY + 7);
        assertEquals(0L, lease.getSafeGold());
        assertEquals(85L, lease.getRentCredit(), "the safe's 10 first, then 15 from credit");
    }

    @Test
    void oneUnpaidWeekPutsTheShopBehindAndTheSecondEndsTheLease() {
        ShopLease lease = rented(25);
        TenancyRules.Settlement first = TenancyRules.settle(lease, DAY + 7);
        assertEquals(RentMath.Outcome.MISSED, first.outcome());
        assertTrue(TenancyRules.isBehind(lease));
        assertTrue(TenancyRules.isOpenAt(lease, 12), "a shop one week behind stays open");
        assertEquals(TenancySigns.stateFor(lease, true), TenancyConstants.SIGN_STATE_BEHIND);
        TenancyRules.Settlement second = TenancyRules.settle(lease, DAY + 14);
        assertEquals(RentMath.Outcome.ENDED, second.outcome());
        assertEquals(TenancyRules.EndReason.RENT, second.ends());
    }

    @Test
    void newTakingsPayOffArrearsFirst() {
        ShopLease lease = rented(25);
        TenancyRules.settle(lease, DAY + 7);
        assertEquals(1, lease.getArrearsPeriods());
        assertEquals(25L, TenancyRules.creditSale(lease, 30), "the arrears go to the town as soon as takings cover them");
        assertEquals(0, lease.getArrearsPeriods());
        assertEquals(5L, lease.getSafeGold());
    }

    @Test
    void noticeEndsTheLeaseOnlyWhenThePaidWeekIsOver() {
        ShopLease lease = rented(25);
        assertTrue(TenancyRules.giveNotice(lease));
        assertFalse(TenancyRules.giveNotice(lease), "notice is given once");
        assertFalse(TenancyRules.rentIsDue(lease, DAY + 6));
        TenancyRules.Settlement s = TenancyRules.settle(lease, DAY + 7);
        assertEquals(TenancyRules.EndReason.NOTICE, s.ends());
        assertEquals(25L, s.toTreasury(), "the used week is the town's");
    }

    @Test
    void releaseHandsEveryCoinToTheTenantAndAnAdminEndRefundsTheHeldWeek() {
        ShopLease lease = rented(25);
        TenancyRules.creditSale(lease, 70);
        TenancyRules.prepay(lease);
        lease.stockChest().add("stack-a");
        lease.stockChest().add(null);
        TenancyRules.Release given = TenancyRules.release(lease, TenancyRules.EndReason.GIVEN_BACK);
        assertEquals(PIP, given.tenant());
        assertEquals(95L, given.goldToTenant(), "takings and credit");
        assertEquals(25L, given.goldToTreasury(), "the week in use");
        assertEquals(1, given.stockChest().size());
        assertFalse(lease.hasTenant());
        assertEquals(0L, lease.getSafeGold());
        assertTrue(lease.stockChest().isEmpty());
        assertNull(TenancyRules.release(lease, TenancyRules.EndReason.GIVEN_BACK).tenant(), "a second release is empty");

        ShopLease banned = rented(25);
        TenancyRules.Release admin = TenancyRules.release(banned, TenancyRules.EndReason.ADMIN);
        assertEquals(25L, admin.goldToTenant(), "an admin end or a ban refunds the held week");
        assertEquals(0L, admin.goldToTreasury());
    }

    @Test
    void hoursOpenAndCloseTheShop() {
        ShopLease lease = rented(25);
        assertTrue(TenancyRules.isOpenAt(lease, 12));
        assertFalse(TenancyRules.isOpenAt(lease, 22));
        lease.setHours(ShopLease.HOURS_EVENING);
        assertTrue(TenancyRules.isOpenAt(lease, 20));
        assertFalse(TenancyRules.isOpenAt(lease, 8));
        lease.setHours(ShopLease.HOURS_ALL);
        assertTrue(TenancyRules.isOpenAt(lease, 3));
        assertFalse(TenancyRules.isOpenAt(offered(25), 12), "a shop nobody keeps is never open");
    }

    @Test
    void aBoughtShopMayBeReclaimedAfterThirtyDaysAway() {
        assertFalse(TenancyRules.mayReclaimAbandoned(29));
        assertTrue(TenancyRules.mayReclaimAbandoned(30));
    }

    @Test
    void theSignShowsTheShopName() {
        ShopLease lease = rented(25);
        assertEquals("Pip's Shop", TenancyRules.signName(lease));
        lease.setShopName("Pip's Potions");
        assertEquals("Pip's Potions", TenancyRules.signName(lease));
        assertNull(TenancyRules.signName(offered(25)));
        assertTrue(TenancyRules.isValidShopName("Pip's Potions"));
        assertFalse(TenancyRules.isValidShopName("A name far too long for any sign board"));
    }
}
