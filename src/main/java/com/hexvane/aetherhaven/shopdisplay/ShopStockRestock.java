package com.hexvane.aetherhaven.shopdisplay;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.shopspot.ShopSpotDisplayService;
import com.hexvane.aetherhaven.shopspot.ShopSpotPersistence;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.tenancy.StockChestUseInteraction;
import com.hexvane.aetherhaven.tenancy.TenancyConstants;
import com.hexvane.aetherhaven.tenancy.TenancyHooks;
import com.hexvane.aetherhaven.tenancy.TenancyService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ShopStockRestock {
    private ShopStockRestock() {}

    private record Display(ShopSpotRecord record, ShopFixtureCatalog.Fixture fixture) {
        int priority() {
            var kinds = fixture.accepts();
            return kinds.contains(ShopDisplayKinds.ANY) ? Integer.MAX_VALUE : kinds.size();
        }
    }

    private record Stock(ItemContainer slots, UUID seller, String name) {}

    static void run(World world, AetherhavenPlugin plugin) {
        var registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        var towns = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Map<UUID, List<Display>> byPlot = new HashMap<>();
        for (var record : registry.allRecords()) {
            if (!record.isPlayerControlled() || record.getPlotId() == null
                || !ChunkSectionBlockUtil.isChunkInMemory(world, record.getBlockX(), record.getBlockZ())) {
                continue;
            }
            var block = ChunkSectionBlockUtil.blockType(world, record.getBlockX(), record.getBlockY(), record.getBlockZ());
            var fixture = block == null ? null : ShopFixtureCatalog.get(block.getId());
            if (fixture != null) {
                com.hexvane.aetherhaven.shopspot.ShopFixtureSlots.prepare(registry, record, fixture);
                for (var slot : record.slots()) {
                    if (!slot.hasStock()) byPlot.computeIfAbsent(record.getPlotId(), id -> new ArrayList<>()).add(new Display(slot, fixture));
                }
            }
        }
        for (var displays : byPlot.values()) {
            var first = displays.getFirst().record();
            var town = towns.getTown(first.getTownId());
            var plot = town == null ? null : town.findPlotById(first.getPlotId());
            var stock = plot == null ? null : findStock(world, plugin, towns, town, plot);
            if (stock == null) {
                continue;
            }
            displays.sort(Comparator.comparingInt(Display::priority));
            for (var display : displays) {
                var record = display.record();
                boolean filled = com.hexvane.aetherhaven.shopspot.ShopFixtureSlots.restock(plugin.getShopPriceCatalog(),
                    display.fixture(), record, stock.slots(), stock.seller(), stock.name());
                if (filled) {
                    registry.put(record);
                    ShopSpotPersistence.save(world, plugin, registry);
                    ShopSpotDisplayService.syncDisplay(world, world.getEntityStore().getStore(), plugin, registry, record, town);
                }
            }
        }
    }

    private static Stock findStock(World world, AetherhavenPlugin plugin, TownManager towns, TownRecord town, PlotInstance plot) {
        var kind = ShopDisplays.kindOf(plugin, town, plot);
        if (kind == ShopDisplayAccess.ShopKind.RENTED && TenancyHooks.enabled()) {
            var lease = TenancyService.leaseOf(town, plot.getPlotId());
            if (lease != null && lease.getTenantUuid() != null && !lease.isEnding()) {
                return new Stock(StockChestUseInteraction.inventory(towns, town, lease), lease.getTenantUuid(), lease.getTenantName());
            }
        }
        if (kind != ShopDisplayAccess.ShopKind.PLAYER_SHOP || town.getOwnerUuid() == null) {
            return null;
        }
        var def = TenancyService.definition(plugin, plot);
        var pos = def == null ? null : TenancyService.worldPos(plot, def, def.getStockChestLocalPos());
        if (pos == null || !ChunkSectionBlockUtil.isChunkInMemory(world, pos.x, pos.z)) {
            return null;
        }
        var block = ChunkSectionBlockUtil.blockType(world, pos.x, pos.y, pos.z);
        if (block == null || !TenancyConstants.isBlock(block.getId(), TenancyConstants.STOCK_CHEST_ID)) {
            return null;
        }
        var ref = ChunkSectionBlockUtil.blockEntityRefAt(world, pos.x, pos.y, pos.z);
        var chest = ref == null || !ref.isValid() ? null
            : world.getChunkStore().getStore().getComponent(ref, ItemContainerBlock.getComponentType());
        return chest == null ? null : new Stock(chest.getItemContainer(), town.getOwnerUuid(), town.getOwnerUsername());
    }
}
