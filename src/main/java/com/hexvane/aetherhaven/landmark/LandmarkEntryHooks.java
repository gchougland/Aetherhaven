package com.hexvane.aetherhaven.landmark;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;

/**
 * Told every time a player walks into a landmark's entry box, not only the first time. {@code landmark.discovered}
 * fires once per player and landmark; a quest step "go to the ruin" must also count for a ruin the player already
 * knows, so it listens here.
 *
 * <p>Where trigger volumes are off the entry check is a proximity test twice a second, so a listener may be called
 * again and again while a player stands inside: keep it cheap and idempotent. Called on the world thread, possibly
 * inside a tick system: write nothing to the entity store directly (defer with {@code world.execute}).
 *
 * <p>Stage 8 may expose this to addons ({@code onEnter}).
 */
public final class LandmarkEntryHooks {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private LandmarkEntryHooks() {}

    @FunctionalInterface
    public interface Listener {
        void entered(@Nonnull World world, @Nonnull Ref<EntityStore> player, @Nonnull UUID playerUuid, @Nonnull LandmarkRecord landmark);
    }

    /** Adds a listener once; adding the same listener again does nothing. */
    public static void add(@Nonnull Listener listener) {
        LISTENERS.addIfAbsent(listener);
    }

    public static void remove(@Nonnull Listener listener) {
        LISTENERS.remove(listener);
    }

    /** Called by the entry detection for every entry it sees. */
    public static void fire(
        @Nonnull World world, @Nonnull Ref<EntityStore> player, @Nonnull UUID playerUuid, @Nonnull LandmarkRecord landmark
    ) {
        for (Listener l : LISTENERS) {
            try {
                l.entered(world, player, playerUuid, landmark);
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("A landmark entry listener failed for %s", landmark);
            }
        }
    }
}
