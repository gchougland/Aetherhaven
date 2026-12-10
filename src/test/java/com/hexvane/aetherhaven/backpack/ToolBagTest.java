package com.hexvane.aetherhaven.backpack;

import static org.junit.jupiter.api.Assertions.*;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.util.Map;
import org.junit.jupiter.api.*;

@Tag("town")
class ToolBagTest {
    @BeforeAll static void assets() throws Exception { BackpackTest.assets(); }
    @AfterAll static void restore() throws Exception { BackpackTest.restore(); }

    @Test void onlyTheTagLetsAnItemIn(){
        assertTrue(ToolBag.accepts(Map.of(ToolBag.TAG,new String[]{"Allow"},"Type",new String[]{"Tool"})));
        assertFalse(ToolBag.accepts(Map.of("Type",new String[]{"Tool"},"Family",new String[]{"Aetherhaven"})),"Untagged tools stay out");
        assertFalse(ToolBag.accepts(Map.of(ToolBag.TAG,new String[]{"Deny"})));
        assertFalse(ToolBag.accepts((Map<String,String[]>)null));
    }
    @Test void recognisesTheBagAndItsRarityCopy(){
        assertTrue(ToolBag.isToolBag(new ItemStack(ToolBag.ITEM,1)));
        assertTrue(ToolBag.isToolBag(new ItemStack("Ascendium_Rare__"+ToolBag.ITEM,1)));
        assertFalse(ToolBag.isToolBag(new ItemStack(Backpack.ITEM,1)));
        assertFalse(ToolBag.isToolBag(null));
    }
    @Test void toolsInABagCountAndAreUsedFromItLast(){
        var inv=new SimpleItemContainer((short)3);
        BackpackTest.put(inv,0,new ItemStack(ToolBag.ITEM,1));
        BackpackTest.put(inv,1,new ItemStack("test",2));
        var bag=ItemStackItemContainer.ensureContainer(inv,(short)0,(short)24);
        assertTrue(bag.addItemStack(new ItemStack("test",5)).succeeded());
        assertEquals(7,ToolBags.count(inv,"test"),"Carried loose and in the bag");
        assertTrue(ToolBags.has(inv,"test"));
        assertFalse(ToolBags.remove(inv,"test",8),"Takes nothing unless all of it is there");
        assertEquals(7,ToolBags.count(inv,"test"));
        assertTrue(ToolBags.remove(inv,"test",3));
        assertTrue(ItemStack.isEmpty(inv.getItemStack((short)1)),"The loose ones go first");
        assertEquals(4,ToolBags.count(inv,"test"),"The rest came out of the bag, and the bag item says so");
        assertFalse(ToolBags.has(new SimpleItemContainer((short)1),"test"));
    }
    @Test void aBagNeverOpenedHoldsNothing(){
        var inv=new SimpleItemContainer((short)1);
        BackpackTest.put(inv,0,new ItemStack(ToolBag.ITEM,1));
        assertTrue(ToolBags.bags(inv).isEmpty());
        assertEquals(0,ToolBags.count(inv,"test"));
    }
}
