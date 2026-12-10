package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogMessage;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Villagers and tourists buy one player listing per visit at a player shop. No town treasury is debited; earnings go to the
 * seller's shop safe. Persistence runs on the world thread via {@link World#execute} so tick systems never write the entity
 * store directly.
 */
public final class NpcShopSpotBuyerService {
    private static final com.hypixel.hytale.logger.HytaleLogger LOGGER = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();
    public enum Result { UNAVAILABLE, DECLINED, PURCHASED;
        public boolean visitComplete() { return this != UNAVAILABLE; }
    }
    private NpcShopSpotBuyerService() {}

    /**
     * Schedules an NPC purchase attempt on the world thread. Safe to call from entity tick systems.
     */
    public static void scheduleBuyOneListing(
        @Nonnull World world,
        @Nonnull UUID townId,
        @Nonnull UUID playerShopPlotId,
        @Nonnull String buyerDisplayName,
        @Nullable UUID buyerEntityUuid
    ) {
        world.execute(() -> tryBuyOneListingOnWorldThread(world, townId, playerShopPlotId, buyerDisplayName, buyerEntityUuid));
    }

    public static boolean tryBuyOneListingOnWorldThread(
        @Nonnull World world,
        @Nonnull UUID townId,
        @Nonnull UUID playerShopPlotId,
        @Nonnull String buyerDisplayName,
        @Nullable UUID buyerEntityUuid
    ) {
        return attempt(world, townId, playerShopPlotId, buyerDisplayName, buyerEntityUuid) == Result.PURCHASED;
    }

