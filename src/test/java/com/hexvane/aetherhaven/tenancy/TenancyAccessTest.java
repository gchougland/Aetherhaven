package com.hexvane.aetherhaven.tenancy;

import static com.hexvane.aetherhaven.tenancy.TenancyAccess.Decision.*;
import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.tenancy.TenancyAccess.Use;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class TenancyAccessTest {
    private static final UUID PIP = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final UUID VISITOR = UUID.fromString("00000000-0000-4000-8000-0000000000c3");
    private static final UUID LANDLORD = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final String DOOR = "Furniture_Village_Door";

    private static ShopLease let() {
        ShopLease lease = new ShopLease(UUID.randomUUID());
        lease.setOffer(ShopLease.OFFER_RENT);
        lease.setPrice(25);
        TenancyRules.take(lease, PIP, "Pip", -719_000L);
        return lease;
    }

    @Test
    void aCustomerFromAnotherTownUsesTheDoorDisplaysAndSignWhileOpen() {
        ShopLease lease = let();
        assertEquals(ALLOW, TenancyAccess.inRentableShop(DOOR, Use.DOOR, lease, VISITOR, true));
        for (String fixture : new String[] {TenancyConstants.SPOT_ID, TenancyConstants.COUNTER_ID, TenancyConstants.SHELF_ID, TenancyConstants.STAND_ID}) {
            assertEquals(ALLOW, TenancyAccess.inRentableShop(fixture, Use.OTHER, lease, VISITOR, true), fixture);
        }
        assertEquals(ALLOW, TenancyAccess.inRentableShop(TenancyConstants.SIGN_ID, Use.OTHER, lease, VISITOR, false));
        assertEquals(ALLOW, TenancyAccess.inRentableShop("*Aetherhaven_Shop_Sign_State_Definitions_Open", Use.OTHER, lease, VISITOR, false),
            "the sign in any of its states");
        assertEquals(ALLOW, TenancyAccess.inRentableShop(DOOR, Use.DOOR, lease, VISITOR, false), "the door remains usable after closing");
    }

    @Test
    void onlyTheTenantCanUseTheSafeAndStockChest() {
        ShopLease lease = let();
        for (String block : new String[] {TenancyConstants.SAFE_ID, TenancyConstants.STOCK_CHEST_ID}) {
            assertEquals(DENY, TenancyAccess.inRentableShop(block, Use.CONTAINER, lease, LANDLORD, true), "landlord at " + block);
            assertEquals(DENY, TenancyAccess.inRentableShop(block, Use.CONTAINER, lease, VISITOR, true), "visitor at " + block);
            assertEquals(ALLOW, TenancyAccess.inRentableShop(block, Use.CONTAINER, lease, PIP, false), "tenant at " + block);
        }
        assertEquals(DENY, TenancyAccess.inRentableShop("Furniture_Tavern_Chest_Large", Use.CONTAINER, lease, LANDLORD, true));
        assertEquals(ALLOW, TenancyAccess.inRentableShop(TenancyConstants.STRONGROOM_DOOR_ID, Use.DOOR, lease, VISITOR, false));
        assertEquals(ALLOW, TenancyAccess.inRentableShop(DOOR, Use.DOOR, lease, PIP, false), "the tenant always gets in");
    }

    @Test
    void aShopNobodyRentsIsTheTownsAsBefore() {
        ShopLease empty = new ShopLease(UUID.randomUUID());
        assertEquals(TOWN, TenancyAccess.inRentableShop(TenancyConstants.SAFE_ID, Use.CONTAINER, empty, VISITOR, true));
        assertEquals(ALLOW, TenancyAccess.inRentableShop(DOOR, Use.DOOR, empty, VISITOR, true));
        assertEquals(ALLOW, TenancyAccess.inRentableShop(DOOR, Use.DOOR, null, VISITOR, true));
    }

    @Test
    void onlyTheTenantListsAndANonTenantMemberIsRefused() {
        ShopLease lease = let();
        assertTrue(TenancyAccess.mayList(lease, PIP));
        assertFalse(TenancyAccess.mayList(lease, LANDLORD), "a member who is not the tenant may not list");
        assertFalse(TenancyAccess.mayList(lease, VISITOR));
        TenancyReturns.freeze(lease);
        assertFalse(TenancyAccess.mayList(lease, PIP), "nothing is listed while the lease ends");
    }

    @Test
    void theTownsOwnShopsOpenTheirDoorsAndSpotsToVisitorsInDaylight() {
        assertEquals(ALLOW, TenancyAccess.inTownShop(TenancyConstants.SPOT_ID, Use.OTHER, true));
        assertEquals(ALLOW, TenancyAccess.inTownShop(DOOR, Use.DOOR, true));
        assertEquals(TOWN, TenancyAccess.inTownShop("Furniture_Tavern_Chest_Large", Use.CONTAINER, true));
        assertEquals(TOWN, TenancyAccess.inTownShop(TenancyConstants.SAFE_ID, Use.OTHER, true));
        assertEquals(TOWN, TenancyAccess.inTownShop(DOOR, Use.DOOR, false), "at night the town decides");
    }

    @Test
    void placedSignOnWorkshopSurvivesReloadAndOnlyGrantsTenantUseOfDoorsAndBenches() {
        var workshop = let();
        workshop.bindSign(new int[]{-3, 2, 4}, false);
        var gson = new com.google.gson.Gson();
        var saved = gson.fromJson(gson.toJson(workshop), ShopLease.class);
        assertArrayEquals(new int[]{-3, 2, 4}, saved.placedSignLocal());
        assertFalse(saved.commercial());
        assertTrue(saved.isTenant(PIP));
        assertEquals(ALLOW, TenancyAccess.placedSignUse(saved, PIP, Use.DOOR, false, false));
        assertEquals(ALLOW, TenancyAccess.placedSignUse(saved, PIP, Use.OTHER, true, false));
        assertEquals(DENY, TenancyAccess.placedSignUse(saved, PIP, Use.CONTAINER, false, false));
        assertEquals(ALLOW, TenancyAccess.placedSignUse(saved, LANDLORD, Use.CONTAINER, false, true));
        assertEquals(TOWN, TenancyAccess.placedSignUse(saved, VISITOR, Use.OTHER, true, false));
        assertEquals(TOWN, TenancyAccess.placedSignUse(saved, PIP, Use.OTHER, false, false));
        TenancyRules.release(saved, TenancyRules.EndReason.GIVEN_BACK);
        assertTrue(saved.hasPlacedSign());
        saved.detachSign();
        assertFalse(saved.hasPlacedSign());
        assertEquals(ShopLease.OFFER_PRIVATE, saved.getOffer());
        assertEquals(0, saved.getPrice());
    }

    @Test
    void rolesAndWhoManages() {
        ShopLease lease = let();
        assertEquals(TenancyAccess.Role.TENANT, TenancyAccess.role(lease, PIP, true));
        assertEquals(TenancyAccess.Role.LANDLORD, TenancyAccess.role(lease, LANDLORD, true));
        assertEquals(TenancyAccess.Role.CUSTOMER, TenancyAccess.role(lease, VISITOR, false));
        assertTrue(TenancyAccess.mayManage(TenancyAccess.Role.LANDLORD));
        assertFalse(TenancyAccess.mayManage(TenancyAccess.Role.TENANT));
    }
}
