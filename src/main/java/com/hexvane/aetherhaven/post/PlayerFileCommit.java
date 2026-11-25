package com.hexvane.aetherhaven.post;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;

/**
 * Writes a player's file now: step 4 of the send and claim orders (design B.5). The player file is the commit point,
 * because the engine serialises the inventory and every component into one document and replaces the file whole
 * ({@code _notes/v5/post/SAVE_SPIKE.md}).
 *
 * <p>Use: in one world-thread task, change the inventory and {@link PlayerPostState}; then call {@link #writeNow} in that
 * same task (the holder is serialised at once, on this thread); then, when the future gives true, make the ledger move
 * ({@link CustodyLedger#post}, {@link CustodyLedger#finishClaim}). On false leave the entry as it is: the player's next
 * connection resolves it from their file.
 */
public final class PlayerFileCommit {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** A write slower than this reports false; the entry then waits for recovery (design B.5, step 4). */
    public static final long WAIT_SECONDS = 5;

    private PlayerFileCommit() {}

    /**
     * Serialises the player now and asks the engine to write the file ({@code Player.saveConfig(world, holder, true)}).
     * Call it on the player's own world thread.
     *
     * @return completes true when the file is on disk, false when it could not be started, failed, or took longer than
     *     {@link #WAIT_SECONDS}; never completes exceptionally
     */
    @Nonnull
    public static CompletableFuture<Boolean> writeNow(@Nonnull Ref<EntityStore> player) {
        try {
            if (!player.isValid()) {
                return CompletableFuture.completedFuture(false);
            }
            Store<EntityStore> store = player.getStore();
            World world = store.getExternalData().getWorld();
            if (!world.isInThread()) {
                LOG.atWarning().log("Post: a player write was asked off the player's world thread (%s)", world.getName());
                return CompletableFuture.completedFuture(false);
            }
            Player entity = store.getComponent(player, Player.getComponentType());
            if (entity == null) {
                return CompletableFuture.completedFuture(false);
            }
            CompletableFuture<Void> write = entity.saveConfig(world, liveHolder(store, player), true);
            if (write == null) {
                return CompletableFuture.completedFuture(false);
            }
            return write.thenApply(ok -> Boolean.TRUE)
                .completeOnTimeout(Boolean.FALSE, WAIT_SECONDS, TimeUnit.SECONDS)
                .exceptionally(error -> {
                    LOG.atWarning().withCause(error).log("Post: a player's file could not be written now");
                    return Boolean.FALSE;
                });
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Post: a player's file could not be written now");
            return CompletableFuture.completedFuture(false);
        }
    }

    /**
     * The holder the engine's own player save builds ({@code PlayerSavingSystems.createShallowHolder}): the entity's
     * archetype and its live components. Copies cannot be used, because the Player component has no clone codec in
     * 0.7.7 ({@code MuseumSaves} found this). It is serialised at once inside {@code saveConfig}, on this thread.
     */
    @Nonnull
    private static Holder<EntityStore> liveHolder(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player) {
        Archetype<EntityStore> archetype = store.getArchetype(player);
        Component<EntityStore>[] components = newComponentArray(archetype.length());
        for (int i = archetype.getMinIndex(); i < archetype.length(); i++) {
            ComponentType<EntityStore, ?> type = archetype.get(i);
            if (type != null) {
                components[i] = store.getComponent(player, type);
            }
        }
        return EntityStore.REGISTRY.newHolder(archetype, components);
    }

    @SuppressWarnings("unchecked")
    @Nonnull
    private static Component<EntityStore>[] newComponentArray(int length) {
        return (Component<EntityStore>[]) new Component<?>[length];
    }
}
