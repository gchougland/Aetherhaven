package com.hexvane.aetherhaven.lockpick;

import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/**
 * {@code /ah test lockpickpage}: opens the lock page of the strongbox the caller holds, or else of the first one in their
 * pack, exactly as using the box does. A fixture for looking at the page; it changes nothing by itself.
 */
public final class LockpickPageTestCommand extends AbstractPlayerCommand {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public LockpickPageTestCommand() {
        super("lockpickpage", "Open the strongbox lock page for the box you carry");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(
        @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef,
        @Nonnull World world
    ) {
        StrongboxTier tier = null;
        ItemStack hand = InventoryComponent.getItemInHand(store, ref);
        if (hand != null && !hand.isEmpty()) {
            tier = LockpickCatalog.get().byItem(hand.getItemId());
        }
        ItemContainer pack = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        if (tier == null && pack != null) {
            for (StrongboxTier candidate : LockpickCatalog.get().tiers()) {
                if (InventoryMaterials.count(pack, candidate.itemId()) > 0) {
                    tier = candidate;
                    break;
                }
            }
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        String text;
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.LOCKPICKING)) {
            text = "Lockpick page check: FAIL at feature: the Lockpicking pack is not loaded";
        } else if (tier == null || player == null) {
            text = "Lockpick page check: FAIL at fixture: carry a strongbox first";
        } else {
            player.getPageManager().openCustomPage(ref, store, new LockpickPage(playerRef, tier.id()));
            text = "Lockpick page check: PASS. Opened the " + tier.name() + " lock page.";
        }
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log(text);
    }
}
