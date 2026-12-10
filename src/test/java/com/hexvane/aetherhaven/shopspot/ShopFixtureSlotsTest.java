package com.hexvane.aetherhaven.shopspot;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hypixel.hytale.assetstore.AssetStore;
import com.hypixel.hytale.assetstore.AssetUpdateQuery;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.event.EventBus;
import com.hypixel.hytale.event.IEventBus;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3i;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * A tall shelf or weapon rack takes the same item on more than one tier or hook, each as its own stack with its own
 * price, sales and removal, and those stacks survive a save. A mannequin still wears one piece per body slot.
 */
@Tag("town")
class ShopFixtureSlotsTest {
    private static final Gson GSON = new Gson();
    private static final Path FIXTURES = Path.of("src/main/resources/Server/Aetherhaven/ShopFixtures");
    private static final UUID TOWN = UUID.randomUUID(), PLOT = UUID.randomUUID();
    private static final UUID ALICE = UUID.randomUUID(), BOB = UUID.randomUUID();
    private static final String COPPER = "Ingredient_Bar_Copper", BREAD = "Food_Bread";
    private static Object previousStore;

    private static class Items extends AssetStore<String, Item, DefaultAssetMap<String, Item>> {
        private final EventBus events = new EventBus(false);
        Items(Config config) { super(config); }
        @Override protected IEventBus getEventBus() { return events; }
        @Override public void addFileMonitor(String pack, Path path) {}
        @Override public void removeFileMonitor(Path path) {}
        @Override protected void handleRemoveOrUpdate(Set<String> removed, Map<String, Item> updated, AssetUpdateQuery query) {}
        private static class Config extends Builder<String, Item, DefaultAssetMap<String, Item>, Config> {
            Config() { super(String.class, Item.class, new DefaultAssetMap<>()); setPath("Items"); setCodec(Item.CODEC); setKeyFunction(Item::getId); }
            @Override public Items build() { return new Items(this); }
        }
    }

    // An empty item table: every item reads as small goods, which the shelf and the market table take.
    @BeforeAll static void assets() throws Exception {
        var field = Item.class.getDeclaredField("ASSET_STORE"); field.setAccessible(true);
        previousStore = field.get(null); field.set(null, new Items.Config().build());
    }

    @AfterAll static void restore() throws Exception {
        var field = Item.class.getDeclaredField("ASSET_STORE"); field.setAccessible(true); field.set(null, previousStore);
    }

    private static ShopFixtureCatalog.Fixture fixture(String blockId) throws Exception {
        return ShopFixtureCatalog.parseForTests(Files.readString(FIXTURES.resolve(blockId + ".json")));
    }

    private static ShopSpotRecord fixtureStall(ShopFixtureCatalog.Fixture fixture) {
        var root = new ShopSpotRecord();
        root.setSpotId(UUID.randomUUID()); root.setWorldName("default"); root.setBlockPosition(new Vector3i(4, 64, 2));
        root.setTownId(TOWN); root.setPlotId(PLOT); root.setPlayerControlled(true);
        root.ensureSlots(fixture.listingSlots());
        return root;
    }

    private static void list(ShopSpotRecord slot, String item, int quantity, long gold, UUID seller) {
        ShopListing.list(slot, new ItemStack(item, quantity), quantity, new ShopPriceEntry(gold, 1));
        slot.setSellerUuid(seller);
        slot.setSellerName(seller == ALICE ? "Alice" : "Bob");
    }

    @Test void aTallShelfTakesASecondStackOfAnItemItAlreadyShows() throws Exception {
        var shelf = fixture("Aetherhaven_Display_Shelf");
        var root = fixtureStall(shelf);
        var tiers = root.slots();
        assertEquals(4, tiers.size());
        list(tiers.get(0), COPPER, 10, 5, ALICE);
        // The report: a second stack of copper on another tier was refused.
        for (int i = 1; i < 4; i++) {
            assertTrue(ShopFixtureSlots.accepts(shelf, tiers.get(i), COPPER), "tier " + i + " takes more copper");
        }
        list(tiers.get(1), COPPER, 7, 6, BOB);
        list(tiers.get(2), COPPER, 3, 5, ALICE);
        assertTrue(ShopFixtureSlots.accepts(shelf, tiers.get(3), COPPER), "even a fourth stack of the same item");

        // Each stack keeps its own amount, price and seller; buying from one leaves the others alone.
        ShopListing.sold(tiers.get(1), 2);
        assertEquals(10, tiers.get(0).getStock());
        assertEquals(5, tiers.get(1).getStock());
        assertEquals(3, tiers.get(2).getStock());
        assertEquals(6, tiers.get(1).getQuote().getGoldPerBatch());
        ShopListing.sold(tiers.get(2), 3);
        assertFalse(tiers.get(2).hasStock(), "a sold out tier empties");
        assertTrue(tiers.get(0).hasStock() && tiers.get(1).hasStock());
        // Taking one stack back leaves the other on the shelf.
        assertEquals(new ItemStack(COPPER, 10), ShopListing.stack(tiers.get(0), tiers.get(0).getStock()));
        ShopListing.clear(tiers.get(0));
        assertFalse(tiers.get(0).hasStock());
        assertEquals(5, tiers.get(1).getStock());
        assertEquals(BOB, tiers.get(1).getSellerUuid());
    }

