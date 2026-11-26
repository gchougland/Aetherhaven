package com.hexvane.aetherhaven;

import com.hypixel.hytale.server.core.task.TaskRegistry;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import com.hypixel.hytale.logger.HytaleLogger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The mod's delayed and periodic tasks.
 * <p>
 * Game 0.8 removed {@code HytaleServer.SCHEDULED_EXECUTOR}, a single shared scheduler thread. Plugins now schedule
 * through their own {@link TaskRegistry} ({@code PluginBase#getTaskRegistry()}), which cancels every task when the
 * plugin shuts down and runs each task on a virtual-thread pool worker, several at once. Much of this mod was written
 * for the old single thread (the museum sweep and room pass keep "scheduler thread only" state), so every task here is
 * handed to one mod-owned thread, the lane, and runs one at a time as before. {@link #pool()} is for blocking work
 * that must not hold up the lane (metrics over HTTP).
 * <p>
 * The old shared executor never refused work. The registry refuses it while the plugin is not enabled (during and after
 * shutdown), so the lane methods here drop such a task and return {@code null} instead of throwing into a tick system,
 * page or packet adapter; {@link #pool()} still throws, as the registry does.
 */
public final class ModScheduler {
    private static final ExecutorService LANE =
        Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("Aetherhaven-Scheduler").factory());

    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private ModScheduler() {}

    /** The plugin's own registry, for blocking tasks that may run beside the lane. */
    @Nonnull
    public static TaskRegistry pool() {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            throw new RejectedExecutionException("Aetherhaven is not running");
        }
        return plugin.getTaskRegistry();
    }

    @Nullable
    public static ScheduledFuture<?> schedule(@Nonnull Runnable task, long delay, @Nonnull TimeUnit unit) {
        try {
            return pool().schedule(quiet(task), delay, unit, LANE);
        } catch (RejectedExecutionException notRunning) {
            return dropped(notRunning);
        }
    }

    @Nullable
    public static ScheduledFuture<?> scheduleAtFixedRate(@Nonnull Runnable task, long initialDelay, long period, @Nonnull TimeUnit unit) {
        try {
            return pool().scheduleAtFixedRate(quiet(task), initialDelay, period, unit, LANE);
        } catch (RejectedExecutionException notRunning) {
            return dropped(notRunning);
        }
    }

    @Nullable
    public static ScheduledFuture<?> scheduleWithFixedDelay(@Nonnull Runnable task, long initialDelay, long delay, @Nonnull TimeUnit unit) {
        try {
            return pool().scheduleWithFixedDelay(quiet(task), initialDelay, delay, unit, LANE);
        } catch (RejectedExecutionException notRunning) {
            return dropped(notRunning);
        }
    }

    /**
     * Most lane tasks hand their work to a world with {@code world.execute}, which throws
     * {@link IllegalThreadStateException} once that world stops. The old executor dropped such failures silently;
     * the registry logs every failure at SEVERE, which turned a normal shutdown into a page of errors.
     */
    @Nonnull
    private static Runnable quiet(@Nonnull Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                // World#execute wraps the refusal in a SkipSentryException ("expected during shutdown").
                Throwable cause = e instanceof IllegalThreadStateException ? e : e.getCause();
                if (!(cause instanceof IllegalThreadStateException)) {
                    throw e;
                }
                LOG.atFine().log("Aetherhaven task skipped, its world is stopping: %s", cause.getMessage());
            }
        };
    }

    @Nullable
    private static ScheduledFuture<?> dropped(@Nonnull RejectedExecutionException why) {
        LOG.atFine().log("Aetherhaven task not scheduled: %s", why.getMessage());
        return null;
    }

    /** Runs {@code task} on the lane as soon as it is free. */
    public static void execute(@Nonnull Runnable task) {
        schedule(task, 0, TimeUnit.MILLISECONDS);
    }
}
