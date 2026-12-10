package com.hexvane.aetherhaven.shopspot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hypixel.hytale.protocol.DrawType;
import org.junit.jupiter.api.Test;

class ShopperLotsTest {
    @Test void aShopperBuyingDirtTakesAWholeStack() {
        // 10 dirt for 1 gold, 3 stacks of 100 on the shelf: one purchase is 10 lots, 100 dirt for 10 gold.
        int lots = ShopperLots.lotsToBuy(10, 300, 100);
        assertEquals(10, lots);
        assertEquals(100, new ShopPriceEntry(1, 10).itemsForBatchCount(lots));
        assertEquals(10L, ShopSpotPricing.totalCost(1, lots));
    }

    @Test void lessThanAStackLeftIsBoughtWhole() {
        assertEquals(4, ShopperLots.lotsToBuy(10, 40, 100), "the last 40 dirt sell together");
        assertEquals(4, ShopperLots.lotsToBuy(10, 45, 100), "only whole lots are ever sold");
        assertEquals(0, ShopperLots.lotsToBuy(10, 9, 100), "less than one lot is not for sale");
    }

    @Test void aStackThatIsNotAWholeNumberOfLotsRoundsDown() {
        assertEquals(4, ShopperLots.lotsToBuy(25, 1000, 100));
        assertEquals(3, ShopperLots.lotsToBuy(30, 1000, 100), "never more than one stack");
        assertEquals(1, ShopperLots.lotsToBuy(64, 1000, 50), "a lot bigger than a stack is still one lot");
    }

    @Test void furnitureAndOtherItemsStillGoOneLotAtATime() {
        assertEquals(1, ShopperLots.lotsToBuy(1, 300, 0));
        assertEquals(1, ShopperLots.lotsToBuy(10, 300, 0));
    }

    @Test void blocksGoByTheStackAndFurnitureNever() {
        assertTrue(ShopperLots.soldByTheStack(new String[] {"Blocks.Soils"}, DrawType.Cube));
        assertTrue(ShopperLots.soldByTheStack(new String[] {"Blocks.Plants"}, DrawType.Model), "filed under Blocks");
        assertTrue(ShopperLots.soldByTheStack(null, DrawType.Cube), "an uncategorised cube block");
        assertFalse(ShopperLots.soldByTheStack(new String[] {"Furniture.Beds"}, DrawType.Model));
        assertFalse(ShopperLots.soldByTheStack(new String[] {"Blocks.Wood", "Furniture.Doors"}, DrawType.Model),
            "a furniture category wins");
        assertFalse(ShopperLots.soldByTheStack(new String[] {"Furniture.Containers"}, DrawType.Cube), "a cube chest");
        assertFalse(ShopperLots.soldByTheStack(new String[] {"Aetherhaven.All"}, DrawType.Model),
            "an uncategorised model is treated as furniture");
    }
}