    @Test void aWeaponRackTakesTheSameToolOnTwoHooks() throws Exception {
        var rack = fixture("Aetherhaven_Weapon_Rack");
        var root = fixtureStall(rack);
        var hooks = root.slots();
        list(hooks.get(0), "Tool_Pickaxe_Iron", 1, 18, ALICE);
        assertTrue(ShopFixtureSlots.fits(rack, hooks.get(1), "Tool_Pickaxe_Iron", id -> -1));
    }

    @Test void aMannequinStillWearsOnePiecePerBodySlot() throws Exception {
        var figure = fixture("Aetherhaven_Armour_Mannequin");
        var root = fixtureStall(figure);
        var slots = root.slots();
        Map<String, Integer> body = Map.of("Armor_Iron_Head", 0, "Armor_Copper_Head", 0, "Armor_Iron_Chest", 1);
        java.util.function.ToIntFunction<String> bodySlot = id -> body.getOrDefault(id, -1);
        list(slots.get(0), "Armor_Iron_Head", 1, 30, ALICE);
        assertFalse(ShopFixtureSlots.fits(figure, slots.get(1), "Armor_Iron_Head", bodySlot), "a second helmet, same piece");
        assertFalse(ShopFixtureSlots.fits(figure, slots.get(1), "Armor_Copper_Head", bodySlot), "a second helmet, other piece");
        assertTrue(ShopFixtureSlots.fits(figure, slots.get(1), "Armor_Iron_Chest", bodySlot));
        assertFalse(ShopFixtureSlots.fits(figure, slots.get(1), COPPER, bodySlot), "not armour");
    }

    @Test void twoStacksOfTheSameItemSurviveASaveAsTwoListings() throws Exception {
        var shelf = fixture("Aetherhaven_Display_Shelf");
        var root = fixtureStall(shelf);
        list(root.slots().get(0), COPPER, 10, 5, ALICE);
        list(root.slots().get(3), COPPER, 4, 9, BOB);
        var registry = new ShopSpotRegistry(null);
        registry.put(root);
        var file = GSON.fromJson(GSON.toJson(ShopSpotWorldFile.fromRegistry(registry)), ShopSpotWorldFile.class);
        var loaded = ShopSpotWorldFile.toRecords(file);
        assertEquals(1, loaded.size(), "one fixture");
        var tiers = loaded.getFirst().slots();
        assertEquals(4, tiers.size());
        for (int i = 0; i < 4; i++) assertEquals(root.slots().get(i).getSpotId(), tiers.get(i).getSpotId());
        assertEquals(COPPER, tiers.get(0).getItemId());
        assertEquals(10, tiers.get(0).getStock());
        assertEquals(5, tiers.get(0).getQuote().getGoldPerBatch());
        assertEquals(ALICE, tiers.get(0).getSellerUuid());
        assertEquals(COPPER, tiers.get(3).getItemId());
        assertEquals(4, tiers.get(3).getStock());
        assertEquals(9, tiers.get(3).getQuote().getGoldPerBatch());
        assertEquals(BOB, tiers.get(3).getSellerUuid());
        assertFalse(tiers.get(1).hasStock() || tiers.get(2).hasStock());
        assertEquals(new ItemStack(COPPER, 4), ShopListing.stack(tiers.get(3), 4));
    }

    @Test void aVillagersShelfKeepsItsTableAndEveryListingThroughASave() throws Exception {
        var shelf = fixture("Aetherhaven_Display_Shelf");
        var root = fixtureStall(shelf);
        root.setPlayerControlled(false);
        root.setLootTableId("pyro_bombs");
        String[] goods = {"Weapon_Bomb", "Weapon_Bomb_Popberry", "Weapon_Bomb_Potion_Poison", "Aetherhaven_Mining_Bomb"};
        for (int i = 0; i < 4; i++) {
            var slot = root.slots().get(i);
            slot.setPlayerControlled(false);
            slot.setItemId(goods[i]);
            slot.setStock(10 + i);
            slot.setStockEpochDay(20_000);
        }
        root.setStockEpochDay(20_000);
        var registry = new ShopSpotRegistry(null);
        registry.put(root);
        var loaded = ShopSpotWorldFile.toRecords(GSON.fromJson(GSON.toJson(ShopSpotWorldFile.fromRegistry(registry)), ShopSpotWorldFile.class));
        assertEquals(1, loaded.size());
        var back = loaded.getFirst();
        assertFalse(back.isPlayerControlled());
        assertEquals("pyro_bombs", back.getLootTableId());
        assertEquals(20_000, back.getStockEpochDay(), "a reload does not restock the shelf a second time that day");
        assertEquals(4, back.slots().size());
        for (int i = 0; i < 4; i++) {
            assertEquals(goods[i], back.slots().get(i).getItemId());
            assertEquals(10 + i, back.slots().get(i).getStock());
        }
    }

