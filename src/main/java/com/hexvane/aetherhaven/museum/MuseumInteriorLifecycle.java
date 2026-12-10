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
 * <p>Ordinary galleries are rebuilt from the town's saved museum and prefab layout. On removal the engine deletes
 * their generated worlds. Galleries edited in Creative keep their saved chunks on disk.
 * Removal is serialized with gallery preparation and paused until the last visitor leaves.
 */
public final class MuseumInteriorLifecycle {
    /** An interior nobody has been in for this long is put to sleep. */
    public static final int IDLE_SECONDS = 20;
    /** An interior the server loaded at start, with nobody inside, sleeps this long after it is first seen. */
    public static final int START_GRACE_SECONDS = 20;
    /** After an open ends the interior stays awake at least this long: the player it was opened for is still on the way in. */
    public static final int HOLD_AFTER_OPEN_SECONDS = 20;
    private static final int SWEEP_SECONDS = 5;
    private static final String LANG = "aetherhaven_museum_interior.";
    private static final String LIFE = "aetherhaven_museum_life.";
    private static volatile boolean closedForCheck;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** Guards everything below. Begin-sleep and begin-open are decided under it, so they can never both win. */
    private static final Object LOCK = new Object();
    /** The moment (ms) a town's interior may sleep, when nothing keeps it awake until then. */
    private static final Map<UUID, Long> ENTRY_HOLD = new HashMap<>();
    private static final Set<UUID> VISITED = new java.util.HashSet<>();
    private static final Map<UUID, Long> SLEEP_AT = new HashMap<>();
    private static final Map<UUID, Integer> OPENS = new HashMap<>();
    private static final Map<UUID, CompletableFuture<Void>> SLEEPING = new HashMap<>();
    /** Towns whose world removal has passed its last look and is running: their sleep is never given up on a timer. */
    private static final Set<UUID> REMOVING = new java.util.HashSet<>();
    private static final Set<UUID> DISSOLVED = ConcurrentHashMap.newKeySet();
    /**
     * m2-fix-sleep (D12, hunt2_worlds 6): at most this many interiors fall asleep at one time. Fifty kept interiors
     * loaded by a boot are put to sleep a few at a time instead of fifty removals queued in one sweep; a town not yet
     * picked stays loaded and opens at once.
     */
    static final int MAX_SLEEPS_AT_ONCE = 2;
    /** A sleep that has not reached its removal in this long is given up and the Door freed. */
    static final int SLEEP_TIMEOUT_SECONDS = 60;
    /** For the checks: the most sleeps seen under way at once, how many sleeps ended with a removal, and their time. */
    private static int mostAtOnce;
    private static int removals;
    private static long removalMillis;
    private static long longestRemovalMillis;
    private static int givenUp;
    /**
     * Where removals run: threads of their own, as many as may sleep at once. {@code Universe.removeWorld} joins a
     * task it hands to the common pool; run from the common pool itself, fifty of them starved that pool (the fleet
     * check's first try: 15 of 50 asleep after four minutes).
     */
    private static final java.util.concurrent.ExecutorService REMOVER = java.util.concurrent.Executors.newFixedThreadPool(MAX_SLEEPS_AT_ONCE, runnable -> {
        Thread thread = new Thread(runnable, "Aetherhaven-Museum-Sleep");
        thread.setDaemon(true);
        return thread;
    });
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
        Handed handed = handOver(museum, uuid, MuseumStacks::decode, stack -> Player.giveItem(stack, player, store).getRemainder(),
            () -> MuseumSaves.playerNow(player), () -> MuseumSaves.townNow(tm, town));
        if (handed.given() > 0) {
            playerRef.sendMessage(Message.translation(LIFE + "owedReturned").param("count", handed.given()));
        }
        if (!handed.kept().isEmpty()) {
            playerRef.sendMessage(Message.translation(LIFE + "owedWaiting").param("count", handed.kept().size()));
        }
        LOG.atInfo().log("Museum: %s collected %d kept stacks at the Door of town %s, %d still kept", playerRef.getUsername(), handed.given(), townId,
            handed.kept().size());
        return handed.given();
    }

    /** What {@link #handOver} did: stacks handed over whole, and the saved texts that are owed again. */
    record Handed(int given, @Nonnull List<String> kept) {}

    /**
     * m2-fix-sleep (hunt2_saves 1 and 6, decision D6). The hand-over itself, with the give and the two saves passed in
     * so a check can run it without a player. Thread of the world the player stands in (the home world at the Door).
     *
     * <p>Order: every stack is given first; then the player's file is written ({@code savePlayer}); then every saved
     * text that was not handed over whole is owed again in the record; then the record is asked to save
     * ({@code saveTown}). That last part runs in a {@code finally}: a stack that cannot be rebuilt, a give that throws
     * on one stack, or an error that leaves the loop never loses the stacks after it. A stack whose give threw is owed
     * again whole: a player may get a little twice, but never loses what the Curator kept.
     *
     * @param give hands a stack over and returns what did not fit (null or empty when all of it fitted)
     */
    @Nonnull
    static Handed handOver(@Nonnull TownMuseum museum, @Nonnull String uuid, @Nonnull java.util.function.Function<String, ItemStack> decode,
                           @Nonnull java.util.function.UnaryOperator<ItemStack> give, @Nonnull Runnable savePlayer, @Nonnull Runnable saveTown) {
        List<String> owed = museum.takeOwed(uuid);
        List<String> keep = new ArrayList<>();
        int given = 0;
        int next = 0;
        boolean changed = false;
        try {
            for (; next < owed.size(); next++) {
                String saved = owed.get(next);
                try {
                    ItemStack stack = decode.apply(saved);
                    if (stack == null || stack.isEmpty()) {
                        keep.add(saved);
                        continue;
                    }
                    ItemStack rest = give.apply(stack);
                    if (rest == null || rest.isEmpty()) {
                        given++;
                        changed = true;
                        continue;
                    }
                    // Part of it did not fit. Keep the rest as the engine wrote it; if it cannot be written, keep the
                    // whole saved text.
                    boolean part = rest.getQuantity() != stack.getQuantity();
                    String restSaved = part ? MuseumStacks.encode(rest) : saved;
                    changed |= part;
                    keep.add(restSaved != null ? restSaved : saved);
                } catch (RuntimeException e) {
                    keep.add(saved);
                    changed = true; // the give may have put part of it in the pack before it threw
                    LOG.atWarning().withCause(e).log("Museum: a kept stack could not be handed over at the Door; it stays kept (%s)", saved);
                }
            }
        } finally {
            // Only an error that left the loop reaches here with stacks not looked at: they are owed again unchanged.
            for (int rest = next; rest < owed.size(); rest++) {
                keep.add(owed.get(rest));
            }
            try {
                if (changed) {
                    savePlayer.run();
                }
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Museum: the player's file could not be written right after the Door's hand-over");
            } finally {
                for (String saved : keep) {
                    museum.owe(uuid, saved);
                }
                saveTown.run();
            }
        }
        return new Handed(given, List.copyOf(keep));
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
            com.hexvane.aetherhaven.ModScheduler.scheduleWithFixedDelay(MuseumInteriorLifecycle::sweep, SWEEP_SECONDS, SWEEP_SECONDS, TimeUnit.SECONDS);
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
            VISITED.remove(townId);
            OPENS.merge(townId, 1, Integer::sum);
            return null;
        }
    }

    static void endOpen(@Nonnull UUID townId) {
        synchronized (LOCK) {
            OPENS.computeIfPresent(townId, (id, count) -> count <= 1 ? null : count - 1);
            ENTRY_HOLD.put(townId, System.currentTimeMillis() + HOLD_AFTER_OPEN_SECONDS * 1000L);
            keepAwake(townId, idleSeconds * 1000L);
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
                // m2-play-code (the guard reviewer's finding 4b): an older interior the boot loaded keeps the parent's
                // config, which breaks, places and pours, until something reconciles it; a player who logged out
                // inside comes back into it without any open. The sweep guards every loaded interior within 5 s.
                if (!MuseumInteriorService.GAMEPLAY_CONFIG.equals(world.getWorldConfig().getGameplayConfig())) {
                    world.execute(() -> MuseumInteriorService.guardFluids(world));
                }
                CompletableFuture<Void> sleep;
                synchronized (LOCK) {
                    // Looked at again under the lock: a dissolve that began after the look above must not find no
                    // sleep under way and then have this sweep start one beside its own removal.
                    if (SLEEPING.containsKey(townId) || DISSOLVED.contains(townId)) {
                        continue;
                    }
                    if (world.getPlayerCount() > 0) {
                        VISITED.add(townId);
                        continue;
                    }
                    if (OPENS.containsKey(townId)) {
                        keepAwake(townId, idleSeconds * 1000L);
                        continue;
                    }
                    Long sleepAt = SLEEP_AT.get(townId);
                    if (sleepAt == null) {
                        // First seen with nobody inside and nothing of ours under way: the server loaded it at start.
                        SLEEP_AT.put(townId, now + Math.min(START_GRACE_SECONDS, idleSeconds) * 1000L);
                        continue;
                    }
                    if (now < ENTRY_HOLD.getOrDefault(townId, 0L) || (now < sleepAt && !VISITED.contains(townId))) {
                        continue;
                    }
                    if (SLEEPING.size() >= MAX_SLEEPS_AT_ONCE) {
                        // m2-fix-sleep (D12): the rest wait for a later sweep, still loaded and ready for their Door.
                        continue;
                    }
                    sleep = new CompletableFuture<>();
                    SLEEPING.put(townId, sleep);
                    mostAtOnce = Math.max(mostAtOnce, SLEEPING.size());
                }
                // A sleep that never reaches its removal (its world stopped taking work) must not lock the Door for
                // ever. m2-fix-sleep: a timer of its own, so the sleep's future is completed only by whoever frees the
                // Door, and never once the removal has begun (hunt2_worlds 6: the world must not be removed later under
                // an open that the timer let through).
                CompletableFuture<Void> guarded = sleep;
                String name = world.getName();
                CompletableFuture.delayedExecutor(SLEEP_TIMEOUT_SECONDS, TimeUnit.SECONDS).execute(() -> {
                    boolean freed = false;
                    synchronized (LOCK) {
                        if (SLEEPING.get(townId) == guarded && !REMOVING.contains(townId)) {
                            SLEEPING.remove(townId);
                            givenUp++;
                            freed = true;
                        }
                    }
                    if (freed) {
                        guarded.complete(null);
                        LOG.atWarning().log("Museum interior %s: its sleep did not finish in a minute, the Door is free again", name);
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
                // Only this sleep's own entry: a sleep given up on its timer must not clear a newer one.
                SLEEPING.remove(townId, sleep);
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
                MuseumGalleryRetention.prepareRemoval(world);
                // As the engine's own instance removal does: never on a world thread, the stop joins that thread.
                CompletableFuture.runAsync(() -> {
                    // m2-fix-sleep (hunt2_worlds 6): looked at again under the lock right before the removal. A sleep
                    // whose timer freed the Door meanwhile, or an open under way, means this world is in use again: it
                    // is left alone. Past this point the timer can no longer free the Door, so no open can begin
                    // until the removal below has ended.
                    boolean inUse;
                    synchronized (LOCK) {
                        inUse = SLEEPING.get(townId) != sleep || OPENS.containsKey(townId) || DISSOLVED.contains(townId)
                            || world.getPlayerCount() > 0 || Universe.get().getWorld(name) != world;
                        if (inUse) {
                            SLEEPING.remove(townId, sleep);
                        } else {
                            REMOVING.add(townId);
                        }
                    }
                    if (inUse) {
                        // Review: completed outside the lock, as every other completion of a sleep is, so whatever
                        // waits on it (an open's retry, a dissolve) never runs while this thread holds the lock.
                        sleep.complete(null);
                        LOG.atInfo().log("Museum interior %s: in use again before its sleep could begin; left awake", name);
                        return;
                    }
                    boolean removed = false;
                    long began = System.currentTimeMillis();
                    try {
                        removed = Universe.get().removeWorld(name);
                    } catch (RuntimeException e) {
                        LOG.atWarning().withCause(e).log("Museum interior %s could not be put to sleep", name);
                    } finally {
                        long took = System.currentTimeMillis() - began;
                        synchronized (LOCK) {
                            REMOVING.remove(townId);
                            SLEEPING.remove(townId, sleep);
                            SLEEP_AT.remove(townId);
                            VISITED.remove(townId);
                            ENTRY_HOLD.remove(townId);
                            if (removed) {
                                removals++;
                                removalMillis += took;
                                longestRemovalMillis = Math.max(longestRemovalMillis, took);
                            }
                        }
                        sleep.complete(null);
                        if (removed) {
                            LOG.atInfo().log("Museum interior %s: empty world removed in %d ms (%s)", name, took,
                                world.getWorldConfig().isDeleteOnRemove() ? "temporary galleries" : "authored galleries kept on disk");
                        }
                        // The next interior waiting for its sleep need not wait for the next five-second sweep.
                        try {
                            com.hexvane.aetherhaven.ModScheduler.execute(MuseumInteriorLifecycle::sweep);
                        } catch (RuntimeException shuttingDown) {
                            LOG.atFine().log("Museum interiors: no sweep after a sleep (%s)", shuttingDown);
                        }
                    }
                }, REMOVER);
            });
        } catch (RuntimeException e) {
            stayAwake.run();
        }
    }

    /** For the checks: what the sleeps of this server run did, in words. */
    @Nonnull
    static String sleepStats() {
        synchronized (LOCK) {
            return "sleeps under way now " + SLEEPING.size() + ", most at once " + mostAtOnce + " (cap " + MAX_SLEEPS_AT_ONCE + "), removals " + removals
                + (removals == 0 ? "" : " taking " + removalMillis / removals + " ms on average and " + longestRemovalMillis + " ms at most")
                + ", given up on the timer " + givenUp;
        }
    }

    static int mostSleepsAtOnce() {
        synchronized (LOCK) {
            return mostAtOnce;
        }
    }

    static int sleepsGivenUp() {
        synchronized (LOCK) {
            return givenUp;
        }
    }

    static int sleepsUnderWay() {
        synchronized (LOCK) {
            return SLEEPING.size();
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
            VISITED.remove(townId);
            ENTRY_HOLD.remove(townId);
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
