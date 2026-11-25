package com.hexvane.aetherhaven.post;

import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.museum.MuseumStacks;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackSlotTransaction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The world side of {@link PostService}: a player's bag and file, on the player's world thread. Stacks are taken from
 * the exact slots the sender chose, after checking that each still holds exactly what was chosen; anything else and
 * nothing moves. Goods are given only when every one fits; anything else and nothing moves (never at the feet).
 */
public final class PostHands implements PostService.Hands {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /**
     * One stack chosen from the bag.
     *
     * @param slot the slot in the hotbar, storage and backpack container
     * @param quantity how many go in the letter
     * @param encoded {@code MuseumStacks.encode} of the stack at that quantity, as it was when chosen
     */
    public record Pick(short slot, int quantity, @Nonnull String encoded) {}

    private final Ref<EntityStore> player;
    private final List<Pick> picks;
    private final int gold;

    private PostHands(@Nonnull Ref<EntityStore> player, @Nonnull List<Pick> picks, int gold) {
        this.player = player;
        this.picks = List.copyOf(picks);
        this.gold = gold;
    }

    /** Hands that send these picks and gold from the player's bag. */
    @Nonnull
    public static PostHands sender(@Nonnull Ref<EntityStore> player, @Nonnull List<Pick> picks, int gold) {
        return new PostHands(player, picks, gold);
    }

    /** Hands that take goods into the player's bag. */
    @Nonnull
    public static PostHands receiver(@Nonnull Ref<EntityStore> player) {
        return new PostHands(player, List.of(), 0);
    }

    /** The bag the post uses: hotbar, storage and backpack. Null when the player is gone. */
    @Nullable
    public static CombinedItemContainer bag(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player) {
        return player.isValid() ? InventoryComponent.getCombined(store, player, InventoryComponent.HOTBAR_STORAGE_BACKPACK) : null;
    }

    /** Lower-cased tag values of an item, for {@link PostRules#canTravel}. */
    @Nonnull
    public static Set<String> tagsOf(@Nonnull String itemId) {
        Set<String> out = new LinkedHashSet<>();
        Item item = Item.getAssetMap().getAsset(itemId);
        if (item == null || item.getData() == null) {
            return out;
        }
        Map<String, String[]> raw = item.getData().getRawTags();
        if (raw == null) {
            return out;
        }
        for (Map.Entry<String, String[]> e : raw.entrySet()) {
            if (e.getKey() != null) {
                out.add(e.getKey().toLowerCase(Locale.ROOT));
            }
            if (e.getValue() != null) {
                for (String v : e.getValue()) {
                    if (v != null) {
                        out.add(v.toLowerCase(Locale.ROOT));
                    }
                }
            }
        }
        return out;
    }

    /** The stacks a custody entry holds, decoded, plus its gold as coins. Unknown items are left out. */
    @Nonnull
    public static List<ItemStack> goodsOf(@Nonnull Custody.Entry entry) {
        List<ItemStack> out = new ArrayList<>();
        for (String s : entry.stacks()) {
            ItemStack stack = MuseumStacks.decode(s);
            if (stack != null && !stack.isEmpty()) {
                out.add(stack);
            }
        }
        int coins = entry.gold();
        String coin = GoldCoinPayment.coinItemId();
        Item coinItem = Item.getAssetMap().getAsset(coin);
        int max = coinItem == null || coinItem.getMaxStack() <= 0 ? coins : coinItem.getMaxStack();
        while (coins > 0) {
            int n = Math.min(coins, Math.max(1, max));
            out.add(new ItemStack(coin, n));
            coins -= n;
        }
        return out;
    }

    /**
     * Claim step 1: how many more empty slots the player needs before everything fits, 0 when it fits now. World thread.
     */
    public static int roomNeeded(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nonnull Custody.Entry entry) {
        CombinedItemContainer bag = bag(store, player);
        return bag == null ? 1 : roomNeeded(bag, goodsOf(entry));
    }

    /**
     * Empty slots still missing so that every stack gets an empty slot of its own. Deliberately strict: stacks that
     * could merge into ones already carried are not counted on, because the engine's own multi-stack check answered
     * "fits" for two stacks and one free slot on 0.7.7 and the second stack was lost (seen on a test server).
     */
    public static int roomNeeded(@Nonnull CombinedItemContainer bag, @Nonnull List<ItemStack> goods) {
        int free = 0;
        for (short i = 0; i < bag.getCapacity(); i++) {
            ItemStack s = bag.getItemStack(i);
            if (s == null || s.isEmpty()) {
                free++;
            }
        }
        return Math.max(0, goods.size() - free);
    }

    /**
     * Gives every stack, one at a time, after {@link #roomNeeded} said 0. Returns false if any stack came back with a
     * remainder (never expected after that check); what did go in stays in.
     */
    public static boolean giveAll(@Nonnull CombinedItemContainer bag, @Nonnull List<ItemStack> goods) {
        boolean ok = true;
        for (ItemStack stack : goods) {
            com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction tx = bag.addItemStack(stack);
            ItemStack rest = tx == null ? stack : tx.getRemainder();
            if (tx == null || !tx.succeeded() || (rest != null && !rest.isEmpty())) {
                LOG.atSevere().log("Post: a stack did not fit after the room check: %s (rest %s)", stack, rest);
                ok = false;
            }
        }
        return ok;
    }

