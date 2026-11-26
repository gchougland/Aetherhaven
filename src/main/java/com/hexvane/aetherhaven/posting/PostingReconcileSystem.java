package com.hexvane.aetherhaven.posting;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

/**
 * Runs {@link PostingEngine#reconcile} about once a second per world, and four times a second while a move is
 * under way so a burst in town and the arrival follow each other closely.
 *
 * <p>A world with no postings costs one volatile read per tick. The reconcile itself is queued with
 * {@link World#execute}, because entities may not be made or removed while the store is processing.
 */
public final class PostingReconcileSystem extends TickingSystem<EntityStore> {
    private static final long IDLE_INTERVAL_MS = 1_000L;
    private static final long TRANSIT_INTERVAL_MS = 250L;

    @Nonnull
    private final AetherhavenPlugin plugin;
    private final ConcurrentHashMap<String, Long> lastRunByWorld = new ConcurrentHashMap<>();

    public PostingReconcileSystem(@Nonnull AetherhavenPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void tick(float dt, int systemIndex, @Nonnull Store<EntityStore> store) {
        if (!Postings.any()) {
            return;
        }
        World world = store.getExternalData().getWorld();
        PostingLedger ledger = Postings.ledgerIfPresent(world.getName());
        if (ledger == null || ledger.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastRunByWorld.get(world.getName());
        long interval = ledger.anyTransit() ? TRANSIT_INTERVAL_MS : IDLE_INTERVAL_MS;
        if (last != null && now - last < interval) {
            return;
        }
        lastRunByWorld.put(world.getName(), now);
        world.execute(() -> PostingEngine.reconcile(world, plugin));
    }
}