    public static Result attempt(World world, UUID townId, UUID playerShopPlotId, String buyerDisplayName, UUID buyerEntityUuid) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return Result.UNAVAILABLE;
        }
        Store<EntityStore> store = world.getEntityStore() != null ? world.getEntityStore().getStore() : null;
        if (store == null) {
            return Result.UNAVAILABLE;
        }
        // Recheck attendance when the queued purchase executes, not when the shopper starts walking.
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.getTown(townId);
        if (town == null) {
            return Result.UNAVAILABLE;
        }
        PlotInstance plot = town.findPlotById(playerShopPlotId);
        if (plot == null || !plot.isAllowNpcShopPurchases()) {
            return Result.UNAVAILABLE;
        }
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        List<ShopSpotRecord> listings = registry.listPlayerListingsOnPlot(playerShopPlotId);
        if (listings.isEmpty()) {
            return Result.UNAVAILABLE;
        }
        ShopSpotRecord record = listings.get(ThreadLocalRandom.current().nextInt(listings.size()));
        return buy(world, plugin, store, tm, town, registry, record, playerShopPlotId, buyerDisplayName, buyerEntityUuid);
    }

    /** Schedules a purchase of the item on one display, the one the NPC walked up to. Safe from tick systems. */
    public static void scheduleBuyAt(
        @Nonnull World world,
        @Nonnull UUID townId,
        @Nonnull UUID plotId,
        @Nonnull UUID spotId,
        @Nonnull String buyerDisplayName,
        @Nullable UUID buyerEntityUuid
    ) {
        world.execute(() -> attemptAt(world, townId, plotId, spotId, buyerDisplayName, buyerEntityUuid));
    }

    /**
     * A villager or tourist standing at one display buys the item on it: that display, never another listing of the
     * shop. The money goes exactly where a player's purchase there would.
     */
    public static Result attemptAt(World world, UUID townId, UUID plotId, UUID spotId, String buyerDisplayName, UUID buyerEntityUuid) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Store<EntityStore> store = world.getEntityStore() != null ? world.getEntityStore().getStore() : null;
        if (plugin == null || store == null) {
            return Result.UNAVAILABLE;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.getTown(townId);
        PlotInstance plot = town == null ? null : town.findPlotById(plotId);
        if (plot == null || !plot.isAllowNpcShopPurchases()) {
            return Result.UNAVAILABLE;
        }
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        ShopSpotRecord record = registry.get(spotId);
        if (record == null || !plotId.equals(record.getPlotId()) || !record.isPlayerControlled() || !record.hasStock()
            || record.getSellerUuid() == null) {
            return Result.UNAVAILABLE;
        }
        return buy(world, plugin, store, tm, town, registry, record, plotId, buyerDisplayName, buyerEntityUuid);
    }

    private static Result buy(World world, AetherhavenPlugin plugin, Store<EntityStore> store, TownManager tm, TownRecord town,
                              ShopSpotRegistry registry, ShopSpotRecord record, UUID playerShopPlotId, String buyerDisplayName,
                              UUID buyerEntityUuid) {
        if (!ShopSpotOpenService.isOpen(record, town, world, store)) {
            return Result.UNAVAILABLE;
        }
        // A rented shop has no clerk: a flat chance from the shop display rules. The player shop keeps its clerk rule.
        boolean letShop = com.hexvane.aetherhaven.shopdisplay.ShopDisplays.isLetShop(town, playerShopPlotId);
        int commerce = letShop ? 0 : com.hexvane.aetherhaven.autonomy.ShopClerkWorkService.attendingSkill(store, town, playerShopPlotId);
        String itemId = record.getItemId();
        if (itemId == null || record.getStock() <= 0) {
            return Result.UNAVAILABLE;
        }
        ShopPriceEntry entry = ShopSpotPricing.entry(plugin, record);
        // Building blocks go by the stack, everything else one lot at a time.
        int buyBatches = ShopperLots.lotsToBuy(entry, itemId, record.getStock());
        int itemQty = entry.itemsForBatchCount(buyBatches);
        if (itemQty <= 0 || itemQty > record.getStock()) {
            return Result.UNAVAILABLE;
        }
        long goldPerBatch = ShopSpotPricing.goldPerBatch(plugin, record, itemId);
        long totalCost = ShopSpotPricing.totalCost(goldPerBatch, buyBatches);
        if (totalCost <= 0L) {
            return Result.UNAVAILABLE;
        }
        double roll = ThreadLocalRandom.current().nextDouble();
        boolean buys = letShop
            ? roll < com.hexvane.aetherhaven.shopdisplay.ShopDisplayRules.get().rentedShopBuyChance()
            : ShopStaffing.makesPurchase(commerce, roll);
        if (!buys) {
            LOGGER.atInfo().log("NPC shop: %s looked at %s on display %s and did not buy (roll %.2f)",
                buyerDisplayName, record.getItemId(), record.getSpotId(), roll);
            return Result.DECLINED;
        }
        ShopSpotPurchaseService.creditSellerPayout(plugin, town, record, totalCost);
        TownLogService.appendEntry(
            town,
            new TownLogEntry(
                VillagerReputationService.currentGameEpochDay(store),
                TownLogService.KEY_SHOP_SALE,
                TownLogMessage.shopSaleParams(buyerDisplayName, itemId, Integer.toString(itemQty), Long.toString(totalCost))
            )
        );
        UUID buyerUuid = buyerEntityUuid != null ? buyerEntityUuid : new UUID(0L, 0L);
        ShopSpotPurchaseService.notifySellerIfNeeded(
            record,
            buyerUuid,
            buyerDisplayName,
            ShopListingText.name(record),
            itemQty,
            totalCost,
            world
        );
        ShopListing.sold(record, itemQty);
        registry.put(record);
        ShopSpotPersistence.save(world, plugin, registry);
        com.hexvane.aetherhaven.autonomy.ShopClerkWorkService.completedSale(store,town,playerShopPlotId);
        tm.updateTown(town);
        ShopSpotDisplayService.syncDisplay(world, store, null, plugin, registry, record, town);
        LOGGER.atInfo().log("NPC shop: %s bought %s x%s for %s gold at display %s (%s,%s,%s), %s left; paid to %s",
            buyerDisplayName, itemId, itemQty, totalCost, record.getSpotId(), record.getBlockX(), record.getBlockY(),
            record.getBlockZ(), record.getStock(), letShop ? "the shop's safe" : "the seller's player-shop safe");
        return Result.PURCHASED;
    }
}
