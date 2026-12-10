package com.hexvane.aetherhaven.shopdisplay;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.museum.MuseumStacks;
import com.hexvane.aetherhaven.plot.PlotBlockRotationUtil;
import com.hexvane.aetherhaven.plotcreator.PlotCreatorSessions;
import com.hexvane.aetherhaven.poi.PoiEntry;
import com.hexvane.aetherhaven.poi.PoiInteractionKind;
import com.hexvane.aetherhaven.poi.PoiOccupancy;
import com.hexvane.aetherhaven.poi.PoiRegistry;
import com.hexvane.aetherhaven.shopspot.ShopSpotBlock;
import com.hexvane.aetherhaven.shopspot.ShopSpotBlockUtil;
import com.hexvane.aetherhaven.shopspot.ShopSpotDisplayRotation;
import com.hexvane.aetherhaven.shopspot.ShopSpotDisplayService;
import com.hexvane.aetherhaven.shopspot.ShopSpotListingReturns;
import com.hexvane.aetherhaven.shopspot.ShopSpotPersistence;
import com.hexvane.aetherhaven.shopspot.ShopSpotPurchaseService;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.tenancy.ShopLease;
import com.hexvane.aetherhaven.tenancy.TenancyConstants;
import com.hexvane.aetherhaven.tenancy.TenancyService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Player-placed shop displays in the world: placing one inside a shop makes it a working display with its own record,
 * breaking it hands its stock back first, villagers and tourists find and buy at it, and a rented shop's floor is
 * cleared when its lease ends. The rules themselves are in {@link ShopDisplayAccess}, {@link ShopDisplayGeometry} and
 * {@link ShopDisplayKinds}.
 */
public final class ShopDisplays {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final String LANG = "aetherhaven_shop_displays.";
    /** Runtime-only SHOP POI at a display's customer cell, so villagers walk to it during their shopping time. */
    public static final String POI_TAG = "SHOP_DISPLAY";
    private static final long WARN_EVERY_MS = 60_000L;

    private static final Map<UUID, UUID> POI_TO_SPOT = new ConcurrentHashMap<>();
    private static final Map<World, Set<UUID>> POIS_BY_WORLD = new WeakHashMap<>();
    private static final Map<String, Long> LAST_WARNING = new ConcurrentHashMap<>();

    private ShopDisplays() {}

    // ---- Where and who ------------------------------------------------------------------------------------------

    /**
     * The one rule for "inside a shop": the completed plot whose footprint holds the block (one block of slack above
     * and below, as the let-shop guard uses). An interior volume can replace this later.
     */
    @Nullable
    public static PlotInstance shopPlotAt(@Nonnull TownRecord town, @Nonnull Vector3i pos) {
        return TenancyService.plotAt(town, pos.x, pos.y, pos.z);
    }

    /** What kind of shop a plot is. */
    @Nonnull
    public static ShopDisplayAccess.ShopKind kindOf(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nullable PlotInstance plot) {
        if (plot == null || plot.getState() != PlotInstanceState.COMPLETE) {
            return ShopDisplayAccess.ShopKind.NONE;
        }
        var rental = TenancyService.leaseOf(town, plot.getPlotId());
        if (TenancyService.isRentable(TenancyService.definition(plugin, plot))
            || rental != null && rental.hasPlacedSign() && rental.commercial() && rental.hasTenant()) {
            return ShopDisplayAccess.ShopKind.RENTED;
        }
        if (ShopSpotPurchaseService.isPlayerShopPlot(plugin, town, plot.getPlotId())) {
            return ShopDisplayAccess.ShopKind.PLAYER_SHOP;
        }
        return ShopDisplayAccess.ShopKind.NONE;
    }

    @Nonnull
    static ShopDisplayAccess.Who who(@Nonnull TownRecord town, @Nullable PlotInstance plot, @Nullable UUID player,
                                    boolean creative, boolean creatorBounds) {
        ShopLease lease = plot == null ? null : TenancyService.leaseOf(town, plot.getPlotId());
        UUID tenant = lease == null ? null : lease.getTenantUuid();
        boolean ending = lease != null && lease.isEnding();
        boolean manage = player != null && town.playerCanUseShopSpots(player);
        return new ShopDisplayAccess.Who(player, creative, creatorBounds, tenant, ending, manage);
    }

    /** True when this record stands on a block that has a display layout (a counter, shelf, rack, ...). */
    public static boolean isDisplayRecord(@Nonnull World world, @Nonnull ShopSpotRecord record) {
        BlockType bt = ChunkSectionBlockUtil.blockType(world, record.getBlockX(), record.getBlockY(), record.getBlockZ());
        return bt != null && ShopFixtureCatalog.isDisplay(bt.getId());
    }

