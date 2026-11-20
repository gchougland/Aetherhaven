package com.hexvane.aetherhaven.lots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.town.TownMemberRole;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class LotAccessPolicyTest {
    private static final UUID HOLDER = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final long TODAY = -719_100L;
    private static final LotRules.ColumnTest TOWN = (x, z) -> Math.abs(x) <= 48 && Math.abs(z) <= 48;

    /** A sold nine by nine lot in front of a sign at 10, 70, 10 facing +X: x 11..19, z 6..14, y 67..82. */
    private static TownLots townWithSoldLot() {
        TownLots lots = new TownLots();
        Lot lot = new Lot(10, 70, 10, 3);
        lot.setOffer(Lot.OFFER_SALE);
        lots.put(lot);
        assertTrue(LotRules.take(lot, HOLDER, "Holder", TODAY));
        return lots;
    }

    @Test
    void theBoxStartsOneBlockInFrontOfTheSignForEveryFacing() {
        assertEquals(new LotBox(-4, 67, 1, 4, 82, 9), new Lot(0, 70, 0, 0).box());
        assertEquals(new LotBox(-9, 67, -4, -1, 82, 4), new Lot(0, 70, 0, 1).box());
        assertEquals(new LotBox(-4, 67, -9, 4, 82, -1), new Lot(0, 70, 0, 2).box());
        assertEquals(new LotBox(1, 67, -4, 9, 82, 4), new Lot(0, 70, 0, 3).box());
        Lot even = new Lot(0, 70, 0, 0);
        even.setWidth(6);
        even.setDepth(5);
        LotBox box = even.box();
        assertEquals(6, box.maxX() - box.minX() + 1);
        assertEquals(5, box.maxZ() - box.minZ() + 1);
        assertFalse(box.contains(0, 70, 0), "the sign itself is never inside its lot");
    }

    @Test
    void aHolderIsAllowedInsideTheirBox() {
        TownLots lots = townWithSoldLot();
        for (int[] cell : new int[][] {{11, 67, 6}, {19, 82, 14}, {15, 70, 10}, {11, 82, 14}}) {
            assertTrue(LotAccessPolicy.mayEdit(false, lots, HOLDER, cell[0], cell[1], cell[2], false));
        }
    }

    @Test
    void aHolderIsRefusedOneCellOutsideTheirBox() {
        TownLots lots = townWithSoldLot();
        int[][] outside = {
            {10, 70, 10}, {20, 70, 10}, {15, 70, 5}, {15, 70, 15}, {15, 66, 10}, {15, 83, 10}, {20, 83, 15}
        };
        for (int[] cell : outside) {
            assertFalse(
                LotAccessPolicy.mayEdit(false, lots, HOLDER, cell[0], cell[1], cell[2], false),
                cell[0] + "," + cell[1] + "," + cell[2]);
        }
    }

    @Test
    void aPlayerWhoHoldsNothingIsRefusedAsBefore() {
        TownLots lots = townWithSoldLot();
        assertFalse(LotAccessPolicy.mayEdit(false, lots, OTHER, 15, 70, 10, false));
        assertFalse(LotAccessPolicy.mayEdit(false, lots, null, 15, 70, 10, false));
        assertFalse(LotAccessPolicy.mayEdit(false, null, OTHER, 15, 70, 10, false));
        assertFalse(LotAccessPolicy.mayEdit(false, new TownLots(), OTHER, 15, 70, 10, false));
    }

    @Test
    void membersAreUnaffected() {
        TownLots lots = townWithSoldLot();
        // Whatever the town already allowed stays allowed, inside a lot, outside it, with lots or without.
        assertTrue(LotAccessPolicy.mayEdit(true, lots, OTHER, 15, 70, 10, false));
        assertTrue(LotAccessPolicy.mayEdit(true, lots, OTHER, 40, 70, 40, false));
        assertTrue(LotAccessPolicy.mayEdit(true, lots, OTHER, 15, 70, 10, true));
        assertTrue(LotAccessPolicy.mayEdit(true, null, OTHER, 0, 0, 0, false));
        // A member the town refuses (no build permission) is still refused in someone else's lot.
        assertFalse(LotAccessPolicy.mayEdit(false, lots, OTHER, 15, 70, 10, false));
    }

    @Test
    void aLotWithNoHolderChangesNothing() {
        TownLots lots = new TownLots();
        Lot lot = new Lot(10, 70, 10, 3);
        lot.setOffer(Lot.OFFER_RENT);
        lots.put(lot);
        for (boolean townAllows : new boolean[] {true, false}) {
            assertEquals(townAllows, LotAccessPolicy.mayEdit(townAllows, lots, HOLDER, 15, 70, 10, false));
            assertEquals(townAllows, LotAccessPolicy.mayEdit(townAllows, lots, OTHER, 15, 70, 10, false));
        }
    }

    @Test
    void aLotNeverOpensABuildingPlot() {
        assertFalse(LotAccessPolicy.mayEdit(false, townWithSoldLot(), HOLDER, 15, 70, 10, true));
    }

    @Test
    void accessEndsWhenTheLotIsReturnedOrEvicted() {
        TownLots lots = townWithSoldLot();
        Lot lot = lots.all().get(0);
        LotRules.release(lot, false);
        assertFalse(LotAccessPolicy.mayEdit(false, lots, HOLDER, 15, 70, 10, false));
        assertEquals(Lot.OFFER_PRIVATE, lot.getOffer());
        assertFalse(LotRules.isOnOffer(lot));
    }

    @Test
    void aBrokenSavedLotGrantsNothing() {
        Lot broken = new Gson().fromJson(
            "{\"signX\":10,\"signY\":70,\"signZ\":10,\"facing\":3,\"width\":900,\"depth\":900,\"up\":900,\"down\":900,"
                + "\"holderUuid\":\"" + HOLDER + "\"}", Lot.class);
        TownLots lots = new TownLots();
        lots.put(broken);
        assertFalse(LotAccessPolicy.mayEdit(false, lots, HOLDER, 15, 70, 10, false));
        Lot badHolder = new Gson().fromJson("{\"holderUuid\":\"not a uuid\",\"width\":9,\"depth\":9,\"up\":12}", Lot.class);
        assertNull(badHolder.getHolder());
        assertFalse(badHolder.isRented());
    }

    @Test
    void lotsMayNotOverlapPlotsOrOtherLotsOrLeaveTheTown() {
        TownLots lots = townWithSoldLot();
        List<LotBox> plots = List.of(new LotBox(-20, 60, -20, -10, 90, -10));
        assertEquals(LotRules.Problem.NONE, LotRules.validate(lots, new Lot(10, 70, 30, 3), TOWN, plots));
        assertEquals(LotRules.Problem.OVERLAPS_LOT, LotRules.validate(lots, new Lot(14, 70, 18, 3), TOWN, plots));
        // A lot far above another still overlaps: columns are what counts.
        assertEquals(LotRules.Problem.OVERLAPS_LOT, LotRules.validate(lots, new Lot(10, 200, 10, 3), TOWN, plots));
        assertEquals(LotRules.Problem.OVERLAPS_PLOT, LotRules.validate(lots, new Lot(-15, 70, -25, 0), TOWN, plots));
        assertEquals(LotRules.Problem.OUTSIDE_TOWN, LotRules.validate(lots, new Lot(44, 70, 30, 3), TOWN, plots));
        assertEquals(LotRules.Problem.OUTSIDE_TOWN, LotRules.validate(lots, new Lot(60, 70, 30, 1), TOWN, plots));
        Lot tooWide = new Lot(10, 70, 30, 3);
        tooWide.setWidth(26);
        assertEquals(LotRules.Problem.SIZE, LotRules.validate(lots, tooWide, TOWN, plots));
        Lot oddPrice = new Lot(10, 70, 30, 3);
        oddPrice.setPrice(102);
        assertEquals(LotRules.Problem.PRICE, LotRules.validate(lots, oddPrice, TOWN, plots));
        // A held lot cannot be reshaped under its holder.
        assertEquals(LotRules.Problem.HELD, LotRules.validate(lots, lots.all().get(0).copy(), TOWN, plots));
    }

    @Test
    void aTownHoldsAtMostTwentyLots() {
        TownLots lots = new TownLots();
        LotRules.ColumnTest anywhere = (x, z) -> true;
        for (int i = 0; i < LotRules.MAX_LOTS_PER_TOWN; i++) {
            Lot lot = new Lot(i * 30, 70, 0, 0);
            assertEquals(LotRules.Problem.NONE, LotRules.validate(lots, lot, anywhere, List.of()));
            lots.put(lot);
        }
        assertEquals(LotRules.Problem.TOO_MANY, LotRules.validate(lots, new Lot(-60, 70, 0, 0), anywhere, List.of()));
        // Editing one that exists is still fine.
        assertEquals(LotRules.Problem.NONE, LotRules.validate(lots, lots.all().get(3).copy(), anywhere, List.of()));
    }

    @Test
    void rentRunsByTheWeekAndTwoMissedWeeksReturnTheLot() {
        TownLots lots = new TownLots();
        Lot lot = new Lot(10, 70, 10, 3);
        lot.setOffer(Lot.OFFER_RENT);
        lot.setPrice(25);
        lots.put(lot);
        assertTrue(LotRules.take(lot, HOLDER, "Holder", TODAY));
        assertTrue(lot.isRented());
        assertFalse(LotRules.rentIsDue(lot, TODAY + 6));
        assertEquals(1, LotRules.paidDaysLeft(lot, TODAY + 6));
        assertTrue(LotRules.rentIsDue(lot, TODAY + 7));
        assertEquals(LotRules.RentOutcome.PAID, LotRules.settleRent(lot, TODAY + 7, true));
        assertFalse(LotRules.rentIsDue(lot, TODAY + 13));
        assertEquals(25, LotRules.rentOwed(lot));
        assertEquals(LotRules.RentOutcome.MISSED, LotRules.settleRent(lot, TODAY + 14, false));
        assertEquals(50, LotRules.rentOwed(lot), "a missed week is owed with the next one");
        assertTrue(LotAccessPolicy.mayEdit(false, lots, HOLDER, 15, 70, 10, false), "one missed week keeps the lot");
        assertFalse(LotRules.rentIsDue(lot, TODAY + 20));
        // Paying clears the count, so two misses must come in a row.
        assertEquals(LotRules.RentOutcome.PAID, LotRules.settleRent(lot, TODAY + 21, true));
        assertEquals(25, LotRules.rentOwed(lot), "paying the arrears clears them");
        assertEquals(LotRules.RentOutcome.MISSED, LotRules.settleRent(lot, TODAY + 28, false));
        assertEquals(LotRules.RentOutcome.RETURNED, LotRules.settleRent(lot, TODAY + 35, false));
        assertFalse(lot.hasHolder());
        assertFalse(LotAccessPolicy.mayEdit(false, lots, HOLDER, 15, 70, 10, false));
        assertTrue(LotRules.isOnOffer(lot), "a lapsed rental goes back on the market");
        // A bought lot never owes rent.
        Lot bought = new Lot(10, 70, 40, 3);
        bought.setOffer(Lot.OFFER_SALE);
        assertTrue(LotRules.take(bought, HOLDER, "Holder", TODAY));
        assertFalse(LotRules.rentIsDue(bought, TODAY + 1000));
    }

    @Test
    void aPrivateOrHeldLotCannotBeTaken() {
        Lot lot = new Lot(10, 70, 10, 3);
        assertFalse(LotRules.take(lot, HOLDER, "Holder", TODAY), "private");
        lot.setOffer(Lot.OFFER_SALE);
        assertTrue(LotRules.take(lot, HOLDER, "Holder", TODAY));
        assertFalse(LotRules.take(lot, OTHER, "Other", TODAY), "already held");
        assertTrue(LotRules.isHolder(lot, HOLDER));
    }

    @Test
    void onlyTheOwnerOrAMemberWhoManagesConstructionsManagesALot() {
        UUID owner = UUID.fromString("00000000-0000-4000-8000-000000000003");
        UUID builder = UUID.fromString("00000000-0000-4000-8000-000000000004");
        UUID quester = UUID.fromString("00000000-0000-4000-8000-000000000005");
        TownRecord town = new TownRecord();
        town.setOwner(owner, "Owner");
        town.putMember(builder, TownMemberRole.BUILD);
        town.putMember(quester, TownMemberRole.QUEST);
        // The town says yes to "may manage constructions" for a stranger; a lot must not take that as an answer.
        assertTrue(town.playerCanManageConstructions(OTHER));
        assertFalse(LotAccessPolicy.mayManage(town, OTHER), "a stranger");
        assertFalse(LotAccessPolicy.mayManage(town, UUID.randomUUID()), "any stranger");
        assertFalse(LotAccessPolicy.mayManage(new TownRecord(), OTHER), "a stranger in a fresh town");
        assertTrue(LotAccessPolicy.mayManage(town, owner));
        assertTrue(LotAccessPolicy.mayManage(town, builder));
        assertFalse(LotAccessPolicy.mayManage(town, quester), "a member who may not manage constructions");
        // A holder who is not a member has their lot and nothing more.
        Lot lot = new Lot(10, 70, 10, 3);
        lot.setOffer(Lot.OFFER_SALE);
        town.getLots().put(lot);
        assertTrue(LotRules.take(lot, HOLDER, "Holder", TODAY));
        assertFalse(LotAccessPolicy.mayManage(town, HOLDER), "a holder is not a manager");
        assertFalse(LotAccessPolicy.mayManage(null, owner));
        assertFalse(LotAccessPolicy.mayManage(town, null));
        assertFalse(LotAccessPolicy.mayManage(false, false, true));
        assertFalse(LotAccessPolicy.mayManage(false, true, false));
    }

    @Test
    void aLotIsOnlyChargedForTheOfferThePlayerWasShown() {
        Lot lot = new Lot(10, 70, 10, 3);
        assertEquals("", LotRules.offerKey(lot), "a private lot shows no offer");
        assertFalse(LotRules.offerIsAsShown("", lot), "nothing shown, nothing charged");
        lot.setOffer(Lot.OFFER_SALE);
        lot.setPrice(5);
        String shown = LotRules.offerKey(lot);
        assertTrue(LotRules.offerIsAsShown(shown, lot));
        assertFalse(LotRules.offerIsAsShown("", lot), "a page that never showed the offer");
        assertFalse(LotRules.offerIsAsShown(null, lot));
        lot.setPrice(5000);
        assertFalse(LotRules.offerIsAsShown(shown, lot), "the price was raised after the look");
        lot.setPrice(5);
        assertTrue(LotRules.offerIsAsShown(shown, lot));
        lot.setOffer(Lot.OFFER_RENT);
        assertFalse(LotRules.offerIsAsShown(shown, lot), "a sale became a rental");
        lot.setOffer(Lot.OFFER_SALE);
        lot.setWidth(lot.getWidth() - 1);
        assertFalse(LotRules.offerIsAsShown(shown, lot), "the lot was made smaller");
        lot.setWidth(lot.getWidth() + 1);
        lot.setFacing(lot.getFacing() + 1);
        assertFalse(LotRules.offerIsAsShown(shown, lot), "the lot was turned");
        lot.setFacing(lot.getFacing() - 1);
        assertTrue(LotRules.take(lot, HOLDER, "Holder", TODAY));
        assertFalse(LotRules.offerIsAsShown(shown, lot), "someone else took it first");
        assertFalse(LotRules.offerIsAsShown(shown, null));
    }

    @Test
    void aDraftNeverCarriesAHolderIntoASave() {
        TownLots lots = townWithSoldLot();
        Lot held = lots.all().get(0);
        Lot draft = LotRules.draftOf(held);
        assertFalse(draft.hasHolder());
        assertFalse(draft.isRented());
        assertNull(draft.getPaidThroughDay());
        assertEquals(held.box(), draft.box());
        assertEquals(Lot.OFFER_SALE, draft.getOffer());
        assertTrue(held.hasHolder(), "making a draft must not touch the saved lot");
        // A candidate that still names a holder is refused even when the saved lot is free again.
        Lot stale = held.copy();
        LotRules.release(held, true);
        assertEquals(LotRules.Problem.HELD, LotRules.validate(lots, stale, TOWN, List.of()));
        assertEquals(LotRules.Problem.NONE, LotRules.validate(lots, LotRules.draftOf(stale), TOWN, List.of()));
    }

    @Test
    void theStateSurvivesASave() {
        TownLots lots = townWithSoldLot();
        Gson gson = new Gson();
        TownLots loaded = gson.fromJson(gson.toJson(lots), TownLots.class);
        assertEquals(1, loaded.count());
        assertTrue(LotAccessPolicy.mayEdit(false, loaded, HOLDER, 15, 70, 10, false));
        assertEquals("Holder", loaded.all().get(0).getHolderName());
        TownLots empty = gson.fromJson("{}", TownLots.class);
        assertEquals(0, empty.count());
        assertNull(empty.get("1_2_3"));
    }

    @Test
    void theInServerCheckPasses() {
        String line = LotsSelfCheck.run();
        assertTrue(line.startsWith("Lots check: PASS. "), line);
    }
}
