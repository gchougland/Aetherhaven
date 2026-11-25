package com.hexvane.aetherhaven.geode;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.GeodeOpenPage;
import com.hypixel.hytale.assetstore.AssetStore;
import com.hypixel.hytale.assetstore.AssetUpdateQuery;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.event.EventBus;
import com.hypixel.hytale.event.IEventBus;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The owner's request: "I think I like split-and-choose, but have it give three options", on a geode screen that
 * supports both one reward and a choice of three. Everyone gets one reward until the Community Center Basement exists.
 */
class GeodeCrackTest {
    private static final String GEODE = AetherhavenConstants.ITEM_GEODE;
    private static final String IRON = "Ore_Iron", RUBY = "Rock_Gem_Ruby", CRYSTAL = "Ingredient_Crystal_Red";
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

    @BeforeAll static void assets() throws Exception {
        var field = Item.class.getDeclaredField("ASSET_STORE"); field.setAccessible(true); previousStore = field.get(null); field.set(null, new Items.Config().build());
    }

    @AfterAll static void restore() throws Exception {
        var field = Item.class.getDeclaredField("ASSET_STORE"); field.setAccessible(true); field.set(null, previousStore);
    }

    /** Records every fee asked for and refunded. */
    private static final class Purse implements GeodeCrack.Purse {
        final List<Integer> paid = new ArrayList<>();
        int refunds;
        boolean broke;
        @Override public boolean pay(int cost) { if (broke) return false; paid.add(cost); return true; }
        @Override public void refund() { refunds++; }
    }

    /** Rolls the given stacks in turn and counts the rolls. */
    private static final class Rolls implements Supplier<ItemStack> {
        final List<ItemStack> queue;
        int count;
        Rolls(ItemStack... stacks) { queue = new ArrayList<>(List.of(stacks)); }
        @Override public ItemStack get() { return queue.get(count++ % queue.size()); }
    }

    private static int count(ItemContainer bag, String item) { return bag.countItemStacks(s -> item.equals(s.getItemId())); }

    private static SimpleItemContainer bag(int slots, int geodes) {
        var bag = new SimpleItemContainer((short) slots);
        if (geodes > 0) bag.setItemStackForSlot((short) 0, new ItemStack(GEODE, geodes), false);
        return bag;
    }

    private static GeodeCrack.ContainerBag over(ItemContainer bag, List<ItemStack> dropped) {
        return new GeodeCrack.ContainerBag(bag, GEODE, dropped::add);
    }

    @Test void everyTownGetsOneInsideUntilTheBasementRewardExists() {
        assertEquals(1, GeodeChoiceRule.choices(null));
        assertEquals(1, GeodeChoiceRule.choices(new TownRecord()));
        assertEquals(3, GeodeChoiceRule.SPLIT_AND_CHOOSE);
    }

    @Test void oneInsideIsGrantedAtOnce() {
        var box = bag(4, 3);
        var purse = new Purse();
        var rolls = new Rolls(new ItemStack(IRON, 10));
        var session = new GeodeCrack(5);
        assertEquals(GeodeCrack.Outcome.OPENED, session.crack(over(box, new ArrayList<>()), purse, rolls, 1));
        assertEquals(GeodeCrack.Stage.REVEALED, session.stage());
        assertEquals(1, rolls.count);
        assertEquals(10, count(box, IRON));
        assertEquals(2, count(box, GEODE));
        assertEquals(List.of(5), purse.paid);
        // Open another: a fresh roll for the next geode.
        assertEquals(GeodeCrack.Outcome.OPENED, session.crack(over(box, new ArrayList<>()), purse, rolls, 1));
        assertEquals(2, rolls.count);
        assertEquals(1, count(box, GEODE));
    }

    @Test void threePocketsAreRolledOnceAndNeverRerolled() {
        var box = bag(6, 2);
        var rolls = new Rolls(new ItemStack(IRON, 10), new ItemStack(RUBY, 1), new ItemStack(CRYSTAL, 10), new ItemStack(IRON, 99));
        var session = new GeodeCrack(0);
        var purse = new Purse();
        assertEquals(GeodeCrack.Outcome.CHOOSE, session.crack(over(box, new ArrayList<>()), purse, rolls, 3));
        assertEquals(3, rolls.count, "three independent rolls of the same table");
        List<ItemStack> pockets = session.insides();
        assertEquals(List.of(IRON, RUBY, CRYSTAL), pockets.stream().map(ItemStack::getItemId).toList());
        assertEquals(1, count(box, GEODE), "the geode is used up when the pockets are shown");
        // Pressing crack again, or the page being drawn again, keeps the same pockets and uses nothing more.
        for (int i = 0; i < 3; i++) {
            assertEquals(GeodeCrack.Outcome.CHOOSE, session.crack(over(box, new ArrayList<>()), purse, rolls, 3));
        }
        assertEquals(3, rolls.count);
        assertEquals(pockets, session.insides());
        assertEquals(1, count(box, GEODE));
        assertEquals(List.of(0), purse.paid, "one fee per geode, not per pocket or per press");
    }

