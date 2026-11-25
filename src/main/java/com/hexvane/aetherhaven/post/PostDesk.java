package com.hexvane.aetherhaven.post;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Where a page (or a test command) starts a send or a claim: step 1 of each table, on the player's world thread, then
 * {@link PostService} for the rest. Shared so that the kill proofs run exactly the code the Mailbox page runs.
 */
public final class PostDesk {
    private PostDesk() {}

    /** {@code PlayerMailEnabled}. */
    public static boolean enabled() {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        return plugin == null || plugin.getConfig().get().isPlayerMailEnabled();
    }

    @Nonnull
    public static PostRules.Limits limits() {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        return plugin == null ? PostRules.Limits.DEFAULTS : plugin.getConfig().get().getPlayerMail().limits();
    }

    /** What the Write tab holds when Send is pressed. */
    public record Form(@Nullable String to, @Nullable String subject, @Nullable String body, @Nonnull List<PostHands.Pick> picks, int gold) {
        public Form {
            picks = picks == null ? List.of() : List.copyOf(picks);
        }
    }

    /** How a send went: refused at step 1 (nothing moved), or the outcome of the rest. */
    public record Sent(@Nullable PostRules.Refusal refusal, @Nullable PostService.Outcome outcome, @Nullable String recipientName) {}

    /** How a claim went. {@code roomNeeded} is the free slots still missing for {@link PostRules.Refusal#NO_ROOM}. */
    public record Taken(@Nullable PostRules.Refusal refusal, @Nullable PostService.Outcome outcome, int roomNeeded) {}

    /** A send. Call on the sender's world thread. */
    @Nonnull
    public static CompletableFuture<Sent> send(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef sender, @Nonnull Form form
    ) {
        PostService post = PostService.live();
        PlayerDirectory dir = PostBootstrap.directory();
        UUID me = sender.getUuid();
        CombinedItemContainer bag = PostHands.bag(store, ref);
        String to = form.to() == null ? "" : form.to().trim();
        PlayerDirectory.Lookup lookup = dir == null ? null : dir.find(to);
        UUID recipient = lookup == null ? null : lookup.best().uuid();
        String subject = PostRules.clean(form.subject(), false);
        String body = PostRules.clean(form.body(), true);
        List<PostRules.Enclosure> enclosures = new ArrayList<>();
        List<String> encoded = new ArrayList<>();
        boolean bagOk = bag != null;
        for (PostHands.Pick pick : form.picks()) {
            ItemStack now = bag == null ? null : bag.getItemStack(pick.slot());
            if (now == null || now.isEmpty()) {
                bagOk = false;
                continue;
            }
            // Coins travel as gold, never as a stack.
            String id = GoldCoinPayment.coinItemId().equals(now.getItemId()) ? "" : now.getItemId();
            enclosures.add(new PostRules.Enclosure(id, pick.quantity(), PostHands.tagsOf(now.getItemId())));
            encoded.add(pick.encoded());
        }
        long goldInBag = bag == null ? 0 : InventoryMaterials.count(bag, GoldCoinPayment.coinItemId());
        boolean ready = post != null && dir != null && me != null;
        PostRules.SendCheck check = new PostRules.SendCheck(
            enabled(), ready, me == null ? new UUID(0, 0) : me, to, recipient,
            recipient != null && me != null && dir.blocks(recipient, me), subject, body, enclosures, form.gold(), goldInBag,
            ready ? post.sentSince(me, PostRules.HOUR) : 0, ready ? post.sentSince(me, PostRules.DAY) : 0,
            ready && recipient != null ? post.waitingFor(recipient) : 0);
        PostRules.Refusal refusal = PostRules.checkSend(check, limits());
        if (refusal == null && !bagOk) {
            refusal = PostRules.Refusal.BAG_CHANGED;
        }
        String recipientName = lookup == null ? to : lookup.best().name();
        if (refusal != null) {
            return CompletableFuture.completedFuture(new Sent(refusal, null, recipientName));
        }
        PostService.Draft draft = new PostService.Draft(me, sender.getUsername(), recipient, recipientName, subject, body, encoded,
            form.gold());
        return post.send(draft, PostHands.sender(ref, form.picks(), form.gold()))
            .thenApply(r -> new Sent(r.outcome() == PostService.Outcome.NOTHING_MOVED ? PostRules.Refusal.BAG_CHANGED : null,
                r.outcome(), recipientName));
    }

    /** Take all on a player letter. Call on the recipient's world thread. */
    @Nonnull
    public static CompletableFuture<Taken> claim(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID me, @Nonnull String letterId
    ) {
        PostService post = PostService.live();
        if (post == null) {
            return CompletableFuture.completedFuture(new Taken(PostRules.Refusal.UNAVAILABLE, null, 0));
        }
        PostStore.Letter letter = post.store().get(letterId);
        Custody.Entry entry = letter == null ? null : PostStore.entryOf(letter, post.ledger());
        if (entry != null && entry.state() == Custody.State.CLAIMING) {
            return CompletableFuture.completedFuture(new Taken(PostRules.Refusal.BEING_OPENED, null, 0));
        }
        if (letter == null || entry == null || !me.equals(letter.to()) || !PostStore.hasParcel(letter, post.ledger())) {
            return CompletableFuture.completedFuture(new Taken(PostRules.Refusal.NOTHING_TO_TAKE, null, 0));
        }
        int missing = PostHands.roomNeeded(store, ref, entry);
        if (missing > 0) {
            return CompletableFuture.completedFuture(new Taken(PostRules.Refusal.NO_ROOM, null, missing));
        }
        return post.claim(letterId, me, PostHands.receiver(ref)).thenApply(outcome -> switch (outcome) {
            case NOTHING_MOVED -> new Taken(PostRules.Refusal.NO_ROOM, outcome, 1);
            case BUSY -> new Taken(PostRules.Refusal.BUSY, outcome, 0);
            case NOTHING -> new Taken(PostRules.Refusal.NOTHING_TO_TAKE, outcome, 0);
            default -> new Taken(null, outcome, 0);
        });
    }

    /** Blocks or unblocks a sender: the player's own record, mirrored into the directory. World thread. */
    public static boolean setBlocked(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID me, @Nonnull UUID other, boolean block) {
        PlayerPostState state = PlayerPostState.ensure(store, ref);
        boolean changed = block ? state.block(other) : state.unblock(other);
        PlayerDirectory dir = PostBootstrap.directory();
        if (dir != null) {
            dir.setBlocked(me, state.blocked());
        }
        return changed;
    }

    /** Everyone this player blocks, in the order they were blocked. World thread. */
    @Nonnull
    public static List<UUID> blockedBy(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        PlayerPostState state = PlayerPostState.getOrNull(store, ref);
        return state == null ? List.of() : List.copyOf(state.blocked());
    }

    /**
     * The player an Unblock button names, or null when the key is not an id or names nobody on the list (a stale page,
     * or a forged event): only someone actually blocked can be unblocked.
     */
    @Nullable
    public static UUID parseBlocked(@Nullable String key, @Nonnull java.util.Collection<UUID> blocked) {
        if (key == null) {
            return null;
        }
        try {
            UUID id = UUID.fromString(key.trim());
            return blocked.contains(id) ? id : null;
        } catch (IllegalArgumentException notAnId) {
            return null;
        }
    }

    /** True when this player blocks that one. World thread. */
    public static boolean blocks(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID other) {
        PlayerPostState state = PlayerPostState.getOrNull(store, ref);
        return state != null && state.blocked().contains(other);
    }
}
