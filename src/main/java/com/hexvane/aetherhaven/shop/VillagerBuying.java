package com.hexvane.aetherhaven.shop;

import com.hexvane.aetherhaven.api.VillagerBuyers;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.LongPredicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rules of selling to a villager ({@link VillagerBuyers}), apart from the page that shows them: what in a bag the
 * villager buys, and one sale. Every price is asked from the addon again at the moment of the sale.
 */
public final class VillagerBuying {
    private VillagerBuying() {}

    /**
     * One stack the villager would buy.
     *
     * @param slot where it lies in the bag
     * @param stack the stack as it lay there when the offer was read
     * @param priceEach gold coins for one item of it
     */
    public record Offer(short slot, @Nonnull ItemStack stack, int priceEach) {
        public int count() {
            return stack.getQuantity();
        }

        public long total() {
            return gold(priceEach, count());
        }
    }

    public enum Result {
        SOLD,
        /** The slot no longer holds what the page showed, or the villager no longer buys it. Nothing happened. */
        CHANGED,
        /** The coins could not be handed over. The items were put back; nothing happened. */
        NO_ROOM
    }

    /**
     * @param items how many items changed hands (0 unless sold)
     * @param gold what was paid for them
     * @param stack the stack they came from, or null
     * @param givenBack what the villager handed back beside the coins (all of it, as one stack), or null
     */
    public record Sale(@Nonnull Result result, int items, long gold, @Nullable ItemStack stack, @Nullable ItemStack givenBack) {
        static Sale nothing(@Nonnull Result result) {
            return new Sale(result, 0, 0L, null, null);
        }
    }

    /** Coins for a number of items, without overflow. */
    public static long gold(int priceEach, int count) {
        return (long) Math.max(0, priceEach) * (long) Math.max(0, count);
    }

    /** Every stack of the bag a villager of this role buys, in slot order. Gold coins themselves are never bought. */
    @Nonnull
    public static List<Offer> offers(@Nonnull String npcRoleId, @Nonnull ItemContainer bag) {
        List<Offer> offers = new ArrayList<>();
        for (short slot = 0; slot < bag.getCapacity(); slot++) {
            ItemStack stack = bag.getItemStack(slot);
            OptionalInt price = priceOf(npcRoleId, stack);
            if (price.isPresent()) {
                offers.add(new Offer(slot, stack, price.getAsInt()));
            }
        }
        return offers;
    }

    public static long worth(@Nonnull List<Offer> offers) {
        long total = 0L;
        for (Offer offer : offers) {
            total += offer.total();
        }
        return total;
    }

    /**
     * Sells up to {@code quantity} items of one slot. The items leave the bag first, then {@code pay} is asked to
     * hand over the coins; when it cannot, the slot is put back exactly as it was.
     *
     * @param shown the stack the player was shown in that slot; a slot that now holds anything else is not sold
     * @param pay hands the player this many gold coins, and says whether it could
     */
    @Nonnull
    public static Sale sell(
        @Nonnull String npcRoleId,
        @Nonnull ItemContainer bag,
        short slot,
        @Nonnull ItemStack shown,
        int quantity,
        @Nonnull LongPredicate pay
    ) {
        return sell(npcRoleId, bag, slot, shown, quantity, pay, back -> {});
    }

    /**
     * As above, and after the coins are paid {@code giveBack} is handed whatever the villager gives back for the
     * items sold ({@link VillagerBuyers.Pricer#givenBack}), as one stack. It is not called when nothing is given back.
     */
    @Nonnull
    public static Sale sell(
        @Nonnull String npcRoleId,
        @Nonnull ItemContainer bag,
        short slot,
        @Nonnull ItemStack shown,
        int quantity,
        @Nonnull LongPredicate pay,
        @Nonnull Consumer<ItemStack> giveBack
    ) {
        if (slot < 0 || slot >= bag.getCapacity() || quantity <= 0) {
            return Sale.nothing(Result.CHANGED);
        }
        ItemStack current = bag.getItemStack(slot);
        if (ItemStack.isEmpty(current) || !Objects.equals(current, shown)) {
            return Sale.nothing(Result.CHANGED);
        }
        OptionalInt price = priceOf(npcRoleId, current);
        if (price.isEmpty()) {
            return Sale.nothing(Result.CHANGED);
        }
        int count = Math.min(quantity, current.getQuantity());
        ItemStack backEach = VillagerBuyers.givenBack(npcRoleId, current);
        if (!bag.removeItemStackFromSlot(slot, current, count, true, false).succeeded()) {
            return Sale.nothing(Result.CHANGED);
        }
        long gold = gold(price.getAsInt(), count);
        boolean paid;
        try {
            paid = pay.test(gold);
        } catch (RuntimeException e) {
            bag.setItemStackForSlot(slot, current, false);
            throw e;
        }
        if (!paid) {
            bag.setItemStackForSlot(slot, current, false);
            return Sale.nothing(Result.NO_ROOM);
        }
        ItemStack back = null;
        if (backEach != null) {
            long total = (long) backEach.getQuantity() * (long) count;
            back = backEach.withQuantity((int) Math.min(Integer.MAX_VALUE, total));
            giveBack.accept(back);
        }
        return new Sale(Result.SOLD, count, gold, current, back);
    }

    @Nonnull
    private static OptionalInt priceOf(@Nonnull String npcRoleId, @Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || GoldCoinPayment.coinItemId().equals(stack.getItemId())) {
            return OptionalInt.empty();
        }
        return VillagerBuyers.price(npcRoleId, stack);
    }
}