    // ------------------------------------------------------------------------------------------------------- the hands

    @Nonnull
    @Override
    public CompletableFuture<PostService.HandOver> handOver(@Nonnull String entryId) {
        return onWorld(() -> {
            Store<EntityStore> store = player.getStore();
            CombinedItemContainer bag = bag(store, player);
            if (bag == null || !stillThere(bag)) {
                return CompletableFuture.completedFuture(PostService.HandOver.NOTHING_MOVED);
            }
            if (gold > 0 && InventoryMaterials.count(bag, GoldCoinPayment.coinItemId()) < gold) {
                return CompletableFuture.completedFuture(PostService.HandOver.NOTHING_MOVED);
            }
            // The record first: once stacks move, adding the id must not be able to fail.
            PlayerPostState state = PlayerPostState.ensure(store, player);
            List<ItemStack> taken = new ArrayList<>();
            List<Short> from = new ArrayList<>();
            boolean ok = true;
            for (Pick pick : picks) {
                ItemStack before = bag.getItemStack(pick.slot());
                ItemStackSlotTransaction tx = bag.removeItemStackFromSlot(pick.slot(), pick.quantity());
                if (tx == null || !tx.succeeded()) {
                    ok = false;
                    break;
                }
                taken.add(before.withQuantity(pick.quantity()));
                from.add(pick.slot());
            }
            if (ok && gold > 0) {
                ok = bag.removeItemStacks(List.of(new ItemStack(GoldCoinPayment.coinItemId(), gold)), true, true).succeeded();
            }
            if (!ok) {
                // Put back what left, into the same slots: nothing was sent.
                for (int i = 0; i < taken.size(); i++) {
                    ItemStackSlotTransaction back = bag.addItemStackToSlot(from.get(i), taken.get(i));
                    if (back == null || !back.succeeded()) {
                        bag.addItemStack(taken.get(i));
                    }
                }
                return CompletableFuture.completedFuture(PostService.HandOver.NOTHING_MOVED);
            }
            state.addOutbox(entryId);
            PostService.step("send3");
            return PlayerFileCommit.writeNow(player).thenApply(PostHands::written);
        });
    }

    @Nonnull
    @Override
    public CompletableFuture<PostService.HandOver> receive(@Nonnull Custody.Entry entry, @Nonnull String claimId) {
        return onWorld(() -> {
            Store<EntityStore> store = player.getStore();
            CombinedItemContainer bag = bag(store, player);
            List<ItemStack> goods = goodsOf(entry);
            if (bag == null || roomNeeded(bag, goods) > 0) {
                return CompletableFuture.completedFuture(PostService.HandOver.NOTHING_MOVED);
            }
            PlayerPostState state = PlayerPostState.ensure(store, player);
            // Every stack has an empty slot of its own, so each goes in whole. The claim id is recorded in the same
            // task, whatever giveAll reports: once anything went in, the claim must count as landed.
            giveAll(bag, goods);
            state.addReceived(claimId);
            PostService.step("claim3");
            return PlayerFileCommit.writeNow(player).thenApply(PostHands::written);
        });
    }

    /** Each pick's slot still holds the very stack chosen, with enough of it, and no slot is chosen twice. */
    private boolean stillThere(@Nonnull CombinedItemContainer bag) {
        Set<Short> seen = new LinkedHashSet<>();
        for (Pick pick : picks) {
            if (!seen.add(pick.slot()) || pick.slot() < 0 || pick.slot() >= bag.getCapacity()) {
                return false;
            }
            ItemStack now = bag.getItemStack(pick.slot());
            if (now == null || now.isEmpty() || now.getQuantity() < pick.quantity()) {
                return false;
            }
            String encoded = MuseumStacks.encode(now.withQuantity(pick.quantity()));
            if (encoded == null || !encoded.equals(pick.encoded())) {
                return false;
            }
        }
        return true;
    }

    @Nonnull
    private static PostService.HandOver written(boolean ok) {
        return ok ? PostService.HandOver.WRITTEN : PostService.HandOver.NOT_WRITTEN;
    }

    private interface WorldTask {
        CompletableFuture<PostService.HandOver> run();
    }

    /** Runs the task on the player's world thread and hands back its result. */
    @Nonnull
    private CompletableFuture<PostService.HandOver> onWorld(@Nonnull WorldTask task) {
        CompletableFuture<PostService.HandOver> done = new CompletableFuture<>();
        if (!player.isValid()) {
            done.complete(PostService.HandOver.NOTHING_MOVED);
            return done;
        }
        World world = player.getStore().getExternalData().getWorld();
        Runnable body = () -> {
            try {
                if (!player.isValid()) {
                    done.complete(PostService.HandOver.NOTHING_MOVED);
                    return;
                }
                task.run().whenComplete((r, e) -> {
                    if (e != null) {
                        done.completeExceptionally(e);
                    } else {
                        done.complete(r);
                    }
                });
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Post: the bag could not be changed");
                done.completeExceptionally(e);
            }
        };
        if (world.isInThread()) {
            body.run();
        } else {
            world.execute(body);
        }
        return done;
    }
}
