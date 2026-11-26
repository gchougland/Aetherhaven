package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.shop.VillagerBuying;
import com.hexvane.aetherhaven.ui.VillagerBuyPage;
import com.hypixel.hytale.assetstore.AssetStore;
import com.hypixel.hytale.assetstore.AssetUpdateQuery;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.event.EventBus;
import com.hypixel.hytale.event.IEventBus;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Selling to a villager: who buys what, and that a sale takes the items, pays once and never pays a stale price. */
class VillagerBuyersTest {
    private static final String ROLE = "Test_Naturalist";
    private static final String JAR = "Test_Jar_Moth";
    private static final String ROCK = "Rock_Stone";

    private static Object previousStore;

    /** An empty item store, as the alchemy tests use: a stack can then be made of an id no pack defines. */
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

    @BeforeAll
    static void assets() throws Exception {
        var field = Item.class.getDeclaredField("ASSET_STORE");
        field.setAccessible(true);
        previousStore = field.get(null);
        field.set(null, new Items.Config().build());
    }

    @AfterAll
    static void restore() throws Exception {
        var field = Item.class.getDeclaredField("ASSET_STORE");
        field.setAccessible(true);
        field.set(null, previousStore);
    }

    @AfterEach
    void clear() {
        VillagerBuyers.clearForTests();
    }

    private static void buysJarsFor(int price) {
        VillagerBuyers.register(ROLE, stack -> JAR.equals(stack.getItemId()) ? OptionalInt.of(price) : OptionalInt.empty());
    }

    private static SimpleItemContainer bag(ItemStack... stacks) {
        SimpleItemContainer bag = new SimpleItemContainer((short) 6);
        for (int i = 0; i < stacks.length; i++) {
            if (stacks[i] != null) {
                bag.setItemStackForSlot((short) i, stacks[i], false);
            }
        }
        return bag;
    }

    @Test
    void withNothingRegisteredNobodyBuysAnything() {
        assertFalse(VillagerBuyers.hasBuyer(ROLE));
        assertFalse(VillagerBuyers.hasBuyer(null));
        assertTrue(VillagerBuyers.price(ROLE, new ItemStack(JAR, 1)).isEmpty());
        assertTrue(VillagerBuying.offers(ROLE, bag(new ItemStack(JAR, 3))).isEmpty());
    }

    @Test
    void aPricerAnswersForItsRoleOnlyAndCanBeTakenOut() {
        AddonRegistration registration = VillagerBuyers.register(ROLE, stack -> OptionalInt.of(5));
        assertTrue(VillagerBuyers.hasBuyer(ROLE));
        assertTrue(VillagerBuyers.hasBuyer(" " + ROLE + " "));
        assertFalse(VillagerBuyers.hasBuyer("Other_Role"));
        assertEquals(OptionalInt.of(5), VillagerBuyers.price(ROLE, new ItemStack(JAR, 1)));
        assertTrue(VillagerBuyers.price("Other_Role", new ItemStack(JAR, 1)).isEmpty());
        assertTrue(VillagerBuyers.price(ROLE, null).isEmpty());

        registration.unregister();
        registration.unregister();
        assertFalse(VillagerBuyers.hasBuyer(ROLE));
        assertTrue(VillagerBuyers.price(ROLE, new ItemStack(JAR, 1)).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> VillagerBuyers.register(" ", stack -> OptionalInt.of(1)));
    }

    @Test
    void zeroNegativeEmptyNullAndThrowingPricersMeanNotBought() {
        VillagerBuyers.register(ROLE, stack -> OptionalInt.of(0));
        VillagerBuyers.register(ROLE, stack -> OptionalInt.of(-4));
        VillagerBuyers.register(ROLE, stack -> null);
        VillagerBuyers.register(ROLE, stack -> { throw new IllegalStateException("boom"); });
        assertTrue(VillagerBuyers.price(ROLE, new ItemStack(JAR, 1)).isEmpty());
        // A later addon that does price it is still asked: one broken addon does not stop another.
        VillagerBuyers.register(ROLE, stack -> OptionalInt.of(7));
        assertEquals(OptionalInt.of(7), VillagerBuyers.price(ROLE, new ItemStack(JAR, 1)));
    }

