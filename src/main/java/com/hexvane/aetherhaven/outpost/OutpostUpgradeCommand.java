package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.outpost.OutpostClaimService.Found;
import com.hexvane.aetherhaven.placement.PlotFootprintUtil;
import com.hexvane.aetherhaven.placement.PlotPlacementCommit;
import com.hexvane.aetherhaven.placement.PlotPlacementHeights;
import com.hexvane.aetherhaven.placement.PlotPlacementValidator;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.TownJournalAdminService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * {@code /ah outpost upgrade ...}: admin and test commands for outpost upgrades and buildings in a ring. {@code start}
 * presses the upgrade page's button; {@code placehouse} and {@code build} do what the plot placement page and the
 * sign's Build button do, for a test player that cannot aim; {@code finish} is the town journal's admin finish of the
 * crew's current plot. Each answers to the sender and to the server log.
 */
final class OutpostUpgradeCommand extends AbstractCommandCollection {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String DESC = OutpostClaimService.LANG + "cmd.upgrade.";
    static final String HOUSE = "outpost_house_quartzite";

    OutpostUpgradeCommand() {
        super("upgrade", DESC + "desc");
        this.setPermissionGroups("hytale:WorldEditor");
        for (String s : List.of("status", "page", "start", "finish", "givegold", "placehouse", "housedeposit", "build", "posts", "removehouses")) {
            this.addSubCommand(new Simple(s));
        }
    }

    private static void say(@Nonnull CommandContext ctx, @Nonnull String text) {
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log("[upgrade] %s", text);
    }

