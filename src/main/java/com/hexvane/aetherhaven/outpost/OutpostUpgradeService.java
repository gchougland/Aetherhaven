package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.construction.assembly.AssemblyWorldRegistry;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyService;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.map.TownBorderMapOverlayService;
import com.hexvane.aetherhaven.placement.PlotFootprintUtil;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintChunkUtil;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownSaveCoordinator;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.EventTitleStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.EventTitleUtil;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Outpost upgrades (design 13) and the buildings players place inside an outpost's ring (design 13.2). Both are crew
 * only plots of the town that the outpost's posted crew builds exactly as it built the repair
 * ({@link OutpostRepairService}: the bill, deposits, the crew, accrual and the catch up pass). This class starts them,
 * and finishes them: an upgrade's finish carries the residents to the new fort plot, takes the stage, widens the ring,
 * moves the boundary posts and redraws the map circle. Every method runs on the world thread.
 */
public final class OutpostUpgradeService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final long RETRY_WIDEN_MS = 30_000L;
    private static final Map<String, Long> NEXT_WIDEN = new ConcurrentHashMap<>();

    private OutpostUpgradeService() {}

    @Nonnull
    static Message text(@Nonnull String key) {
        return OutpostClaimService.text(key);
    }

    @Nonnull
    private static List<TownRecord> townsOf(@Nonnull World world, @Nonnull TownManager tm) {
        List<TownRecord> out = new ArrayList<>();
        for (TownRecord t : tm.allTowns()) {
            if (world.getName().equals(t.getWorldName())) {
                out.add(t);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------
    // What the next stage is, for the page

    /** The next stage of an outpost as the upgrade page shows it, with what would stop it now. */
    public record Preview(
        @Nullable OutpostPlan.Stage current, @Nullable OutpostPlan.Stage next, int bedsNow, int bedsNext, int radiusNow,
        int radiusNext, int crewCapNext, long goldAvailable, @Nonnull OutpostUpgrade.Decision decision,
        @Nullable OutpostRecord.Work running
    ) {}

    /** The building a stage's crew would build, laid at the fort's anchor and turn; null when it cannot be read. */
    @Nullable
    static PlotFootprintRecord stageFootprint(
        @Nonnull AetherhavenPlugin plugin, @Nonnull PlotInstance fort, @Nonnull OutpostPlan.Stage stage
    ) {
        ConstructionDefinition def = stage.constructionId() == null ? null : plugin.getConstructionCatalog().get(stage.constructionId());
        IPrefabBuffer buffer = def == null ? null : PrefabResolveUtil.resolvePrefabBuffer(def.getPrefabPath());
        if (buffer == null || !fort.hasStoredPrefabWorldAnchor()) {
            return null;
        }
        return PlotFootprintUtil.computeFootprint(fort.getStoredPrefabWorldAnchor(), fort.resolvePrefabYaw(), buffer, def);
    }

    /** Beds of a stage: its own count, or the plan's. */
    static int bedsOf(@Nonnull OutpostPlan plan, @Nullable OutpostPlan.Stage stage) {
        return stage != null && stage.beds() > 0 ? stage.beds() : plan.beds();
    }

    @Nonnull
    private static OutpostUpgrade.Decision decide(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost,
        @Nonnull OutpostPlan plan, @Nonnull UUID player, long gold
    ) {
        PlotInstance fort = OutpostRepairService.plotOf(town, outpost);
        OutpostPlan.Stage next = OutpostUpgrade.nextStage(plan, outpost.stage());
        PlotFootprintRecord fp = fort == null || next == null ? null : stageFootprint(plugin, fort, next);
        boolean loaded = fort != null && PlotFootprintChunkUtil.isPlotFullyLoaded(world, fort);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        return OutpostUpgrade.decide(new OutpostUpgrade.Request(LandmarksFeature.enabled(), plan, outpost, town, player,
            outpost.upgradeWork() != null, fp != null, loaded, fp, gold, townsOf(world, tm)));
    }

    /** Coins the player could pay: the bag, and the treasury when the town lets them spend it. */
    static long goldAvailable(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull TownRecord town, @Nonnull UUID player) {
        CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
        return bag == null ? 0L : GoldCoinPayment.totalAvailable(town, bag, town.playerCanSpendTreasuryGold(player));
    }

    @Nullable
    public static Preview preview(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull UUID player
    ) {
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        if (plan == null) {
            return null;
        }
        OutpostRecord.Work running = outpost.upgradeWork();
        OutpostPlan.Stage current = OutpostUpgrade.currentStage(plan, outpost.stage());
        OutpostPlan.Stage next = running != null ? plan.stage(running.toStage) : OutpostUpgrade.nextStage(plan, outpost.stage());
        long gold = goldAvailable(store, ref, town, player);
        OutpostUpgrade.Decision d = decide(world, plugin, town, outpost, plan, player, gold);
        int radiusNext = running != null && outpost.pendingRadius() != null ? outpost.pendingRadius() : d.newRadius();
        return new Preview(current, next, OutpostResidentsService.beds(world, plugin, town, outpost),
            next == null ? 0 : bedsOf(plan, next) + OutpostResidentsService.ringBeds(plugin, town, outpost), outpost.radius(), radiusNext,
            next == null ? OutpostRepair.crewCap(outpost.stage()) : OutpostRepair.crewCap(OutpostUpgrade.stageName(next.id())),
            gold, d, running);
    }

    /** The plain line for a refusal; the blocking town is named. */
    @Nonnull
    public static Message refusalMessage(@Nonnull OutpostUpgrade.Decision d, @Nullable OutpostPlan.Stage next) {
        OutpostUpgrade.Refusal why = d.refusal();
        if (why == null) {
            return Message.raw("");
        }
        Message m = text("upgrade.refuse." + why.name().toLowerCase(java.util.Locale.ROOT));
        if (d.other() != null) {
            m = m.param("town", d.other().getDisplayName());
        }
        return m.param("gold", Integer.toString(next == null ? 0 : next.gold())).param("radius", Integer.toString(d.newRadius()));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Starting

    /** What starting an upgrade did. */
    public record Outcome(boolean ok, @Nonnull Message message) {}

    /**
     * Starts the next stage: checks everything first (a widening another town's land would block names that town and
     * takes nothing), takes the gold, then lays a crew only plot for the stage's building at the fort's own anchor and
     * turn. The ring does not widen now; it is held for the outpost until the stage is built.
     */
    @Nonnull
    public static Outcome start(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull UUID player
    ) {
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        if (plan == null) {
            return new Outcome(false, text("upgrade.refuse.no_plans"));
        }
        CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
        boolean treasury = town.playerCanSpendTreasuryGold(player);
        long gold = bag == null ? 0L : GoldCoinPayment.totalAvailable(town, bag, treasury);
        OutpostUpgrade.Decision d = decide(world, plugin, town, outpost, plan, player, gold);
        if (!d.ok()) {
            LOG.atInfo().log("Upgrade of %s refused: %s%s (ring %d)", outpost, d.refusal(),
                d.other() == null ? "" : " by " + d.other().getDisplayName(), d.newRadius());
            return new Outcome(false, refusalMessage(d, d.next()));
        }
        OutpostPlan.Stage next = d.next();
        PlotInstance fort = OutpostRepairService.plotOf(town, outpost);
        PlotFootprintRecord fp = fort == null ? null : stageFootprint(plugin, fort, next);
        if (fort == null || fp == null || next == null) {
            return new Outcome(false, text("upgrade.refuse.no_plans"));
        }
        if (next.gold() > 0 && (bag == null || GoldCoinPayment.trySpendReturningBreakdown(town, bag, next.gold(), treasury) == null)) {
            return new Outcome(false, refusalMessage(new OutpostUpgrade.Decision(OutpostUpgrade.Refusal.NOT_ENOUGH_GOLD, null, next, d.newRadius()), next));
        }
        PlotInstance plot = new PlotInstance(UUID.randomUUID(), next.constructionId(), PlotInstanceState.BLUEPRINTING, fp,
            fort.getSignX(), fort.getSignY(), fort.getSignZ(), System.currentTimeMillis());
        Vector3i anchor = fort.getStoredPrefabWorldAnchor();
        plot.setPrefabWorldPlacement(anchor.x, anchor.y, anchor.z, fort.resolvePrefabYaw());
        plot.setOutpostId(outpost.id());
        plot.setCrewOnly(true);
        plot.setBuilderYardOffered(true);
        town.addPlotInstance(plot);
        OutpostRecord.Work work = new OutpostRecord.Work(OutpostRecord.Work.UPGRADE, plot.getPlotId(), next.id());
        work.goldPaid = next.gold();
        work.startedBy = player.toString();
        // An upgrade goes ahead of any building still waiting in the ring (the fort comes first), but after one the
        // crew has already begun, so nothing is left half built.
        int at = 0;
        while (at < outpost.worksView().size()) {
            UUID busy = outpost.worksView().get(at).plotUuid();
            PlotInstance begun = busy == null ? null : town.findPlotById(busy);
            if (begun == null || begun.getState() != PlotInstanceState.ASSEMBLING) {
                break;
            }
            at++;
        }
        outpost.works().add(at, work);
        outpost.setPendingRadius(d.newRadius());
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        OutpostRepairService.ensureBill(world, plugin, town, outpost);
        tm.updateTown(town);
        TownSaveCoordinator.requestImmediateSave(tm);
        OutpostRepairService.tryStart(world, plugin, town, outpost);
        LOG.atInfo().log("Upgrade of %s to %s started by %s: plot %s (%s), %d gold, ring %d held until built", outpost,
            next.id(), player, plot.getPlotId(), next.constructionId(), next.gold(), d.newRadius());
        return new Outcome(true, text("upgrade.started_by").param("stage", text("stage." + next.id().toLowerCase(java.util.Locale.ROOT)))
            .param("name", OutpostRepairService.outpostName(world, outpost)).param("gold", Integer.toString(next.gold())));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Finishing

    /** Called by the repair tick when a work's plot is complete. The work is already off the outpost's list. */
    static void onWorkDone(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull TownManager tm,
        @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull OutpostRecord.Work work, @Nonnull PlotInstance plot
    ) {
        Message name = OutpostRepairService.outpostName(world, outpost);
        if (!work.isUpgrade()) {
            LOG.atInfo().log("Building %s (%s) in the ring of %s is finished", plot.getPlotId(), plot.getConstructionId(), outpost);
            tell(world, town, text("building.done").param("name", name));
            return;
        }
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        OutpostPlan.Stage stage = plan == null ? null : plan.stage(work.toStage);
        // The residents keep their beds: the new fort holds the old fort's beds in the same cells, slot for slot.
        PlotInstance old = OutpostRepairService.plotOf(town, outpost);
        if (old != null && !old.getPlotId().equals(plot.getPlotId())) {
            carryResidents(plugin, old, plot);
            AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin).unregisterByPlotId(old.getPlotId());
            AssemblyWorldRegistry.remove(world, old.getPlotId());
            PlotAssemblyService.setCompletionKeepCells(old.getPlotId(), null);
            town.removePlotInstance(old.getPlotId());
        }
        outpost.setPlotId(plot.getPlotId());
        int newRadius = outpost.pendingRadius() != null ? outpost.pendingRadius()
            : OutpostUpgrade.ringRadius(stage == null ? outpost.radius() : stage.radius(), outpost.radius(),
                outpost.centreX(), outpost.centreZ(), plot.toFootprint());
        int before = outpost.radius();
        OutpostUpgrade.Block block = OutpostUpgrade.finish(outpost, work.toStage, newRadius, townsOf(world, tm), town);
        if (outpost.radius() != before) {
            moveRing(world, plugin, outpost);
        }
        tm.updateTown(town);
        TownSaveCoordinator.requestImmediateSave(tm);
        LandmarkRecord landmark = OutpostRepairService.landmarkOf(world, outpost);
        if (landmark != null) {
            LandmarkRegistry.postEvent(CuriosityEvents.OUTPOST_UPGRADED, landmark, town.getTownId(), outpost.claimedBy(),
                Map.of("outpostId", outpost.id(), "plotId", plot.getPlotId().toString(), "stage", outpost.stage(),
                    "radius", Integer.toString(outpost.radius())));
        }
        Message stageName = text("stage." + work.toStage.toLowerCase(java.util.Locale.ROOT));
        for (PlayerRef player : world.getPlayerRefs()) {
            if (town.hasMemberOrOwner(player.getUuid())) {
                EventTitleUtil.showEventTitleToPlayer(player, text("upgrade.title").param("stage", stageName),
                    text("upgrade.subtitle").param("name", name).param("town", town.getDisplayName()),
                    EventTitleStyle.Major, null, 4.0F, 0.7F, 0.9F);
                player.sendMessage(block == null
                    ? text("upgrade.done").param("name", name).param("stage", stageName).param("radius", Integer.toString(outpost.radius()))
                    : text("upgrade.done_blocked").param("name", name).param("stage", stageName).param("town", block.town().getDisplayName()));
            }
        }
        LOG.atInfo().log("Upgrade of %s finished: stage %s, ring %d -> %d%s", outpost, outpost.stage(), before, outpost.radius(),
            block == null ? "" : " (wider ring " + newRadius + " waits: " + block.town().getDisplayName() + " is in the way)");
    }

    /** Copies every bed holder of the old fort into the same bed of the new one (the stage keeps old beds in place). */
    static void carryResidents(@Nonnull AetherhavenPlugin plugin, @Nonnull PlotInstance from, @Nonnull PlotInstance to) {
        ConstructionDefinition def = plugin.getConstructionCatalog().get(from.getConstructionId());
        carryResidents(from, to, def == null ? 0 : def.getMaxHomeResidents());
    }

    static void carryResidents(@Nonnull PlotInstance from, @Nonnull PlotInstance to, int beds) {
        int slots = Math.max(from.getHomeResidentEntityUuids().size(), beds);
        for (int i = 0; i < slots; i++) {
            UUID held = from.getHomeResidentAt(i);
            if (held != null) {
                to.setHomeResidentAt(i, held);
            }
        }
    }

    /** The posts come up from the old ring and go down on the new one; the map circle is redrawn. */
    static void moveRing(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull OutpostRecord outpost) {
        List<int[]> unloaded = OutpostBorderPosts.removeAll(world, outpost);
        OutpostClaimService.queuePostCleanup(world, outpost, unloaded);
        int posts = OutpostBorderPosts.placeAll(world, outpost);
        OutpostPending.refresh(world, plugin);
        OutpostClaimService.markLandmarksInsideTowns(world, plugin);
        TownBorderMapOverlayService.onWorldTownsChanged(world);
        LOG.atInfo().log("Boundary posts of %s moved to ring %d: %d placed, %d waiting, %d old posts in unloaded chunks queued",
            outpost, outpost.radius(), posts, outpost.hasPendingPosts() ? outpost.pendingPosts().size() : 0, unloaded.size());
    }

    /**
     * Each tick of the repair loop, before the job: works whose plot is gone are dropped, and a widening that was
     * blocked at the finish is tried again now and then.
     */
    static void tickOutpost(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownManager tm, @Nonnull TownRecord town,
        @Nonnull OutpostRecord outpost
    ) {
        if (outpost.worksView().isEmpty() && outpost.pendingRadius() == null) {
            return;
        }
        boolean changed = false;
        for (OutpostRecord.Work w : new ArrayList<>(outpost.worksView())) {
            UUID id = w.plotUuid();
            if (id == null || town.findPlotById(id) == null) {
                LOG.atWarning().log("Work %s of %s lost its plot %s; dropped", w.kind, outpost, w.plotId);
                outpost.removeWork(w);
                changed = true;
            }
        }
        Integer pending = outpost.pendingRadius();
        if (pending != null && outpost.upgradeWork() == null) {
            long now = System.currentTimeMillis();
            if (now >= NEXT_WIDEN.getOrDefault(outpost.id(), 0L)) {
                NEXT_WIDEN.put(outpost.id(), now + RETRY_WIDEN_MS);
                int before = outpost.radius();
                if (OutpostUpgrade.widen(outpost, pending, townsOf(world, tm), town) == null && outpost.radius() != before) {
                    moveRing(world, plugin, outpost);
                    tell(world, town, text("upgrade.widened").param("name", OutpostRepairService.outpostName(world, outpost))
                        .param("radius", Integer.toString(outpost.radius())));
                    changed = true;
                }
            }
        }
        if (changed) {
            tm.updateTown(town);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Giving up

    /**
     * Called by the repair's own give-up path. Every unfinished work's deposits not yet built in go back, an upgrade's
     * gold goes back whole if nothing of it was built, and the work plots and the ring's buildings leave the town's
     * books (their blocks stay standing, like the ruin's).
     *
     * @return the items to refund, by item id
     */
    @Nonnull
    static Map<String, Integer> onAbandon(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        Map<String, Integer> items = new LinkedHashMap<>();
        for (OutpostRecord.Work w : new ArrayList<>(outpost.worksView())) {
            UUID id = w.plotUuid();
            PlotInstance plot = id == null ? null : town.findPlotById(id);
            OutpostRecord.Repair r = w.progress();
            if (plot != null && plot.getState() != PlotInstanceState.COMPLETE) {
                List<MaterialRequirement> deposited = PlotMaterialDepositService.refundAll(plot);
                List<MaterialRequirement> back = OutpostRepair.refundByShare(deposited, r.spent, r.workTotal, null);
                for (MaterialRequirement m : back) {
                    items.merge(m.getItemId(), m.getCount(), Integer::sum);
                }
                if (w.isUpgrade() && w.goldPaid != null && w.goldPaid > 0 && r.spent == 0) {
                    items.merge(AetherhavenConstants.ITEM_GOLD_COIN, w.goldPaid, Integer::sum);
                }
            }
            if (r.owedItems != null) {
                r.owedItems.forEach((k, v) -> items.merge(k, v, Integer::sum));
                r.owedItems = null;
            }
            outpost.removeWork(w);
        }
        for (PlotInstance p : new ArrayList<>(town.getPlotInstances())) {
            if (!p.isRingBuilding() || !outpost.id().equalsIgnoreCase(p.getOutpostId())) {
                continue;
            }
            PlotAssemblyService.setCompletionKeepCells(p.getPlotId(), null);
            AssemblyWorldRegistry.remove(world, p.getPlotId());
            if (p.getState() == PlotInstanceState.COMPLETE) {
                AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin).unregisterByPlotId(p.getPlotId());
            } else {
                for (MaterialRequirement m : PlotMaterialDepositService.refundAll(p)) {
                    items.merge(m.getItemId(), m.getCount(), Integer::sum);
                }
            }
            town.removePlotInstance(p.getPlotId());
        }
        // Upgrade plots no work points at any more (a damaged save) are dropped too; the fort itself is the repair's.
        for (PlotInstance p : new ArrayList<>(town.getPlotInstances())) {
            if (p.isOutpostFort() && outpost.id().equalsIgnoreCase(p.getOutpostId()) && !p.getPlotId().equals(outpost.plotId())) {
                AssemblyWorldRegistry.remove(world, p.getPlotId());
                town.removePlotInstance(p.getPlotId());
            }
        }
        outpost.setPendingRadius(null);
        NEXT_WIDEN.remove(outpost.id());
        return items;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Buildings in the ring (design 13.2)

    /**
     * Whether a building may be placed with this footprint (design 9.4 and 13.2): wholly inside one region; in a ring
     * only when the outpost's stage allows the building's plot kind (a house at a Hold), never over the outpost's own
     * fort as its last stage will stand, and never before the repair. Null when the region rule has nothing to say
     * (wholly in the town's own land).
     */
    @Nullable
    public static String placementError(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull ConstructionDefinition def,
        int signX, int signZ, @Nonnull PlotFootprintRecord fp
    ) {
        if (town.peekOutposts() == null) {
            return def.getBuildingTags().contains(OutpostUpgrade.OUTPOST_HOUSE_TAG)
                ? "An outpost house can only be built inside one of your outposts' rings." : null;
        }
        String signRegion = OutpostTerritory.regionOf(town, signX, signZ);
        String region = OutpostTerritory.singleRegionOf(town, fp.getMinX(), fp.getMinZ(), fp.getMaxX(), fp.getMaxZ());
        if (region == null || !region.equals(signRegion)) {
            return "A building must stand wholly in your town or wholly inside one outpost's ring.";
        }
        boolean outpostHouse = def.getBuildingTags().contains(OutpostUpgrade.OUTPOST_HOUSE_TAG);
        if (OutpostTerritory.REGION_TOWN.equals(region)) {
            return outpostHouse ? "An outpost house can only be built inside one of your outposts' rings." : null;
        }
        OutpostRecord outpost = null;
        for (OutpostRecord o : town.peekOutposts()) {
            if (o.id().equals(region)) {
                outpost = o;
            }
        }
        if (outpost == null) {
            return "That land is not your town's.";
        }
        if (!outpost.isRepaired()) {
            return "Repair the outpost first.";
        }
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        String kind = outpostHouse ? "house" : null;
        if (kind == null || !OutpostUpgrade.allowsPlotKind(plan, outpost, kind)) {
            return outpostHouse ? "Upgrade the outpost to a Hold to build houses inside its ring."
                : "Only an outpost house can be built inside an outpost's ring.";
        }
        // The fort grows: nothing may stand where its last stage will stand.
        PlotInstance fort = OutpostRepairService.plotOf(town, outpost);
        if (fort != null && plan != null) {
            for (OutpostPlan.Stage s : plan.stages()) {
                PlotFootprintRecord grown = s.constructionId() == null ? null : stageFootprint(plugin, fort, s);
                if (grown != null && overlaps(grown, fp)) {
                    return "This would stand where the outpost's walls will grow. Build further out in the ring.";
                }
            }
            if (overlaps(fort.toFootprint(), fp)) {
                return "This would stand on the outpost's own walls.";
            }
        }
        return null;
    }

    private static boolean overlaps(@Nonnull PlotFootprintRecord a, @Nonnull PlotFootprintRecord b) {
        return a.getMinX() <= b.getMaxX() && b.getMinX() <= a.getMaxX() && a.getMinZ() <= b.getMaxZ() && b.getMinZ() <= a.getMaxZ();
    }

    /**
     * A plot just placed: inside an outpost's ring it becomes that outpost's building, built only by its crew (design
     * 13.2). Call right after the plot is added to the town. Returns true when it was adopted.
     */
    public static boolean adoptPlacedPlot(@Nonnull TownRecord town, @Nonnull PlotInstance plot) {
        if (town.peekOutposts() == null) {
            return false;
        }
        PlotFootprintRecord fp = plot.toFootprint();
        String region = OutpostTerritory.singleRegionOf(town, fp.getMinX(), fp.getMinZ(), fp.getMaxX(), fp.getMaxZ());
        if (region == null || OutpostTerritory.REGION_TOWN.equals(region)) {
            return false;
        }
        plot.setOutpostId(region);
        plot.setCrewOnly(true);
        plot.setRingBuilding(true);
        plot.setBuilderYardOffered(true);
        LOG.atInfo().log("Plot %s (%s) placed in the ring of outpost %s: built by its crew", plot.getPlotId(),
            plot.getConstructionId(), region);
        return true;
    }

    /**
     * The Build click on the sign of a building in a ring: the town pays the building's gold as at a town sign, the
     * sign comes down, and the work goes to the outpost's crew (after any upgrade under way). Deposits stay on the plot
     * as the work's bill. Returns the message for the player.
     */
    @Nonnull
    public static Outcome handOver(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull UUID player, @Nonnull TownRecord town, @Nonnull PlotInstance plot, @Nonnull ConstructionDefinition def,
        @Nonnull Vector3i sign, long gold, boolean creative
    ) {
        OutpostRecord outpost = null;
        List<OutpostRecord> outposts = town.peekOutposts();
        if (outposts != null) {
            for (OutpostRecord o : outposts) {
                if (o.id().equalsIgnoreCase(plot.getOutpostId())) {
                    outpost = o;
                }
            }
        }
        if (outpost == null || !plot.isRingBuilding()) {
            return new Outcome(false, text("building.refuse.no_outpost"));
        }
        if (plot.getState() != PlotInstanceState.BLUEPRINTING) {
            // Already built, or already being built: nothing to hand over.
            return new Outcome(false, text("building.already_queued").param("name", OutpostRepairService.outpostName(world, outpost)));
        }
        for (OutpostRecord.Work w : outpost.worksView()) {
            if (plot.getPlotId().toString().equalsIgnoreCase(w.plotId)) {
                return new Outcome(false, text("building.already_queued").param("name", OutpostRepairService.outpostName(world, outpost)));
            }
        }
        if (gold > 0 && !creative) {
            CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
            boolean treasury = town.playerCanSpendTreasuryGold(player);
            if (bag == null || GoldCoinPayment.trySpendReturningBreakdown(town, bag, gold, treasury) == null) {
                return new Outcome(false, text("building.refuse.gold").param("gold", Long.toString(gold)));
            }
        }
        if (ChunkSectionBlockUtil.isChunkInMemory(world, sign.x, sign.z)) {
            ChunkSectionBlockUtil.breakBlock(world, sign.x, sign.y, sign.z, 10);
        }
        if (!plot.hasStoredPrefabWorldAnchor()) {
            Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
            plot.setPrefabWorldPlacement(anchor.x, anchor.y, anchor.z, plot.resolvePrefabYaw());
        }
        OutpostRecord.Work work = new OutpostRecord.Work(OutpostRecord.Work.BUILDING, plot.getPlotId(), null);
        work.goldPaid = (int) Math.min(Integer.MAX_VALUE, gold);
        work.startedBy = player.toString();
        outpost.works().add(work);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        tm.updateTown(town);
        TownSaveCoordinator.requestImmediateSave(tm);
        OutpostRepairService.tryStart(world, plugin, town, outpost);
        LOG.atInfo().log("Building %s (%s) in the ring of %s handed to its crew by %s (%d gold); works now %d", plot.getPlotId(),
            plot.getConstructionId(), outpost, player, gold, outpost.worksView().size());
        return new Outcome(true, text("building.handed_over").param("name", OutpostRepairService.outpostName(world, outpost)));
    }

    private static void tell(@Nonnull World world, @Nonnull TownRecord town, @Nonnull Message message) {
        for (PlayerRef player : world.getPlayerRefs()) {
            if (town.hasMemberOrOwner(player.getUuid())) {
                player.sendMessage(message);
            }
        }
    }
}