    @Test
    void theOffersAreTheStacksTheVillagerBuysAndNeverTheCoins() {
        VillagerBuyers.register(ROLE, stack -> OptionalInt.of(5));
        SimpleItemContainer bag =
            bag(new ItemStack(JAR, 3), null, new ItemStack(GoldCoinPayment.coinItemId(), 40), new ItemStack(ROCK, 2));
        List<VillagerBuying.Offer> offers = VillagerBuying.offers(ROLE, bag);
        assertEquals(2, offers.size());
        assertEquals(0, offers.get(0).slot());
        assertEquals(3, offers.get(0).count());
        assertEquals(15L, offers.get(0).total());
        assertEquals(3, offers.get(1).slot());
        assertEquals(25L, VillagerBuying.worth(offers));
    }

    @Test
    void sellingOneTakesOneItemAndPaysItsPrice() {
        buysJarsFor(5);
        ItemStack jars = new ItemStack(JAR, 3);
        SimpleItemContainer bag = bag(jars);
        List<Long> paid = new ArrayList<>();
        VillagerBuying.Sale sale = VillagerBuying.sell(ROLE, bag, (short) 0, jars, 1, gold -> paid.add(gold));
        assertEquals(VillagerBuying.Result.SOLD, sale.result());
        assertEquals(1, sale.items());
        assertEquals(5L, sale.gold());
        assertEquals(List.of(5L), paid);
        assertEquals(2, bag.getItemStack((short) 0).getQuantity());
    }

    @Test
    void aSaleHandsBackOneItemForEachItemSold() {
        VillagerBuyers.register(ROLE, stack -> JAR.equals(stack.getItemId()) ? OptionalInt.of(5) : OptionalInt.empty(),
            stack -> new ItemStack("Empty_Jar", 1));
        ItemStack jars = new ItemStack(JAR, 3);
        SimpleItemContainer bag = bag(jars);
        List<ItemStack> back = new ArrayList<>();
        VillagerBuying.Sale sale = VillagerBuying.sell(ROLE, bag, (short) 0, jars, 2, gold -> true, back::add);
        assertEquals(VillagerBuying.Result.SOLD, sale.result());
        assertEquals(1, back.size());
        assertEquals("Empty_Jar", back.get(0).getItemId());
        assertEquals(2, back.get(0).getQuantity());
        assertEquals(2, sale.givenBack().getQuantity());
    }

    @Test
    void nothingIsHandedBackWhenTheCoinsCannotBePaidOrNothingIsRegistered() {
        VillagerBuyers.register(ROLE, stack -> OptionalInt.of(5), stack -> new ItemStack("Empty_Jar", 1));
        ItemStack jars = new ItemStack(JAR, 3);
        SimpleItemContainer bag = bag(jars);
        List<ItemStack> back = new ArrayList<>();
        assertEquals(VillagerBuying.Result.NO_ROOM, VillagerBuying.sell(ROLE, bag, (short) 0, jars, 2, gold -> false, back::add).result());
        assertTrue(back.isEmpty());
        assertEquals(3, bag.getItemStack((short) 0).getQuantity());

        VillagerBuyers.clearForTests();
        buysJarsFor(5);
        VillagerBuying.Sale plain = VillagerBuying.sell(ROLE, bag, (short) 0, jars, 1, gold -> true, back::add);
        assertEquals(VillagerBuying.Result.SOLD, plain.result());
        assertTrue(back.isEmpty());
        assertEquals(null, plain.givenBack());
    }

    @Test
    void aGivenBackRuleThatThrowsStillSellsAndGivesNothing() {
        VillagerBuyers.register(ROLE, stack -> OptionalInt.of(5), stack -> {
            throw new IllegalStateException("addon bug");
        });
        ItemStack jars = new ItemStack(JAR, 1);
        SimpleItemContainer bag = bag(jars);
        List<ItemStack> back = new ArrayList<>();
        assertEquals(VillagerBuying.Result.SOLD, VillagerBuying.sell(ROLE, bag, (short) 0, jars, 1, gold -> true, back::add).result());
        assertTrue(back.isEmpty());
    }

    @Test
    void sellingAStackEmptiesTheSlotAndAsksForNoMoreThanIsThere() {
        buysJarsFor(5);
        ItemStack jars = new ItemStack(JAR, 3);
        SimpleItemContainer bag = bag(jars);
        List<Long> paid = new ArrayList<>();
        VillagerBuying.Sale sale = VillagerBuying.sell(ROLE, bag, (short) 0, jars, 99, gold -> paid.add(gold));
        assertEquals(3, sale.items());
        assertEquals(List.of(15L), paid);
        assertTrue(ItemStack.isEmpty(bag.getItemStack((short) 0)));
    }

