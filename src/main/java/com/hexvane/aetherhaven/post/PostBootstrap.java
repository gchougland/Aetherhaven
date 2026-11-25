package com.hexvane.aetherhaven.post;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Starts and stops the shared post foundations (design section 1): the {@link PlayerDirectory}, the
 * {@link CustodyLedger}, the {@link PlayerPostState} component and the post's single IO thread. Core, not a feature
 * pack: shops and mail both need it, either one switched off.
 *
 * <p>Features call {@link #ledger()} and {@link #directory()} (null when the post could not start: then refuse the
 * action and move nothing). On every {@code PlayerReadyEvent} the player is recorded in the directory; on the first ready
 * of each connection the ledger's join recovery runs from the player's {@link PlayerPostState} and settled ids are pruned.
 *
 * <p>The plugin calls {@link #register} from setup and {@link #shutdown} from shutdown; keep these signatures.
 */
public final class PostBootstrap {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    @Nullable
    private static volatile ExecutorService io;
    @Nullable
    private static volatile CustodyLedger ledger;
    @Nullable
    private static volatile PlayerDirectory directory;
    /** Players whose join recovery ran on this connection. */
    private static final Set<UUID> RECOVERED = ConcurrentHashMap.newKeySet();

    private PostBootstrap() {}

    /** The live ledger, or null when the post could not start (its file is unreadable) or has shut down. */
    @Nullable
    public static CustodyLedger ledger() {
        return ledger;
    }

    /** The live directory, or null when the post could not start or has shut down. */
    @Nullable
    public static PlayerDirectory directory() {
        return directory;
    }

    /** {@code <pluginData>/post}. */
    @Nonnull
    public static Path folder(@Nonnull Path pluginData) {
        return pluginData.resolve("post");
    }

    /** Plugin setup: registers the component and the player hooks, and loads both files. */
    public static void register(@Nonnull AetherhavenPlugin plugin) {
        PlayerPostState.register(plugin.getEntityStoreRegistry());
        ExecutorService thread = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "Aetherhaven-Post-IO");
            t.setDaemon(true);
            return t;
        });
        io = thread;
        Path dir = folder(plugin.getDataDirectory());
        try {
            directory = PlayerDirectory.open(dir.resolve("players.json"), thread, System::currentTimeMillis);
        } catch (IOException e) {
            LOG.atSevere().withCause(e).log("Post: players.json and its backup cannot be read; the player directory is off");
        }
        try {
            ledger = CustodyLedger.open(dir.resolve("custody.json"), thread, System::currentTimeMillis);
        } catch (IOException e) {
            LOG.atSevere().withCause(e).log("Post: custody.json and its backup cannot be read; nothing can be put in or taken from custody until it is repaired");
        }
        plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, PostBootstrap::onReady);
        plugin.getEventRegistry().registerGlobal(PlayerDisconnectEvent.class, e -> RECOVERED.remove(e.getPlayerRef().getUuid()));
    }

    /** Plugin shutdown: lets queued writes finish (bounded), then stops the IO thread. */
    public static void shutdown() {
        ExecutorService thread = io;
        io = null;
        ledger = null;
        directory = null;
        RECOVERED.clear();
        if (thread == null) {
            return;
        }
        thread.shutdown();
        try {
            if (!thread.awaitTermination(10, TimeUnit.SECONDS)) {
                LOG.atWarning().log("Post: writes still queued after 10 s at shutdown");
                thread.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            thread.shutdownNow();
        }
    }

    private static void onReady(@Nonnull PlayerReadyEvent event) {
        Player player = event.getPlayer();
        if (player == null || player.getWorld() == null) {
            return;
        }
        World world = player.getWorld();
        world.execute(() -> {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
            if (playerRef == null || playerRef.getUuid() == null) {
                return;
            }
            UUID uuid = playerRef.getUuid();
            PlayerPostState state = PlayerPostState.getOrNull(store, ref);
            // Snapshots taken here, on the world thread; the futures below run on the post IO thread.
            Set<UUID> blocked = state == null ? null : state.blocked();
            Set<String> outbox = state == null ? Set.of() : state.outbox();
            Set<String> received = state == null ? Set.of() : state.received();
            PlayerDirectory dir = directory;
            if (dir != null && playerRef.getUsername() != null) {
                dir.seen(uuid, playerRef.getUsername(), townIds(uuid))
                    .thenCompose(seen -> blocked == null || seen.blocked().equals(blocked)
                        ? java.util.concurrent.CompletableFuture.completedFuture(seen)
                        : dir.setBlocked(uuid, blocked))
                    .exceptionally(error -> {
                        LOG.atWarning().withCause(error).log("Post: could not record player %s in the directory", uuid);
                        return null;
                    });
            }
            CustodyLedger custody = ledger;
            // Only on the first ready of a connection: the component was just read from the player's file. On a later
            // world change it may be ahead of the file, and recovery must judge by the file.
            if (custody == null || !RECOVERED.add(uuid)) {
                return;
            }
            custody.recover(uuid, outbox, received).whenComplete((recovery, error) -> {
                if (error != null) {
                    // Not retried on this connection: a later ready may be a world change, judged from memory.
                    LOG.atWarning().withCause(error).log("Post: join recovery failed for %s; it runs again next connection", uuid);
                    return;
                }
                if (!recovery.changed().isEmpty()) {
                    LOG.atInfo().log("Post: resolved %s custody entries for %s on join", recovery.changed().size(), uuid);
                }
                if (recovery.pruneOutbox().isEmpty() && recovery.pruneReceived().isEmpty()) {
                    return;
                }
                world.execute(() -> {
                    if (!ref.isValid()) {
                        return;
                    }
                    PlayerPostState live = PlayerPostState.getOrNull(ref.getStore(), ref);
                    if (live != null) {
                        live.prune(recovery);
                    }
                });
            });
        });
    }

    @Nonnull
    private static List<String> townIds(@Nonnull UUID player) {
        List<String> out = new ArrayList<>();
        try {
            for (TownRecord town : AetherhavenWorldRegistries.listTownsForPlayerAcrossWorlds(player)) {
                if (town.getTownId() != null) {
                    out.add(town.getTownId().toString());
                }
            }
        } catch (RuntimeException e) {
            LOG.atFine().withCause(e).log("Post: towns of %s not read", player);
        }
        return out;
    }
}
