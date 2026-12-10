package com.hexvane.aetherhaven.backpack;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.windows.ItemStackContainerWindow;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.*;
import javax.annotation.Nonnull;

/**
 * {@code /ah test toolbag}: judges every Aetherhaven item against the tool bag with the real item assets, fills a real
 * bag in the player's inventory through the engine's container (which must refuse linen), checks that the tools in it
 * count as carried and that lockpicks are used up from it, then opens the bag's window. Leaves the bag in the inventory
 * with a trowel and four lockpicks. Needs two free inventory slots.
 */
public final class ToolBagCheckCommand extends AbstractPlayerCommand {
    private static final List<String> MUST_FIT=List.of("Aetherhaven_Trowel","Aetherhaven_Dig_Brush","Aetherhaven_Sounding_Rod","Aetherhaven_Building_Staff",
        "Aetherhaven_Critter_Net","Aetherhaven_Horse_Whistle","Aetherhaven_Packaging_Wand","Aetherhaven_Field_Ledger","Aetherhaven_Lockpick","Aetherhaven_Quest_Journal");
    private static final List<String> MUST_NOT=List.of("Aetherhaven_Prop_Balloons","Aetherhaven_Plot_Token_Farm","Aetherhaven_Rts_Sword",
        "Aetherhaven_Root_Remover",ToolBag.ITEM,Backpack.ITEM,"Ingredient_Fabric_Scrap_Linen");

    public ToolBagCheckCommand(){super("toolbag","Check what the tool bag accepts and fill one");setPermissionGroups("hytale:WorldEditor");}

    @Override protected void execute(@Nonnull CommandContext context,@Nonnull Store<EntityStore> store,@Nonnull Ref<EntityStore> ref,@Nonnull PlayerRef playerRef,@Nonnull World world){
        playerRef.sendMessage(Message.raw("Tool bag check: "+run(store,ref)));
    }

    private static String run(Store<EntityStore> store,Ref<EntityStore> ref){
        for(String id:MUST_FIT)if(Item.getAssetMap().getAsset(id)!=null&&!ToolBag.accepts(new ItemStack(id,1)))return "FAIL: "+id+" is not tagged for the bag";
        for(String id:MUST_NOT)if(Item.getAssetMap().getAsset(id)!=null&&ToolBag.accepts(new ItemStack(id,1)))return "FAIL: "+id+" is tagged for the bag";
        var accepted=new TreeSet<String>();
        for(var item:Item.getAssetMap().getAssetMap().values())
            if(item.getId().startsWith("Aetherhaven_")&&ToolBag.accepts(new ItemStack(item.getId(),1)))accepted.add(item.getId().substring(12));

        // Hotbar, storage and backpack only: armour and utility slots refuse the bag, and the engine writes its contents through their filters.
        var inv=InventoryComponent.getCombined(store,ref,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        if(inv==null)return "FAIL at setup: no inventory";
        short bagAt=-1;
        for(short i=0;i<inv.getCapacity();i++)if(ItemStack.isEmpty(inv.getItemStack(i))){bagAt=i;break;}
        if(bagAt<0)return "FAIL at setup: no free inventory slot";
        inv.setItemStackForSlot(bagAt,new ItemStack(ToolBag.ITEM,1));
        var config=Item.getAssetMap().getAsset(ToolBag.ITEM).getItemStackContainerConfig();
        if(config==null||config.getCapacity()!=24)return "FAIL: the bag's container config did not load";
        var bag=ItemStackItemContainer.ensureConfiguredContainer(inv,bagAt,config);
        if(bag==null)return "FAIL: the engine made no container for the bag";
        if(bag.addItemStack(new ItemStack("Ingredient_Fabric_Scrap_Linen",4)).succeeded())return "FAIL: the bag took linen";
        if(!bag.addItemStack(new ItemStack("Aetherhaven_Trowel",1)).succeeded())return "FAIL: the bag refused a trowel";
        if(!bag.addItemStack(new ItemStack("Aetherhaven_Lockpick",7)).succeeded())return "FAIL: the bag refused lockpicks";
        int looseTrowels=com.hexvane.aetherhaven.inventory.InventoryMaterials.count(inv,"Aetherhaven_Trowel");
        if(ToolBags.count(inv,"Aetherhaven_Trowel")!=looseTrowels+1)return "FAIL: the trowel in the bag does not count as carried";
        int loosePicks=com.hexvane.aetherhaven.inventory.InventoryMaterials.count(inv,"Aetherhaven_Lockpick");
        if(!ToolBags.remove(inv,"Aetherhaven_Lockpick",loosePicks+3))return "FAIL: lockpicks could not be used from the bag";
        // Read back from the bag item itself, as a fresh look at the inventory would.
        var again=ItemStackItemContainer.getContainer(inv,bagAt);
        int picksLeft=again==null?-1:com.hexvane.aetherhaven.inventory.InventoryMaterials.count(again,"Aetherhaven_Lockpick");
        if(picksLeft!=4)return "FAIL: the bag item holds "+picksLeft+" lockpicks, expected 4";

        var player=store.getComponent(ref,Player.getComponentType());
        if(player!=null)player.getPageManager().setPageWithWindows(ref,store,Page.Bench,true,new ItemStackContainerWindow(again));
        return "PASS. The bag refuses linen, keeps a trowel and lockpicks in the item, the trowel counts as carried and lockpicks are used from it. Accepted ("+accepted.size()+"): "+String.join(", ",accepted);
    }
}
