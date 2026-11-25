package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.museum.MuseumStacks;
import com.hexvane.aetherhaven.post.Custody;
import com.hexvane.aetherhaven.post.CustodyLedger;
import com.hexvane.aetherhaven.post.PlayerFileCommit;
import com.hexvane.aetherhaven.post.PlayerPostState;
import com.hexvane.aetherhaven.post.PostBootstrap;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hands shop goods held in custody back to their owner at a Shop Sign, by the claim order the post defines
 * ({@code CustodyLedger}): check room; WAITING to CLAIMING; add every stack and the coins and record the claim id in the
 * player's own file in one world-thread task; write the player file now; then CLAIMED. A kill at any point leaves the
 * goods in custody or in the bag, never both and never neither: join recovery reads the claim id from the player file.
 */
public final class TenancyClaims {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** What happened to a press of Take. */
    public enum Result {
        STARTED,
        NOTHING,
        NO_ROOM,
        BUSY,
        OFF
    }

    private TenancyClaims() {}

    /** Shop goods this player may take now. */
    @Nonnull
    public static List<Custody.Entry> waitingFor(@Nonnull UUID player) {
        CustodyLedger ledger = PostBootstrap.ledger();
        List<Custody.Entry> out = new ArrayList<>();
        if (ledger == null) {
            return out;
        }
        for (Custody.Entry e : ledger.claimableBy(player)) {
            if (e.kind() == Custody.Kind.SHOP_RETURN) {
                out.add(e);
            }
        }
        return out;
    }

    /** The stacks and coins of an entry, ready for the bag. Stacks that no longer exist on this server stay held. */
    @Nonnull
    static List<ItemStack> contents(@Nonnull Custody.Entry entry) {
        List<ItemStack> out = new ArrayList<>();
        for (String saved : entry.stacks()) {
            ItemStack stack = MuseumStacks.decode(saved);
            if (stack != null) {
                out.add(stack);
            }
        }
        out.addAll(TenancyService.coins(entry.gold()));
        return out;
    }

    /**
     * Starts handing the oldest waiting entry to the player. {@code finished} runs on the world thread when the claim
     * has settled (true when the goods are in the bag).
     */
    @Nonnull
    public static Result claimOne(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                                  @Nonnull UUID player, @Nullable Consumer<Boolean> finished) {
        CustodyLedger ledger = PostBootstrap.ledger();
        if (ledger == null) {
            return Result.OFF;
        }
        List<Custody.Entry> waiting = waitingFor(player);
        if (waiting.isEmpty()) {
            return Result.NOTHING;
        }
        Custody.Entry entry = waiting.get(0);
        CombinedItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        List<ItemStack> goods = contents(entry);
        if (inv == null || !inv.canAddItemStacks(goods)) {
            return Result.NO_ROOM;
        }
        if (!ledger.tryReserve(entry.id())) {
            return Result.BUSY;
        }
        ledger.beginClaim(entry.id()).whenComplete((claiming, error) -> world.execute(() -> {
            if (error != null || claiming == null || !ref.isValid()) {
                ledger.unreserve(entry.id());
                if (finished != null) {
                    finished.accept(false);
                }
                return;
            }
            String claimId = claiming.claimId();
            CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
            boolean added = bag != null && bag.canAddItemStacks(goods) && bag.addItemStacks(goods, true, false, true).succeeded();
            if (!added) {
                ledger.abortClaim(entry.id(), claimId).whenComplete((x, y) -> ledger.unreserve(entry.id()));
                if (finished != null) {
                    finished.accept(false);
                }
                return;
            }
            PlayerPostState.ensure(store, ref).addReceived(claimId);
            PlayerFileCommit.writeNow(ref).thenAccept(written -> {
                if (written) {
                    ledger.finishClaim(entry.id(), claimId).whenComplete((x, y) -> ledger.unreserve(entry.id()));
                } else {
                    // The bag holds the goods but the file may not: left CLAIMING for join recovery to settle.
                    LOG.atWarning().log("Shops: claim %s waits for the player's next join to settle", entry.id());
                    ledger.unreserve(entry.id());
                }
                world.execute(() -> {
                    if (finished != null) {
                        finished.accept(true);
                    }
                });
            });
        }));
        return Result.STARTED;
    }
}
