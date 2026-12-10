package com.hexvane.aetherhaven.input;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hands each Aetherhaven input action press to whoever wants it.
 *
 * <p>Actions are global: the game sends them whatever the player holds. So a session (plot placement, Plot Creator,
 * RTS) or a tool registers a {@link Handler} for an action, and the router asks the handlers in priority order until
 * one takes the press. A press nobody takes does nothing.
 *
 * <p>Presses arrive on the player's world thread (the game's input action handler is a world packet handler), so
 * handlers may read and write the player's store directly.
 *
 * <p>The router also keeps which actions each player is holding and since when, for key repeat, and can print every
 * press to a player's chat (the {@code /ah test keys trace} spike).
 */
public final class ToolActionRouter {
    /** Which edge of a press this is. Mirrors the game's Started, Completed and Canceled triggers. */
    public enum Phase {
        STARTED,
        COMPLETED,
        CANCELED
    }

    /** One press edge, with the player it came from. */
    public record Press(
        @Nonnull String actionId,
        @Nonnull Phase phase,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull Player player,
        @Nonnull PlayerRef playerRef
    ) {
        public boolean started() {
            return phase == Phase.STARTED;
        }

        /** True for the end of a press, whether released (Completed) or interrupted (Canceled). */
        public boolean ended() {
            return phase != Phase.STARTED;
        }
    }

    /** Receives presses. Returns true when it took the press, which stops lower-priority handlers from seeing it. */
    @FunctionalInterface
    public interface Handler {
        boolean handle(@Nonnull Press press);
    }

    /** Priorities: an active session outranks the held tool, which outranks a global action such as the journal. */
    public static final int SESSION = 300;
    public static final int TOOL = 200;
    public static final int GLOBAL = 100;

    private record Registration(int priority, @Nonnull String owner, @Nonnull Handler handler) {}

    private static final Map<String, List<Registration>> HANDLERS = new ConcurrentHashMap<>();
    /** Per player: action id to the time its press started, in nanoseconds. */
    private static final Map<UUID, Map<String, Long>> HELD = new ConcurrentHashMap<>();
    private static final Set<UUID> TRACING = ConcurrentHashMap.newKeySet();

    private ToolActionRouter() {}

    /**
     * Adds a handler for an action. {@code owner} names it in traces and keeps a second registration under the same
     * owner from piling up (it replaces the first).
     */
    public static synchronized void register(@Nonnull String actionId, int priority, @Nonnull String owner, @Nonnull Handler handler) {
        List<Registration> list = HANDLERS.computeIfAbsent(actionId, id -> new CopyOnWriteArrayList<>());
        list.removeIf(r -> r.owner().equals(owner));
        list.add(new Registration(priority, owner, handler));
        List<Registration> sorted = new ArrayList<>(list);
        sorted.sort(Comparator.comparingInt(Registration::priority).reversed());
        list.clear();
        list.addAll(sorted);
    }

    /** The owners of the handlers for an action, highest priority first. */
    @Nonnull
    public static List<String> owners(@Nonnull String actionId) {
        return HANDLERS.getOrDefault(actionId, List.of()).stream().map(Registration::owner).toList();
    }

    /** Removes every handler registered under {@code owner}. */
    public static void unregister(@Nonnull String owner) {
        for (List<Registration> list : HANDLERS.values()) {
            list.removeIf(r -> r.owner().equals(owner));
        }
    }

    /** Called by {@link AetherhavenInputActions} for every press edge of every Aetherhaven action. */
    static void dispatch(@Nonnull Press press) {
        UUID id = press.playerRef().getUuid();
        long now = System.nanoTime();
        Long startedAt = null;
        if (press.started()) {
            HELD.computeIfAbsent(id, k -> new ConcurrentHashMap<>()).put(press.actionId(), now);
        } else {
            Map<String, Long> held = HELD.get(id);
            startedAt = held == null ? null : held.remove(press.actionId());
        }
        String taker = null;
        for (Registration r : HANDLERS.getOrDefault(press.actionId(), List.of())) {
            if (r.handler().handle(press)) {
                taker = r.owner();
                break;
            }
        }
        if (TRACING.contains(id)) {
            trace(press, now, startedAt, taker);
        }
    }

    /** True while the player holds the action down. */
    public static boolean isHeld(@Nonnull UUID playerId, @Nonnull String actionId) {
        Map<String, Long> held = HELD.get(playerId);
        return held != null && held.containsKey(actionId);
    }

    /** How long the player has held the action, in seconds, or -1 when it is not held. */
    public static double heldSeconds(@Nonnull UUID playerId, @Nonnull String actionId) {
        Map<String, Long> held = HELD.get(playerId);
        Long since = held == null ? null : held.get(actionId);
        return since == null ? -1 : (System.nanoTime() - since) / 1e9;
    }

    /** Forgets a player's held keys, for example when they leave. */
    public static void forget(@Nonnull UUID playerId) {
        HELD.remove(playerId);
        TRACING.remove(playerId);
    }

    /** Turns the chat trace on or off for a player and returns the new state. */
    /**
     * Hands a made-up press to the handlers, exactly as a real key would arrive. Development and server tests only
     * ({@code /ah test keys press:...}): a headless test player has no keyboard.
     */
    public static void simulate(@Nonnull Press press) {
        dispatch(press);
    }

    public static boolean toggleTrace(@Nonnull UUID playerId) {
        if (TRACING.remove(playerId)) {
            return false;
        }
        TRACING.add(playerId);
        return true;
    }

    private static final long TRACE_EPOCH = System.nanoTime();

    private static void trace(@Nonnull Press press, long now, @Nullable Long startedAt, @Nullable String taker) {
        StringBuilder line = new StringBuilder()
            .append(String.format("%.3f", (now - TRACE_EPOCH) / 1e9))
            .append("s ")
            .append(press.actionId())
            .append(' ')
            .append(press.phase());
        if (startedAt != null) {
            line.append(String.format(" after %d ms", (now - startedAt) / 1_000_000));
        } else if (press.ended()) {
            line.append(" (no Started seen)");
        }
        line.append(taker == null ? " - nobody took it" : " - taken by " + taker);
        press.playerRef().sendMessage(Message.raw(line.toString()));
    }
}
