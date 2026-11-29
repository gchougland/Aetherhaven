package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.post.Custody;
import com.hexvane.aetherhaven.post.CustodyLedger;
import com.hexvane.aetherhaven.post.PostBootstrap;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.shopspot.ShopSpotOpenService;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotPurchaseService;
import com.hexvane.aetherhaven.territory.TownTerritoryGuard;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The few calls the owner's shop, safe, guard and town code make into this feature. Each one returns "nothing to
 * say" for a plot that has no lease, so a town without rentable shops behaves exactly as before.
 */
public final class TenancyHooks {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String SHOP_TAG = "shop";

    private TenancyHooks() {}

    public static boolean enabled() {
        return AetherhavenFeatures.isLoaded(AetherhavenPluginIds.RENTABLE_SHOPS)
            && AetherhavenFeatures.isLoaded(AetherhavenPluginIds.COMMERCE);
    }

    // ---- The territory guard ------------------------------------------------------------------------------------

    /**
     * {@code TownTerritoryUseBlockSystem}: a use inside a shop building. ALLOW and DENY are final; TOWN leaves the
     * decision to the town's own permissions, as before.
     */
    @Nonnull
    public static TenancyAccess.Decision use(@Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
                                             @Nonnull TownRecord town, @Nonnull UUID player, @Nonnull Vector3i pos,
                                             @Nullable BlockType block, @Nonnull TownTerritoryGuard.UseKind kind) {
        if (block == null) {
            return TenancyAccess.Decision.TOWN;
        }
        PlotInstance plot = TenancyService.plotAt(town, pos.x, pos.y, pos.z);
        if (plot == null) {
            return TenancyAccess.Decision.TOWN;
        }
        TenancyAccess.Use use = switch (kind) {
            case DOOR -> TenancyAccess.Use.DOOR;
            case CONTAINER -> TenancyAccess.Use.CONTAINER;
            default -> TenancyAccess.Use.OTHER;
        };
        if (use == TenancyAccess.Use.DOOR && (ShopSpotPurchaseService.isPlayerShopPlot(plugin, town, plot.getPlotId())
            || TenancyService.isRentable(TenancyService.definition(plugin, plot)))) {
            return TenancyAccess.Decision.ALLOW;
        }
        if (!enabled()) {
            return TenancyAccess.Decision.TOWN;
        }
        TenancyService.Site site = TenancyService.site(plugin, town, plot);
        if (site != null && site.lease().hasPlacedSign()) {
            ShopLease lease = site.lease();
            if (TenancyConstants.isSign(block.getId())) return TenancyAccess.Decision.ALLOW;
            if (!lease.hasTenant()) return TenancyAccess.Decision.TOWN;
            if (lease.commercial() && (TenancyConstants.isTenantOnly(block.getId()) || TenancyConstants.isFixture(block.getId()))) {
                return TenancyAccess.inRentableShop(block.getId(), use, lease, player, TenancyService.isOpen(store, lease));
            }
            return TenancyAccess.placedSignUse(lease, player, use, block.getBench() != null, town.playerCanOpenContainers(player));
        }
        if (site != null) {
            return TenancyAccess.inRentableShop(block.getId(), use, site.lease(), player, TenancyService.isOpen(store, site.lease()));
        }
        ConstructionDefinition def = TenancyService.definition(plugin, plot);
        if (def != null && def.getBuildingTags().contains(SHOP_TAG)) {
            return TenancyAccess.inTownShop(block.getId(), use, ShopSpotOpenService.isGameDay(store));
        }
        return TenancyAccess.Decision.TOWN;
    }

    /**
     * {@code TownTerritoryBreakBlockSystem} and {@code PlaceBlockSystem}: nobody builds or breaks inside a let shop.
     * Not the landlord, not the town, not yet the tenant (decorating is stage A3). True when refused.
     */
    public static boolean refuseEdit(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull Vector3i pos) {
        if (!enabled()) {
            return false;
        }
        PlotInstance plot = TenancyService.plotAt(town, pos.x, pos.y, pos.z);
        ShopLease lease = plot == null ? null : TenancyService.leaseOf(town, plot.getPlotId());
        return lease != null && (lease.hasTenant() || lease.isEnding());
    }

    // ---- Shop Spots ---------------------------------------------------------------------------------------------

    /** Who may list at a display. */
    public enum ListRole {
        /** Not a let shop: the town's rules, as before. */
        NOT_LET,
        /** The tenant: may list and take back, member or not. */
        TENANT,
        /** A let shop, and not the tenant. */
        REFUSED
    }

    /** {@code ShopSpotPurchaseService.handleListOrRemove}: on a let shop only the tenant lists. */
    @Nonnull
    public static ListRole listRole(@Nonnull TownRecord town, @Nonnull ShopSpotRecord record, @Nonnull UUID player) {
        if (!enabled()) {
            return ListRole.NOT_LET;
        }
        ShopLease lease = TenancyService.leaseOf(town, record.getPlotId());
        if (lease == null || !lease.commercial() || !lease.hasTenant() && !lease.isEnding()) {
            return ListRole.NOT_LET;
        }
        return TenancyAccess.mayList(lease, player) ? ListRole.TENANT : ListRole.REFUSED;
    }

    /** The lang key for a refused listing. */
    @Nonnull
    public static Message listRefusal() {
        return Message.translation(TenancyConstants.LANG + "spot.notTenant");
    }

