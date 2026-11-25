package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.post.Custody;
import com.hexvane.aetherhaven.post.PostBootstrap;
import com.hexvane.aetherhaven.shopspot.ShopListing;
import com.hexvane.aetherhaven.shopspot.ShopSpotOpenService;
import com.hexvane.aetherhaven.shopspot.ShopSpotPricing;
import com.hexvane.aetherhaven.shopspot.ShopSpotPurchaseService;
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
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3i;

/**
 * {@code /ah test tenancy}: walks one rented shop through a whole lease on a labelled fixture town, with two made-up
 * players who are never online: the landlord lets it, Pip rents it, Pip lists 20 sticks, Bo buys while Pip is away
 * (the takings land in the shop's safe, not the treasury), a week passes and the rent is taken from the safe to the
 * treasury, and the lease ends with every stick and coin in custody, released for Pip to take at a sign. Runs through
 * the real services, the real shop spot registry and the real custody ledger. The fixture town is removed afterwards;
 * Pip's custody entry stays (it is the proof, and harmless on a test server).
 */
public final class TenancySelfCheckCommand extends AbstractAsyncCommand {
    static final String PREFIX = "Tenancy check: ";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String ITEM = "Ingredient_Stick";

    public TenancySelfCheckCommand() {
        super("tenancy", "Shops for rent: rent, list, buy while away, rent from the safe, lease end to custody (fixture town)");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        World world = Universe.get().getDefaultWorld();
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (world == null || plugin == null) {
            say(ctx, PREFIX + "FAIL at setup: no default world.");
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> result = new CompletableFuture<>();
        world.execute(() -> {
            try {
                run(ctx, world, plugin, result);
            } catch (RuntimeException e) {
                say(ctx, PREFIX + "FAIL at crash: " + e);
                result.complete(null);
            }
        });
        return result;
    }

    private static void run(CommandContext ctx, World world, AetherhavenPlugin plugin, CompletableFuture<Void> result) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
        if (PostBootstrap.ledger() == null) {
            say(ctx, PREFIX + "FAIL at setup: the custody ledger is off.");
            result.complete(null);
            return;
        }
        if (!TenancyService.isRentable(plugin.getConstructionCatalog().get(TenancyConstants.CORNER_SHOP_ID))) {
            say(ctx, PREFIX + "FAIL at setup: " + TenancyConstants.CORNER_SHOP_ID + " has no complete tenancy block.");
            result.complete(null);
            return;
        }
        UUID landlord = UUID.fromString("00000000-0000-4000-8000-00000000a001");
        UUID pip = UUID.fromString("00000000-0000-4000-8000-00000000b002");
        UUID bo = UUID.fromString("00000000-0000-4000-8000-00000000c003");
        Vector3i at = new Vector3i(9000, 100, 9000);
        TownRecord town = new TownRecord(UUID.randomUUID(), landlord, world.getName(), at.x, at.y, at.z, 1, 2, 0);
        town.setDisplayName("Tenancy Check Fixture " + System.currentTimeMillis() % 100000);
        PlotInstance plot = new PlotInstance(UUID.randomUUID(), TenancyConstants.CORNER_SHOP_ID, PlotInstanceState.COMPLETE,
            new PlotFootprintRecord(at.x + 1, at.y, at.z + 1, at.x + 9, at.y + 8, at.z + 11), at.x + 4, at.y, at.z + 1, 0);
        plot.setPrefabWorldPlacement(at.x + 4, at.y, at.z + 1, com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None);
        town.getPlotInstances().add(plot);
        tm.putTown(town);
        ShopSpotRecord spot = new ShopSpotRecord();
        spot.setSpotId(UUID.randomUUID());
        spot.setPlayerControlled(true);
        spot.setWorldName(world.getName());
        spot.setBlockPosition(new Vector3i(at.x + 3, at.y + 1, at.z + 4));
        spot.setTownId(town.getTownId());
        spot.setPlotId(plot.getPlotId());
        registry.put(spot);
        long treasury0 = town.getTreasuryGoldCoinCount();
        String stage = "let";
        try {
            TenancyService.Site site = TenancyService.site(plugin, town, plot);
            if (site == null) {
                fail(ctx, result, stage, "the fixture plot is not a rentable shop", town, tm, registry, spot);
                return;
            }
            ShopLease lease = site.lease();
            lease.setOffer(ShopLease.OFFER_RENT);
            lease.setPrice(25);
            long today = TenancyService.today(store);

            stage = "rent";
            String shown = TenancyRules.offerKey(lease);
            if (TenancyRules.canTake(lease, landlord, true, 0, shown) != TenancyRules.Problem.TOWN_OWNER) {
                fail(ctx, result, stage, "the town's owner was allowed to rent their own shop", town, tm, registry, spot);
                return;
            }
            if (TenancyRules.canTake(lease, pip, false, 0, shown) != TenancyRules.Problem.NONE) {
                fail(ctx, result, stage, "Pip, from another town, was refused", town, tm, registry, spot);
                return;
            }
            // A week ago, so this week's rent is due now.
            TenancyRules.take(lease, pip, "Pip", today - TenancyRules.PERIOD_DAYS);
            lease.setHours(ShopLease.HOURS_ALL);
            if (TenancyRules.canTake(lease, bo, false, 0, shown) != TenancyRules.Problem.TAKEN) {
                fail(ctx, result, stage, "a let shop was let a second time", town, tm, registry, spot);
                return;
            }

            stage = "list";
            if (TenancyHooks.listRole(town, spot, bo) != TenancyHooks.ListRole.REFUSED
                || TenancyHooks.listRole(town, spot, landlord) != TenancyHooks.ListRole.REFUSED
                || TenancyHooks.listRole(town, spot, pip) != TenancyHooks.ListRole.TENANT) {
                fail(ctx, result, stage, "listing roles are wrong (only Pip may list)", town, tm, registry, spot);
                return;
            }
            ShopListing.list(spot, new ItemStack(ITEM, 20), 20, plugin.getShopPriceCatalog().getEntry(ITEM));
            spot.setSellerUuid(pip);
            spot.setSellerName("Pip");
            registry.put(spot);

            stage = "buy while away";
            if (!ShopSpotOpenService.isOpen(spot, town, world, store)) {
                fail(ctx, result, stage, "the let shop is closed with nobody online and no clerk", town, tm, registry, spot);
                return;
            }
            long price = ShopSpotPricing.goldPerBatch(plugin, spot, ITEM);
            long total = ShopSpotPricing.totalCost(price, 1);
            int qty = ShopSpotPricing.entry(plugin, spot).itemsForBatchCount(1);
            ShopListing.sold(spot, qty);
            ShopSpotPurchaseService.creditSellerPayout(plugin, town, spot, total);
            if (lease.getSafeGold() != total || town.getTreasuryGoldCoinCount() != treasury0) {
                fail(ctx, result, stage, "the sale did not go whole into the shop's safe (safe " + lease.getSafeGold()
                    + ", sale " + total + ", treasury change " + (town.getTreasuryGoldCoinCount() - treasury0) + ")", town, tm, registry, spot);
                return;
            }
            long safeAfterSale = lease.getSafeGold();
            if (safeAfterSale < 25) {
                // Catalog prices vary; make sure the safe can pay one week for the rent stage.
                ShopSpotPurchaseService.creditSellerPayout(plugin, town, spot, 25);
                safeAfterSale = lease.getSafeGold();
            }

            stage = "rent from the safe";
            TenancyService.settleDueRents(plugin, world);
            if (lease.getSafeGold() != safeAfterSale - 25 || lease.getHeldRent() != 25
                || town.getTreasuryGoldCoinCount() != treasury0 + 25 || lease.getArrearsPeriods() != 0) {
                fail(ctx, result, stage, "rent was not taken from the safe to the treasury (safe " + lease.getSafeGold()
                    + ", held " + lease.getHeldRent() + ", treasury change " + (town.getTreasuryGoldCoinCount() - treasury0) + ")",
                    town, tm, registry, spot);
                return;
            }

            stage = "lease end";
            int stockLeft = spot.getStock();
            long goldOwed = lease.getSafeGold();
            long treasuryBefore = town.getTreasuryGoldCoinCount();
            String summary = "Pip rented at 25 a week, listed 20 " + ITEM + ", Bo bought " + qty + " for " + total
                + " gold while Pip was away (all to the safe), the week's rent came from the safe to the treasury";
            TenancyService.endLease(plugin, world, town, plot, TenancyRules.EndReason.GIVEN_BACK, entry -> {
                try {
                    if (entry == null) {
                        fail(ctx, result, "lease end", "the lease did not end", town, tm, registry, spot);
                        return;
                    }
                    int sticks = 0;
                    for (String s : entry.stacks()) {
                        ItemStack st = com.hexvane.aetherhaven.museum.MuseumStacks.decode(s);
                        if (st != null && ITEM.equals(st.getItemId())) {
                            sticks += st.getQuantity();
                        }
                    }
                    String why = null;
                    if (entry.state() != Custody.State.WAITING || !pip.equals(entry.owner())) {
                        why = "the custody entry is " + entry.state() + " for " + entry.owner();
                    } else if (sticks != stockLeft || entry.gold() != goldOwed) {
                        why = "custody holds " + sticks + " sticks and " + entry.gold() + " gold, owed " + stockLeft + " and " + goldOwed;
                    } else if (spot.hasStock() || lease.hasTenant() || lease.getSafeGold() != 0 || lease.isEnding()) {
                        why = "something stayed in the shop (stock " + spot.getStock() + ", tenant " + lease.hasTenant()
                            + ", safe " + lease.getSafeGold() + ")";
                    } else if (town.getTreasuryGoldCoinCount() != treasuryBefore + 25) {
                        why = "the used week's held rent did not reach the treasury";
                    } else if (TenancyClaims.waitingFor(pip).stream().noneMatch(e -> e.id().equals(entry.id()))) {
                        why = "Pip cannot take the goods at a sign";
                    }
                    if (why != null) {
                        fail(ctx, result, "lease end", why, town, tm, registry, spot);
                        return;
                    }
                    cleanup(town, tm, registry, spot);
                    say(ctx, PREFIX + "PASS. " + summary + ", and the lease end put " + sticks + " sticks and "
                        + entry.gold() + " gold in custody (entry " + entry.id() + ", WAITING for Pip), nothing left in the shop.");
                    result.complete(null);
                } catch (RuntimeException e) {
                    fail(ctx, result, "lease end", e.toString(), town, tm, registry, spot);
                }
            });
        } catch (RuntimeException e) {
            fail(ctx, result, stage, e.toString(), town, tm, registry, spot);
        }
    }

    private static void fail(CommandContext ctx, CompletableFuture<Void> result, String stage, String cause,
                             TownRecord town, TownManager tm, ShopSpotRegistry registry, ShopSpotRecord spot) {
        cleanup(town, tm, registry, spot);
        say(ctx, PREFIX + "FAIL at " + stage + ": " + cause);
        result.complete(null);
    }

    private static void cleanup(TownRecord town, TownManager tm, ShopSpotRegistry registry, ShopSpotRecord spot) {
        registry.remove(spot.getSpotId());
        tm.removeTown(town.getTownId());
    }

    private static void say(CommandContext ctx, String line) {
        ctx.sendMessage(Message.raw(line));
        LOG.atInfo().log(line);
    }

    @SuppressWarnings("unused")
    private static List<String> none() {
        return List.of();
    }
}