    @Nullable
    private static Found nearest(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Vector3d p) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Found best = null;
        double bestSq = Double.MAX_VALUE;
        for (TownRecord town : tm.allTowns()) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null || !world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                double dx = o.centreX() - p.x;
                double dz = o.centreZ() - p.z;
                if (dx * dx + dz * dz < bestSq) {
                    bestSq = dx * dx + dz * dz;
                    best = new Found(town, o);
                }
            }
        }
        return best;
    }

    /** The newest ring building of this outpost still waiting for its Build press, or null. */
    @Nullable
    private static PlotInstance ringHouse(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        PlotInstance found = null;
        for (PlotInstance p : town.getPlotInstances()) {
            if (p.isRingBuilding() && outpost.id().equalsIgnoreCase(p.getOutpostId()) && p.getState() == PlotInstanceState.BLUEPRINTING) {
                found = p;
            }
        }
        return found;
    }

    private static void run(
        @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world, @Nonnull String what
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        Vector3d at = t == null ? new Vector3d() : new Vector3d(t.getPosition());
        Found found = plugin == null ? null : nearest(world, plugin, at);
        if (plugin == null || found == null) {
            say(ctx, "No outpost in this world.");
            return;
        }
        TownRecord town = found.town();
        OutpostRecord outpost = found.outpost();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        switch (what) {
            case "status" -> {
                PlotInstance fort = OutpostRepairService.plotOf(town, outpost);
                say(ctx, "upgrade status: stage=" + outpost.stage() + " radius=" + outpost.radius() + " pending=" + outpost.pendingRadius()
                    + " fort=" + (fort == null ? "none" : fort.getConstructionId() + "/" + fort.getState() + "/" + fort.getPlotId())
                    + " works=" + outpost.worksView().size() + " beds=" + OutpostResidentsService.beds(world, plugin, town, outpost)
                    + " residents=" + OutpostResidentsService.residentKeys(town, outpost) + " posts=" + outpost.posts().size()
                    + (outpost.hasPendingPosts() ? "+" + outpost.pendingPosts().size() + " waiting" : "")
                    + "; job " + OutpostRepairService.describe(world, plugin, town, outpost));
            }
            case "page" -> {
                OutpostUpgradePage.open(ref, store, town.getTownId(), outpost.id());
                say(ctx, "upgrade page: opened for " + playerRef.getUsername());
            }
            case "start" -> {
                // What the upgrade page's Start button does.
                OutpostUpgradeService.Outcome o = OutpostUpgradeService.start(world, plugin, store, ref, town, outpost, playerRef.getUuid());
                ctx.sendMessage(o.message());
                say(ctx, "upgrade start: ok=" + o.ok() + " answer=" + o.message().getMessageId() + " radius=" + outpost.radius()
                    + " pending=" + outpost.pendingRadius() + " works=" + outpost.worksView().size());
            }
            case "finish" -> {
                // Test only: the town journal's admin finish of the crew's current plot (fast-forwards the crew).
                OutpostRepairService.Job job = OutpostRepairService.jobOf(town, outpost);
                TownJournalAdminService.FinishPlotResult r = job == null ? TownJournalAdminService.FinishPlotResult.NOT_ASSEMBLING
                    : TownJournalAdminService.tryFinishAssemblingPlot(world, plugin, town, store, job.plot().getPlotId());
                say(ctx, "TEST upgrade finish: " + r + "; job " + (job == null ? "none" : OutpostRepairService.jobName(job) + " plot "
                    + job.plot().getPlotId() + " " + job.plot().getState()));
            }
            case "givegold" -> {
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player != null) {
                    player.giveItem(new ItemStack(AetherhavenConstants.ITEM_GOLD_COIN, 100), ref, store);
                }
                say(ctx, "TEST upgrade givegold: 100 coins to " + playerRef.getUsername());
            }
            case "placehouse" -> {
                // What the plot placement page does with an Outpost House token, at the player's feet facing south.
                ConstructionDefinition def = plugin.getConstructionCatalog().get(HOUSE);
                IPrefabBuffer buf = def == null ? null : PrefabResolveUtil.resolvePrefabBuffer(def.getPrefabPath());
                if (def == null || buf == null) {
                    say(ctx, "upgrade placehouse: no " + HOUSE);
                    return;
                }
                // The page previews where the player aims, on the ground: the cell on top of the ground below the player.
                int px = (int) Math.floor(at.x), pz = (int) Math.floor(at.z), py = (int) Math.floor(at.y);
                for (int y = py; y > py - 48; y--) {
                    var below = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(world, px, y - 1, pz);
                    if (below != null && below != com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY
                        && below.getMaterial() == com.hypixel.hytale.protocol.BlockMaterial.Solid) {
                        py = y;
                        break;
                    }
                }
                Vector3i preview = new Vector3i(px, py, pz);
                PlotPlacementHeights.ResolvedPlacement resolved = PlotPlacementHeights.resolve(world, preview, def, Rotation.None, buf);
                String err = PlotPlacementValidator.validateWithResolvedHeights(world, tm, town, playerRef.getUuid(), preview,
                    resolved.signCell(), resolved.buildingPrefabAnchor(), Rotation.None, def, plugin, null);
                if (err != null) {
                    say(ctx, "upgrade placehouse refused at " + preview + ": " + err);
                    return;
                }
                UUID plotId = UUID.randomUUID();
                Vector3i sign = resolved.signCell();
                if (!PlotPlacementCommit.placePlotSign(world, sign.x, sign.y, sign.z, Rotation.None, HOUSE, plotId, store)) {
                    say(ctx, "upgrade placehouse: the sign could not be placed at " + sign);
                    return;
                }
                Vector3i anchor = resolved.buildingPrefabAnchor();
                PlotFootprintRecord fp = PlotFootprintUtil.computeFootprint(anchor, Rotation.None, buf, def);
                PlotInstance inst = new PlotInstance(plotId, HOUSE, PlotInstanceState.BLUEPRINTING, fp, sign.x, sign.y, sign.z, System.currentTimeMillis());
                inst.captureProductionLayout(def);
                inst.setPrefabWorldPlacement(anchor.x, anchor.y, anchor.z, Rotation.None);
                town.addPlotInstance(inst);
                boolean adopted = OutpostUpgradeService.adoptPlacedPlot(town, inst);
                tm.updateTown(town);
                say(ctx, "upgrade placehouse: plot " + plotId + " sign " + sign + " anchor " + anchor + " box " + fp.getMinX() + ".." + fp.getMaxX()
                    + "," + fp.getMinZ() + ".." + fp.getMaxZ() + " adopted=" + adopted + " crewOnly=" + inst.isCrewOnly() + " outpost=" + inst.getOutpostId());
            }
            case "housedeposit" -> {
                // What using the sign with the materials in the bag does.
                PlotInstance house = ringHouse(town, outpost);
                ConstructionDefinition def = house == null ? null : plugin.getConstructionCatalog().get(house.getConstructionId());
                CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
                if (house == null || def == null || bag == null) {
                    say(ctx, "upgrade housedeposit: no ring house");
                    return;
                }
                Player player = store.getComponent(ref, Player.getComponentType());
                int taken = 0;
                for (MaterialRequirement line : def.getMaterials()) {
                    int need = line.getCount() - PlotMaterialDepositService.depositedCount(house, line);
                    if (need > 0 && player != null) {
                        String item = line.getItemId() != null ? line.getItemId()
                            : "Rock".equals(line.getResourceTypeId()) ? "Rock_Stone_Cobble" : "Wood_Oak_Trunk";
                        player.giveItem(new ItemStack(item, need), ref, store);
                    }
                    taken += PlotMaterialDepositService.depositFromContainer(house, line, bag);
                }
                tm.updateTown(town);
                say(ctx, "TEST upgrade housedeposit: " + taken + " items into the sign of " + house.getPlotId() + "; all in="
                    + PlotMaterialDepositService.allDeposited(house, def.getMaterials()));
            }
            case "build" -> {
                // What the sign's Build button does for a building in a ring.
                PlotInstance house = ringHouse(town, outpost);
                ConstructionDefinition def = house == null ? null : plugin.getConstructionCatalog().get(house.getConstructionId());
                if (house == null || def == null) {
                    say(ctx, "upgrade build: no ring house");
                    return;
                }
                OutpostUpgradeService.Outcome o = OutpostUpgradeService.handOver(world, plugin, store, ref, playerRef.getUuid(), town, house, def,
                    new Vector3i(house.getSignX(), house.getSignY(), house.getSignZ()), def.getTreasuryGoldCoinCost(), false);
                ctx.sendMessage(o.message());
                say(ctx, "upgrade build: ok=" + o.ok() + " answer=" + o.message().getMessageId() + " house " + house.getPlotId() + " " + house.getState()
                    + " works=" + outpost.worksView().size());
            }
            case "posts" -> {
                StringBuilder line = new StringBuilder("upgrade posts: radius " + outpost.radius() + ", " + outpost.posts().size() + " posts:");
                for (int[] c : outpost.posts()) {
                    double d = Math.hypot(c[0] - outpost.centreX(), c[2] - outpost.centreZ());
                    line.append(' ').append(c[0]).append(',').append(c[1]).append(',').append(c[2])
                        .append(String.format(java.util.Locale.ROOT, "(%.1f%s)", d, OutpostBorderPosts.isPostAt(world, c[0], c[1], c[2]) ? "" : " missing"));
                }
                say(ctx, line.toString());
            }
            case "removehouses" -> {
                // Test only: takes back ring buildings not yet handed to the crew (their signs and their plots).
                int removed = 0;
                for (PlotInstance p : new java.util.ArrayList<>(town.getPlotInstances())) {
                    if (!p.isRingBuilding() || !outpost.id().equalsIgnoreCase(p.getOutpostId()) || p.getState() != PlotInstanceState.BLUEPRINTING) {
                        continue;
                    }
                    boolean queued = false;
                    for (OutpostRecord.Work w : outpost.worksView()) {
                        queued |= p.getPlotId().toString().equalsIgnoreCase(w.plotId);
                    }
                    if (queued) {
                        continue;
                    }
                    if (com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.isChunkInMemory(world, p.getSignX(), p.getSignZ())) {
                        com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockEmpty(world, p.getSignX(), p.getSignY(), p.getSignZ(), 0);
                    }
                    town.removePlotInstance(p.getPlotId());
                    removed++;
                }
                tm.updateTown(town);
                say(ctx, "TEST upgrade removehouses: " + removed + " ring plots taken back");
            }
            default -> say(ctx, "Unknown.");
        }
    }

    private static final class Simple extends AbstractPlayerCommand {
        private final String what;

        Simple(@Nonnull String what) {
            super(what, DESC + what);
            this.setPermissionGroups("hytale:WorldEditor");
            this.what = what;
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            run(ctx, store, ref, playerRef, world, what);
        }
    }
}