    @Test void aShelfSavedBeforeThisChangeLoadsUnchanged() {
        String old = """
            {"spots":[{"spotId":"11111111-1111-1111-1111-111111111111","worldName":"default","blockX":4,"blockY":64,"blockZ":2,
              "townId":"%1$s","plotId":"%2$s","playerControlled":true,"lootTableId":"","itemId":"Food_Bread","stock":6,
              "stockEpochDay":-9223372036854775808,"sellerUuid":"%3$s","sellerName":"Alice","placedItemId":"Aetherhaven_Display_Shelf",
              "extraSlots":[
                {"spotId":"22222222-2222-2222-2222-222222222222","worldName":"default","blockX":4,"blockY":64,"blockZ":2,
                 "townId":"%1$s","plotId":"%2$s","playerControlled":true,"lootTableId":"","itemId":"Ingredient_Bar_Copper","stock":8,
                 "stockEpochDay":-9223372036854775808,"quoteGold":5,"quoteBatch":1,"sellerUuid":"%3$s","sellerName":"Alice"},
                {"spotId":"33333333-3333-3333-3333-333333333333","worldName":"default","blockX":4,"blockY":64,"blockZ":2,
                 "townId":"%1$s","plotId":"%2$s","playerControlled":true,"lootTableId":"","stock":0,"stockEpochDay":-9223372036854775808},
                {"spotId":"44444444-4444-4444-4444-444444444444","worldName":"default","blockX":4,"blockY":64,"blockZ":2,
                 "townId":"%1$s","plotId":"%2$s","playerControlled":true,"lootTableId":"","stock":0,"stockEpochDay":-9223372036854775808}
              ]}]}""".formatted(TOWN, PLOT, ALICE);
        var loaded = ShopSpotWorldFile.toRecords(GSON.fromJson(old, ShopSpotWorldFile.class));
        var tiers = loaded.getFirst().slots();
        assertEquals(4, tiers.size());
        assertEquals(BREAD, tiers.get(0).getItemId());
        assertEquals(6, tiers.get(0).getStock());
        assertEquals(COPPER, tiers.get(1).getItemId());
        assertEquals(8, tiers.get(1).getStock());
        assertEquals(5, tiers.get(1).getQuote().getGoldPerBatch());
        assertFalse(tiers.get(2).hasStock() || tiers.get(3).hasStock());
        assertEquals(UUID.fromString("33333333-3333-3333-3333-333333333333"), tiers.get(2).getSpotId());
        assertEquals("Aetherhaven_Display_Shelf", tiers.get(0).getPlacedItemId());
    }

    @Test void theStockChestFillsNewGoodsFirstAndRepeatsAnItemOnlyWhenNothingElseIsLeft() throws Exception {
        var shelf = fixture("Aetherhaven_Display_Shelf");
        var root = fixtureStall(shelf);
        var tiers = root.slots();
        var chest = new SimpleItemContainer((short) 3);
        chest.setItemStackForSlot((short) 0, new ItemStack(COPPER, 10), false);
        chest.setItemStackForSlot((short) 1, new ItemStack(COPPER, 12), false);
        chest.setItemStackForSlot((short) 2, new ItemStack(BREAD, 5), false);
        var prices = ShopPriceCatalog.parseJson("{\"prices\":{\"" + COPPER + "\":5,\"" + BREAD + "\":2}}");
        assertTrue(ShopFixtureSlots.restock(prices, shelf, tiers.get(0), chest, ALICE, "Alice"));
        assertTrue(ShopFixtureSlots.restock(prices, shelf, tiers.get(1), chest, ALICE, "Alice"));
        assertEquals(COPPER, tiers.get(0).getItemId());
        assertEquals(BREAD, tiers.get(1).getItemId(), "bread before a second stack of copper");
        assertTrue(ShopFixtureSlots.restock(prices, shelf, tiers.get(2), chest, ALICE, "Alice"));
        assertEquals(COPPER, tiers.get(2).getItemId(), "the second copper stack once nothing else is left");
        assertEquals(10, tiers.get(0).getStock());
        assertEquals(12, tiers.get(2).getStock());
        assertFalse(ShopFixtureSlots.restock(prices, shelf, tiers.get(3), chest, ALICE, "Alice"), "the chest is empty");
    }
}