    /**
     * {@code ShopSpotOpenService.isOpen}: a let shop is open in its tenant's hours, with no clerk and nobody online.
     * Null when the plot is not let (the old rules apply).
     */
    @Nullable
    public static Boolean isOpen(@Nonnull ShopSpotRecord record, @Nonnull TownRecord town, @Nonnull Store<EntityStore> store) {
        if (!enabled()) {
            return null;
        }
        ShopLease lease = TenancyService.leaseOf(town, record.getPlotId());
        if (lease == null || !lease.commercial() || !lease.hasTenant() && !lease.isEnding()) {
            return null;
        }
        return TenancyService.isOpen(store, lease);
    }

    /** {@code ShopSpotPurchaseService.creditSellerPayout}: true when the sale went to a let shop's safe. */
    public static boolean creditSale(@Nonnull TownRecord town, @Nonnull ShopSpotRecord record, long total) {
        ShopLease lease = TenancyService.leaseOf(town, record.getPlotId());
        return enabled() && lease != null && lease.commercial() && lease.isTenant(record.getSellerUuid())
            && TenancyService.creditSale(town, record.getPlotId(), total);
    }

    // ---- The Shop Safe ------------------------------------------------------------------------------------------

    /**
     * {@code ShopSafeUseInteraction}: the safe of a let shop is the tenant's. Hands them their takings; refuses
     * everyone else, the landlord included. Returns false when the safe is not in a let shop (the old rules apply).
     */
    public static boolean useSafe(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                                  @Nonnull UUID townId, @Nullable String plotIdText) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (!enabled() || plugin == null || plotIdText == null || plotIdText.isBlank()) {
            return false;
        }
        UUID plotId = TenancyService.parse(plotIdText.trim());
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.getTown(townId);
        ShopLease lease = TenancyService.leaseOf(town, plotId);
        if (town == null || lease == null || !lease.commercial() || !lease.hasTenant() && !lease.isEnding()) {
            return false;
        }
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        Player player = store.getComponent(ref, Player.getComponentType());
        if (pr == null || uc == null || player == null) {
            return true;
        }
        if (!lease.isTenant(uc.getUuid()) || lease.isEnding()) {
            tell(pr, "safe.notTenant", NotificationStyle.Warning);
            return true;
        }
        if (lease.getSafeGold() <= 0) {
            tell(pr, "safe.empty", NotificationStyle.Warning);
            return true;
        }
        CombinedItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        long amount = TenancyRules.withdraw(lease, TenancyRules.MAX_WITHDRAW);
        List<ItemStack> coins = TenancyService.coins(amount);
        if (inv == null || !inv.canAddItemStacks(coins)) {
            TenancyRules.undoWithdraw(lease, amount);
            tell(pr, "safe.makeRoom", NotificationStyle.Warning);
            return true;
        }
        inv.addItemStacks(coins);
        tm.updateTown(town);
        NotificationUtil.sendNotification(pr.getPacketHandler(),
            Message.translation(TenancyConstants.LANG + "safe.collected").param("gold", String.valueOf(amount)),
            NotificationStyle.Success);
        return true;
    }

    // ---- Plots and towns ----------------------------------------------------------------------------------------

    /** Removing a building that is let is refused, so a landlord can never take a tenant's shop from under them. */
    public static boolean refuseRemoval(@Nullable TownRecord town, @Nullable UUID plotId, @Nullable PlayerRef pr) {
        ShopLease lease = enabled() ? TenancyService.leaseOf(town, plotId) : null;
        if (lease == null || !lease.hasTenant() && !lease.isEnding()) {
            return false;
        }
        if (pr != null) {
            tell(pr, "plot.letRefused", NotificationStyle.Warning);
        }
        return true;
    }

    /**
     * {@code TownDissolutionService.dissolveTown}, before the town goes: every lease ends. Listings go back through the
     * shop spot returns the dissolution already makes; the safe's takings, prepaid and held rent (refunded: the town
     * ended the lease) and the Stock Chest go to custody for each tenant.
     */
    public static void onTownDissolving(@Nonnull World world, @Nonnull TownRecord town) {
        CustodyLedger ledger = PostBootstrap.ledger();
        if (town.peekShops() == null) {
            return;
        }
        for (ShopLease lease : town.peekShops().all()) {
            if (!lease.hasTenant()) {
                continue;
            }
            TenancyRules.Release release = TenancyRules.release(lease, TenancyRules.EndReason.ADMIN);
            if (ledger == null || release.tenant() == null || release.goldToTenant() <= 0 && release.stockChest().isEmpty()) {
                continue;
            }
            Custody.Draft draft = new Custody.Draft(Custody.Kind.SHOP_RETURN, release.tenant(), null, release.tenantName(),
                release.stockChest(), (int) Math.min(Integer.MAX_VALUE, release.goldToTenant()), 0, null,
                "Your goods from a shop in a town that is gone",
                Map.of(TenancyService.REF_WORLD, world.getName(), TenancyService.REF_TOWN, town.getTownId().toString()));
            ledger.create(draft, Custody.State.WAITING).exceptionally(e -> {
                LOG.atSevere().withCause(e).log("Shops: could not put a tenant's goods in custody when town %s dissolved", town.getTownId());
                return null;
            });
        }
    }

    /** {@code GoldCoinPayment} from the pack only: rent is never taken from a town treasury. */
    static boolean payFromPack(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, long cost) {
        CombinedItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
        return inv != null && GoldCoinPayment.trySpend(null, inv, cost, false);
    }

    static void tell(@Nonnull PlayerRef pr, @Nonnull String key, @Nonnull NotificationStyle style) {
        NotificationUtil.sendNotification(pr.getPacketHandler(), Message.translation(TenancyConstants.LANG + key), style);
    }
}
