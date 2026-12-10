package com.hexvane.aetherhaven.backpack;

import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * Tools carried in a tool bag count as carried. Use these where the mod asks whether the player has one of its tools, or
 * uses one up; material costs keep using the plain inventory.
 */
public final class ToolBags {
    private ToolBags(){}

    /** The containers of every tool bag in this inventory that has been opened at least once. */
    @Nonnull
    public static List<ItemContainer> bags(@Nonnull ItemContainer inventory){
        var bags=new ArrayList<ItemContainer>();
        for(short i=0;i<inventory.getCapacity();i++){
            if(!ToolBag.isToolBag(inventory.getItemStack(i)))continue;
            var bag=ItemStackItemContainer.getContainer(inventory,i);
            if(bag!=null)bags.add(bag);
        }
        return bags;
    }

    /** How many of an item the player carries, in the inventory and in every tool bag in it. */
    public static int count(@Nonnull ItemContainer inventory,@Nonnull String itemId){
        int n=InventoryMaterials.count(inventory,itemId);
        for(var bag:bags(inventory))n+=InventoryMaterials.count(bag,itemId);
        return n;
    }

    public static boolean has(@Nonnull ItemContainer inventory,@Nonnull String itemId){return count(inventory,itemId)>0;}

    /**
     * Takes {@code amount} of an item, from the inventory first and then from the tool bags. Takes nothing unless all of
     * it is there.
     */
    public static boolean remove(@Nonnull ItemContainer inventory,@Nonnull String itemId,int amount){
        if(amount<=0)return true;
        if(count(inventory,itemId)<amount)return false;
        int left=amount;
        int loose=Math.min(left,InventoryMaterials.count(inventory,itemId));
        if(loose>0&&inventory.removeItemStack(new ItemStack(itemId,loose)).succeeded())left-=loose;
        for(var bag:bags(inventory)){
            if(left<=0)break;
            int here=Math.min(left,InventoryMaterials.count(bag,itemId));
            if(here>0&&bag.removeItemStack(new ItemStack(itemId,here)).succeeded())left-=here;
        }
        return left<=0;
    }
}