    @Test void pickingKeepsOnlyThatPocket() {
        var box = bag(6, 1);
        var session = new GeodeCrack(0);
        session.crack(over(box, new ArrayList<>()), new Purse(), new Rolls(new ItemStack(IRON, 10), new ItemStack(RUBY, 1), new ItemStack(CRYSTAL, 10)), 3);
        assertEquals(GeodeCrack.Outcome.PICKED, session.pick(1, over(box, new ArrayList<>())));
        assertEquals(1, session.picked());
        assertEquals(1, count(box, RUBY));
        assertEquals(0, count(box, IRON));
        assertEquals(0, count(box, CRYSTAL));
        assertEquals(0, count(box, GEODE));
        // A second press, or closing afterwards, changes nothing.
        assertEquals(GeodeCrack.Outcome.IGNORED, session.pick(2, over(box, new ArrayList<>())));
        assertEquals(-1, session.closeUnpicked());
        assertEquals(1, count(box, RUBY));
        assertEquals(0, count(box, CRYSTAL));
    }

    @Test void closingWithoutAPickGrantsExactlyTheFirstPocket() {
        var box = bag(6, 1);
        var dropped = new ArrayList<ItemStack>();
        var session = new GeodeCrack(0);
        session.crack(over(box, dropped), new Purse(), new Rolls(new ItemStack(IRON, 10), new ItemStack(RUBY, 1), new ItemStack(CRYSTAL, 10)), 3);
        assertEquals(0, session.closeUnpicked());
        assertEquals(-1, session.closeUnpicked(), "a second close grants nothing more");
        assertEquals(GeodeCrack.Outcome.IGNORED, session.pick(1, over(box, dropped)), "no pick after the page closed");
        assertEquals(10, count(box, IRON));
        assertEquals(0, count(box, RUBY));
        assertEquals(0, count(box, CRYSTAL));
        assertEquals(0, count(box, GEODE));
        assertTrue(dropped.isEmpty());
    }

    @Test void aFullBagIsRefusedBeforeTheGeodeOrTheFeeIsTaken() {
        // Two slots: the geodes and something else. Nothing new fits while a geode remains.
        var box = bag(2, 2);
        box.setItemStackForSlot((short) 1, new ItemStack(RUBY, 1), false);
        var purse = new Purse();
        var session = new GeodeCrack(5);
        for (int choices : new int[] {1, 3}) {
            assertEquals(GeodeCrack.Outcome.NO_ROOM, session.crack(over(box, new ArrayList<>()), purse, new Rolls(new ItemStack(IRON, 10)), choices));
            assertEquals(2, count(box, GEODE));
            assertEquals(GeodeCrack.Stage.WHOLE, session.stage());
        }
        assertEquals(List.of(), purse.paid);
        assertEquals(0, count(box, IRON));
    }

    @Test void theLastGeodeLeavesRoomForWhatWasInside() {
        // As before this screen: a bag full except for one last geode can still open it.
        var box = bag(2, 1);
        box.setItemStackForSlot((short) 1, new ItemStack(RUBY, 1), false);
        var session = new GeodeCrack(0);
        assertEquals(GeodeCrack.Outcome.OPENED, session.crack(over(box, new ArrayList<>()), new Purse(), new Rolls(new ItemStack(CRYSTAL, 1)), 1));
        assertEquals(1, count(box, CRYSTAL));
        assertEquals(0, count(box, GEODE));
    }

    @Test void noGoldUsesNothing() {
        var box = bag(4, 1);
        var purse = new Purse();
        purse.broke = true;
        var session = new GeodeCrack(5);
        assertEquals(GeodeCrack.Outcome.NO_GOLD, session.crack(over(box, new ArrayList<>()), purse, new Rolls(new ItemStack(IRON, 10)), 3));
        assertEquals(1, count(box, GEODE));
        assertEquals(0, count(box, IRON));
    }

    @Test void noGeodeMeansNoRollAndNoFee() {
        var box = bag(4, 0);
        var purse = new Purse();
        var rolls = new Rolls(new ItemStack(IRON, 10));
        assertEquals(GeodeCrack.Outcome.NO_GEODE, new GeodeCrack(5).crack(over(box, new ArrayList<>()), purse, rolls, 1));
        assertEquals(0, rolls.count);
        assertEquals(List.of(), purse.paid);
    }

    @Test void feesAreUnchangedOnBothRoutes() throws Exception {
        assertEquals(5, AetherhavenConstants.GEODE_OPEN_GOLD_COST);
        assertEquals(AetherhavenConstants.GEODE_OPEN_GOLD_COST, GeodeOpenPage.goldCost(true));
        assertEquals(0, GeodeOpenPage.goldCost(false));
        for (int choices : new int[] {1, 3}) {
            for (boolean blacksmith : new boolean[] {true, false}) {
                var purse = new Purse();
                new GeodeCrack(GeodeOpenPage.goldCost(blacksmith))
                    .crack(over(bag(6, 1), new ArrayList<>()), purse, new Rolls(new ItemStack(IRON, 10), new ItemStack(RUBY, 1), new ItemStack(CRYSTAL, 10)), choices);
                assertEquals(List.of(blacksmith ? 5 : 0), purse.paid, (blacksmith ? "Blacksmith" : "anvil") + " with " + choices + " choices");
            }
        }
        // The Blacksmith's dialogue opens the charging page; the geode anvil opens the free one.
        String dialogue = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/ui/DialoguePage.java"));
        String anvil = Files.readString(Path.of("src/main/java/com/hexvane/aetherhaven/plugin/ReputationUnlocksBootstrap.java"));
        assertTrue(dialogue.contains("new GeodeOpenPage(pr)"), "Blacksmith route");
        assertTrue(anvil.contains("new GeodeOpenPage(playerRef, false)"), "anvil route");
    }
}
