package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hexvane.aetherhaven.museum.MuseumStacks;
import com.hexvane.aetherhaven.post.Custody;
import com.hexvane.aetherhaven.post.CustodyLedger;
import com.hexvane.aetherhaven.post.PostBootstrap;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.shopspot.ShopListing;
import com.hexvane.aetherhaven.shopspot.ShopSpotDisplayService;
import com.hexvane.aetherhaven.shopspot.ShopSpotJewelrySupport;
import com.hexvane.aetherhaven.shopspot.ShopSpotPersistence;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Applies {@link TenancyRules} on the world thread: finds the shop at a block, settles rent, credits sales, and ends a
 * lease through the custody ledger (design A.6) so nothing is ever lost and nothing is handed back twice.
 *
 * <p><b>Ending a lease</b>, in this order:
 * <ol>
 *   <li>Freeze: the lease is marked ending at once, so no sale, listing, withdrawal or rent settle touches it.</li>
 *   <li>Write one custody entry, HELD, owned by the tenant, holding every listed stack, the Stock Chest and the gold
 *       (takings, credit, any refund). The ledger write is synchronous to disk on the post's own thread.</li>
 *   <li>Back on the world thread: clear the shop's listings and the lease, credit the treasury the held rent of a used
 *       period, then save the shop spots and the town now.</li>
 *   <li>Release the entry to WAITING. Only now can the tenant take it at a Shop Sign.</li>
 * </ol>
 * A kill between 2 and 4 leaves a HELD entry; {@link #reconcile} on world load replays step 3 (which does nothing a
 * second time once it has landed) and then step 4. A kill before 2 leaves only the freeze mark, which reconcile drops.
 */
