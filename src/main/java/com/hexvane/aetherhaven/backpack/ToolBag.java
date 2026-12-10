package com.hexvane.aetherhaven.backpack;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Map;

/**
 * A canvas bag that carries Aetherhaven's tools. The bag is the engine's own item container: its item JSON opens it with
 * {@code OpenItemStackContainer} and lets in only items tagged {@code AetherhavenToolBag: Allow}, and the engine keeps
 * what it holds inside the bag item. Other mods can let their tools in with the same tag.
 */
public final class ToolBag {
    public static final String ITEM="Aetherhaven_Tool_Bag", TAG="AetherhavenToolBag", ALLOW="Allow";
    private ToolBag(){}

    /** Crafted items may be renamed to a rarity copy that ends in {@code __} and the original id. */
    static String baseId(String itemId){
        if(itemId==null)return "";
        int cut=itemId.lastIndexOf("__");
        return cut<0?itemId:itemId.substring(cut+2);
    }
    public static boolean isToolBag(ItemStack stack){
        return !ItemStack.isEmpty(stack)&&ITEM.equals(baseId(stack.getItemId()));
    }
    /** The same rule the bag's container filter applies: the item carries the tag. */
    static boolean accepts(Map<String,String[]> tags){
        var values=tags==null?null:tags.get(TAG);
        if(values==null)return false;
        for(var v:values)if(ALLOW.equals(v))return true;
        return false;
    }
    public static boolean accepts(ItemStack stack){
        if(ItemStack.isEmpty(stack))return false;
        Item item=stack.getItem();
        return item!=null&&item.getData()!=null&&accepts(item.getData().getRawTags());
    }
}
