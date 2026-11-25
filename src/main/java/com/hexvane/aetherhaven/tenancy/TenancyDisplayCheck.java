package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.shopspot.ShopListing;
import com.hexvane.aetherhaven.shopspot.ShopSpotDisplayService;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3i;

/**
 * {@code /ah test tenancydisplay <player>}: stands a real Shop Counter beside the player in a labelled fixture town with
 * a let shop, and checks what the display shows as the stock changes: one copy for 3, two for 10, three for 20, and the
 * Sold out card once the last one sells. Counts the display entities the game really spawned. The counter, its row and
 * the fixture town are removed afterwards.
 */
public final class TenancyDisplayCheck extends AbstractAsyncCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String PREFIX = "Tenancy display check: ";
    private final RequiredArg<String> playerName = withRequiredArg("player", "A player whose chunk is loaded", ArgTypes.STRING);

    public TenancyDisplayCheck() {
        super("tenancydisplay", "Shops for rent: a fixture shows 1 to 3 copies and a Sold out card (fixture town)");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        PlayerRef target = null;
        for (PlayerRef pr : Universe.get().getPlayers()) {
            if (pr.getUsername() != null && pr.getUsername().equalsIgnoreCase(playerName.get(ctx))) {
                target = pr;
            }
        }
        World world = target == null ? null : Universe.get().getWorld(target.getWorldUuid());
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (world == null || plugin == null || target.getReference() == null) {
            say(ctx, PREFIX + "FAIL at setup: that player is not online.");
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        // The chunk section at 0..31, 128..159, 0..31, loaded and made ticking, so the game will keep display entities
        // in it (a headless test player's own chunk does not tick, and entities added to it are dropped at once).
        world.getChunkStore().getChunkSectionReferenceAsync(0, 4, 0, com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags.SET_TICKING)
            .thenAccept(sectionRef -> world.execute(() -> {
            var store = world.getEntityStore().getStore();
            Vector3i at = new Vector3i(10, 140, 12);
            var chunks = world.getChunkStore();
            var section = chunks.getChunkSectionReferenceAtBlock(at.x, at.y, at.z);
            String ticking = section == null || !section.isValid() ? "not loaded"
                : chunks.getStore().getArchetype(section).contains(com.hypixel.hytale.server.core.universe.world.storage.ChunkStore.REGISTRY.getNonTickingComponentType()) ? "not ticking" : "ticking";
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
            TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), world.getName(), at.x, at.y, at.z, 1, 2, 0);
            town.setDisplayName("Tenancy Display Fixture " + System.currentTimeMillis() % 100000);
            PlotInstance plot = new PlotInstance(UUID.randomUUID(), TenancyConstants.CORNER_SHOP_ID, PlotInstanceState.COMPLETE,
                new PlotFootprintRecord(at.x - 3, at.y - 1, at.z - 3, at.x + 3, at.y + 4, at.z + 3), at.x, at.y, at.z + 3, 0);
            Vector3i signAt = new Vector3i(at.x, at.y + 1, at.z - 2);
            plot.setPrefabWorldPlacement(signAt.x - 2, signAt.y - 3, signAt.z, com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None);
            town.getPlotInstances().add(plot);
            TenancyFixtures.leaseForCheck(town, plot, UUID.randomUUID(), world);
            tm.putTown(town);
            String before = ChunkSectionBlockUtil.blockType(world, at.x, at.y, at.z) == null ? null
                : ChunkSectionBlockUtil.blockType(world, at.x, at.y, at.z).getId();
            if (!ChunkSectionBlockUtil.setBlockByKey(world, at.x, at.y, at.z, TenancyConstants.COUNTER_ID, 0)) {
                tm.removeTown(town.getTownId());
                say(ctx, PREFIX + "FAIL at setup: could not place a Shop Counter.");
                done.complete(null);
                return;
            }
            ShopSpotRecord spot = new ShopSpotRecord();
            spot.setSpotId(UUID.randomUUID());
            spot.setPlayerControlled(true);
            spot.setWorldName(world.getName());
            spot.setBlockPosition(at);
            spot.setTownId(town.getTownId());
            spot.setPlotId(plot.getPlotId());
            spot.setDisplayYawRadians(0f);
            registry.put(spot);
            List<String> seen = new ArrayList<>();
            seen.add("at " + at + " chunk " + ticking);
            int[][] steps = {{1, 1}, {2, 2}, {20, 3}};
            step(world, plugin, registry, spot, town, steps, 0, seen, () -> {
                // Sell the last one: the Sold out card.
                ShopListing.sold(spot, spot.getStock());
                ShopSpotDisplayService.syncDisplay(world, store, plugin, registry, spot, town);
                world.execute(() -> world.execute(() -> {
                    boolean card = spot.isSoldOut() && spot.getDisplayEntityUuid() != null
                        && store.getExternalData().getRefFromUUID(spot.getDisplayEntityUuid()) != null && spot.copyDisplayCount() == 0;
                    seen.add("sold out -> card shown " + card);
                    // The Shop Sign: placed where the shop's tenancy block says, then drawn from the lease.
                    String signBefore = ChunkSectionBlockUtil.blockType(world, signAt.x, signAt.y, signAt.z) == null ? null
                        : ChunkSectionBlockUtil.blockType(world, signAt.x, signAt.y, signAt.z).getId();
                    ChunkSectionBlockUtil.setBlockByKey(world, signAt.x, signAt.y, signAt.z, TenancyConstants.SIGN_ID, 0);
                    TenancyService.Site site = TenancyService.site(plugin, town, plot);
                    Vector3i drawn = site == null ? null : TenancySigns.draw(world, site);
                    var now = ChunkSectionBlockUtil.blockType(world, signAt.x, signAt.y, signAt.z);
                    String state = now == null ? "none" : now.getId();
                    String plate = TenancySigns.plateText(plot.getPlotId());
                    seen.add("sign drawn at " + signAt.equals(drawn) + ", board " + state + ", nameplate '" + plate + "' (" + TenancySigns.lastPlateProblem + ") "
                        + (signAt.equals(drawn) && state.contains("Open") && "Fixture Tenant's Shop".equals(plate)));
                    TenancyRules.release(site.lease(), TenancyRules.EndReason.ADMIN);
                    TenancySigns.draw(world, site);
                    seen.add("after the lease ends the nameplate is gone " + (TenancySigns.plateText(plot.getPlotId()) == null));
                    ChunkSectionBlockUtil.setBlockByKey(world, signAt.x, signAt.y, signAt.z, signBefore == null ? "Empty" : signBefore, 0);
                    String why = seen.stream().filter(s -> s.endsWith("false")).findFirst().orElse(null);
                    ShopListing.clear(spot);
                    ShopSpotDisplayService.removeDisplayImmediate(world, store, plugin, registry, spot);
                    registry.remove(spot.getSpotId());
                    ChunkSectionBlockUtil.setBlockByKey(world, at.x, at.y, at.z, before == null ? "Empty" : before, 0);
                    tm.removeTown(town.getTownId());
                    say(ctx, PREFIX + (why == null ? "PASS. " : "FAIL at display: ") + String.join("; ", seen));
                    done.complete(null);
                }));
            });
        }));
        return done;
    }

    private static void step(World world, AetherhavenPlugin plugin, ShopSpotRegistry registry, ShopSpotRecord spot, TownRecord town,
                             int[][] steps, int i, List<String> seen, Runnable then) {
        if (i >= steps.length) {
            then.run();
            return;
        }
        var store = world.getEntityStore().getStore();
        ShopListing.list(spot, new ItemStack("Ingredient_Stick", steps[i][0]), steps[i][0], null);
        spot.setSellerUuid(TenancyService.leaseOf(town, spot.getPlotId()).getTenantUuid());
        ShopSpotDisplayService.syncDisplay(world, store, plugin, registry, spot, town);
        // The display update is queued on the world thread; look two tasks later.
        world.execute(() -> world.execute(() -> {
            boolean main = spot.getDisplayEntityUuid() != null && store.getExternalData().getRefFromUUID(spot.getDisplayEntityUuid()) != null;
            int shown = (main ? 1 : 0) + spot.copyDisplayCount();
            var plan = TenancyDisplays.plan(world, spot, town);
            var bt = ChunkSectionBlockUtil.blockType(world, spot.getBlockX(), spot.getBlockY(), spot.getBlockZ());
            // Copies follow stock: one per item, up to the counter's number of places.
            ShopFixtureCatalog.Fixture layout = ShopFixtureCatalog.get(TenancyConstants.COUNTER_ID);
            int expected = layout == null ? steps[i][1] : ShopFixtureCatalog.copiesFor(steps[i][0], layout.positions());
            seen.add("stock " + steps[i][0] + " -> " + shown + " (plan " + (plan == null ? "none" : plan.places().size())
                + ", block " + (bt == null ? "none" : bt.getId()) + ", catalog " + ShopFixtureCatalog.all().size() + ") shown " + (shown == expected));
            step(world, plugin, registry, spot, town, steps, i + 1, seen, then);
        }));
    }

    private static void say(CommandContext ctx, String line) {
        ctx.sendMessage(Message.raw(line));
        LOG.atInfo().log(line);
    }
}