    @Test
    void aSlotThatChangedSinceThePageWasDrawnIsNotSold() {
        buysJarsFor(5);
        ItemStack shown = new ItemStack(JAR, 3);
        SimpleItemContainer bag = bag(new ItemStack(ROCK, 3));
        List<Long> paid = new ArrayList<>();
        assertEquals(VillagerBuying.Result.CHANGED, VillagerBuying.sell(ROLE, bag, (short) 0, shown, 3, gold -> paid.add(gold)).result());
        assertEquals(VillagerBuying.Result.CHANGED, VillagerBuying.sell(ROLE, bag, (short) 1, shown, 3, gold -> paid.add(gold)).result());
        assertEquals(VillagerBuying.Result.CHANGED, VillagerBuying.sell(ROLE, bag, (short) 40, shown, 3, gold -> paid.add(gold)).result());
        assertEquals(VillagerBuying.Result.CHANGED, VillagerBuying.sell(ROLE, bag, (short) -1, shown, 3, gold -> paid.add(gold)).result());
        // Fewer in the slot than the page showed is a change too: the player is shown the new count first.
        SimpleItemContainer fewer = bag(new ItemStack(JAR, 2));
        assertEquals(VillagerBuying.Result.CHANGED, VillagerBuying.sell(ROLE, fewer, (short) 0, shown, 3, gold -> paid.add(gold)).result());
        assertTrue(paid.isEmpty());
        assertEquals(3, bag.getItemStack((short) 0).getQuantity());
        assertEquals(2, fewer.getItemStack((short) 0).getQuantity());
    }

    @Test
    void thePriceIsAskedAgainAtTheSale() {
        int[] price = {5};
        VillagerBuyers.register(ROLE, stack -> price[0] > 0 ? OptionalInt.of(price[0]) : OptionalInt.empty());
        ItemStack jars = new ItemStack(JAR, 2);
        SimpleItemContainer bag = bag(jars);
        assertEquals(10L, VillagerBuying.offers(ROLE, bag).get(0).total());
        price[0] = 2;
        List<Long> paid = new ArrayList<>();
        assertEquals(4L, VillagerBuying.sell(ROLE, bag, (short) 0, jars, 2, gold -> paid.add(gold)).gold());
        assertEquals(List.of(4L), paid);
        // And when the villager stops buying it, nothing is taken.
        ItemStack more = new ItemStack(JAR, 2);
        SimpleItemContainer second = bag(more);
        price[0] = 0;
        assertEquals(VillagerBuying.Result.CHANGED, VillagerBuying.sell(ROLE, second, (short) 0, more, 2, gold -> paid.add(gold)).result());
        assertEquals(2, second.getItemStack((short) 0).getQuantity());
    }

    @Test
    void whenTheCoinsDoNotFitTheItemsComeBack() {
        buysJarsFor(5);
        ItemStack jars = new ItemStack(JAR, 3);
        SimpleItemContainer bag = bag(jars);
        VillagerBuying.Sale sale = VillagerBuying.sell(ROLE, bag, (short) 0, jars, 2, gold -> false);
        assertEquals(VillagerBuying.Result.NO_ROOM, sale.result());
        assertEquals(0, sale.items());
        assertEquals(0L, sale.gold());
        assertEquals(jars, bag.getItemStack((short) 0));
        assertEquals(3, bag.getItemStack((short) 0).getQuantity());
    }

    @Test
    void goldIsCountedWithoutOverflow() {
        assertEquals(4_611_686_014_132_420_609L, VillagerBuying.gold(Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertEquals(0L, VillagerBuying.gold(-3, 5));
    }

    @Test
    void theTownLogLineCarriesWhatTheLogNeedsToNameTheItem() {
        var params = VillagerBuyPage.logParams("Gib", "Fennimore", JAR, 3, 15);
        assertEquals("Gib", params.get("player"));
        assertEquals("Fennimore", params.get("villager"));
        assertEquals("3", params.get("count"));
        assertEquals("15", params.get("gold"));
        assertEquals(JAR, params.get("_itemId"));
        assertTrue(VillagerBuyPage.KEY_LOG.startsWith("aetherhaven_shop."));
    }
}
