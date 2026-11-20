package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;

/**
 * The awake-only room task (DESIGN 5.4 and 7.2): every {@link #PERIOD_SECONDS} seconds, for every interior that is
 * awake, it calls each listener on that interior's thread; nothing runs for an interior that is asleep.
 * OWNER: m2-life (the task, and calling {@code awake} and {@code asleep} from the lifecycle). The listener list is
 * the SEAM: listeners are added in MuseumBootstrap only (m2-screens' HUD line, m2-extras' glint and patrons).
 */
public final class MuseumRoomTask {
    public static final int PERIOD_SECONDS = 2;
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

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

    /** m2-life: start the task here (and hook awake and asleep into MuseumInteriorLifecycle). Empty in B0. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
