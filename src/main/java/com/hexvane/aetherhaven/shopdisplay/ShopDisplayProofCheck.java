package com.hexvane.aetherhaven.shopdisplay;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.shopspot.ShopSpotDisplayService;
import com.hexvane.aetherhaven.shopspot.ShopSpotPersistence;
import com.hexvane.aetherhaven.shopspot.ShopSpotPurchaseService;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.tenancy.ShopLease;
import com.hexvane.aetherhaven.tenancy.TenancyDisplays;
import com.hexvane.aetherhaven.tenancy.TenancyRules;
import com.hexvane.aetherhaven.tenancy.TenancyService;
import com.hexvane.aetherhaven.tourist.TouristAutonomyState;
import com.hexvane.aetherhaven.tourist.TouristPortalRecord;
import com.hexvane.aetherhaven.tourist.TouristPortalTickService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.AetherhavenNpcTeleport;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * {@code /ah test shopdisplays <player> <step>}: the end-to-end proof in the test town ({@code /ah test town}), driven
 * by a (headless) player who owns the town. Every step prints one line and logs it.
 *
 * <ul>
 *   <li>{@code goto}: takes the player to the Player Shop for Rent (so its chunks load and tick).</li>
 *   <li>{@code setup}: lets the Player Shop for Rent to the player, then has the player place displays through the game's own
 *       block placement (the real place event, the town guard and the display rules run): counter, shelf and stand in
 *       the shop, one past a lowered cap, one in the street; then lists goods on them (a sword on the shelf is refused)
 *       and does the same in the player shop.</li>
 *   <li>{@code shoppers}: spawns a tourist at the portal and sends it into the Player Shop for Rent, sends a second into the player
 *       shop, and brings the villagers who are out shopping to each shop's door. From here the game's own autonomy
 *       chooses a display, walks to it, looks at it and buys (or not).</li>
 *   <li>{@code report}: every display, its stock and the copies shown, the shop's safe and the seller's safe.</li>
 *   <li>{@code finish}: the player breaks one stocked display (stock back, the block drops), then the lease ends (the
 *       tenant's displays and stock go to custody, the floor is empty).</li>
 *   <li>{@code kinds}: the kind of every priced item, counted.</li>
 *   <li>{@code npcbuy}: the player buys one batch from each villager-run display (refusals and unreachable displays shown).</li>
 *   <li>{@code npcshops}: every villager-run shop's stalls, the stock table each display carries and its listings.</li>
 * </ul>
 * Test town only: it refuses to run in a town not named Testhaven.
 */
public final class ShopDisplayProofCheck extends AbstractAsyncCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String P = "Shop displays proof: ";
    private static final Map<String, List<Vector3i>> PLACED = new ConcurrentHashMap<>();
    private final RequiredArg<String> playerName = withRequiredArg("player", "The player who owns the test town", ArgTypes.STRING);
    private final RequiredArg<String> step = withRequiredArg("step", "goto, setup, shoppers, report, npcshops, npcbuy, finish or kinds", ArgTypes.STRING);

    public ShopDisplayProofCheck() {
        super("shopdisplays", "Shop displays: place, list, and watch real villagers and tourists buy (test town)");
        setPermissionGroups("hytale:WorldEditor");
    }

    private record Ctx(CommandContext cmd, AetherhavenPlugin plugin, World world, Store<EntityStore> store, Ref<EntityStore> ref,
                       PlayerRef player, TownRecord town, PlotInstance corner, PlotInstance playerShop) {}

    @Nonnull
    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        PlayerRef target = null;
        for (PlayerRef pr : Universe.get().getPlayers()) {
            if (pr.getUsername() != null && pr.getUsername().equalsIgnoreCase(playerName.get(ctx))) {
                target = pr;
            }
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = target == null ? null : Universe.get().getWorld(target.getWorldUuid());
        if (world == null || plugin == null || target.getReference() == null) {
            say(ctx, P + "FAIL: that player is not online.");
            return CompletableFuture.completedFuture(null);
        }
        PlayerRef who = target;
        String what = step.get(ctx).trim().toLowerCase(java.util.Locale.ROOT);
        CompletableFuture<Void> done = new CompletableFuture<>();
        world.execute(() -> {
            try {
                Store<EntityStore> store = world.getEntityStore().getStore();
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                TownRecord town = null;
                for (TownRecord t : tm.allTowns()) {
                    if ("Testhaven".equals(t.getDisplayName())) {
                        town = t;
                    }
                }
                if (town == null) {
                    say(ctx, P + "FAIL: no test town (Testhaven) in this world. Run /ah test town first.");
                    done.complete(null);
                    return;
                }
                Ctx c = new Ctx(ctx, plugin, world, store, who.getReference(), who, town, playerShop(town, 1), playerShop(town, 0));
                if (c.corner() == null || c.playerShop() == null) {
                    say(ctx, P + "FAIL: the test town has no finished Player Shop for Rent or player shop.");
                    done.complete(null);
                    return;
                }
                switch (what) {
                    case "goto" -> gotoShop(c, done);
                    case "setup" -> setup(c, done);
                    case "shoppers" -> shoppers(c, done);
                    case "report" -> {
                        report(c);
                        done.complete(null);
                    }
                    case "npcshops" -> {
                        npcShops(c);
                        done.complete(null);
                    }
                    case "npcbuy" -> {
                        npcBuy(c);
                        done.complete(null);
                    }
                    case "finish" -> finish(c, done);
                    case "wednesday" -> {
                        // The next Wednesday at 11:50: six residents are out shopping then (their schedules).
                        var wtr = store.getResource(com.hypixel.hytale.server.core.modules.time.WorldTimeResource.getResourceType());
                        java.time.LocalDateTime now = wtr.getGameDateTime();
                        java.time.LocalDate day = now.toLocalDate().plusDays(1);
                        while (day.getDayOfWeek() != java.time.DayOfWeek.WEDNESDAY) {
                            day = day.plusDays(1);
                        }
                        java.time.LocalDateTime when = day.atTime(11, 50);
                        wtr.setGameTime(when.atZone(java.time.ZoneOffset.UTC).toInstant(), world, store);
                        say(ctx, P + "time set from " + now + " (" + now.getDayOfWeek() + ") to " + wtr.getGameDateTime() + " ("
                            + wtr.getGameDateTime().getDayOfWeek() + ")");
                        done.complete(null);
                    }
                    case "pois" -> {
                        ShopDisplays.syncPois(world, plugin);
                        var pois = AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin);
                        List<String> lines = new ArrayList<>();
                        int shop = 0;
                        for (var e : pois.listByTown(town.getTownId())) {
                            if (e.getTags().contains("SHOP")) {
                                shop++;
                            }
                            if (e.getTags().contains(ShopDisplays.POI_TAG)) {
                                lines.add("display POI at " + e.getX() + "," + e.getY() + "," + e.getZ() + " for " + ShopDisplays.spotForPoi(e.getId()));
                            }
                        }
                        List<String> who2 = new ArrayList<>();
                        store.forEachChunk(Query.and(NPCComponent.getComponentType(), com.hexvane.aetherhaven.autonomy.VillagerAutonomyState.getComponentType()),
                            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                                for (int i = 0; i < chunk.size(); i++) {
                                    var sched = chunk.getComponent(i, com.hexvane.aetherhaven.schedule.VillagerScheduleTickState.getComponentType());
                                    if (sched == null || !"shop".equals(sched.getLastAppliedScheduleSegment())) {
                                        continue;
                                    }
                                    var aut = chunk.getComponent(i, com.hexvane.aetherhaven.autonomy.VillagerAutonomyState.getComponentType());
                                    NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                                    UUID goal = aut.getTargetPoiUuid();
                                    var poi = goal == null ? null : pois.get(goal);
                                    who2.add((npc == null ? "?" : npc.getRoleName()) + " phase " + aut.getPhase() + " target "
                                        + (poi == null ? "none" : poi.getTags() + "@" + poi.getX() + "," + poi.getZ()));
                                }
                            });
                        say(ctx, P + "pois: " + shop + " SHOP POIs in town; " + lines + "; shoppers " + who2);
                        done.complete(null);
                    }
                    case "boxin" -> {
                        // A display walled in on its customer sides: never chosen, and the owner is warned.
                        Ctx c2 = new Ctx(ctx, plugin, world, store, who.getReference(), who, town, playerShop(town, 1), playerShop(town, 0));
                        Vector3i at = local(c2, c2.corner(), new int[] {9, 2, -3});
                        Rotation yaw = c2.corner().resolvePrefabYaw();
                        for (Vector3i o : ShopDisplayGeometry.standOffsets(yaw)) {
                            ChunkSectionBlockUtil.setBlockByKey(world, at.x + o.x, at.y, at.z + o.z, "Rock_Stone", 0);
                            ChunkSectionBlockUtil.setBlockByKey(world, at.x + o.x, at.y + 1, at.z + o.z, "Rock_Stone", 0);
                        }
                        boolean ok = placeAsPlayer(c2, "Aetherhaven_Display_Stand", at, yaw);
                        say(ctx, P + "boxin: stand placed at " + at + " walled in on its customer sides -> event " + (ok ? "went through" : "refused"));
                        done.complete(null);
                    }
                    case "portal" -> {
                        var portals = AetherhavenWorldRegistries.getOrCreateTouristPortalRegistry(world, plugin).recordsForTown(town.getTownId());
                        if (portals.isEmpty()) {
                            say(ctx, P + "portal: the town has no tourist portal");
                        } else {
                            Vector3i p = portals.get(0).getBlockPosition();
                            store.putComponent(who.getReference(), Teleport.getComponentType(),
                                Teleport.createForPlayer(world, new Vector3d(p.x + 2.5, p.y + 1, p.z + 2.5), new Rotation3f(0, 0, 0)));
                            say(ctx, P + "portal: player sent to the tourist portal at " + p);
                        }
                        done.complete(null);
                    }
                    case "kinds" -> {
                        kinds(c);
                        done.complete(null);
                    }
                    default -> {
                        say(ctx, P + "unknown step " + what);
                        done.complete(null);
                    }
                }
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Shop displays proof failed");
                say(ctx, P + "FAIL: " + e);
                done.complete(null);
            }
        });
        return done;
    }

    @Nullable
    private static PlotInstance playerShop(@Nonnull TownRecord town, int index) {
        for (PlotInstance p : town.getPlotInstances()) {
            if (p != null && "plot_player_shop".equals(p.getConstructionId()) && p.getState() == PlotInstanceState.COMPLETE && index-- == 0) {
                return p;
            }
        }
        return null;
    }

    // ---- goto ---------------------------------------------------------------------------------------------------

    private static void gotoShop(@Nonnull Ctx c, @Nonnull CompletableFuture<Void> done) {
        Vector3i door = local(c, c.corner(), new int[] {6, 2, -2});
        c.store().putComponent(c.ref(), Teleport.getComponentType(),
            Teleport.createForPlayer(c.world(), new Vector3d(door.x + 0.5, door.y, door.z + 0.5), new Rotation3f(0, 0, 0)));
        say(c.cmd(), P + "goto: player sent to the Player Shop for Rent door at " + door + "; player shop plot at "
            + c.playerShop().toFootprint().getMinX() + "," + c.playerShop().toFootprint().getMinZ());
        done.complete(null);
    }

    // ---- setup --------------------------------------------------------------------------------------------------

    private static void setup(@Nonnull Ctx c, @Nonnull CompletableFuture<Void> done) {
        UUID me = uuid(c);
        List<String> lines = new ArrayList<>();
        var sign = local(c, c.corner(), new int[]{12, 3, -9});
        var site = TenancyService.site(c.plugin(), c.town(), c.corner());
        if (site == null) {
            var managers = AetherhavenWorldRegistries.getOrCreateTownManager(c.world(), c.plugin());
            if (!placeAsPlayer(c, "Aetherhaven_Shop_Sign", sign, add(Rotation.Ninety, c.corner().resolvePrefabYaw()))
                || !com.hexvane.aetherhaven.tenancy.PlacedRentSign.bind(c.plugin(), c.world(), managers, c.town(), me, sign)) {
                say(c.cmd(), P + "FAIL: could not place the Rent Sign on the second Player Shop.");
                done.complete(null);
                return;
            }
            site = TenancyService.site(c.plugin(), c.town(), c.corner());
        }
        ShopLease lease = site.lease();
        if (!lease.hasTenant()) {
            lease.setOffer(ShopLease.OFFER_RENT);
            lease.setPrice(25);
            TenancyRules.take(lease, me, c.player().getUsername(), VillagerReputationService.currentGameEpochDay(c.store()));
        }
        lease.setHours(ShopLease.HOURS_ALL);
        AetherhavenWorldRegistries.getOrCreateTownManager(c.world(), c.plugin()).updateTown(c.town());
        lines.add("lease: tenant " + c.player().getUsername() + ", hours all day");
        ShopDisplayRules saved = ShopDisplayRules.get();
        // Prove the cap with three: counter, shelf and stand fit, a fourth is refused.
        ShopDisplayRules.use(saved.withCap("plot_player_shop", 3));
        Rotation yaw = c.corner().resolvePrefabYaw();
        List<Vector3i> corner = new ArrayList<>();
        Object[][] plan = {
            {"Aetherhaven_Shop_Counter", new int[] {4, 2, -5}, Rotation.None},
            {"Aetherhaven_Display_Shelf", new int[] {7, 2, -5}, Rotation.Ninety},
            {"Aetherhaven_Display_Stand", new int[] {9, 2, -5}, Rotation.None}
        };
        for (Object[] row : plan) {
            Vector3i at = local(c, c.corner(), (int[]) row[1]);
            boolean ok = placeAsPlayer(c, (String) row[0], at, add((Rotation) row[2], yaw));
            lines.add("placed " + row[0] + " at " + at + " -> event " + (ok ? "went through" : "refused"));
            corner.add(at);
        }
        // In the street, outside any shop: furniture.
        PlotFootprintRecord fp = c.corner().toFootprint();
        Vector3i street = standCellNear(c, new Vector3i(fp.getMinX() - 3, fp.getMinY() + 1, fp.getMinZ() + 3));
        if (street != null) {
            boolean ok = placeAsPlayer(c, "Aetherhaven_Display_Stand", street, Rotation.None);
            lines.add("street stand at " + street + " -> event " + (ok ? "went through" : "refused"));
        }
        // The player shop: the town owner places two displays on free floor.
        List<Vector3i> shopCells = freeFloor(c, c.playerShop(), 2);
        for (Vector3i at : shopCells) {
            boolean ok = placeAsPlayer(c, "Aetherhaven_Shop_Counter", at, c.playerShop().resolvePrefabYaw());
            lines.add("player shop counter at " + at + " -> event " + (ok ? "went through" : "refused"));
        }
        say(c.cmd(), P + "setup (placing): " + String.join("; ", lines));
        // Records are made on the world thread once the blocks are in; look three tasks later.
        later(c.world(), 3, () -> {
            // The fourth, once the three are in: past the cap of three, refused.
            Vector3i fourth = local(c, c.corner(), new int[] {8, 2, -4});
            boolean ok4 = placeAsPlayer(c, "Aetherhaven_Display_Shelf", fourth, add(Rotation.TwoSeventy, yaw));
            BlockType bt4 = ChunkSectionBlockUtil.blockType(c.world(), fourth.x, fourth.y, fourth.z);
            List<String> after = new ArrayList<>();
            after.add("fourth display past a cap of 3 at " + fourth + " -> event " + (ok4 ? "went through" : "refused") + ", block "
                + (bt4 == null ? "?" : bt4.getId()));
            ShopDisplayRules.use(saved);
            ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(c.world(), c.plugin());
            for (int i = 0; i < corner.size(); i++) {
                ShopSpotRecord r = registry.getAtBlock(corner.get(i).x, corner.get(i).y, corner.get(i).z);
                BlockType bt = ChunkSectionBlockUtil.blockType(c.world(), corner.get(i).x, corner.get(i).y, corner.get(i).z);
                after.add("corner #" + (i + 1) + " block " + (bt == null ? "?" : bt.getId()) + " record "
                    + (r == null ? "none" : "yes, placedBy me " + me.equals(r.getPlacedBy()) + ", reachable " + ShopDisplays.reachable(c.world(), r)));
            }
            if (street != null) {
                BlockType bt = ChunkSectionBlockUtil.blockType(c.world(), street.x, street.y, street.z);
                after.add("street block " + (bt == null ? "?" : bt.getId()) + " record " + (registry.getAtBlock(street.x, street.y, street.z) != null));
            }
            for (Vector3i at : shopCells) {
                after.add("player shop record at " + at + " " + (registry.getAtBlock(at.x, at.y, at.z) != null));
            }
            PLACED.put("corner", new ArrayList<>(corner.subList(0, 3)));
            PLACED.put("shop", shopCells);
            // Goods: bread on the counter, health potions on the shelf, a sword on the stand; a sword refused on the shelf.
            after.add(list(c, corner.get(1), "Weapon_Sword_Bronze", 1));
            after.add(list(c, corner.get(0), "Food_Bread", 3));
            after.add(list(c, corner.get(1), "Potion_Health", 5));
            after.add(list(c, corner.get(2), "Weapon_Sword_Bronze", 1));
            for (Vector3i at : shopCells) {
                after.add(list(c, at, "Food_Cheese", 4));
            }
            say(c.cmd(), P + "setup (records and goods): " + String.join("; ", after));
            later(c.world(), 4, () -> {
                report(c);
                done.complete(null);
            });
        });
    }

    /** The player places a block through the game's own placement, as a click would (place event, guard, display rules). */
    private static boolean placeAsPlayer(@Nonnull Ctx c, @Nonnull String blockId, @Nonnull Vector3i at, @Nonnull Rotation yaw) {
        InventoryComponent.Hotbar hotbar = c.store().getComponent(c.ref(), InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null) {
            return false;
        }
        ItemContainer bar = hotbar.getInventory();
        short slot = hotbar.getActiveSlot();
        ItemStack stack = new ItemStack(blockId, 1);
        bar.setItemStackForSlot(slot, stack);
        var section = c.world().getChunkStore().getChunkSectionReferenceAtBlock(at.x, at.y, at.z);
        if (section == null || !section.isValid()) {
            return false;
        }
        BlockRotation rotation = new BlockRotation(yaw.toPacket(), Rotation.None.toPacket(), Rotation.None.toPacket());
        return BlockPlaceUtils.placeBlock(c.ref(), stack, blockId, bar, new Vector3i(0, 1, 0), at, rotation, (byte) slot, true,
            section, c.world().getChunkStore().getStore(), c.store(), false, false, false);
    }

    /** The seller lists goods from their hand, after the same kind check the shop interaction makes. */
    @Nonnull
    private static String list(@Nonnull Ctx c, @Nonnull Vector3i at, @Nonnull String itemId, int qty) {
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(c.world(), c.plugin());
        ShopSpotRecord r = registry.getAtBlock(at.x, at.y, at.z);
        BlockType bt = ChunkSectionBlockUtil.blockType(c.world(), at.x, at.y, at.z);
        if (r == null || bt == null) {
            return "list " + itemId + " at " + at + ": no display";
        }
        if (!ShopDisplayKinds.displayAccepts(bt.getId(), itemId)) {
            ShopFixtureCatalog.Fixture f = ShopFixtureCatalog.get(bt.getId());
            return "list " + itemId + " (" + ShopDisplayKinds.kindOf(itemId) + ") on " + bt.getId() + ": refused, it takes "
                + (f == null ? "anything" : f.accepts());
        }
        InventoryComponent.Hotbar hotbar = c.store().getComponent(c.ref(), InventoryComponent.Hotbar.getComponentType());
        ItemContainer bar = hotbar.getInventory();
        short slot = hotbar.getActiveSlot();
        bar.setItemStackForSlot(slot, new ItemStack(itemId, qty));
        var listed = ShopSpotPurchaseService.listFromSlot(c.plugin().getShopPriceCatalog(), r, bar, slot, uuid(c), c.player().getUsername());
        registry.put(r);
        ShopSpotPersistence.save(c.world(), c.plugin(), registry);
        ShopSpotDisplayService.syncDisplay(c.world(), c.store(), c.plugin(), registry, r, c.town());
        return "list " + itemId + " x" + qty + " (" + ShopDisplayKinds.kindOf(itemId) + ") on " + bt.getId() + ": "
            + (listed.done() ? "listed " + listed.listed() : "not listed (" + listed.refusal() + ")");
    }

    // ---- shoppers -----------------------------------------------------------------------------------------------

    private static void shoppers(@Nonnull Ctx c, @Nonnull CompletableFuture<Void> done) {
        // The portal may be out of the player's view: load its chunk (ticking) first, as the tourist spawn needs it.
        var portals = AetherhavenWorldRegistries.getOrCreateTouristPortalRegistry(c.world(), c.plugin()).recordsForTown(c.town().getTownId());
        if (portals.isEmpty()) {
            shoppersNow(c, done);
            return;
        }
        Vector3i at = portals.get(0).getBlockPosition();
        c.world().getChunkStore().getChunkSectionReferenceAsync(at.x, at.y, at.z,
                com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags.SET_TICKING)
            .thenAccept(ref -> c.world().execute(() -> later(c.world(), 5, () -> shoppersNow(c, done))));
    }

    private static void shoppersNow(@Nonnull Ctx c, @Nonnull CompletableFuture<Void> done) {
        List<String> lines = new ArrayList<>();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(c.world(), c.plugin());
        TouristPortalRecord portal = TouristPortalTickService.findPortalForManualSpawn(c.world(), c.plugin(), c.town(), c.store(), c.ref(), null);
        List<UUID> tourists = new ArrayList<>();
        for (int i = 0; i < 2 && portal != null; i++) {
            var result = TouristPortalTickService.spawnTouristAtPortalForTesting(c.world(), c.plugin(), tm, c.store(), c.town(), portal, null);
            lines.add("tourist spawn " + result.outcome() + " " + result.characterId() + " " + result.entityUuid());
            if (result.entityUuid() != null) {
                tourists.add(result.entityUuid());
            }
        }
        if (portal == null) {
            lines.add("no tourist portal near enough to spawn from");
        }
        // Villagers out shopping now are brought to the shop doors; the rest of the walk and the choice are theirs.
        List<Ref<EntityStore>> villagers = new ArrayList<>();
        c.store().forEachChunk(Query.and(NPCComponent.getComponentType(), TownVillagerBinding.getComponentType(), TransformComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    TownVillagerBinding b = chunk.getComponent(i, TownVillagerBinding.getComponentType());
                    if (b != null && c.town().getTownId().equals(b.getTownId()) && !TownVillagerBinding.isVisitorKind(b.getKind())) {
                        villagers.add(chunk.getReferenceTo(i));
                    }
                }
            });
        later(c.world(), 10, () -> {
            long now = nowMs(c.store());
            int n = 0;
            for (UUID id : tourists) {
                Ref<EntityStore> ref = c.store().getExternalData().getRefFromUUID(id);
                if (ref == null || !ref.isValid()) {
                    lines.add("tourist " + id + " not found");
                    continue;
                }
                PlotInstance plot = n++ == 0 ? c.corner() : c.playerShop();
                sendInto(c, ref, plot, now);
                lines.add("tourist " + id + " sent into " + plot.getConstructionId());
            }
            int brought = 0;
            for (Ref<EntityStore> v : villagers) {
                if (brought >= 6 || !v.isValid()) {
                    continue;
                }
                var sched = c.store().getComponent(v, com.hexvane.aetherhaven.schedule.VillagerScheduleTickState.getComponentType());
                String seg = sched == null ? null : sched.getLastAppliedScheduleSegment();
                if (!"shop".equals(seg)) {
                    continue;
                }
                PlotInstance plot = brought % 2 == 0 ? c.corner() : c.playerShop();
                Vector3i door = doorOf(c, plot);
                AetherhavenNpcTeleport.apply(v, c.store(), Teleport.createExact(new Vector3d(door.x + 0.5, door.y, door.z + 0.5), new Rotation3f(0, 0, 0)));
                // Two seconds later, once the move has landed, forget the trip they were on (as after any rescue
                // teleport): their next choice of a SHOP spot is made from the shop door.
                CompletableFuture.delayedExecutor(2, java.util.concurrent.TimeUnit.SECONDS).execute(() -> c.world().execute(() -> {
                    if (v.isValid()) {
                        com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem.resetAutonomyForRescue(v, c.store(),
                            com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem.resolveAutonomyNowMs(c.store()));
                    }
                }));
                NPCComponent npc = c.store().getComponent(v, NPCComponent.getComponentType());
                lines.add("villager " + (npc == null ? "?" : npc.getRoleName()) + " (out shopping) brought to " + plot.getConstructionId() + " at " + door);
                brought++;
            }
            if (brought == 0) {
                lines.add("no villager is on their shopping time now (" + villagers.size() + " villagers); set the time to a shopping hour");
            }
            say(c.cmd(), P + "shoppers: " + String.join("; ", lines));
            done.complete(null);
        });
    }

    /** A tourist inside the shop on a visit, deciding what to look at next: its own autonomy takes it from here. */
    private static void sendInto(@Nonnull Ctx c, @Nonnull Ref<EntityStore> ref, @Nonnull PlotInstance plot, long now) {
        Vector3i door = doorOf(c, plot);
        AetherhavenNpcTeleport.apply(ref, c.store(), Teleport.createExact(new Vector3d(door.x + 0.5, door.y, door.z + 0.5), new Rotation3f(0, 0, 0)));
        TouristAutonomyState state = c.store().getComponent(ref, TouristAutonomyState.getComponentType());
        if (state != null) {
            state.setVisitPlotId(plot.getPlotId());
            state.setPhase(TouristAutonomyState.PHASE_VISIT);
            state.setPhaseEndEpochMs(now + 600_000L);
            state.setNextPoiPickEpochMs(now + 2_000L);
            state.setShopPurchaseDoneThisVisit(false);
            c.store().putComponent(ref, TouristAutonomyState.getComponentType(), state);
        }
    }

    /** A standable cell inside the plot near its middle, used as the arrival point. */
    @Nonnull
    private static Vector3i doorOf(@Nonnull Ctx c, @Nonnull PlotInstance plot) {
        if (plot == c.corner()) {
            return local(c, plot, new int[] {5, 2, -4});
        }
        List<ShopSpotRecord> spots = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(c.world(), c.plugin()).listForPlot(plot.getPlotId());
        for (ShopSpotRecord r : spots) {
            double[] s = ShopDisplays.standCell(c.world(), r, null);
            if (s != null) {
                return new Vector3i((int) Math.floor(s[0]), (int) Math.floor(s[1]), (int) Math.floor(s[2]));
            }
        }
        PlotFootprintRecord fp = plot.toFootprint();
        Vector3i mid = standCellNear(c, new Vector3i((fp.getMinX() + fp.getMaxX()) / 2, fp.getMinY() + 1, (fp.getMinZ() + fp.getMaxZ()) / 2));
        return mid != null ? mid : new Vector3i(fp.getMinX(), fp.getMinY() + 1, fp.getMinZ());
    }

    // ---- report -------------------------------------------------------------------------------------------------

    private static void report(@Nonnull Ctx c) {
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(c.world(), c.plugin());
        List<String> lines = new ArrayList<>();
        for (PlotInstance plot : List.of(c.corner(), c.playerShop())) {
            for (ShopSpotRecord r : registry.listForPlot(plot.getPlotId())) {
                if (r.getPlacedBy() == null) {
                    continue;
                }
                var plan = TenancyDisplays.plan(c.world(), r, c.town());
                boolean main = r.getDisplayEntityUuid() != null && c.store().getExternalData().getRefFromUUID(r.getDisplayEntityUuid()) != null;
                int shown = (main ? 1 : 0) + r.copyDisplayCount();
                lines.add(plot.getConstructionId() + " " + r.getPlacedItemId() + " at " + r.getBlockX() + "," + r.getBlockY() + "," + r.getBlockZ()
                    + ": " + (r.getItemId() == null ? "empty" : r.getItemId() + " x" + r.getStock()) + ", copies planned "
                    + (plan == null ? "-" : plan.places().size() + (plan.soldOut() ? " (sold out card)" : "")) + ", shown " + shown);
            }
        }
        ShopLease lease = TenancyService.leaseOf(c.town(), c.corner().getPlotId());
        lines.add("rental shop safe " + (lease == null ? "-" : lease.getSafeGold()) + " gold, sales " + (lease == null ? "-" : lease.getSales()));
        lines.add("player shop safe of " + c.player().getUsername() + ": " + c.town().getPlayerShopSafeGold(uuid(c)) + " gold");
        lines.add("treasury " + c.town().getTreasuryGoldCoinCount());
        say(c.cmd(), P + "report: " + String.join("; ", lines));
    }

    /** The player buys one batch from the last listing of every villager-run display, through the shop's own buy flow. */
    private static void npcBuy(@Nonnull Ctx c) {
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(c.world(), c.plugin());
        for (PlotInstance plot : c.town().getPlotInstances()) {
            if (plot == null || NpcShopStock.forConstruction(c.plugin(), plot.getConstructionId()) == null) {
                continue;
            }
            List<String> lines = new ArrayList<>();
            for (ShopSpotRecord r : registry.listForPlot(plot.getPlotId())) {
                if (r.isPlayerControlled() || !ShopDisplays.isDisplayRecord(c.world(), r)) {
                    continue;
                }
                ShopSpotRecord slot = r.slots().get(r.slots().size() - 1);
                int before = slot.getStock();
                boolean bought = com.hexvane.aetherhaven.shopspot.ShopSpotPurchaseService.handleBuyFromUi(
                    c.ref(), c.store(), r.getBlockPosition(), slot.getSpotId(), 1);
                lines.add(slot.getItemId() + " " + before + "->" + slot.getStock() + (bought ? " bought" : " refused")
                    + (ShopDisplays.reachable(c.world(), r) ? "" : " UNREACHABLE"));
            }
            if (!lines.isEmpty()) {
                say(c.cmd(), P + "npcbuy: " + plot.getConstructionId() + ": " + String.join("; ", lines));
            }
        }
    }

    /** Every villager-run shop with a stock list: each stall, the table it carries and what each listing holds. */
    private static void npcShops(@Nonnull Ctx c) {
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(c.world(), c.plugin());
        for (PlotInstance plot : c.town().getPlotInstances()) {
            if (plot == null || NpcShopStock.forConstruction(c.plugin(), plot.getConstructionId()) == null) {
                continue;
            }
            List<String> lines = new ArrayList<>();
            for (ShopSpotRecord r : registry.listForPlot(plot.getPlotId())) {
                var block = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(c.world(), r.getBlockX(), r.getBlockY(), r.getBlockZ());
                List<String> goods = new ArrayList<>();
                for (ShopSpotRecord slot : r.slots()) {
                    boolean main = slot.getDisplayEntityUuid() != null
                        && c.store().getExternalData().getRefFromUUID(slot.getDisplayEntityUuid()) != null;
                    goods.add((slot.getItemId() == null ? "empty" : slot.getItemId() + " x" + slot.getStock())
                        + " shown " + ((main ? 1 : 0) + slot.copyDisplayCount()));
                }
                lines.add((block == null ? "?" : block.getId()) + " " + (r.isPlayerControlled() ? "player" : r.getLootTableId())
                    + " [" + String.join(", ", goods) + "]");
            }
            say(c.cmd(), P + "npcshops: " + plot.getConstructionId() + " " + plot.getState() + ": " + lines.size() + " stalls; " + String.join("; ", lines));
        }
    }

    // ---- finish -------------------------------------------------------------------------------------------------

    private static void finish(@Nonnull Ctx c, @Nonnull CompletableFuture<Void> done) {
        List<String> lines = new ArrayList<>();
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(c.world(), c.plugin());
        List<Vector3i> corner = PLACED.getOrDefault("corner", List.of());
        // Break the first stocked display as the player, in survival.
        Vector3i broken = null;
        int heldBefore = registry.heldReturns().size();
        for (Vector3i at : corner) {
            ShopSpotRecord r = registry.getAtBlock(at.x, at.y, at.z);
            if (r != null && r.hasStock()) {
                broken = at;
                lines.add("breaking " + r.getPlacedItemId() + " holding " + r.getItemId() + " x" + r.getStock());
                var section = c.world().getChunkStore().getChunkSectionReferenceAtBlock(at.x, at.y, at.z);
                BlockHarvestUtils.performBlockBreak(c.ref(), null, at, section, c.store(), c.world().getChunkStore().getStore());
                break;
            }
        }
        Vector3i target = broken;
        later(c.world(), 4, () -> {
            if (target != null) {
                BlockType bt = ChunkSectionBlockUtil.blockType(c.world(), target.x, target.y, target.z);
                lines.add("after the break: block " + (bt == null ? "?" : bt.getId()) + ", record " + (registry.getAtBlock(target.x, target.y, target.z) != null)
                    + ", held returns " + heldBefore + " -> " + registry.heldReturns().size() + " (delivered to an online seller at once)");
                // What lies on the floor there now: the display's own item, once, and none of its goods.
                Map<String, Integer> dropped = new TreeMap<>();
                c.store().forEachChunk(Query.and(com.hypixel.hytale.server.core.modules.entity.item.ItemComponent.getComponentType(),
                        TransformComponent.getComponentType()),
                    (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                        for (int i = 0; i < chunk.size(); i++) {
                            if (chunk.getComponent(i, com.hypixel.hytale.server.core.modules.entity.item.PreventPickup.getComponentType()) != null) {
                                continue;
                            }
                            Vector3d p = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                            if (Math.abs(p.x - target.x - 0.5) < 3 && Math.abs(p.z - target.z - 0.5) < 3 && Math.abs(p.y - target.y) < 3) {
                                ItemStack s = chunk.getComponent(i, com.hypixel.hytale.server.core.modules.entity.item.ItemComponent.getComponentType()).getItemStack();
                                if (s != null) {
                                    dropped.merge(s.getItemId(), s.getQuantity(), Integer::sum);
                                }
                            }
                        }
                    });
                var mode = c.store().getComponent(c.ref(), com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
                lines.add("dropped there " + dropped + " (breaker in " + (mode == null ? "?" : mode.getGameMode()) + ")");
            }
            ShopLease lease = TenancyService.leaseOf(c.town(), c.corner().getPlotId());
            int before = registry.listForPlot(c.corner().getPlotId()).size();
            TenancyService.endLease(c.plugin(), c.world(), c.town(), c.corner(), TenancyRules.EndReason.GIVEN_BACK, entry -> {
                int left = registry.listForPlot(c.corner().getPlotId()).size();
                int blocks = 0;
                for (Vector3i at : corner) {
                    BlockType bt = ChunkSectionBlockUtil.blockType(c.world(), at.x, at.y, at.z);
                    if (bt != null && ShopFixtureCatalog.isDisplay(bt.getId())) {
                        blocks++;
                    }
                }
                lines.add("lease ended: custody entry " + (entry == null ? "none" : entry.id() + " with " + entry.stacks().size() + " stacks " + entry.stacks().size()
                    + " (" + summary(entry.stacks()) + ")") + "; records on the plot " + before + " -> " + left + "; display blocks left " + blocks
                    + "; tenant " + (lease == null ? "-" : lease.getTenantUuid()));
                say(c.cmd(), P + "finish: " + String.join("; ", lines));
                done.complete(null);
            });
        });
    }

    @Nonnull
    private static String summary(@Nonnull List<String> stacks) {
        List<String> out = new ArrayList<>();
        for (String s : stacks) {
            ItemStack stack = com.hexvane.aetherhaven.museum.MuseumStacks.decode(s);
            out.add(stack == null ? "?" : stack.getItemId() + " x" + stack.getQuantity());
        }
        return String.join(", ", out);
    }

    // ---- kinds --------------------------------------------------------------------------------------------------

    private static void kinds(@Nonnull Ctx c) {
        Map<String, Integer> counts = new TreeMap<>();
        Map<String, List<String>> examples = new TreeMap<>();
        for (String id : com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAssetMap().keySet()) {
            if (!c.plugin().getShopPriceCatalog().hasExplicitPrice(id)) {
                continue;
            }
            String kind = ShopDisplayKinds.kindOf(id);
            counts.merge(kind, 1, Integer::sum);
            List<String> ex = examples.computeIfAbsent(kind, k -> new ArrayList<>());
            if (ex.size() < 6) {
                ex.add(id);
            }
        }
        say(c.cmd(), P + "kinds of priced items: " + counts + " e.g. " + examples);
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    @Nonnull
    private static Vector3i local(@Nonnull Ctx c, @Nonnull PlotInstance plot, @Nonnull int[] local) {
        ConstructionDefinition def = TenancyService.definition(c.plugin(), plot);
        Vector3i p = def == null ? null : TenancyService.worldPos(plot, def, local);
        return p != null ? p : new Vector3i(plot.toFootprint().getMinX(), plot.toFootprint().getMinY(), plot.toFootprint().getMinZ());
    }

    @Nonnull
    private static Rotation add(@Nonnull Rotation a, @Nonnull Rotation b) {
        return Rotation.NORMAL[((a.getDegrees() + b.getDegrees()) / 90) % 4];
    }

    @Nullable
    private static Vector3i standCellNear(@Nonnull Ctx c, @Nonnull Vector3i near) {
        for (int r = 0; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    int y = VillagerBlockUtil.findStandY(c.world(), near.x + dx, near.z + dz, near.y + 4);
                    if (y != Integer.MIN_VALUE && VillagerBlockUtil.isNpcStandColumn(c.world(), near.x + dx, y, near.z + dz)) {
                        return new Vector3i(near.x + dx, y, near.z + dz);
                    }
                }
            }
        }
        return null;
    }

    /** Free floor cells inside a plot whose front (at the plot's facing) is standable, two blocks apart. */
    @Nonnull
    private static List<Vector3i> freeFloor(@Nonnull Ctx c, @Nonnull PlotInstance plot, int want) {
        List<Vector3i> out = new ArrayList<>();
        PlotFootprintRecord fp = plot.toFootprint();
        Vector3i front = ShopDisplayGeometry.front(plot.resolvePrefabYaw());
        ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(c.world(), c.plugin());
        // The shop floor: where its own Shop Spots stand (a display needs a full floor block under it).
        Map<Integer, Integer> ys = new TreeMap<>();
        for (ShopSpotRecord r : registry.listForPlot(plot.getPlotId())) {
            ys.merge(r.getBlockY(), 1, Integer::sum);
        }
        // Its Shop Spots stand on a counter, so the floor is one lower; a display needs a whole block under it.
        int floorY = ys.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(fp.getMinY() + 2) - 1;
        for (int x = fp.getMinX() + 2; x <= fp.getMaxX() - 2 && out.size() < want; x++) {
            for (int z = fp.getMinZ() + 2; z <= fp.getMaxZ() - 2 && out.size() < want; z++) {
                int y = VillagerBlockUtil.findStandY(c.world(), x, z, floorY + 1);
                if (y != floorY || !VillagerBlockUtil.isNpcStandColumn(c.world(), x, y, z)) {
                    continue;
                }
                BlockType under = ChunkSectionBlockUtil.blockType(c.world(), x, y - 1, z);
                String underId = under == null ? "" : under.getId();
                if (underId.isEmpty() || underId.contains("Half") || underId.contains("Stairs") || underId.contains("Slab")
                    || underId.startsWith("Furniture") || "Empty".equals(underId)) {
                    continue;
                }
                int fy = VillagerBlockUtil.findStandY(c.world(), x + front.x, z + front.z, y + 1);
                if (fy != y || !VillagerBlockUtil.isNpcStandColumn(c.world(), x + front.x, y, z + front.z)) {
                    continue;
                }
                boolean clear = true;
                for (ShopSpotRecord r : registry.listForPlot(plot.getPlotId())) {
                    if (Math.abs(r.getBlockX() - x) + Math.abs(r.getBlockZ() - z) < 3) {
                        clear = false;
                    }
                }
                for (Vector3i o : out) {
                    if (Math.abs(o.x - x) + Math.abs(o.z - z) < 3) {
                        clear = false;
                    }
                }
                if (clear) {
                    out.add(new Vector3i(x, y, z));
                }
            }
        }
        return out;
    }

    @Nonnull
    private static UUID uuid(@Nonnull Ctx c) {
        UUIDComponent uc = c.store().getComponent(c.ref(), UUIDComponent.getComponentType());
        return uc != null ? uc.getUuid() : c.player().getUuid();
    }

    private static long nowMs(@Nonnull Store<EntityStore> store) {
        TimeResource tr = store.getResource(TimeResource.getResourceType());
        return tr != null ? tr.getNow().toEpochMilli() : System.currentTimeMillis();
    }

    private static void later(@Nonnull World world, int tasks, @Nonnull Runnable then) {
        if (tasks <= 0) {
            then.run();
            return;
        }
        world.execute(() -> later(world, tasks - 1, then));
    }

    private static void say(@Nonnull CommandContext ctx, @Nonnull String line) {
        ctx.sendMessage(Message.raw(line));
        LOG.atInfo().log(line);
    }
}
