package com.hexvane.aetherhaven.geode;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One player's geode opening session, kept by the open page. No world access here: the page hands in the bag, the purse
 * and the loot roll, so every rule can be tested on a plain container.
 *
 * <p>Cracking rolls every inside first, refuses before anything is spent when the bag could not take one of them, then
 * takes the fee and the geode. With one inside it is granted at once. With three, the first is put in the bag straight
 * away and the rolled three stay here: picking another swaps it for the first, closing the page keeps the first, and
 * nothing is ever rolled again for that geode. Because the first is already in the bag, a page that closes for any
 * reason (even a disconnect) grants exactly one inside and loses nothing.
 */
public final class GeodeCrack {
    public enum Stage { WHOLE, REVEALED, CHOOSING, PICKED }

    public enum Outcome { OPENED, CHOOSE, PICKED, NO_GEODE, NO_ROOM, NO_GOLD, NO_LOOT, IGNORED }

    /** The player's bag as the session needs it. */
    public interface Bag {
        int geodes();

        /** Whether this stack would fit once one geode has left the bag. */
        boolean fits(@Nonnull ItemStack stack);

        boolean takeGeode();

        void returnGeode();

        boolean give(@Nonnull ItemStack stack);

        boolean take(@Nonnull ItemStack stack);

        /** Last resort when a stack cannot go back in the bag: it is dropped at the player's feet. */
        void drop(@Nonnull ItemStack stack);
    }

    /** The fee, paid the same way as before this screen (gold, treasury when allowed). */
    public interface Purse {
        boolean pay(int cost);

        void refund();
    }

    private final int cost;
    private Stage stage = Stage.WHOLE;
    private List<ItemStack> insides = List.of();
    private int picked = -1;

    public GeodeCrack(int cost) {
        this.cost = Math.max(0, cost);
    }

    public int cost() {
        return cost;
    }

    @Nonnull
    public Stage stage() {
        return stage;
    }

    /** What the cracked geode held, in pocket order; empty before the first crack. */
    @Nonnull
    public List<ItemStack> insides() {
        return insides;
    }

    /** Index of the inside the player kept, or -1 while still choosing or before a crack. */
    public int picked() {
        return picked;
    }

    @Nonnull
    public Outcome crack(@Nonnull Bag bag, @Nonnull Purse purse, @Nonnull Supplier<ItemStack> roll, int choices) {
        if (stage == Stage.CHOOSING) {
            return Outcome.CHOOSE;
        }
        if (bag.geodes() <= 0) {
            return Outcome.NO_GEODE;
        }
        int count = Math.max(1, Math.min(GeodeChoiceRule.SPLIT_AND_CHOOSE, choices));
        List<ItemStack> rolled = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ItemStack stack = roll.get();
            if (stack == null || ItemStack.isEmpty(stack)) {
                return Outcome.NO_LOOT;
            }
            rolled.add(stack);
        }
        for (ItemStack stack : rolled) {
            if (!bag.fits(stack)) {
                return Outcome.NO_ROOM;
            }
        }
        if (!purse.pay(cost)) {
            return Outcome.NO_GOLD;
        }
        if (!bag.takeGeode()) {
            purse.refund();
            return Outcome.NO_GEODE;
        }
        if (!bag.give(rolled.get(0))) {
            bag.returnGeode();
            purse.refund();
            return Outcome.NO_ROOM;
        }
        insides = List.copyOf(rolled);
        if (count == 1) {
            picked = 0;
            stage = Stage.REVEALED;
            return Outcome.OPENED;
        }
        picked = -1;
        stage = Stage.CHOOSING;
        return Outcome.CHOOSE;
    }

    /** Keep pocket {@code index}; the other two are lost. */
    @Nonnull
    public Outcome pick(int index, @Nonnull Bag bag) {
        if (stage != Stage.CHOOSING || index < 0 || index >= insides.size()) {
            return Outcome.IGNORED;
        }
        picked = 0;
        stage = Stage.PICKED;
        if (index == 0) {
            return Outcome.PICKED;
        }
        ItemStack first = insides.get(0);
        if (!bag.take(first)) {
            // The first inside is no longer in the bag to swap out: keep what the player already has.
            return Outcome.NO_ROOM;
        }
        if (bag.give(insides.get(index))) {
            picked = index;
            return Outcome.PICKED;
        }
        if (!bag.give(first)) {
            bag.drop(first);
        }
        return Outcome.NO_ROOM;
    }

    /**
     * The page closed. While choosing, the first inside (already in the bag) is the one kept.
     *
     * @return the index granted by closing, or -1 when nothing was waiting
     */
    public int closeUnpicked() {
        if (stage != Stage.CHOOSING) {
            return -1;
        }
        picked = 0;
        stage = Stage.PICKED;
        return 0;
    }

    @Nullable
    public ItemStack kept() {
        return picked >= 0 && picked < insides.size() ? insides.get(picked) : null;
    }

    /** A bag over the player's real inventory container: the same container is checked and filled. */
    public static final class ContainerBag implements Bag {
        private final ItemContainer container;
        private final String geodeId;
        private final Consumer<ItemStack> dropper;

        public ContainerBag(@Nonnull ItemContainer container, @Nonnull String geodeId, @Nonnull Consumer<ItemStack> dropper) {
            this.container = container;
            this.geodeId = geodeId;
            this.dropper = dropper;
        }

        @Override
        public int geodes() {
            return container.countItemStacks(s -> geodeId.equals(s.getItemId()));
        }

        private short geodeSlot() {
            for (short s = 0; s < container.getCapacity(); s++) {
                ItemStack st = container.getItemStack(s);
                if (!ItemStack.isEmpty(st) && geodeId.equals(st.getItemId())) {
                    return s;
                }
            }
            return -1;
        }

        @Override
        public boolean fits(@Nonnull ItemStack stack) {
            if (container.canAddItemStack(stack, false, true)) {
                return true;
            }
            // The last geode of a stack leaves its slot empty: a stack no larger than one full slot fits there.
            short slot = geodeSlot();
            if (slot < 0 || container.getItemStack(slot).getQuantity() != 1) {
                return false;
            }
            Item item = stack.getItem();
            int max = item != null && item.getMaxStack() > 0 ? item.getMaxStack() : 1;
            return stack.getQuantity() <= max;
        }

        @Override
        public boolean takeGeode() {
            short slot = geodeSlot();
            return slot >= 0 && container.removeItemStackFromSlot(slot, 1).succeeded();
        }

        @Override
        public void returnGeode() {
            ItemStack geode = new ItemStack(geodeId, 1);
            if (!give(geode)) {
                drop(geode);
            }
        }

        @Override
        public boolean give(@Nonnull ItemStack stack) {
            return container.addItemStack(stack, true, false, true).succeeded();
        }

        @Override
        public boolean take(@Nonnull ItemStack stack) {
            return container.removeItemStack(stack, true, true).succeeded();
        }

        @Override
        public void drop(@Nonnull ItemStack stack) {
            dropper.accept(stack);
        }
    }
}