public final class TenancyService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final String REF_WORLD = "worldName";
    static final String REF_TOWN = "townId";
    static final String REF_PLOT = "plotId";
    static final String REF_REASON = "reason";
    /** The freeze mark set before the custody entry exists (step 1). */
    static final String PENDING = "pending";

    private TenancyService() {}

    /** A rentable shop building and its lease record. */
    public record Site(@Nonnull TownRecord town, @Nonnull PlotInstance plot, @Nonnull ConstructionDefinition def,
                       @Nonnull ShopLease lease) {}

    /** True when this building can be let: its JSON has a complete {@code tenancy} block. */
    public static boolean isRentable(@Nullable ConstructionDefinition def) {
        return def != null && def.getTenancy() != null && def.getTenancy().isComplete();
    }

    @Nullable
    public static ConstructionDefinition definition(@Nonnull AetherhavenPlugin plugin, @Nonnull PlotInstance plot) {
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null) {
            def = plugin.getConstructionCatalog().get(plugin.getConstructionCatalog().resolveGameplayConstructionId(plot.getConstructionId()));
        }
        return def;
    }

    /** The completed plot whose footprint holds this block, or null. */
    @Nullable
    public static PlotInstance plotAt(@Nonnull TownRecord town, int x, int y, int z) {
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot == null || plot.getState() != PlotInstanceState.COMPLETE) {
                continue;
            }
            PlotFootprintRecord fp = plot.toFootprint();
            if (x >= fp.getMinX() && x <= fp.getMaxX() && z >= fp.getMinZ() && z <= fp.getMaxZ()
                && y >= fp.getMinY() - 1 && y <= fp.getMaxY() + 1) {
                return plot;
            }
        }
        return null;
    }

    /** The rentable shop holding this block, its lease made if needed. Null outside one. */
    @Nullable
    public static Site siteAt(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull Vector3i pos) {
        PlotInstance plot = plotAt(town, pos.x, pos.y, pos.z);
        return plot == null ? null : site(plugin, town, plot);
    }

    @Nullable
    public static Site site(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull PlotInstance plot) {
        ConstructionDefinition def = definition(plugin, plot);
        ShopLease existing = leaseOf(town, plot.getPlotId());
        if (def == null || (!isRentable(def) && (existing == null || !existing.hasPlacedSign()))
            || plot.getState() != PlotInstanceState.COMPLETE) {
            return null;
        }
        return new Site(town, plot, def, town.getShops().getOrCreate(plot.getPlotId()));
    }

    /** The lease of a plot without creating one; null when the plot was never a shop. */
    @Nullable
    public static ShopLease leaseOf(@Nullable TownRecord town, @Nullable UUID plotId) {
        return town == null || town.peekShops() == null ? null : town.peekShops().get(plotId);
    }

    /** The game hour now, 0 to 23. */
    public static int hour(@Nonnull Store<EntityStore> store) {
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        return wtr == null ? 12 : wtr.getGameDateTime().getHour();
    }

    public static long today(@Nonnull Store<EntityStore> store) {
        return VillagerReputationService.currentGameEpochDay(store);
    }

    /** True while customers may buy here and use the doors. */
    public static boolean isOpen(@Nonnull Store<EntityStore> store, @Nonnull ShopLease lease) {
        return TenancyRules.isOpenAt(lease, hour(store));
    }

    /** World position of a prefab-local cell of this plot. */
    @Nullable
    public static Vector3i worldPos(@Nonnull PlotInstance plot, @Nonnull ConstructionDefinition def, @Nullable int[] local) {
        if (local == null) {
            return null;
        }
        Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
        Vector3i d = PrefabLocalOffset.rotate(plot.resolvePrefabYaw(), local[0], local[1], local[2]);
        return new Vector3i(anchor.x + d.x, anchor.y + d.y, anchor.z + d.z);
    }

    // ---- Rent ---------------------------------------------------------------------------------------------------

    /** True when some lease in this world has rent due today. Reads only. */
    static boolean anyRentDue(@Nonnull TownManager tm, long today) {
        for (TownRecord town : tm.allTowns()) {
            if (town.peekShops() == null) {
                continue;
            }
            for (ShopLease lease : town.peekShops().all()) {
                if (TenancyRules.rentIsDue(lease, today) || lease.getArrearsPeriods() > 0 && lease.getSafeGold() > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Settles every due lease in this world, tenant online or not. World thread. */
    public static void settleDueRents(@Nonnull AetherhavenPlugin plugin, @Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        long today = today(store);
        for (TownRecord town : tm.allTowns()) {
            if (town.peekShops() == null) {
                continue;
            }
            boolean changed = false;
            for (ShopLease lease : town.peekShops().all()) {
                long caught = TenancyRules.catchUp(lease);
                if (caught > 0) {
                    town.addTreasuryGoldCoins(caught);
                    changed = true;
                }
                if (!TenancyRules.rentIsDue(lease, today)) {
                    continue;
                }
                TenancyRules.Settlement s = TenancyRules.settle(lease, today);
                town.addTreasuryGoldCoins(s.toTreasury());
                changed = true;
                LOG.atInfo().log("Shops: rent for plot %s in town %s: %s, %s gold to the treasury",
                    lease.getPlotId(), town.getTownId(), s.outcome(), s.toTreasury());
                if (s.ends() != null) {
                    PlotInstance plot = town.findPlotById(lease.getPlotId());
                    if (plot != null) {
                        endLease(plugin, world, town, plot, s.ends(), null);
                    }
                }
            }
            if (changed) {
                tm.updateTown(town);
                TenancySigns.refresh(plugin, world, town);
            }
        }
    }

    // ---- Sales and the safe -------------------------------------------------------------------------------------

    /**
     * A customer bought goods at a display of a rented shop: the takings go to the lease's safe for the tenant.
     * Returns false when the plot has no let lease (the caller then pays out as for any other shop).
     */
    public static boolean creditSale(@Nonnull TownRecord town, @Nullable UUID plotId, long total) {
        ShopLease lease = leaseOf(town, plotId);
        if (lease == null || !lease.hasTenant()) {
            return false;
        }
        town.addTreasuryGoldCoins(TenancyRules.creditSale(lease, total));
        return true;
    }

    // ---- Ending a lease -----------------------------------------------------------------------------------------

    /**
     * Ends a lease (design A.6). Safe to call twice: an ending lease is left alone. {@code done} runs on the world
     * thread with the custody entry (WAITING), or null when nothing was ended.
     */
    public static void endLease(@Nonnull AetherhavenPlugin plugin, @Nonnull World world, @Nonnull TownRecord town,
                                @Nonnull PlotInstance plot, @Nonnull TenancyRules.EndReason reason,
                                @Nullable java.util.function.Consumer<Custody.Entry> done) {
        ShopLease lease = leaseOf(town, plot.getPlotId());
        CustodyLedger ledger = PostBootstrap.ledger();
        if (lease == null || !lease.hasTenant() || lease.isEnding() || ledger == null) {
            if (ledger == null && lease != null && lease.hasTenant()) {
                LOG.atWarning().log("Shops: the custody ledger is off, so the lease on plot %s cannot end safely now", plot.getPlotId());
            }
            if (done != null) {
                done.accept(null);
            }
            return;
        }
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        Map<String, String> refs = new HashMap<>();
        refs.put(REF_WORLD, world.getName());
        refs.put(REF_TOWN, town.getTownId().toString());
        refs.put(REF_PLOT, plot.getPlotId().toString());
        refs.put(REF_REASON, reason.name());
        TenancyReturns.freeze(lease);
        StockChestUseInteraction.drainLive(lease);
        // Every listing of the tenant, and every display they placed, go into the one custody entry.
        List<TenancyReturns.Listing> goods = new ArrayList<>();
        if (lease.commercial()) {
            goods.addAll(listings(registry, plot.getPlotId(), lease.getTenantUuid()));
            goods.addAll(placedDisplays(registry, plot.getPlotId(), lease.getTenantUuid()));
        }
        Custody.Draft draft = TenancyReturns.draft(lease, goods, reason, refs);
        ledger.create(draft, Custody.State.HELD).whenComplete((entry, error) -> world.execute(() -> {
            if (error != null || entry == null) {
                // Nothing reached the ledger, so nothing has moved: the shop goes on as it was.
                TenancyReturns.unfreeze(lease);
                LOG.atWarning().withCause(error).log("Shops: could not put the goods of plot %s in custody; the lease goes on", plot.getPlotId());
                if (done != null) {
                    done.accept(null);
                }
                return;
            }
            try {
                applyEnd(plugin, world, town, plot, lease, entry);
            } finally {
                ledger.unreserve(entry.id());
            }
            finishEnd(plugin, world, town, lease, entry, done);
        }));
    }

    /**
     * Step 3: clears the shop and the lease for one HELD entry, then saves the shop spots and the town now. Doing it a
     * second time changes nothing, so recovery can always run it again.
     */
    static void applyEnd(@Nonnull AetherhavenPlugin plugin, @Nonnull World world, @Nonnull TownRecord town,
                         @Nonnull PlotInstance plot, @Nonnull ShopLease lease, @Nonnull Custody.Entry entry) {
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<RecordListing> shown = lease.commercial() ? listings(registry, plot.getPlotId(), entry.owner()) : List.of();
        List<PlacedDisplay> placed = lease.commercial() ? placedDisplays(registry, plot.getPlotId(), entry.owner()) : List.of();
        List<TenancyReturns.Listing> all = new ArrayList<>(shown);
        all.addAll(placed);
        town.addTreasuryGoldCoins(TenancyReturns.clear(lease, entry, all));
        for (RecordListing l : shown) {
            registry.put(l.record());
        }
        // The displays the tenant placed are in custody now: the floor is left empty for the next tenant.
        for (PlacedDisplay d : placed) {
            if (d.cleared) {
                com.hexvane.aetherhaven.shopdisplay.ShopDisplays.takeOutAfterLease(world, store, plugin, registry, lease, d.record);
            }
        }
        // The building goes back to its own state: no goods, and no Sold out cards either.
        for (ShopSpotRecord r : lease.commercial() ? registry.listForPlot(plot.getPlotId()) : List.<ShopSpotRecord>of()) {
            for (var slot : r.slots()) {
                if (!slot.hasStock()) slot.setSoldOut(false);
            }
            ShopSpotDisplayService.syncDisplay(world, store, plugin, registry, r, town);
        }
        ShopSpotPersistence.save(world, plugin, registry);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        tm.markDirty(town);
        tm.saveToDisk();
    }

    /** Step 4: the entry may now be claimed; the lease is free to let again. */
    private static void finishEnd(@Nonnull AetherhavenPlugin plugin, @Nonnull World world, @Nonnull TownRecord town,
                                  @Nonnull ShopLease lease, @Nonnull Custody.Entry entry,
                                  @Nullable java.util.function.Consumer<Custody.Entry> done) {
        CustodyLedger ledger = PostBootstrap.ledger();
        if (ledger == null) {
            return;
        }
        ledger.release(entry.id()).whenComplete((released, error) -> world.execute(() -> {
            if (error != null) {
                LOG.atWarning().withCause(error).log("Shops: custody entry %s stays held until the next start", entry.id());
                if (done != null) {
                    done.accept(null);
                }
                return;
            }
            TenancyReturns.released(lease, entry);
            AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
            TenancySigns.refresh(plugin, world, town);
            if (done != null) {
                done.accept(released);
            }
        }));
    }

    /**
     * World load: finishes every lease end a stop or a kill interrupted in this world, and drops freeze marks whose
     * custody entry never reached the ledger ({@link TenancyReturns#replay}, {@link TenancyReturns#dropStaleMark}).
     */
    public static void reconcile(@Nonnull AetherhavenPlugin plugin, @Nonnull World world) {
        CustodyLedger ledger = PostBootstrap.ledger();
        if (ledger == null) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (Custody.Entry entry : ledger.inState(Custody.State.HELD)) {
            if (entry.kind() != Custody.Kind.SHOP_RETURN || !world.getName().equals(entry.refs().get(REF_WORLD))) {
                continue;
            }
            UUID townId = parse(entry.refs().get(REF_TOWN));
            UUID plotId = parse(entry.refs().get(REF_PLOT));
            TownRecord town = townId == null ? null : tm.getTown(townId);
            PlotInstance plot = town == null || plotId == null ? null : town.findPlotById(plotId);
            ShopLease lease = plot == null ? null : leaseOf(town, plot.getPlotId());
            if (!ledger.tryReserve(entry.id())) {
                continue;
            }
            if (lease == null) {
                // The town or plot is gone; the goods in custody are the only copy left. Hand them back.
                ledger.release(entry.id()).whenComplete((e, x) -> ledger.unreserve(entry.id()));
                continue;
            }
            if (TenancyReturns.replay(lease, entry) == TenancyReturns.Replay.LEAVE) {
                ledger.unreserve(entry.id());
                LOG.atWarning().log("Shops: custody entry %s does not match the lease on plot %s; left held for an admin",
                    entry.id(), plot.getPlotId());
                continue;
            }
            try {
                applyEnd(plugin, world, town, plot, lease, entry);
            } finally {
                ledger.unreserve(entry.id());
            }
            finishEnd(plugin, world, town, lease, entry, null);
        }
        for (TownRecord town : tm.allTowns()) {
            if (town.peekShops() == null) {
                continue;
            }
            boolean changed = false;
            for (ShopLease lease : town.peekShops().all()) {
                String id = lease.getEndingCustodyId();
                if (id == null) {
                    continue;
                }
                Custody.Entry e = PENDING.equals(id) ? null : ledger.get(id);
                changed |= TenancyReturns.dropStaleMark(lease, e == null ? null : e.state());
            }
            if (changed) {
                tm.updateTown(town);
            }
        }
    }

    /** A display record as {@link TenancyReturns} sees it. */
    record RecordListing(@Nonnull ShopSpotRecord record) implements TenancyReturns.Listing {
        @Override
        public UUID seller() {
            return record.getSellerUuid();
        }

        @Override
        public List<String> stacks() {
            return encodeListing(record);
        }

        @Override
        public void clear() {
            ShopListing.clear(record);
        }
    }

    /** One display item as a custody stack. Replaced only by tests, which have no item assets. */
    static java.util.function.Function<String, String> displayItemEncoder = id -> MuseumStacks.encode(new ItemStack(id, 1));

    /** A display a tenant placed by hand: at lease end its own item goes to custody with their goods. */
    static final class PlacedDisplay implements TenancyReturns.Listing {
        final ShopSpotRecord record;
        boolean cleared;

        PlacedDisplay(@Nonnull ShopSpotRecord record) {
            this.record = record;
        }

        @Override
        public UUID seller() {
            return record.getPlacedBy();
        }

        @Override
        public List<String> stacks() {
            String saved = record.getPlacedItemId() == null ? null : displayItemEncoder.apply(record.getPlacedItemId());
            return saved == null ? List.of() : List.of(saved);
        }

        @Override
        public void clear() {
            cleared = true;
        }
    }

    /** Every display on the plot this player placed by hand. */
    @Nonnull
    static List<PlacedDisplay> placedDisplays(@Nonnull ShopSpotRegistry registry, @Nonnull UUID plotId, @Nullable UUID placer) {
        List<PlacedDisplay> out = new ArrayList<>();
        if (placer == null) {
            return out;
        }
        for (ShopSpotRecord record : registry.listForPlot(plotId)) {
            if (placer.equals(record.getPlacedBy()) && record.getPlacedItemId() != null) {
                out.add(new PlacedDisplay(record));
            }
        }
        return out;
    }

    @Nonnull
    static List<RecordListing> listings(@Nonnull ShopSpotRegistry registry, @Nonnull UUID plotId, @Nullable UUID seller) {
        List<RecordListing> out = new ArrayList<>();
        for (ShopSpotRecord r : tenantListings(registry, plotId, seller)) {
            out.add(new RecordListing(r));
        }
        return out;
    }
    @Nonnull
    static List<ShopSpotRecord> tenantListings(@Nonnull ShopSpotRegistry registry, @Nonnull UUID plotId, @Nullable UUID tenant) {
        List<ShopSpotRecord> out = new ArrayList<>();
        if (tenant == null) {
            return out;
        }
        for (ShopSpotRecord record : registry.listPlayerListingsOnPlot(plotId)) {
            if (record.isPlayerControlled() && record.hasStock() && tenant.equals(record.getSellerUuid())) {
                out.add(record);
            }
        }
        return out;
    }

    /** A listing as custody stacks, split into whole stacks the bag can hold. */
    @Nonnull
    static List<String> encodeListing(@Nonnull ShopSpotRecord record) {
        List<String> out = new ArrayList<>();
        String itemId = record.getItemId();
        int left = record.getStock();
        if (itemId == null || left <= 0) {
            return out;
        }
        Item item = Item.getAssetMap().getAsset(itemId);
        int max = item == null ? 64 : Math.max(1, item.getMaxStack());
        while (left > 0) {
            int n = Math.min(max, left);
            ItemStack stack = ShopListing.stack(record, n);
            if (stack == null) {
                stack = ShopSpotJewelrySupport.buildListingStack(itemId, n, record);
            }
            String saved = MuseumStacks.encode(stack);
            if (saved != null) {
                out.add(saved);
            }
            left -= n;
        }
        return out;
    }

    @Nonnull
    static TenancyRules.EndReason reasonOf(@Nonnull Custody.Entry entry) {
        try {
            return TenancyRules.EndReason.valueOf(entry.refs().getOrDefault(REF_REASON, "GIVEN_BACK"));
        } catch (IllegalArgumentException e) {
            return TenancyRules.EndReason.GIVEN_BACK;
        }
    }

    @Nullable
    static UUID parse(@Nullable String raw) {
        try {
            return raw == null ? null : UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Gold coins split into whole stacks. */
    @Nonnull
    static List<ItemStack> coins(long gold) {
        List<ItemStack> out = new ArrayList<>();
        Item coin = Item.getAssetMap().getAsset(AetherhavenConstants.ITEM_GOLD_COIN);
        int max = coin == null ? 100 : Math.max(1, coin.getMaxStack());
        long left = gold;
        while (left > 0) {
            int n = (int) Math.min(max, left);
            out.add(new ItemStack(AetherhavenConstants.ITEM_GOLD_COIN, n));
            left -= n;
        }
        return out;
    }

    static CompletableFuture<Void> done() {
        return CompletableFuture.completedFuture(null);
    }
}