    /** How many displays the plot has now, not counting the given cell. Old Shop Spots are not displays. */
    public static int displayCount(@Nonnull World world, @Nonnull ShopSpotRegistry registry, @Nonnull UUID plotId, @Nullable Vector3i except) {
        int n = 0;
        for (ShopSpotRecord r : registry.listForPlot(plotId)) {
            if (except != null && ShopSpotRegistry.sameBlock(r, except)) {
                continue;
            }
            if (r.getPlacedItemId() != null || isDisplayRecord(world, r)) {
                n++;
            }
        }
        return n;
    }

    public static int capFor(@Nonnull AetherhavenPlugin plugin, @Nonnull PlotInstance plot) {
        String id = plot.getConstructionId();
        return ShopDisplayRules.get().capFor(id, plugin.getConstructionCatalog().resolveGameplayConstructionId(id));
    }

    /**
     * The cells a block of this type covers at this rotation, as offsets from its main cell (the main cell included):
     * one for a counter, two for the mannequin, more for a wardrobe-sized shelf. Read from the block's own hitbox, the
     * way the game places its filler cells.
     */
    @Nonnull
    public static List<Vector3i> footprint(@Nullable BlockType type, int rotationIndex) {
        List<Vector3i> out = new ArrayList<>();
        out.add(new Vector3i(0, 0, 0));
        if (type == null) {
            return out;
        }
        var boxes = com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes == null) {
            return out;
        }
        FillerBlockUtil.forEachFillerBlock(boxes.get(rotationIndex), (dx, dy, dz) -> {
            if (dx != 0 || dy != 0 || dz != 0) {
                out.add(new Vector3i(dx, dy, dz));
            }
        });
        return out;
    }

    /** The footprint of the display standing at this main cell, read from the world. */
    @Nonnull
    public static List<Vector3i> footprintAt(@Nonnull World world, @Nonnull Vector3i origin) {
        return footprint(ChunkSectionBlockUtil.blockType(world, origin.x, origin.y, origin.z),
            ChunkSectionBlockUtil.rotationIndex(world, origin.x, origin.y, origin.z));
    }

    /** Pure: true when every cell of the footprint lies in the same shop plot as the main cell. */
    public static boolean wholyInside(@Nonnull Vector3i origin, @Nonnull List<Vector3i> footprint,
                                      @Nonnull java.util.function.Function<Vector3i, Object> plotAt) {
        Object main = plotAt.apply(origin);
        if (main == null) {
            return false;
        }
        for (Vector3i d : footprint) {
            if (plotAt.apply(new Vector3i(origin.x + d.x, origin.y + d.y, origin.z + d.z)) != main) {
                return false;
            }
        }
        return true;
    }

    /** The cell of a block's main part: a click on the top of a two-cell mannequin is a click on the mannequin. */
    @Nonnull
    public static Vector3i origin(@Nonnull World world, @Nonnull Vector3i pos) {
        return originOf(pos, ChunkSectionBlockUtil.filler(world, pos.x, pos.y, pos.z));
    }

    /** Pure: the main cell of the block whose filler at {@code pos} is {@code filler} (0 for a main cell). */
    @Nonnull
    public static Vector3i originOf(@Nonnull Vector3i pos, int filler) {
        if (filler == 0) {
            return pos;
        }
        return new Vector3i(pos.x - FillerBlockUtil.unpackX(filler), pos.y - FillerBlockUtil.unpackY(filler),
            pos.z - FillerBlockUtil.unpackZ(filler));
    }

    // ---- The town guard -----------------------------------------------------------------------------------------

    /**
     * {@code TownTerritoryPlaceBlockSystem} and {@code TownTerritoryBreakBlockSystem}: true when the guard must let
     * this player place or break this display here, whatever the town's own build rules say. The tenant of a rented
     * shop (member of the town or not) and the player shop's managers arrange their own displays. Everything else is
     * left to the guard.
     */
    public static boolean guardAllows(@Nonnull AetherhavenPlugin plugin, @Nonnull World world, @Nonnull TownRecord town,
                                      @Nonnull UUID player, @Nonnull Vector3i pos, @Nullable String blockId, boolean breaking) {
        if (blockId == null || TenancyConstants.isBlock(blockId, TenancyConstants.SPOT_ID) || !ShopFixtureCatalog.isDisplay(blockId)) {
            return false;
        }
        Vector3i at = breaking ? origin(world, pos) : pos;
        PlotInstance plot = shopPlotAt(town, at);
        ShopDisplayAccess.ShopKind kind = kindOf(plugin, town, plot);
        ShopDisplayAccess.Who who = who(town, plot, player, false, false);
        if (!breaking) {
            return ShopDisplayAccess.mayArrange(kind, who);
        }
        ShopSpotRecord record = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin).getAtBlock(at.x, at.y, at.z);
        // A display with no record here is plain furniture: the tenant or manager may still pick it up.
        return record == null ? ShopDisplayAccess.mayArrange(kind, who) : ShopDisplayAccess.mayBreak(kind, who, record.getPlacedBy());
    }

    // ---- Placing ------------------------------------------------------------------------------------------------

    /**
     * {@code ShopSpotPlaceEventSystem}: a display placed by hand. Returns false when the held item is not a display
     * (the caller goes on as before). Decides now and creates the record on the world thread only once the cell
     * really holds the display, so a placement the guard or the game cancels never leaves a record behind.
     */
    public static boolean handlePlace(@Nonnull AetherhavenPlugin plugin, @Nonnull Ref<EntityStore> playerRef,
                                      @Nonnull Store<EntityStore> store, @Nonnull PlaceBlockEvent event) {
        ItemStack hand = event.getItemInHand();
        String itemId = hand == null || hand.isEmpty() ? null : hand.getItemId();
        if (itemId == null || TenancyConstants.isBlock(itemId, TenancyConstants.SPOT_ID) || !ShopFixtureCatalog.isDisplay(itemId)) {
            return false;
        }
        if (event.isCancelled()) {
            return true;
        }
        Vector3i pos = new Vector3i(event.getTargetBlock());
        World world = store.getExternalData().getWorld();
        Player player = store.getComponent(playerRef, Player.getComponentType());
        UUIDComponent uc = store.getComponent(playerRef, UUIDComponent.getComponentType());
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        UUID uuid = uc == null ? null : uc.getUuid();
        boolean creative = player != null && player.getGameMode() == GameMode.Creative;
        boolean creatorBounds = false;
        if (uuid != null) {
            var session = PlotCreatorSessions.get(uuid);
            creatorBounds = session != null && session.getDraft().isInsideBounds(pos);
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownContainingBlock(world.getName(), pos.x, pos.z);
        PlotInstance plot = town == null ? null : shopPlotAt(town, pos);
        // A display that covers several cells is inside the shop only when all of them are.
        List<Vector3i> cells = footprint(BlockType.getAssetMap().getAsset(itemId), event.getRotation().index());
        if (plot != null && !wholyInside(pos, cells, c -> shopPlotAt(town, c))) {
            plot = null;
        }
        ShopDisplayAccess.ShopKind kind = town == null ? ShopDisplayAccess.ShopKind.NONE : kindOf(plugin, town, plot);
        ShopDisplayAccess.Who who = town == null
            ? new ShopDisplayAccess.Who(uuid, creative, creatorBounds, null, false, false)
            : who(town, plot, uuid, creative, creatorBounds);
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        int now = plot == null ? 0 : displayCount(world, registry, plot.getPlotId(), pos);
        int cap = plot == null ? 0 : capFor(plugin, plot);
        ShopDisplayAccess.Verdict verdict = ShopDisplayAccess.place(kind, who, now, cap);
        switch (verdict) {
            case SILENT -> {}
            case FURNITURE -> tell(pr, "place.furniture", NotificationStyle.Default);
            case REFUSE_WHO -> {
                event.setCancelled(true);
                tell(pr, kind == ShopDisplayAccess.ShopKind.RENTED ? "place.notTenant" : "place.noPermission", NotificationStyle.Warning);
            }
            case REFUSE_NOT_LET -> {
                event.setCancelled(true);
                tell(pr, "place.notLet", NotificationStyle.Warning);
            }
            case REFUSE_CAP -> {
                event.setCancelled(true);
                if (pr != null) {
                    NotificationUtil.sendNotification(pr.getPacketHandler(),
                        Message.translation(LANG + "place.full").param("count", String.valueOf(cap)), NotificationStyle.Warning);
                }
            }
            case RECORD -> {
                UUID townId = town.getTownId();
                UUID plotId = plot.getPlotId();
                String fixtureId = ShopFixtureCatalog.get(itemId).blockId();
                world.execute(() -> finishPlace(world, plugin, pos, townId, plotId, uuid, fixtureId, pr, 0));
            }
        }
        return true;
    }

    /** World thread, after the block went in: the record, or nothing if the placement did not happen. */
    static void finishPlace(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Vector3i pos, @Nonnull UUID townId,
                            @Nonnull UUID plotId, @Nullable UUID placer, @Nonnull String fixtureId, @Nullable PlayerRef pr, int attempt) {
        BlockType bt = ChunkSectionBlockUtil.blockType(world, pos.x, pos.y, pos.z);
        if (bt == null || !ShopFixtureCatalog.isDisplay(bt.getId())) {
            return;
        }
        var store = world.getEntityStore().getStore();
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).getTown(townId);
        PlotInstance plot = town == null ? null : town.findPlotById(plotId);
        if (store == null || town == null || plot == null) {
            return;
        }
        // A row left on this cell by an earlier block is retired first: its stock goes back, never twice.
        ShopSpotRecord old = registry.getAtBlock(pos.x, pos.y, pos.z);
        if (old != null) {
            ShopSpotDisplayService.removeDisplayImmediate(world, store, plugin, registry, old);
            retireRow(registry, pos);
            ShopSpotListingReturns.deliverToOnlineSellers(world, plugin);
        }
        if (displayCount(world, registry, plotId, pos) >= capFor(plugin, plot)) {
            if (pr != null) {
                NotificationUtil.sendNotification(pr.getPacketHandler(),
                    Message.translation(LANG + "place.full").param("count", String.valueOf(capFor(plugin, plot))), NotificationStyle.Warning);
            }
            ShopSpotPersistence.save(world, plugin, registry);
            return;
        }
        ShopSpotRecord record = new ShopSpotRecord();
        record.setSpotId(UUID.randomUUID());
        record.setWorldName(world.getName());
        record.setBlockPosition(pos);
        record.setTownId(townId);
        record.setPlotId(plotId);
        record.setPlayerControlled(true);
        record.setLootTableId("");
        record.setDisplayYawRadians(ShopSpotDisplayRotation.yawFromBlockAt(world, pos));
        record.setPlacedBy(placer);
        record.setPlacedItemId(fixtureId);
        ShopSpotBlock block = new ShopSpotBlock(record.getSpotId().toString(), townId.toString(), plotId.toString(), true, "", true);
        block.applyRecord(record);
        if (!ShopSpotBlockUtil.writeBlockComponent(world, pos, block) && attempt < 3) {
            // The block entity is made a moment after the block; try again on the next task.
            world.execute(() -> finishPlace(world, plugin, pos, townId, plotId, placer, fixtureId, pr, attempt + 1));
            return;
        }
        registry.put(record);
        ShopSpotPersistence.save(world, plugin, registry);
        ShopSpotDisplayService.syncDisplay(world, store, plugin, registry, record, town);
        LOG.atInfo().log("Shop display %s placed at %s on plot %s by %s", fixtureId, pos, plotId, placer);
        if (pr != null) {
            tell(pr, "place.done", NotificationStyle.Success);
            if (standCell(world, record, null) == null) {
                tell(pr, "unreachable", NotificationStyle.Warning);
            }
        }
    }

    // ---- Breaking -----------------------------------------------------------------------------------------------

    /** May this player break this working display in survival? */
    public static boolean mayBreakInSurvival(@Nonnull AetherhavenPlugin plugin, @Nonnull World world, @Nonnull ShopSpotRecord record,
                                             @Nullable UUID player) {
        if (player == null || !isDisplayRecord(world, record)) {
            return false;
        }
        TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).getTown(record.getTownId());
        if (town == null) {
            return false;
        }
        PlotInstance plot = town.findPlotById(record.getPlotId());
        return ShopDisplayAccess.mayBreak(kindOf(plugin, town, plot), who(town, plot, player, false, false), record.getPlacedBy());
    }

    /**
     * After a break: once the cell no longer holds a display, its record goes and its stock is handed back through the
     * returns (or held for an offline seller). If the break did not happen, the display is shown again.
     */
    public static void retireIfGone(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Vector3i pos) {
        world.execute(() -> retireIfGoneNow(world, plugin, pos));
    }

    static void retireIfGoneNow(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Vector3i pos) {
        var store = world.getEntityStore().getStore();
        if (store == null) {
            return;
        }
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        ShopSpotRecord record = registry.getAtBlock(pos.x, pos.y, pos.z);
        if (record == null || !ShopSpotDisplayService.isSpotChunkLoaded(world, record)) {
            return;
        }
        BlockType bt = ChunkSectionBlockUtil.blockType(world, pos.x, pos.y, pos.z);
        if (bt != null && TenancyConstants.isFixture(bt.getId())) {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).getTown(record.getTownId());
            if (town != null) {
                ShopSpotDisplayService.syncDisplay(world, store, plugin, registry, record, town);
            }
            return;
        }
        ShopSpotDisplayService.removeDisplayImmediate(world, store, plugin, registry, record);
        retireRow(registry, pos);
        dropPoi(world, plugin, record.getSpotId());
        ShopSpotPersistence.save(world, plugin, registry);
        ShopSpotListingReturns.deliverToOnlineSellers(world, plugin);
        LOG.atInfo().log("Shop display at %s is gone (the cell now holds %s); record %s retired (stock %s x%s returned or held)", pos,
            bt == null ? "an unloaded block" : bt.getId(), record.getSpotId(), record.getItemId(), record.getStock());
    }

    /**
     * Pure: takes the row off this cell. Stock on it becomes a held return for its seller (exactly once: a second call
     * finds no row), handed over by {@link ShopSpotListingReturns#deliverToOnlineSellers}. Returns the row, or null.
     */
    @Nullable
    public static ShopSpotRecord retireRow(@Nonnull ShopSpotRegistry registry, @Nonnull Vector3i pos) {
        ShopSpotRecord old = registry.getAtBlock(pos.x, pos.y, pos.z);
        if (old == null) {
            return null;
        }
        registry.removeKeepingListing(old);
        return old;
    }

    // ---- Customers ----------------------------------------------------------------------------------------------

    /**
     * Where a customer stands to buy at a display: the free cell in front of it, else one either side, never behind.
     * Claims the cell in {@code occupancy} when given. Null when there is none: the display is never chosen.
     *
     * @return {@code {x, y, z}} feet position, or null
     */
    @Nullable
    public static double[] standCell(@Nonnull World world, @Nonnull ShopSpotRecord record, @Nullable Map<String, Integer> occupancy) {
        Vector3i b = record.getBlockPosition();
        Rotation yaw = PlotBlockRotationUtil.readBlockYaw(world, b);
        for (Vector3i o : ShopDisplayGeometry.standOffsets(yaw, footprintAt(world, b))) {
            int cx = b.x + o.x;
            int cz = b.z + o.z;
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, cx, cz)) {
                continue;
            }
            int standY = VillagerBlockUtil.findStandY(world, cx, cz, b.y + 2);
            // A wall shelf may hang a little above the floor; a customer still reaches it from below.
            if (standY == Integer.MIN_VALUE || standY > b.y + 1 || standY < b.y - 2
                || !VillagerBlockUtil.isNpcStandColumn(world, cx, standY, cz)) {
                continue;
            }
            if (occupancy != null && !PoiOccupancy.tryClaimCell(occupancy, PoiOccupancy.cellKey(cx, standY, cz), 1)) {
                continue;
            }
            return new double[] {cx + 0.5, standY + 0.02, cz + 0.5};
        }
        return null;
    }

    public static boolean reachable(@Nonnull World world, @Nonnull ShopSpotRecord record) {
        return standCell(world, record, null) != null;
    }

    /** True when villagers and tourists buy at this plot's displays: the player shop, or a let rented shop. */
    public static boolean npcBuysHere(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nullable UUID plotId) {
        return plotId != null && (ShopSpotPurchaseService.isPlayerShopPlot(plugin, town, plotId) || isLetShop(town, plotId));
    }

    /** A rented shop with a tenant (sales go to its safe; no clerk). */
    public static boolean isLetShop(@Nullable TownRecord town, @Nullable UUID plotId) {
        ShopLease lease = TenancyService.leaseOf(town, plotId);
        return lease != null && lease.commercial() && lease.hasTenant();
    }

    /** The display a runtime SHOP POI stands for, or null for an authored POI. */
    @Nullable
    public static UUID spotForPoi(@Nullable UUID poiId) {
        return poiId == null ? null : POI_TO_SPOT.get(poiId);
    }

    @Nonnull
    static UUID poiIdFor(@Nonnull UUID spotId) {
        return UUID.nameUUIDFromBytes(("shopdisplay:" + spotId).getBytes(StandardCharsets.UTF_8));
    }

    /** True when the plot has a display a villager can walk up to and buy from now. */
    public static boolean plotHasDisplayPois(@Nonnull World world, @Nonnull UUID plotId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return false;
        }
        PoiRegistry pois = AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin);
        Set<UUID> mine;
        synchronized (POIS_BY_WORLD) {
            mine = new HashSet<>(POIS_BY_WORLD.getOrDefault(world, Set.of()));
        }
        for (UUID id : mine) {
            PoiEntry e = pois.get(id);
            if (e != null && plotId.equals(e.getPlotId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Keeps one runtime SHOP POI at the customer cell of every stocked, reachable display of a shop where NPCs buy.
     * Villagers on their shopping time pick these like any SHOP spot, walk there, look at the display and buy from it.
     * World thread.
     */
    public static void syncPois(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        PoiRegistry pois = AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin);
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Map<UUID, PoiEntry> want = new HashMap<>();
        for (TownRecord town : tm.allTowns()) {
            for (PlotInstance plot : town.getPlotInstances()) {
                if (plot == null || plot.getState() != PlotInstanceState.COMPLETE || !plot.isAllowNpcShopPurchases()
                    || !npcBuysHere(plugin, town, plot.getPlotId())) {
                    continue;
                }
                for (ShopSpotRecord r : registry.listPlayerListingsOnPlot(plot.getPlotId())) {
                    // Displays only: a plain Shop Spot keeps the old way (villagers buy from the shop's own SHOP spot).
                    if (!ChunkSectionBlockUtil.isChunkInMemory(world, r.getBlockX(), r.getBlockZ()) || !isDisplayRecord(world, r)) {
                        continue;
                    }
                    double[] stand = standCell(world, r, null);
                    if (stand == null) {
                        continue;
                    }
                    UUID id = poiIdFor(r.getSpotId());
                    Set<String> tags = new HashSet<>(List.of("SHOP", POI_TAG));
                    float yaw = ShopDisplayGeometry.faceYaw(stand[0], stand[2], r.getBlockX() + 0.5, r.getBlockZ() + 0.5);
                    want.put(id, new PoiEntry(id, town.getTownId(), (int) Math.floor(stand[0]), (int) Math.floor(stand[1]),
                        // Scored like the shops' own seated SHOP spots (fun, the same weight), so a shopper picks the
                        // nearest; not a work surface (those are skipped outside work hours) and not a seat (no mount,
                        // and the villager walks right up to the cell).
                        (int) Math.floor(stand[2]), tags, 1, plot.getPlotId(), null, PoiInteractionKind.USE_BENCH, false, null,
                        stand[0], stand[1], stand[2], yaw));
                    POI_TO_SPOT.put(id, r.getSpotId());
                }
            }
        }
        Set<UUID> had;
        synchronized (POIS_BY_WORLD) {
            had = POIS_BY_WORLD.computeIfAbsent(world, w -> new HashSet<>());
            for (UUID id : new ArrayList<>(had)) {
                PoiEntry now = pois.get(id);
                PoiEntry next = want.get(id);
                if (next == null || now == null || now.getX() != next.getX() || now.getY() != next.getY() || now.getZ() != next.getZ()) {
                    pois.unregisterEphemeral(id);
                    had.remove(id);
                    if (next == null) {
                        POI_TO_SPOT.remove(id);
                    }
                }
            }
            for (Map.Entry<UUID, PoiEntry> e : want.entrySet()) {
                if (!had.contains(e.getKey())) {
                    pois.registerEphemeral(e.getValue());
                    had.add(e.getKey());
                }
            }
        }
    }

    static void dropPoi(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull UUID spotId) {
        UUID id = poiIdFor(spotId);
        synchronized (POIS_BY_WORLD) {
            Set<UUID> had = POIS_BY_WORLD.get(world);
            if (had != null && had.remove(id)) {
                AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin).unregisterEphemeral(id);
            }
        }
        POI_TO_SPOT.remove(id);
    }

    /**
     * The owner looks at a display no customer can reach: a small warning, at most once a minute per display.
     * Called from the look-at system; the block reads run on the world thread.
     */
    public static void warnOnLook(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull ShopSpotRecord record, @Nonnull PlayerRef pr) {
        UUID player = pr.getUuid();
        if (player == null) {
            return;
        }
        String key = player + ":" + record.getSpotId();
        Long last = LAST_WARNING.get(key);
        long now = System.currentTimeMillis();
        if (last != null && now - last < WARN_EVERY_MS) {
            return;
        }
        LAST_WARNING.put(key, now);
        world.execute(() -> {
            if (!isDisplayRecord(world, record) || reachable(world, record)) {
                return;
            }
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).getTown(record.getTownId());
            if (town == null) {
                return;
            }
            PlotInstance plot = town.findPlotById(record.getPlotId());
            if (ShopDisplayAccess.mayArrange(kindOf(plugin, town, plot), who(town, plot, player, false, false))) {
                tell(pr, "unreachable", NotificationStyle.Warning);
            }
        });
    }

    /** Every display on the plot no customer can reach, for the check command. */
    @Nonnull
    public static List<ShopSpotRecord> unreachable(@Nonnull World world, @Nonnull ShopSpotRegistry registry, @Nonnull UUID plotId) {
        List<ShopSpotRecord> out = new ArrayList<>();
        for (ShopSpotRecord r : registry.listForPlot(plotId)) {
            if (isDisplayRecord(world, r) && !reachable(world, r)) {
                out.add(r);
            }
        }
        return out;
    }

    // ---- The game minute: lost blocks, cleared leases, runtime POIs ---------------------------------------------

    /** Hooked to the commerce game-minute tick. Cheap: everything runs as one world task. */
    public static void onGameMinute(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        world.execute(() -> {
            try {
                com.hexvane.aetherhaven.shopspot.ShopSpotBootstrap.restoreLoadedDisplays(world, plugin);
                sweepLostDisplays(world, plugin);
                clearHandedBack(world, plugin);
                ShopStockRestock.run(world, plugin);
                syncPois(world, plugin);
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Shop displays: minute upkeep failed in %s", world.getName());
            }
        });
    }

    /**
     * A hand-placed display whose block went without a player breaking it (fire, a collapse with no event): its stock
     * goes back to its seller. Only loaded cells of finished plots, and only a cell that reads as something else.
     */
    static void sweepLostDisplays(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (ShopSpotRecord r : registry.allRecords()) {
            if (r.getPlacedBy() == null || !ShopSpotDisplayService.isSpotChunkLoaded(world, r)) {
                continue;
            }
            TownRecord town = tm.getTown(r.getTownId());
            PlotInstance plot = town == null ? null : town.findPlotById(r.getPlotId());
            if (plot == null || plot.getState() != PlotInstanceState.COMPLETE) {
                continue;
            }
            BlockType bt = ChunkSectionBlockUtil.blockType(world, r.getBlockX(), r.getBlockY(), r.getBlockZ());
            if (bt != null && !TenancyConstants.isFixture(bt.getId())) {
                retireIfGoneNow(world, plugin, r.getBlockPosition());
            }
        }
    }

    /** Takes out the blocks of handed-back displays whose chunk was unloaded when their lease ended. */
    static void clearHandedBack(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : tm.allTowns()) {
            if (town.peekShops() == null) {
                continue;
            }
            boolean changed = false;
            for (ShopLease lease : town.peekShops().all()) {
                List<String> cells = lease.displaysToClear();
                for (String cell : new ArrayList<>(cells)) {
                    Vector3i p = parseCell(cell);
                    if (p == null) {
                        cells.remove(cell);
                        changed = true;
                    } else if (ChunkSectionBlockUtil.isChunkInMemory(world, p.x, p.z)
                        && ChunkSectionBlockUtil.blockType(world, p.x, p.y, p.z) != null) {
                        clearCell(world, p);
                        cells.remove(cell);
                        changed = true;
                    }
                }
            }
            if (changed) {
                tm.updateTown(town);
            }
        }
    }

    /**
     * {@code TenancyService.applyEnd}: a display the tenant placed is in custody now. Its record goes (its stock was
     * already cleared into the same entry) and its block is taken out, now or as soon as its chunk loads.
     */
    public static void takeOutAfterLease(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull AetherhavenPlugin plugin,
                                         @Nonnull ShopSpotRegistry registry, @Nonnull ShopLease lease, @Nonnull ShopSpotRecord record) {
        ShopSpotDisplayService.removeDisplayImmediate(world, store, plugin, registry, record);
        registry.remove(record.getSpotId());
        dropPoi(world, plugin, record.getSpotId());
        Vector3i p = record.getBlockPosition();
        if (ChunkSectionBlockUtil.isChunkInMemory(world, p.x, p.z) && ChunkSectionBlockUtil.blockType(world, p.x, p.y, p.z) != null) {
            clearCell(world, p);
        } else {
            String cell = p.x + "," + p.y + "," + p.z;
            if (!lease.displaysToClear().contains(cell)) {
                lease.displaysToClear().add(cell);
            }
        }
    }

    /** {@code ShopSpotExtractor}: a handed-back display still standing in an unloaded chunk is never registered again. */
    public static boolean isWaitingToClear(@Nonnull TownRecord town, @Nonnull UUID plotId, int x, int y, int z) {
        ShopLease lease = TenancyService.leaseOf(town, plotId);
        return lease != null && lease.displaysToClear().contains(x + "," + y + "," + z);
    }

    private static void clearCell(@Nonnull World world, @Nonnull Vector3i p) {
        BlockType bt = ChunkSectionBlockUtil.blockType(world, p.x, p.y, p.z);
        if (bt == null || !TenancyConstants.isFixture(bt.getId())) {
            return;
        }
        // A display over several cells (the mannequin, a wardrobe-sized shelf) leaves no filler behind.
        for (Vector3i d : footprintAt(world, p)) {
            if (d.x == 0 && d.y == 0 && d.z == 0) {
                continue;
            }
            Vector3i cell = new Vector3i(p.x + d.x, p.y + d.y, p.z + d.z);
            BlockType there = ChunkSectionBlockUtil.blockType(world, cell.x, cell.y, cell.z);
            if (there != null && there.getId().equals(bt.getId()) && origin(world, cell).equals(p)) {
                ChunkSectionBlockUtil.setBlockEmpty(world, cell.x, cell.y, cell.z, 0);
            }
        }
        ChunkSectionBlockUtil.setBlockEmpty(world, p.x, p.y, p.z, 0);
    }

    @Nullable
    static Vector3i parseCell(@Nullable String cell) {
        if (cell == null) {
            return null;
        }
        String[] p = cell.split(",");
        try {
            return p.length == 3 ? new Vector3i(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim())) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---- The starter set ----------------------------------------------------------------------------------------

    /** What finishing a building does with its starter displays. */
    public enum Starter {
        /** Put the set in the Stock Chest and mark it given. */
        GRANT,
        /** Mark it given without a set: an older shop, or one that already has displays. */
        MARK_ONLY,
        /** Nothing: given before. */
        NOTHING
    }

    /** Pure: the starter decision for a finished building. */
    @Nonnull
    public static Starter starterDecision(boolean leaseExists, @Nullable Boolean givenFlag, boolean hasDisplays) {
        if (leaseExists) {
            return givenFlag == null ? Starter.MARK_ONLY : Starter.NOTHING;
        }
        return hasDisplays ? Starter.MARK_ONLY : Starter.GRANT;
    }

    /** Pure: puts saved stacks into the first empty slots of a chest of this many slots; returns those that fit. */
    public static int fillChest(@Nonnull List<String> chest, @Nonnull List<String> stacks, int slots) {
        int put = 0;
        for (String s : stacks) {
            int slot = -1;
            for (int i = 0; i < chest.size(); i++) {
                if (chest.get(i) == null || chest.get(i).isBlank()) {
                    slot = i;
                    break;
                }
            }
            if (slot >= 0) {
                chest.set(slot, s);
            } else if (chest.size() < slots) {
                chest.add(s);
            } else {
                break;
            }
            put++;
        }
        return put;
    }

    /**
     * {@code ConstructionCompleter}, before the shop spots are registered: a newly finished rented shop gets its starter
     * configured displays in its Stock Chest, once. Never again on a rebuild
     * or repair, and never for a shop built before player-placed displays.
     */
    public static void grantStarterOnComplete(@Nonnull AetherhavenPlugin plugin, @Nonnull World world, @Nonnull TownRecord town,
                                              @Nonnull PlotInstance plot) {
        ConstructionDefinition def = TenancyService.definition(plugin, plot);
        if (!TenancyService.isRentable(def)) {
            return;
        }
        ShopDisplayRules rules = ShopDisplayRules.get();
        List<ShopDisplayRules.Starter> set = rules.startersFor(plot.getConstructionId());
        if (set.isEmpty()) {
            set = rules.startersFor(plugin.getConstructionCatalog().resolveGameplayConstructionId(plot.getConstructionId()));
        }
        ShopLease existing = TenancyService.leaseOf(town, plot.getPlotId());
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        boolean hasDisplays = !registry.listForPlot(plot.getPlotId()).isEmpty();
        Starter decision = starterDecision(existing != null, existing == null ? null : existing.getStarterDisplaysGiven(), hasDisplays);
        if (decision == Starter.NOTHING) {
            return;
        }
        ShopLease lease = town.getShops().getOrCreate(plot.getPlotId());
        if (decision == Starter.GRANT) {
            List<String> stacks = new ArrayList<>();
            for (ShopDisplayRules.Starter s : set) {
                String saved = MuseumStacks.encode(new ItemStack(s.item(), s.count()));
                if (saved != null) {
                    stacks.add(saved);
                }
            }
            int put = fillChest(lease.stockChest(), stacks, com.hexvane.aetherhaven.tenancy.StockChestUseInteraction.SLOTS);
            LOG.atInfo().log("Shop displays: starter set (%s stacks) in the Stock Chest of plot %s", put, plot.getPlotId());
        }
        lease.setStarterDisplaysGiven(true);
        AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
    }

    /** One log line per NPC shopper at a display: where they stand, how far from it, and what is on it. */
    public static void logShopperAt(@Nonnull String buyer, @Nonnull org.joml.Vector3d at, @Nonnull ShopSpotRecord display) {
        double dx = at.x - (display.getBlockX() + 0.5);
        double dz = at.z - (display.getBlockZ() + 0.5);
        LOG.atInfo().log("NPC shop: %s stands at %.2f,%.2f,%.2f, %.2f blocks from display %s (%s,%s,%s) holding %s x%s",
            buyer, at.x, at.y, at.z, Math.sqrt(dx * dx + dz * dz), display.getSpotId(), display.getBlockX(), display.getBlockY(),
            display.getBlockZ(), display.getItemId(), display.getStock());
    }

    // ---- Messages -----------------------------------------------------------------------------------------------

    static void tell(@Nullable PlayerRef pr, @Nonnull String key, @Nonnull NotificationStyle style) {
        if (pr != null) {
            NotificationUtil.sendNotification(pr.getPacketHandler(), Message.translation(LANG + key), style);
        }
    }

    /** The refusal for listing an item a display does not take, naming what it takes. */
    @Nonnull
    public static Message wrongKind(@Nonnull List<String> takes) {
        Message names = Message.translation(LANG + "kind." + (takes.isEmpty() ? ShopDisplayKinds.ANY : takes.getFirst()));
        for (int i = 1; i < takes.size(); i++) {
            names = Message.translation(LANG + (i == takes.size() - 1 ? "list.or" : "list.join"))
                .param("left", names).param("right", Message.translation(LANG + "kind." + takes.get(i)));
        }
        return Message.translation(LANG + "list.wrongKind").param("kinds", names);
    }
}
