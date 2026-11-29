package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.museum.MuseumStacks;
import com.hexvane.aetherhaven.shopspot.ShopSpotPurchaseService;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.windows.ContainerWindow;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenContainerInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The Stock Chest: the tenant's spare stock. Its slots live on the lease record, not in the block, so a lease that
 * ends while the shop's chunk is unloaded still hands every stack back (design A.6). Saved with the town on every
 * change. Only the tenant may open it (the territory guard refuses everyone else, the landlord included).
 */
public final class StockChestUseInteraction extends OpenContainerInteraction {
    public static final int SLOTS = 18;
    @Nonnull
    public static final com.hypixel.hytale.codec.builder.BuilderCodec<StockChestUseInteraction> CODEC =
        com.hypixel.hytale.codec.builder.BuilderCodec
            .builder(StockChestUseInteraction.class, StockChestUseInteraction::new, OpenContainerInteraction.CODEC)
            .documentation("Shops for rent: the tenant's Stock Chest.")
            .build();

    @Override
    protected void interactWithBlock(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> commandBuffer,
                                     @Nonnull InteractionType type, @Nonnull InteractionContext context,
                                     @Nullable ItemStack itemInHand, @Nonnull ChunkGrid chunkGrid, @Nonnull Vector3i targetBlock,
                                     @Nonnull CooldownHandler cooldownHandler) {
        context.getState().state = InteractionState.Failed;
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Ref<EntityStore> ref = context.getEntity();
        if (plugin == null || ref == null || type != InteractionType.Use) {
            return;
        }
        Store<EntityStore> store = commandBuffer.getStore();
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        Player player = store.getComponent(ref, Player.getComponentType());
        if (uc == null || pr == null || player == null) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownContainingBlock(world.getName(), targetBlock.x, targetBlock.z);
        PlotInstance plot = town == null ? null : TenancyService.plotAt(town, targetBlock.x, targetBlock.y, targetBlock.z);
        TenancyService.Site site = plot == null || !TenancyHooks.enabled() ? null : TenancyService.site(plugin, town, plot);
        if ((site == null || site.lease().hasPlacedSign() && !site.lease().hasTenant()) && plot != null && ShopSpotPurchaseService.isPlayerShopPlot(plugin, town, plot.getPlotId())) {
            if (!town.playerCanOpenContainers(uc.getUuid())) {
                TenancyHooks.tell(pr, "chest.notAllowed", NotificationStyle.Warning);
                return;
            }
            context.getState().state = InteractionState.Finished;
            super.interactWithBlock(world, commandBuffer, type, context, itemInHand, chunkGrid, targetBlock, cooldownHandler);
            return;
        }
        if (site == null || !site.lease().isTenant(uc.getUuid()) || site.lease().isEnding()) {
            TenancyHooks.tell(pr, "chest.notTenant", NotificationStyle.Warning);
            return;
        }
        ShopLease lease = site.lease();
        SimpleItemContainer box = inventory(tm, town, lease);
        LIVE.put(lease, new java.lang.ref.WeakReference<>(box));
        UiSoundEffects.play3d(commandBuffer, TenancyConstants.SOUND_STOCK_CHEST, targetBlock.x + 0.5, targetBlock.y + 0.5, targetBlock.z + 0.5);
        player.getPageManager().setPageWithWindows(ref, store, Page.Bench, true, new ContainerWindow(box));
        context.getState().state = InteractionState.Finished;
    }

    /** Restocking and an open chest window must draw from the same slots. */
    public static SimpleItemContainer inventory(TownManager tm, TownRecord town, ShopLease lease) {
        var window = LIVE.get(lease);
        SimpleItemContainer open = window == null ? null : window.get();
        if (open != null) {
            return open;
        }
        var tenant = lease.getTenantUuid();
        SimpleItemContainer box = new SimpleItemContainer((short) SLOTS);
        List<String> saved = lease.stockChest();
        for (short i = 0; i < Math.min(SLOTS, saved.size()); i++) {
            ItemStack stack = MuseumStacks.decode(saved.get(i));
            if (stack != null) {
                box.setItemStackForSlot(i, stack);
            }
        }
        box.registerChangeEvent(event -> {
            if (!lease.isTenant(tenant) || lease.isEnding()) {
                return;
            }
            List<String> slots = lease.stockChest();
            slots.clear();
            for (short i = 0; i < box.getCapacity(); i++) {
                ItemStack s = box.getItemStack(i);
                slots.add(ItemStack.isEmpty(s) ? null : MuseumStacks.encode(s));
            }
            tm.updateTown(town);
        });
        return box;
    }

    /** The chest windows open now, by plot: a lease that ends takes what is in them, so a window can never keep goods. */
    private static final java.util.Map<ShopLease, java.lang.ref.WeakReference<SimpleItemContainer>> LIVE =
        java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * Called when a lease starts to end, after it is frozen: whatever an open window holds becomes the lease's chest
     * (so it goes to custody), and the window is emptied. World thread.
     */
    static void drainLive(@Nonnull ShopLease lease) {
        var window = LIVE.remove(lease);
        SimpleItemContainer box = window == null ? null : window.get();
        if (box == null) {
            return;
        }
        List<String> slots = lease.stockChest();
        slots.clear();
        for (short i = 0; i < box.getCapacity(); i++) {
            ItemStack s = box.getItemStack(i);
            slots.add(ItemStack.isEmpty(s) ? null : MuseumStacks.encode(s));
        }
        box.clear();
    }

    @Override
    protected void simulateInteractWithBlock(@Nonnull InteractionType interactionType, @Nonnull InteractionContext context,
                                             @Nullable ItemStack itemStack, @Nonnull World world, @Nonnull ChunkGrid chunkGrid, @Nonnull Vector3i block) {}
}
