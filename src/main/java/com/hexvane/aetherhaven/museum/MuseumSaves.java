package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownSaveCoordinator;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nonnull;

/**
 * The order of the two saves whenever a stack moves between a player and the town's museum record (a placing, a
 * take-back, owed stacks handed over at the Door). The player's file is written by the engine on a ten second timer and
 * the town record after a three second debounce, so a hard stop between them puts a stack in both places or in neither.
 * The rule every caller follows: change the inventory, call {@link #playerNow}, change the record, call
 * {@link #townNow}. Then only a hard stop in the tick between the two writes can still go wrong, instead of any moment
 * in ten seconds, and a taken stack can never come back as a free copy.
 *
 * <p>How (engine 0.7.7, read with javap): {@code Player.saveConfig(World, Holder, boolean)} (public, not deprecated)
 * serialises the holder to BSON ON THE CALLING THREAD and hands the bytes to {@code StorageManager.doSave}, which writes
 * the file off-thread; its future completes when the file is written. With {@code required = false} it is skipped when a
 * save of that file is already queued, so this always passes {@code true}. The holder is
 * {@code Store.copySerializableEntity(ref)}, taken on the player's own world thread. The town record is then not asked
 * to save before every player write started earlier has finished ({@link #townNow} waits for them, bounded).
 *
 * <p>Owner of the bodies: the fixer m2-fix-give. Callers in other files use these two signatures and nothing else.
 */
public final class MuseumSaves {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** A player write that takes longer than this no longer holds the town's save back. */
    static final long PLAYER_WRITE_WAIT_SECONDS = 5;
    /** Player writes started and not finished yet. The town save waits for every one of them. */
    private static final Set<CompletableFuture<Void>> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    /** Counters for the checks: player writes asked, written, and town saves asked. */
    static final AtomicLong PLAYER_ASKED = new AtomicLong();
    static final AtomicLong PLAYER_WRITTEN = new AtomicLong();
    static final AtomicLong TOWN_ASKED = new AtomicLong();

    private MuseumSaves() {}

    /**
     * Writes this player's file now. Call it on the thread of the world the player stands in, right after stacks left
     * or entered their inventory and before the town record that mirrors the change is asked to save.
     *
     * @return false when the player could not be saved now (gone, or the engine refused); the caller goes on either way
     */
    public static boolean playerNow(@Nonnull Ref<EntityStore> player) {
        return playerWrite(player) != null;
    }

    /**
     * The same as {@link #playerNow}, with the write itself: the future completes when the file is on disk, or
     * exceptionally. Null when nothing was started (the player is gone, is not a player, or the call came from another
     * world's thread).
     */
    @javax.annotation.Nullable
    static CompletableFuture<Void> playerWrite(@Nonnull Ref<EntityStore> player) {
        try {
            if (!player.isValid()) {
                return null;
            }
            Store<EntityStore> store = player.getStore();
            World world = store.getExternalData().getWorld();
            if (!world.isInThread()) {
                // The holder must be copied on the player's own world thread; a caller elsewhere is a bug in the caller.
                LOG.atWarning().log("Museum: a player save was asked off the player's world thread (%s); left to the engine's timer", world.getName());
                return null;
            }
            Player entity = store.getComponent(player, Player.getComponentType());
            if (entity == null) {
                return null;
            }
            Holder<EntityStore> holder = shallowHolder(store, player);
            PLAYER_ASKED.incrementAndGet();
            CompletableFuture<Void> write = entity.saveConfig(world, holder, true);
            if (write == null) {
                return null;
            }
            IN_FLIGHT.add(write);
            write.whenComplete((ok, error) -> {
                IN_FLIGHT.remove(write);
                if (error == null) {
                    PLAYER_WRITTEN.incrementAndGet();
                } else {
                    LOG.atWarning().withCause(error).log("Museum: a player's file could not be written now");
                }
            });
            return write;
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: a player's file could not be written now; the engine's timer will");
            return null;
        }
    }

    /**
     * Marks the town changed and asks for its record to be written at the next tick of its home world, not after the
     * usual debounce. Call it on the home world's thread.
     */
    public static void townNow(@Nonnull TownManager towns, @Nonnull TownRecord town) {
        TOWN_ASKED.incrementAndGet();
        CompletableFuture<?>[] waiting = IN_FLIGHT.toArray(new CompletableFuture<?>[0]);
        if (waiting.length == 0) {
            towns.updateTown(town);
            TownSaveCoordinator.requestImmediateSave(towns);
            return;
        }
        // The record may not reach disk before the player files that mirror it: marked in memory now, its save asked
        // only when they are written (bounded). A save another change of this world asks meanwhile still writes it.
        towns.markDirty(town);
        CompletableFuture.allOf(waiting)
            .completeOnTimeout(null, PLAYER_WRITE_WAIT_SECONDS, TimeUnit.SECONDS)
            .whenComplete((ok, error) -> {
                TownSaveCoordinator.requestSave(towns);
                TownSaveCoordinator.requestImmediateSave(towns);
            });
    }

    /**
     * The holder the engine's own player save builds ({@code PlayerSavingSystems.createShallowHolder}, private, read
     * with javap): the entity's archetype and its LIVE components, not copies. {@code Store.copySerializableEntity}
     * cannot be used: it clones every component and the Player component has no clone codec in 0.7.7 (the first kill
     * test logged that NullPointerException and wrote nothing). The holder is serialised at once inside
     * {@code saveConfig}, on this thread, so sharing the live components is safe.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Holder<EntityStore> shallowHolder(Store<EntityStore> store, Ref<EntityStore> player) {
        com.hypixel.hytale.component.Archetype<EntityStore> archetype = store.getArchetype(player);
        com.hypixel.hytale.component.Component<EntityStore>[] components = new com.hypixel.hytale.component.Component[archetype.length()];
        for (int i = archetype.getMinIndex(); i < archetype.length(); i++) {
            com.hypixel.hytale.component.ComponentType type = archetype.get(i);
            if (type != null) {
                components[i] = (com.hypixel.hytale.component.Component<EntityStore>) store.getComponent(player, type);
            }
        }
        return EntityStore.REGISTRY.newHolder(archetype, components);
    }

    /** Player writes not finished yet (for the checks). */
    static int inFlight() {
        return IN_FLIGHT.size();
    }
}
