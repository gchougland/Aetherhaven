package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nonnull;

/**
 * The awake-only room task (DESIGN 5.4 and 7.2): every {@link #PERIOD_SECONDS} seconds, for every interior that is
 * awake, it calls each listener on that interior's thread; nothing runs for an interior that is asleep.
 * OWNER: m2-life (the task, and calling {@code awake} and {@code asleep} from the lifecycle). The listener list is
 * the SEAM: listeners are added in MuseumBootstrap only (m2-screens' HUD line, m2-extras' glint and patrons).
 *
 * <p>How it knows: an interior is a world in the universe. A world object it has not seen for that town is a wake;
 * {@code awake} is called on the first pass after the open that loaded or built it has finished (its reconcile ran
 * inside that open). A town whose world left the universe went to sleep or was dissolved: {@code asleep}, once.
 */
public final class MuseumRoomTask {
    public static final int PERIOD_SECONDS = 2;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    /** The scheduler's thread only. The world object each town's interior had at the last pass. */
    private static final Map<UUID, World> SEEN = new HashMap<>();
    /** The scheduler's thread only. Towns whose current world has had its {@code awake}. */
    private static final Map<UUID, World> WOKEN = new HashMap<>();
    private static final AtomicLong TICKS = new AtomicLong();
    private static final AtomicLong AWAKES = new AtomicLong();
    private static final AtomicLong ASLEEPS = new AtomicLong();
    private static volatile boolean started;

    private MuseumRoomTask() {}

    /** Something that wants the awake-only tick. Every method runs on the interior world's thread and must not block. */
    public interface Listener {
        /** Every {@link #PERIOD_SECONDS} seconds while the interior is awake (it is awake only with a player inside or just after). */
        void tick(@Nonnull World interior, @Nonnull UUID townId);

        /** Once after each wake, when the reconcile has finished. */
        default void awake(@Nonnull World interior, @Nonnull UUID townId) {}

        /** Once when the interior goes to sleep or is dissolved; the world may already be gone, so only the id is given. */
        default void asleep(@Nonnull UUID townId) {}
    }

    /** Called from MuseumBootstrap.register only. */
    public static void addListener(@Nonnull Listener listener) {
        LISTENERS.add(listener);
    }

    /** m2-life: the listeners to call, in the order they were added. */
    @Nonnull
    static List<Listener> listeners() {
        return LISTENERS;
    }

    /** For the checks: interior ticks sent, awakes sent, asleeps sent, since the server started. */
    static long[] counters() {
        return new long[] {TICKS.get(), AWAKES.get(), ASLEEPS.get()};
    }

    /** Plugin setup: starts the task once. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        if (started) {
            return;
        }
        started = true;
        com.hexvane.aetherhaven.ModScheduler.scheduleWithFixedDelay(MuseumRoomTask::pass, PERIOD_SECONDS, PERIOD_SECONDS, TimeUnit.SECONDS);
    }

    /** The shared scheduler's thread. Looks only; every listener call goes to its interior's own thread. */
    private static void pass() {
        try {
            // m2-glue: nothing ticks for an interior until the server has finished booting. Interiors that were in
            // memory at shutdown are loaded again by the boot itself; the first pass then reached the HUD line two
            // seconds into the plugin's own start, the HUD asked for the plan, and the plan's read of the room files
            // (ClasspathResourceScanner closes the jar it lists) cut the stream the plugin was reading on the main
            // thread at that moment: "Failed to start Hexvane:Aetherhaven ... Stream closed", the server gone. Seen
            // in two of six restarts with kept interiors (run folders final-1 boot 2 and r4-fleet boot 2).
            HytaleServer server = HytaleServer.get();
            if (server != null && !server.isBooted()) {
                return;
            }
            Map<UUID, World> now = new HashMap<>();
            for (World world : new ArrayList<>(Universe.get().getWorlds().values())) {
                UUID townId = MuseumInteriorService.townIdOf(world);
                if (townId != null && MuseumInteriorService.isInterior(world) && world.isAlive()) {
                    now.put(townId, world);
                }
            }
            for (Map.Entry<UUID, World> gone : new ArrayList<>(SEEN.entrySet())) {
                if (now.get(gone.getKey()) != gone.getValue()) {
                    SEEN.remove(gone.getKey());
                    if (WOKEN.remove(gone.getKey()) != null) {
                        asleep(gone.getKey());
                    }
                }
            }
            for (Map.Entry<UUID, World> entry : now.entrySet()) {
                UUID townId = entry.getKey();
                World world = entry.getValue();
                SEEN.put(townId, world);
                if (MuseumInteriorLifecycle.opening(townId) || MuseumInteriorLifecycle.goingToSleep(townId) || MuseumInteriorLifecycle.dissolved(townId)) {
                    continue;
                }
                boolean wake = WOKEN.get(townId) != world;
                WOKEN.put(townId, world);
                if (wake) {
                    AWAKES.incrementAndGet();
                }
                TICKS.incrementAndGet();
                if (LISTENERS.isEmpty()) {
                    continue;
                }
                // A world that closes between the look and here refuses the task: only that town misses this pass.
                try {
                    world.execute(() -> {
                    for (Listener listener : LISTENERS) {
                        try {
                            if (wake) {
                                listener.awake(world, townId);
                            }
                            listener.tick(world, townId);
                        } catch (RuntimeException e) {
                            LOG.atWarning().withCause(e).log("Museum room task: %s failed in %s", listener.getClass().getSimpleName(), world.getName());
                        }
                    }
                    });
                } catch (RuntimeException refused) {
                    if (wake) {
                        // Its awake never reached the listeners: no asleep is owed for this world either.
                        WOKEN.remove(townId);
                    }
                    LOG.atFine().log("Museum room task: %s refused its tick (%s)", world.getName(), refused);
                }
            }
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum room task: a pass failed");
        }
    }

    private static void asleep(UUID townId) {
        ASLEEPS.incrementAndGet();
        for (Listener listener : LISTENERS) {
            try {
                listener.asleep(townId);
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Museum room task: %s failed going to sleep for town %s", listener.getClass().getSimpleName(), townId);
            }
        }
    }
}
