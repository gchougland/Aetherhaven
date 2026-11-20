package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.builtin.instances.InstancesPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.io.FileUtil;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * When a town's galleries are in memory and when they are not: put to sleep once nobody is inside, woken when someone
 * comes to the Door, and removed for good with their town.
 *
 * <p>The engine (release 0.7.7, read from its bytecode) loads every folder under {@code universe/worlds} at server
 * start and has no flag to skip one, so an interior cannot stay unloaded across a start. Instead every interior found
 * loaded with nobody inside is put to sleep {@link #START_GRACE_SECONDS} after it is first seen. Sleeping is
 * {@code Universe.removeWorld} on a world whose config says {@code DeleteOnRemove: false}: the world stops, saves and
 * leaves memory, its folder stays, and {@code Universe.loadWorld} brings it back.
 */
public final class MuseumInteriorLifecycle {
    /** An interior nobody has been in for this long is put to sleep. */
    public static final int IDLE_SECONDS = 180;
    /** An interior the server loaded at start, with nobody inside, sleeps this long after it is first seen. */
    public static final int START_GRACE_SECONDS = 60;
    /** After an open ends the interior stays awake at least this long: the player it was opened for is still on the way in. */
    public static final int HOLD_AFTER_OPEN_SECONDS = 30;
    private static final int SWEEP_SECONDS = 5;
    private static final String LANG = "aetherhaven_museum_interior.";
    private static final String LIFE = "aetherhaven_museum_life.";
    private static volatile boolean closedForCheck;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** Guards everything below. Begin-sleep and begin-open are decided under it, so they can never both win. */
    private static final Object LOCK = new Object();
    /** The moment (ms) a town's interior may sleep, when nothing keeps it awake until then. */
    private static final Map<UUID, Long> SLEEP_AT = new HashMap<>();
    private static final Map<UUID, Integer> OPENS = new HashMap<>();
    private static final Map<UUID, CompletableFuture<Void>> SLEEPING = new HashMap<>();
    private static final Set<UUID> DISSOLVED = ConcurrentHashMap.newKeySet();
    /** The checks shorten this to see the timer work; everything else leaves it alone. */
    private static volatile int idleSeconds = IDLE_SECONDS;
    private static volatile boolean started;

    private MuseumInteriorLifecycle() {}

    /**
     * HOME world thread: a player used this town's Door (or its command twin) from the town and is about to be sent
     * into the galleries; {@code MuseumBlockUse.door} (m2-mounts) calls this right before
     * {@code MuseumInteriorService.enter}. m2-life (DESIGN 4.4): the kill switch ({@code MuseumSettings.interiorEnabled()}
     * false: tell the player the galleries are closed for works and return false, so nothing is opened or built) and
     * handing over {@code TownMuseum.owed} stacks ({@code MuseumStacks.decode}) go here. B0: lets everyone in.
     *
     * @return true to let the player in
     */
    public static boolean atDoor(@Nonnull World home, @Nonnull Ref<EntityStore> player, @Nonnull PlayerRef playerRef, @Nonnull UUID townId) {
        if (!interiorEnabled()) {
            playerRef.sendMessage(Message.translation(LIFE + "closed"));
            return false;
        }
        handOverOwed(home, player, playerRef, townId);
        return true;
    }

    /** The kill switch: the server setting, unless a check has closed the galleries for its own run. */
    static boolean interiorEnabled() {
        return !closedForCheck && MuseumSettings.interiorEnabled();
    }

    /** Only {@code /ah test museumlifecyclekill} uses this, and it always opens the galleries again. */
    static void closeForCheck(boolean closed) {
        closedForCheck = closed;
    }

    /**
     * Home thread, outside any tick. Gives this player every stack the town kept for them ({@code TownMuseum.owed}).
     * A stack this server cannot rebuild (its item is gone with a pack, or the saved text is from another version)
     * and whatever does not fit in the pack stay owed: nothing kept for a player is ever thrown away here.
     *
     * @return how many stacks were handed over
     */
    static int handOverOwed(@Nonnull World home, @Nonnull Ref<EntityStore> player, @Nonnull PlayerRef playerRef, @Nonnull UUID townId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !player.isValid()) {
            return 0;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm.getTown(townId);
        TownMuseum museum = town == null ? null : town.peekMuseum();
        String uuid = playerRef.getUuid().toString();
        if (museum == null || museum.owedCount(uuid) == 0) {
            return 0;
        }
        Store<EntityStore> store = player.getStore();
        List<String> keep = new ArrayList<>();
        int given = 0;
        for (String saved : museum.takeOwed(uuid)) {
            ItemStack stack = MuseumStacks.decode(saved);
            if (stack == null || stack.isEmpty()) {
                keep.add(saved);
                continue;
            }
            ItemStack rest = Player.giveItem(stack, player, store).getRemainder();
            if (rest == null || rest.isEmpty()) {
                given++;
                continue;
            }
            // Part of it did not fit. Keep the rest as the engine wrote it; if it cannot be written, keep the whole
            // saved text: a player may get a little twice, but never loses what the Curator kept.
            String restSaved = rest.getQuantity() == stack.getQuantity() ? saved : MuseumStacks.encode(rest);
            keep.add(restSaved != null ? restSaved : saved);
        }
        for (String saved : keep) {
            museum.owe(uuid, saved);
        }
        tm.updateTown(town);
        if (given > 0) {
            playerRef.sendMessage(Message.translation(LIFE + "owedReturned").param("count", given));
        }
        if (!keep.isEmpty()) {
            playerRef.sendMessage(Message.translation(LIFE + "owedWaiting").param("count", keep.size()));
        }
        LOG.atInfo().log("Museum: %s collected %d kept stacks at the Door of town %s, %d still kept", playerRef.getUsername(), given, townId, keep.size());
        return given;
    }

    /** Plugin setup, called at the end of {@link MuseumBootstrap#register}. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        AetherhavenTestCommand.addFeatureCheck(new MuseumLifecycleCheck());
        AetherhavenTestCommand.addFeatureCheck(new MuseumLifecycleCheck.State());
        AetherhavenTestCommand.addFeatureCheck(new MuseumLifecycleCheck.Dissolve());
        AetherhavenTestCommand.addFeatureCheck(new MuseumLifecycleCheck.Idle());
        AetherhavenTestCommand.addFeatureCheck(new MuseumLifecycleCheck.Relic());
        AetherhavenTestCommand.addFeatureCheck(new MuseumLifecycleCheck.Count());
        AetherhavenTestCommand.addFeatureCheck(new MuseumLifecycleCheck.Kill());
        // Museum 2: the things on show are alive and planted now, so a visitor's hands meet more than blocks.
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Picking());
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Dropping());
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Harming());
        if (!started) {
            started = true;
            HytaleServer.SCHEDULED_EXECUTOR.scheduleWithFixedDelay(MuseumInteriorLifecycle::sweep, SWEEP_SECONDS, SWEEP_SECONDS, TimeUnit.SECONDS);
        }
    }

    static void setIdleSecondsForCheck(int seconds) {
        idleSeconds = Math.max(3, seconds);
        synchronized (LOCK) {
            SLEEP_AT.clear();
        }
    }

    static void restoreIdleSeconds() {
        idleSeconds = IDLE_SECONDS;
    }

    static boolean dissolved(@Nonnull UUID townId) {
        return DISSOLVED.contains(townId);
    }

    /** Whether an open of this town's interior (build or wake, then its reconcile) is still under way. */
    static boolean opening(@Nonnull UUID townId) {
        synchronized (LOCK) {
            return OPENS.containsKey(townId);
        }
    }

    /** Whether this town's interior is being put to sleep at this moment. */
    static boolean goingToSleep(@Nonnull UUID townId) {
        synchronized (LOCK) {
            return SLEEPING.containsKey(townId);
        }
    }

    /** Any thread. Something is using this town's interior now: it stays awake a full idle time from here. */
    public static void touch(@Nonnull UUID townId) {
        synchronized (LOCK) {
            keepAwake(townId, idleSeconds * 1000L);
        }
    }

    private static void keepAwake(UUID townId, long forMs) {
        long until = System.currentTimeMillis() + forMs;
        SLEEP_AT.merge(townId, until, Math::max);
    }

    /**
     * Called by {@link MuseumInteriorService#open} before it looks for the world. Null: the open may go on, and the
     * interior cannot be put to sleep until {@link #endOpen}. Otherwise the interior is being put to sleep this
     * moment: wait for the returned future, then open again.
     */
    @Nullable
    static CompletableFuture<Void> beginOpen(@Nonnull UUID townId) {
        synchronized (LOCK) {
            CompletableFuture<Void> sleeping = SLEEPING.get(townId);
            if (sleeping != null) {
                return sleeping;
            }
            OPENS.merge(townId, 1, Integer::sum);
            return null;
        }
    }

    static void endOpen(@Nonnull UUID townId) {
        synchronized (LOCK) {
            OPENS.computeIfPresent(townId, (id, count) -> count <= 1 ? null : count - 1);
            keepAwake(townId, Math.max(HOLD_AFTER_OPEN_SECONDS, idleSeconds) * 1000L);
        }
    }

    /** The shared scheduler's thread. Only looks and decides; the stop itself runs elsewhere. */
    private static void sweep() {
        try {
            long now = System.currentTimeMillis();
            for (World world : new ArrayList<>(Universe.get().getWorlds().values())) {
                UUID townId = MuseumInteriorService.townIdOf(world);
                if (townId == null || !MuseumInteriorService.isInterior(world) || DISSOLVED.contains(townId)) {
                    continue;
                }
                CompletableFuture<Void> sleep;
                synchronized (LOCK) {
                    // Looked at again under the lock: a dissolve that began after the look above must not find no
                    // sleep under way and then have this sweep start one beside its own removal.
                    if (SLEEPING.containsKey(townId) || DISSOLVED.contains(townId)) {
                        continue;
                    }
                    if (world.getPlayerCount() > 0 || OPENS.containsKey(townId)) {
                        keepAwake(townId, idleSeconds * 1000L);
                        continue;
                    }
                    Long sleepAt = SLEEP_AT.get(townId);
                    if (sleepAt == null) {
                        // First seen with nobody inside and nothing of ours under way: the server loaded it at start.
                        SLEEP_AT.put(townId, now + Math.min(START_GRACE_SECONDS, idleSeconds) * 1000L);
                        continue;
                    }
                    if (now < sleepAt) {
                        continue;
                    }
                    sleep = new CompletableFuture<>();
                    SLEEPING.put(townId, sleep);
                }
                // A stop that never reports back (its world died under it) must not lock the Door for ever.
                CompletableFuture<Void> guarded = sleep;
                guarded.orTimeout(60, TimeUnit.SECONDS).whenComplete((done, error) -> {
                    if (error != null) {
                        synchronized (LOCK) {
                            SLEEPING.remove(townId, guarded);
                        }
                        LOG.atWarning().log("Museum interior %s: its sleep did not finish in a minute, the Door is free again", world.getName());
                    }
                });
                sleep(world, townId, sleep);
            }
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum interiors: the sleep sweep failed");
        }
    }

    /** Any thread but a world's. The town is already marked as going to sleep, so no open can start meanwhile. */
    private static void sleep(World world, UUID townId, CompletableFuture<Void> sleep) {
        String name = world.getName();
        Runnable stayAwake = () -> {
            synchronized (LOCK) {
                SLEEPING.remove(townId);
                keepAwake(townId, idleSeconds * 1000L);
            }
            sleep.complete(null);
        };
        try {
            // The interior's own thread has the last word on whether anyone is inside.
            world.execute(() -> {
                if (world.getPlayerCount() > 0) {
                    stayAwake.run();
                    return;
                }
                // As the engine's own instance removal does: never on a world thread, the stop joins that thread.
                CompletableFuture.runAsync(() -> {
                    boolean removed = false;
                    try {
                        removed = Universe.get().removeWorld(name);
                    } catch (RuntimeException e) {
                        LOG.atWarning().withCause(e).log("Museum interior %s could not be put to sleep", name);
                    } finally {
                        synchronized (LOCK) {
                            SLEEPING.remove(townId);
                            SLEEP_AT.remove(townId);
                        }
                        sleep.complete(null);
                    }
                    if (removed) {
                        LOG.atInfo().log("Museum interior %s: nobody inside, put to sleep (kept on disk)", name);
                    }
                });
            });
        } catch (RuntimeException e) {
            stayAwake.run();
        }
    }

    // ------------------------------------------------------------------------------------------- a dissolved town

    /**
     * Called once by the town dissolution, after the town left its manager. Never blocks: anyone inside is sent out
     * to where they came in, then the interior world is removed and its folder deleted. Works for an interior that is
     * loaded, asleep on disk, or being opened or put to sleep at this moment.
     */
    public static CompletableFuture<Void> onTownDissolved(@Nonnull UUID townId) {
        CompletableFuture<Void> sleeping;
        synchronized (LOCK) {
            // Marked under the lock the sweep decides under: either its sleep is already in SLEEPING (and is waited
            // for below) or the sweep sees the mark and never starts one.
            DISSOLVED.add(townId);
            sleeping = SLEEPING.get(townId);
            SLEEP_AT.remove(townId);
        }
        CompletableFuture<World> opening = MuseumInteriorService.openingOf(townId);
        CompletableFuture<?> first = opening == null ? CompletableFuture.completedFuture(null) : opening.handle((done, error) -> null);
        CompletableFuture<?> second = sleeping == null ? CompletableFuture.completedFuture(null) : sleeping.handle((done, error) -> null);
        return CompletableFuture.allOf(first, second)
            .thenComposeAsync(ignored -> removeForGood(townId))
            .exceptionally(error -> {
                LOG.atWarning().withCause(error).log("Museum interior of dissolved town %s could not be removed", townId);
                return null;
            });
    }

    /** A pool thread. */
    private static CompletableFuture<Void> removeForGood(UUID townId) {
        String name = MuseumInteriorService.worldName(townId);
        World world = Universe.get().getWorld(name);
        if (world == null) {
            return CompletableFuture.runAsync(() -> deleteFolder(name, "asleep"));
        }
        return CompletableFuture.supplyAsync(() -> sendEveryoneOut(world), world)
            .thenCompose(leaving -> leaving)
            .handle((done, error) -> null)
            .thenCompose(ignored -> waitEmpty(world, System.currentTimeMillis() + 15000))
            .thenCompose(empty -> CompletableFuture.runAsync(() -> {
                // What the engine's own removal sets before it removes an instance for good.
                world.getWorldConfig().setDeleteOnUniverseStart(true);
                world.getWorldConfig().setDeleteOnRemove(true);
                world.getWorldConfig().markChanged();
            }, world))
            .thenRunAsync(() -> {
                try {
                    Universe.get().removeWorld(name);
                } catch (RuntimeException e) {
                    LOG.atWarning().withCause(e).log("Museum interior %s: the engine could not remove the world", name);
                }
                deleteFolder(name, "loaded");
            });
    }

    /** Interior thread. Everyone inside goes back to where they came in, with a line saying why. */
    private static CompletableFuture<Void> sendEveryoneOut(World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<CompletableFuture<Void>> leaving = new ArrayList<>();
        for (PlayerRef player : new ArrayList<>(world.getPlayerRefs())) {
            Ref<EntityStore> ref = player.getReference();
            if (ref != null && ref.isValid()) {
                player.sendMessage(Message.translation(LANG + "dissolved"));
                leaving.add(InstancesPlugin.exitInstance(ref, store));
            }
        }
        return CompletableFuture.allOf(leaving.toArray(CompletableFuture[]::new));
    }

    private static CompletableFuture<Boolean> waitEmpty(World world, long deadline) {
        return CompletableFuture.supplyAsync(world::getPlayerCount, world).thenCompose(count -> {
            if (count == 0 || System.currentTimeMillis() >= deadline) {
                // Anyone still here is moved to the default world by the engine when the world stops.
                return CompletableFuture.completedFuture(count == 0);
            }
            return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(250, TimeUnit.MILLISECONDS))
                .thenCompose(ignored -> waitEmpty(world, deadline));
        });
    }

    /** A pool thread. Makes sure the folder is gone, whatever the engine managed; a few tries, Windows lets go slowly. */
    private static void deleteFolder(String name, String state) {
        Path folder = Universe.get().getWorldsPath().resolve(name);
        IOException last = null;
        for (int attempt = 0; attempt < 8 && Files.exists(folder); attempt++) {
            try {
                FileUtil.deleteDirectory(folder);
            } catch (IOException e) {
                last = e;
                try {
                    Thread.sleep(500);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (Files.exists(folder)) {
            LOG.atWarning().withCause(last).log("Museum interior %s (%s) of a dissolved town: its folder could not be deleted", name, state);
        } else {
            LOG.atInfo().log("Museum interior %s (%s) removed with its town: world gone, folder deleted", name, state);
        }
    }
}
