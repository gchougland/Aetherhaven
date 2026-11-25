package com.hexvane.aetherhaven.tenancy;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.post.Custody;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

/**
 * Lease end with player-placed displays: the tenant's displays go into the same custody entry as their stock, each
 * once; the displays the building came with, and anyone else's, stay. The floor is cleared only for what went to custody.
 */
class ShopDisplayLeaseEndTest {
    private static final UUID TENANT = UUID.fromString("00000000-0000-4000-8000-0000000000d4");
    private static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-0000000000e5");

    private static ShopSpotRecord display(UUID plot, int x, UUID placedBy, String item, int stock) {
        ShopSpotRecord r = new ShopSpotRecord();
        r.setSpotId(UUID.randomUUID());
        r.setWorldName("test");
        r.setBlockPosition(new Vector3i(x, 64, 0));
        r.setTownId(UUID.randomUUID());
        r.setPlotId(plot);
        r.setPlayerControlled(true);
        r.setPlacedBy(placedBy);
        if (placedBy != null) {
            r.setPlacedItemId(TenancyConstants.SHELF_ID);
        }
        if (item != null) {
            r.setItemId(item);
            r.setStock(stock);
            r.setSellerUuid(TENANT);
        }
        return r;
    }

    @Test
    void theTenantsDisplaysGoToCustodyWithTheirStockAndTheBuildingsStay() {
        var encoder = TenancyService.displayItemEncoder;
        TenancyService.displayItemEncoder = id -> "item:" + id;
        try {
            run();
        } finally {
            TenancyService.displayItemEncoder = encoder;
        }
    }

    private void run() {
        UUID plot = UUID.randomUUID();
        ShopSpotRegistry registry = new ShopSpotRegistry(null);
        ShopSpotRecord stockedShelf = display(plot, 1, TENANT, "Food_Bread", 6);
        ShopSpotRecord emptyShelf = display(plot, 2, TENANT, null, 0);
        ShopSpotRecord prefabCounter = display(plot, 3, null, "Potion_Health_Lesser", 2);
        ShopSpotRecord someoneElses = display(plot, 4, OTHER, null, 0);
        ShopSpotRecord otherPlot = display(UUID.randomUUID(), 5, TENANT, null, 0);
        for (var r : List.of(stockedShelf, emptyShelf, prefabCounter, someoneElses, otherPlot)) {
            registry.put(r);
        }
        var placed = TenancyService.placedDisplays(registry, plot, TENANT);
        assertEquals(2, placed.size(), "both displays the tenant placed on this plot, nothing else");
        assertTrue(placed.stream().allMatch(d -> TENANT.equals(d.seller())));
        var stocked = TenancyService.listings(registry, plot, TENANT);
        assertEquals(2, stocked.size(), "the stocked shelf and the prefab counter's tenant stock");

        ShopLease lease = new ShopLease(plot);
        lease.setOffer(ShopLease.OFFER_RENT);
        lease.setPrice(25);
        TenancyRules.take(lease, TENANT, "Tess", -719_000L);
        // The stock stacks need the item assets (proven on the server); here each listing stands in as one stack.
        List<TenancyReturns.Listing> goods = new ArrayList<>();
        for (var l : stocked) {
            goods.add(new TenancyReturns.Listing() {
                @Override
                public UUID seller() {
                    return l.seller();
                }

                @Override
                public List<String> stacks() {
                    return List.of("stock:" + l.record().getItemId());
                }

                @Override
                public void clear() {
                    l.clear();
                }
            });
        }
        goods.addAll(placed);
        Custody.Draft draft = TenancyReturns.draft(lease, goods, TenancyRules.EndReason.GIVEN_BACK, Map.of());
        int displayStacks = (int) draft.stacks().stream().filter(s -> s.equals("item:" + TenancyConstants.SHELF_ID)).count();
        assertEquals(2, displayStacks, "one item per display the tenant placed, each once");
        assertEquals(4, draft.stacks().size(), "two listings and two displays in the one entry");

        Custody.Entry entry = new Custody.Entry("e1", Custody.Kind.SHOP_RETURN, TENANT, null, "Tess", draft.stacks(), 0, 0,
            Custody.State.HELD, 0L, 0L, null, null, null, Map.of());
        TenancyReturns.clear(lease, entry, goods);
        assertTrue(placed.stream().allMatch(d -> d.cleared), "both displays are marked to leave the floor");
        assertFalse(stockedShelf.hasStock(), "the stock went to custody, not left on sale");
        // A replay finds the same displays only while their rows still stand; once taken out there is nothing twice.
        registry.remove(stockedShelf.getSpotId());
        registry.remove(emptyShelf.getSpotId());
        assertTrue(TenancyService.placedDisplays(registry, plot, TENANT).isEmpty());
        assertNotNull(registry.get(prefabCounter.getSpotId()), "the building's own counter stays for the next tenant");
        assertNotNull(registry.get(someoneElses.getSpotId()));
    }
}
