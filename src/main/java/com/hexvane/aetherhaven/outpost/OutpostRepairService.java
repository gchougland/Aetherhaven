package com.hexvane.aetherhaven.outpost;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.shopspot.ShopSpotItemDelivery;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.construction.assembly.AssemblyObstructionUtil;
import com.hexvane.aetherhaven.construction.assembly.AssemblyWorldRegistry;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyFrontierRuntime;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyJob;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyService;
import com.hexvane.aetherhaven.construction.assembly.SiteBodies;
import com.hexvane.aetherhaven.construction.assembly.SiteRefuge;
import com.hexvane.aetherhaven.economy.TownEconomyPresence;
import com.hexvane.aetherhaven.equipment.ProfessionKitService;
import com.hexvane.aetherhaven.floatinggift.FloatingGiftChestUtil;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.placement.PlotFootprintUtil;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.posting.NpcPosting;
import com.hexvane.aetherhaven.posting.PostingDuty;
import com.hexvane.aetherhaven.posting.PostingEngine;
import com.hexvane.aetherhaven.posting.PostingPlace;
import com.hexvane.aetherhaven.posting.PostingReconciler;
import com.hexvane.aetherhaven.posting.Postings;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.HiredGuardRecord;
import com.hexvane.aetherhaven.town.PlotFootprintChunkUtil;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownSaveCoordinator;
import com.hexvane.aetherhaven.tourist.TouristRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentKinds;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolCheckoutRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolPersistence;
import com.hexvane.aetherhaven.townsfolk.TownsfolkProgress;
import com.hexvane.aetherhaven.townsfolk.TownsfolkSkill;
import com.hexvane.aetherhaven.townsfolk.data.TownsfolkCharacterDefinition;
import com.hexvane.aetherhaven.ui.NpcPortraitProvider;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.EventTitleStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.EventTitleUtil;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Repairing a claimed outpost (design 10). The repair is a town plot ({@link PlotInstance#getOutpostId()},
 * {@link PlotInstance#isCrewOnly()}) anchored on the landmark, with no sign: the raised standard plays the sign's
 * part. The player deposits materials and assigns a crew of townsfolk; only that crew advances the plot. Progress is
 * a number that accrues in work hours while a member of the town is online ({@link OutpostRepair#accrue}); blocks
 * change in the world only while the footprint is loaded and a player is near, a catch up pass first, then block by
 * block. Every method runs on the world thread.
 *
 * <p><b>For later stages.</b> {@link OutpostRecord#isRepaired()} answers "is it repaired"; the event
 * {@link CuriosityEvents#OUTPOST_REPAIRED} is posted once with {@code outpostId} and {@code plotId};
 * {@link #plotOf} gives the plot (its beds and POIs are registered by the usual completion path).
 */
public final class OutpostRepairService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** A plain chest set beside the outpost for salvage and refunds. */
    public static final String SALVAGE_CRATE_BLOCK = "Furniture_Crude_Chest_Small";
    /** Landmark addon data: items still owed to a town that gave the outpost up while its chunks were away. */
    private static final String OWED = "owed";
    /** Free (already matching) cells passed over in one ordinary step, and in a catch up pass. */
    private static final int FREE_STEPS = 400;
    private static final int FREE_STEPS_CATCH_UP = 20_000;
    private static final long SAVE_EVERY_MS = 15_000L;
    private static final long RESCAN_CLEARS_MS = 20_000L;
    private static final long RECOUNT_MS = 5_000L;

    private OutpostRepairService() {}

    /**
     * A turn as the block can actually hold it. Ruin prefabs carry turns a block does not allow (a stone cube turned a
     * quarter, a wall turned half way round); the game folds those into an allowed one, so comparing the raw numbers
     * would leave such a cell to be rebuilt forever.
     */
    static int turnOf(@Nullable BlockType type, int rotation) {
        var variant = type == null ? null : type.getVariantRotation();
        if (variant == null || rotation < 0
            || rotation >= com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple.VALUES.length) {
            return rotation;
        }
        return variant.verify(com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple.get(rotation)).index();
    }

    private static boolean countsAsAir(PlotInstance plot, @Nullable BlockType type) {
        return AssemblyObstructionUtil.isSoftClearingSkippedBlock(type)
            && !TempleFinishes.clearOvergrowth(plot.getConstructionId(), idOf(type));
    }

    /** What is kept in memory for one outpost while its world is loaded. Rebuilt from the world after a restart. */
    static final class Runtime {
        ArrayDeque<int[]> clears;
        long clearsScannedAt;
        boolean wasVisible;
        long recountedAt;
        int blockedPasses;
        long lastSimMs;
        long lastSavedMs;
        /** The last cell the crew changed, for where they stand and face. */
        int[] lastCell;
        int roundRobin;
        final Map<String, Vector3d> stands = new ConcurrentHashMap<>();
        final Map<String, Long> nextStrike = new ConcurrentHashMap<>();
        /** Every block id the untouched ruin holds; null when it cannot be read. */
        Set<String> ruinTypes;
        boolean ruinRead;
        final Map<String, Integer> salvage = new LinkedHashMap<>();
        String lastCatchUp = "";
    }

    private static final ConcurrentHashMap<String, Runtime> RUNTIME = new ConcurrentHashMap<>();

    /** The memory of one job (the repair, an upgrade, a building in the ring) of one outpost. */
    @Nonnull
    static Runtime runtime(@Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot) {
        return RUNTIME.computeIfAbsent(outpost.id() + "/" + plot.getPlotId(), k -> new Runtime());
    }

    static void forget(@Nonnull OutpostRecord outpost) {
        RUNTIME.keySet().removeIf(k -> k.startsWith(outpost.id() + "/"));
        OutpostFloatingList.remove(outpost.id());
    }

    // ------------------------------------------------------------------------------------------------------------
    // The job: what the crew is building now

    /**
     * What the outpost's crew works on now: the repair until it is finished, then the first of the outpost's
     * {@link OutpostRecord#works() works} (an upgrade or a building in the ring) whose plot still exists.
     *
     * @param plot the crew only plot being built
     * @param progress its bill and progress: the outpost's repair record, or the work's own
     * @param work null for the repair
     */
    public record Job(@Nonnull PlotInstance plot, @Nonnull OutpostRecord.Repair progress, @Nullable OutpostRecord.Work work) {
        public boolean isRepair() {
            return work == null;
        }

        public boolean isUpgrade() {
            return work != null && work.isUpgrade();
        }
    }

    /** The crew's job now, or null when there is nothing to build. */
    @Nullable
    public static Job jobOf(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        if (!outpost.isRepaired()) {
            PlotInstance plot = plotOf(town, outpost);
            return plot == null ? null : new Job(plot, outpost.repair(), null);
        }
        for (OutpostRecord.Work w : outpost.worksView()) {
            UUID id = w.plotUuid();
            PlotInstance plot = id == null ? null : town.findPlotById(id);
            if (plot != null) {
                return new Job(plot, w.progress(), w);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------------------
    // The plan, the plot and the frame

    @Nullable
    public static LandmarkRecord landmarkOf(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        UUID id = outpost.landmarkId();
        return id == null || !LandmarksFeature.enabled() ? null : LandmarkRegistry.get(world, id);
    }

    @Nullable
    public static OutpostPlan planOf(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        LandmarkRecord landmark = landmarkOf(world, outpost);
        LandmarkType type = landmark == null ? null : Landmarks.typeOf(landmark);
        return type == null ? null : type.outpost();
    }

    @Nullable
    public static ConstructionDefinition definitionOf(@Nonnull AetherhavenPlugin plugin, @Nullable OutpostPlan plan) {
        return plan == null || plan.constructionId() == null ? null : plugin.getConstructionCatalog().get(plan.constructionId());
    }

    /** The repair plot of an outpost, or null when it has none (a damaged row, or a plan with no construction). */
    @Nullable
    public static PlotInstance plotOf(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        UUID id = outpost.plotId();
        return id == null ? null : town.findPlotById(id);
    }

    /**
     * The prefab yaw that turns a prefab cell the way {@link LandmarkRotation#rotate} turns it for this many quarter
     * turns. Worked out from the engine's own rotation, so the repaired prefab lands cell for cell on the ruin.
     */
    @Nonnull
    public static Rotation yawFor(int quarterTurns) {
        int[] want = LandmarkRotation.rotate(1, 0, 2, quarterTurns);
        for (Rotation yaw : Rotation.values()) {
            Vector3i probe = new Vector3i(1, 0, 2);
            PrefabRotation.fromRotation(yaw).rotate(probe);
            if (probe.x == want[0] && probe.z == want[2]) {
                return yaw;
            }
        }
        return Rotation.None;
    }

    /**
     * Makes the outpost's repair plot if it has none: at a claim, and on load for outposts claimed before repairs
     * existed. Does nothing for a plan that names no construction.
     */
    @Nullable
    public static PlotInstance ensurePlot(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        PlotInstance existing = plotOf(town, outpost);
        if (existing != null) {
            refreshFootprint(world, plugin, town, outpost, existing);
            return existing;
        }
        LandmarkRecord landmark = landmarkOf(world, outpost);
        OutpostPlan plan = planOf(world, outpost);
        int[] at = outpost.standardPos();
        if (landmark == null || plan == null || plan.constructionId() == null || at == null) {
            return null;
        }
        // An outpost made by an older build may be past the ruin stage already; this plot is only for the repair.
        LandmarkBox b = landmark.bounds();
        PlotInstance plot = new PlotInstance(
            UUID.randomUUID(), plan.constructionId(), PlotInstanceState.BLUEPRINTING,
            new PlotFootprintRecord(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()),
            at[0], at[1], at[2], System.currentTimeMillis());
        plot.setPrefabWorldPlacement(landmark.originX(), landmark.originY(), landmark.originZ(), yawFor(landmark.rotation()));
        plot.setOutpostId(outpost.id());
        plot.setCrewOnly(true);
        plot.setBuilderYardOffered(true);
        town.addPlotInstance(plot);
        outpost.setPlotId(plot.getPlotId());
        outpost.repair();
        refreshFootprint(world, plugin, town, outpost, plot);
        AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
        LOG.atInfo().log("Repair plot %s (%s) made for %s of %s at %d,%d,%d yaw %s", plot.getPlotId(),
            plan.constructionId(), outpost, town.getDisplayName(), landmark.originX(), landmark.originY(),
            landmark.originZ(), plot.resolvePrefabYaw());
        return plot;
    }

    /** While nothing is built, the plot's box follows the repaired prefab once its definition and file exist. */
    private static void refreshFootprint(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town,
        @Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot
    ) {
        if (plot.getState() != PlotInstanceState.BLUEPRINTING || !plot.hasStoredPrefabWorldAnchor()) {
            return;
        }
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        IPrefabBuffer buffer = def == null ? null : PrefabResolveUtil.resolvePrefabBuffer(def.getPrefabPath());
        if (buffer == null) {
            return;
        }
        PlotFootprintRecord fp =
            PlotFootprintUtil.computeFootprint(plot.getStoredPrefabWorldAnchor(), plot.resolvePrefabYaw(), buffer, def);
        PlotFootprintRecord now = plot.toFootprint();
        if (fp.getMinX() != now.getMinX() || fp.getMaxX() != now.getMaxX() || fp.getMinY() != now.getMinY()
            || fp.getMaxY() != now.getMaxY() || fp.getMinZ() != now.getMinZ() || fp.getMaxZ() != now.getMaxZ()) {
            plot.applySignAndFootprint(plot.getSignX(), plot.getSignY(), plot.getSignZ(), fp);
            AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
        }
    }

    /** Every outpost of every town in this world gets its plot. Called once the world's towns and landmarks are in. */
    public static void ensurePlots(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm == null || !LandmarksFeature.enabled()) {
            return;
        }
        for (TownRecord town : tm.allTowns()) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null || !world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (OutpostRecord outpost : outposts) {
                if (!outpost.isRepaired()) {
                    ensurePlot(world, plugin, town, outpost);
                }
            }
        }
    }

    /** How many cells above the standard's foot the raised standard fills: kept free with it. */
    static final int STANDARD_HEIGHT = 4;

    /**
     * Cells the repair keeps: the supporting floor, the standard's own cell (the socket cell the landmark
     * really saved, which can lie a few blocks from where its type puts it) with the four cells above it, and the
     * type's nominal socket cells only if the actual footing is unknown. The finishing pass skips them too.
     */
    @Nonnull
    static List<int[]> protectedCellList(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        List<int[]> out = new ArrayList<>();
        int[] at = outpost.standardPos();
        if (at != null) {
            for (int up = -1; up <= STANDARD_HEIGHT; up++) {
                out.add(new int[] {at[0], at[1] + up, at[2]});
            }
        }
        LandmarkRecord landmark = landmarkOf(world, outpost);
        if (landmark != null) {
            com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.Placed saved =
                com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.of(landmark);
            if (saved != null) {
                for (int up = -1; up <= STANDARD_HEIGHT; up++) {
                    out.add(new int[] {saved.x(), saved.y() + up, saved.z()});
                }
            }
            if (at == null && saved == null) {
                for (int[] cell : OutpostClaimService.socketCells(landmark)) {
                    out.add(new int[] {cell[0], cell[1], cell[2]});
                }
            }
        }
        return out;
    }

    /** The keep cells of a repair plot, found from the plot alone; null when it belongs to no outpost here. */
    @Nullable
    static java.util.Collection<int[]> keepCellsOf(@Nonnull World world, @Nonnull PlotInstance plot) {
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        String id = plot.getOutpostId();
        if (tm == null || id == null) {
            return null;
        }
        for (TownRecord town : tm.allTowns()) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                if (o.id().equalsIgnoreCase(id)) {
                    return protectedCellList(world, o);
                }
            }
        }
        return null;
    }

    @Nonnull
    static Set<Long> protectedCells(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        Set<Long> out = new HashSet<>();
        for (int[] cell : protectedCellList(world, outpost)) {
            out.add(pack(cell[0], cell[1], cell[2]));
        }
        return out;
    }

    static long pack(int x, int y, int z) {
        return ((long) (x + (1 << 25)) << 38) | ((long) (z + (1 << 25)) << 12) | (y & 0xFFFL);
    }

    // ------------------------------------------------------------------------------------------------------------
    // The diff and the bill

    /** What a scan of the ruin against the repaired prefab found. */
    public record Scan(int clears, int places, int unread, @Nonnull Map<String, Integer> blocksToPlace) {
        public int work() {
            return clears + places;
        }

        /** False when some cells could not be read (a chunk can be in memory a moment before its sections are). */
        public boolean whole() {
            return unread == 0;
        }
    }

    @Nullable
    private static String idOf(@Nullable BlockType type) {
        return type == null || type == BlockType.EMPTY ? null : type.getId();
    }

    /**
     * Compares the world as it stands with the repaired prefab, cell by cell (design 10.1 and 10.4). A ruin dug
     * into a hill has some of its own cells missing or filled by terrain, so nothing is assumed about the ruin:
     * each cell is read. Null when the footprint is not loaded or the prefab is missing.
     */
    @Nullable
    public static Scan scan(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot
    ) {
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        IPrefabBuffer buffer = def == null ? null : PrefabResolveUtil.resolvePrefabBuffer(def.getPrefabPath());
        if (buffer == null || !plot.hasStoredPrefabWorldAnchor() || !PlotFootprintChunkUtil.isPlotFullyLoaded(world, plot)) {
            return null;
        }
        Vector3i anchor = plot.getStoredPrefabWorldAnchor();
        List<PendingBlock> cells = ConstructionPasteOps.buildSequence(buffer, plot.resolvePrefabYaw()).pendingBlocks();
        Set<Long> keep = protectedCells(world, outpost);
        var blockTypes = BlockType.getAssetMap();
        int clears = 0;
        int places = 0;
        int unread = 0;
        Map<String, Integer> toPlace = new LinkedHashMap<>();
        for (PendingBlock pb : cells) {
            int x = anchor.x + pb.x();
            int y = anchor.y + pb.y();
            int z = anchor.z + pb.z();
            if (pb.filler() != 0) {
                continue;
            }
            if (ChunkSectionBlockUtil.sectionRefAt(world, x, y, z) == null) {
                unread++;
                continue;
            }
            BlockType here = ChunkSectionBlockUtil.blockType(world, x, y, z);
            boolean soft = countsAsAir(plot, here);
            BlockType target = pb.blockId() == 0 ? null : blockTypes.getAsset(pb.blockId());
            String targetId = target == null || target.getMaterial() == com.hypixel.hytale.protocol.BlockMaterial.Empty
                ? null : idOf(target);
            if (targetId == null && pb.blockId() != 0) {
                continue;
            }
            if (targetId == null && !ConstructionPasteOps.isPureAirPrefabCell(pb)) {
                continue;
            }
            OutpostRepair.CellAction action =
                OutpostRepair.diff(idOf(here), turnOf(here, ChunkSectionBlockUtil.rotationIndex(world, x, y, z)),
                    soft, targetId, turnOf(target, pb.blockRotation()), keep.contains(pack(x, y, z)));
            if (action == OutpostRepair.CellAction.CLEAR) {
                clears++;
            } else if (action == OutpostRepair.CellAction.PLACE) {
                // Soil is never billed: grass and dirt change into each other by themselves, so a ruin always
                // differs from its prefab by a few of them. The crew sets them for nothing.
                if (!targetId.startsWith("Soil_")) {
                    toPlace.merge(targetId, 1, Integer::sum);
                }
                if (!ConstructionPasteOps.isInteractiveBlockEntityOrigin(pb, blockTypes)) {
                    places++;
                }
            }
        }
        return new Scan(clears, places, unread, toPlace);
    }

    /**
     * True when a saved bill no longer matches the plan's own list (another material, or more of one) while the repair
     * is still waiting with nothing deposited and nothing built, so working it out again costs the player nothing.
     */
    static boolean staleUnstartedBill(
        @Nonnull OutpostRecord.Repair r, @Nonnull PlotInstance plot, @Nonnull OutpostPlan plan
    ) {
        return staleUnstartedBill(r, plot, plan.materials(), plan.keystone());
    }

    static boolean staleUnstartedBill(
        @Nonnull OutpostRecord.Repair r, @Nonnull PlotInstance plot, @Nonnull List<OutpostPlan.Material> materials,
        @Nullable String keystone
    ) {
        if (materials.isEmpty() || !OutpostRecord.Repair.WAITING.equals(r.phase()) || r.spent > 0 || r.earned > 0) {
            return false;
        }
        for (MaterialRequirement d : plot.getDepositedMaterials()) {
            // The keystone is not part of the bill; anything else handed in keeps the bill it was handed in against.
            if (d.getCount() > 0 && (keystone == null || !keystone.equals(d.getItemId()))) {
                return false;
            }
        }
        java.util.HashMap<String, Integer> wanted = new java.util.HashMap<>();
        for (OutpostPlan.Material m : materials) {
            wanted.merge(m.item().trim(), m.count(), Integer::sum);
        }
        for (MaterialRequirement line : r.bill) {
            String key = line.getResourceTypeId() != null && !line.getResourceTypeId().isBlank()
                ? RESOURCE + line.getResourceTypeId().trim()
                : String.valueOf(line.getItemId()).trim();
            Integer most = wanted.get(key);
            if (most == null || line.getCount() > most) {
                return true;
            }
        }
        return false;
    }

    /**
     * Works the bill out once, from the difference between the ruin as it stands and the repaired prefab, unless
     * the plan's own {@code materials} override it. Needs the footprint loaded. True when the outpost has a bill.
     */
    public static boolean ensureBill(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        Job job = jobOf(town, outpost);
        return job != null && ensureBill(world, plugin, town, outpost, job);
    }

    /**
     * The materials a job's bill is taken from instead of counting blocks: the plan's own list for the repair, the
     * stage's list for an upgrade, the building's own materials for a building in the ring (as at a town sign).
     */
    @Nonnull
    static List<OutpostPlan.Material> fixedBill(
        @Nonnull AetherhavenPlugin plugin, @Nullable OutpostPlan plan, @Nonnull Job job
    ) {
        if (job.isRepair()) {
            return plan == null ? List.of() : plan.materials();
        }
        if (job.isUpgrade()) {
            OutpostPlan.Stage stage = plan == null ? null : plan.stage(job.work().toStage);
            return stage == null ? List.of() : stage.materials();
        }
        ConstructionDefinition def = plugin.getConstructionCatalog().get(job.plot().getConstructionId());
        List<OutpostPlan.Material> out = new ArrayList<>();
        if (def != null) {
            for (MaterialRequirement m : def.getMaterials()) {
                String item = m.getResourceTypeId() != null && !m.getResourceTypeId().isBlank()
                    ? RESOURCE + m.getResourceTypeId().trim() : m.getItemId();
                if (item != null && m.getCount() > 0) {
                    out.add(new OutpostPlan.Material(item, m.getCount()));
                }
            }
        }
        return out;
    }

    static boolean ensureBill(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost,
        @Nonnull Job job
    ) {
        OutpostRecord.Repair r = job.progress();
        PlotInstance plot = job.plot();
        OutpostPlan plan = planOf(world, outpost);
        List<OutpostPlan.Material> fixed = fixedBill(plugin, plan, job);
        String keystone = job.isRepair() && plan != null ? plan.keystone() : null;
        int annexMaximum = job.isRepair() ? TempleAttachments.fullRockCost(outpost.templePieces) : 0;
        List<OutpostPlan.Material> ceiling = fixed;
        if (annexMaximum > 0) {
            ceiling = new ArrayList<>(fixed);
            ceiling.add(new OutpostPlan.Material("resource:Rock", annexMaximum));
        }
        if (r.bill != null && staleUnstartedBill(r, plot, ceiling, keystone)) {
            // The outpost's bill changed since this one was worked out, and nothing was handed in or built yet.
            r.bill = null;
            r.billFromPlan = null;
        }
        if (r.bill != null) {
            return true;
        }
        if (plan == null && job.isRepair()) {
            return false;
        }
        Scan scan = scan(world, plugin, outpost, plot);
        if (scan == null || !scan.whole()) {
            return false;
        }
        ArrayList<MaterialRequirement> bill = new ArrayList<>();
        int annexStone = annexMaximum == 0 ? 0 : TempleAttachments.remainingRockCost(world, outpost);
        if (annexStone < 0) return false;
        if (!fixed.isEmpty()) {
            // The plan's bill is for a whole, untouched ruin. A ruin that is already part repaired (the standard was
            // lowered and raised again) is charged only the share still to do, as a counted bill is. An upgrade or a
            // building in the ring is charged its whole list.
            int whole = job.isRepair() ? wholeWork(world, plugin, outpost, plot) : 0;
            for (OutpostPlan.Material m : fixed) {
                int count = OutpostRepair.shareOfBill(m.count(), scan.work(), whole);
                if ("resource:Rock".equals(m.item())) count += annexStone;
                if (count <= 0) {
                    continue;
                }
                // "resource:<ResourceTypeId>" asks for any item of that kind (any wood); anything else is an item id.
                bill.add(m.item().startsWith(RESOURCE)
                    ? MaterialRequirement.ofResourceType(m.item().substring(RESOURCE.length()).trim(), count)
                    : MaterialRequirement.ofItem(m.item(), count));
            }
        } else {
            for (MaterialRequirement line : plugin.getPrefabMaterialsService().generateFromBlockCounts(scan.blocksToPlace())) {
                // Only things a player can hold: a line whose item does not exist cannot be brought.
                String item = line.getItemId();
                if (line.getResourceTypeId() != null && !line.getResourceTypeId().isBlank()) {
                    bill.add(line);
                } else if (item != null && Item.getAssetMap().getAsset(item) != null) {
                    bill.add(line);
                }
            }
        }
        r.bill = bill;
        r.billFromPlan = fixed.isEmpty() ? null : Boolean.TRUE;
        r.workTotal = scan.work();
        AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
        LOG.atInfo().log("%s bill for %s (plot %s): %d lines, %d to clear, %d to place (%s)", jobName(job), outpost,
            plot.getPlotId(), bill.size(), scan.clears(), scan.places(), fixed.isEmpty() ? "counted from the world" : "fixed list");
        return true;
    }

    /**
     * The work the repair would be on the ruin exactly as the game generates it: the repaired prefab against the
     * ruin's own prefab, cell for cell. 0 when either cannot be read (the plan's bill is then charged whole).
     */
    static int wholeWork(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot
    ) {
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        IPrefabBuffer repaired = def == null ? null : PrefabResolveUtil.resolvePrefabBuffer(def.getPrefabPath());
        LandmarkRecord landmark = landmarkOf(world, outpost);
        LandmarkType type = landmark == null ? null : Landmarks.typeOf(landmark);
        IPrefabBuffer ruin = type == null || type.prefabs().isEmpty() ? null : PrefabResolveUtil.resolvePrefabBuffer(type.prefabs().get(0));
        if (repaired == null || ruin == null) {
            return 0;
        }
        var blockTypes = BlockType.getAssetMap();
        Map<Long, PendingBlock> ruinCells = new java.util.HashMap<>();
        for (PendingBlock pb : ConstructionPasteOps.buildSequence(ruin, plot.resolvePrefabYaw()).pendingBlocks()) {
            BlockType t = pb.blockId() == 0 || pb.filler() != 0 ? null : blockTypes.getAsset(pb.blockId());
            if (t != null) {
                ruinCells.put(pack(pb.x(), pb.y() + 1024, pb.z()), pb);
            }
        }
        int work = 0;
        for (PendingBlock pb : ConstructionPasteOps.buildSequence(repaired, plot.resolvePrefabYaw()).pendingBlocks()) {
            if (pb.filler() != 0) {
                continue;
            }
            BlockType target = pb.blockId() == 0 ? null : blockTypes.getAsset(pb.blockId());
            String targetId = target == null || target.getMaterial() == com.hypixel.hytale.protocol.BlockMaterial.Empty ? null : idOf(target);
            if (targetId == null && !ConstructionPasteOps.isPureAirPrefabCell(pb)) {
                continue;
            }
            PendingBlock original = ruinCells.get(pack(pb.x(), pb.y() + 1024, pb.z()));
            BlockType was = original == null ? null : blockTypes.getAsset(original.blockId());
            if (OutpostRepair.diff(idOf(was), original == null ? 0 : turnOf(was, original.blockRotation()),
                countsAsAir(plot, was), targetId, turnOf(target, pb.blockRotation()), false)
                != OutpostRepair.CellAction.LEAVE
                && (targetId == null || !ConstructionPasteOps.isInteractiveBlockEntityOrigin(pb, blockTypes))) {
                work++;
            }
        }
        return work;
    }

    /** The keystone the plan names, or null. */
    @Nullable
    public static String keystoneOf(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        OutpostPlan plan = planOf(world, outpost);
        return plan == null || plan.keystone() == null || plan.keystone().isBlank() ? null : plan.keystone();
    }

    /**
     * Everything the crew's job needs brought: for the repair the keystone first when the plan names one, then the
     * bill; for an upgrade or a building, its bill. Empty when there is no job.
     */
    @Nonnull
    public static List<MaterialRequirement> requirements(@Nonnull World world, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        Job job = jobOf(town, outpost);
        return job == null ? List.of() : requirements(world, outpost, job);
    }

    @Nonnull
    static List<MaterialRequirement> requirements(@Nonnull World world, @Nonnull OutpostRecord outpost, @Nonnull Job job) {
        List<MaterialRequirement> out = new ArrayList<>();
        String keystone = job.isRepair() ? keystoneOf(world, outpost) : null;
        if (keystone != null) {
            out.add(MaterialRequirement.ofItem(keystone, 1));
        }
        OutpostRecord.Repair r = job.progress();
        if (r.bill != null) {
            out.addAll(r.bill);
        }
        return out;
    }

    /** "Repair", "Upgrade" or "Building", for logs. */
    @Nonnull
    static String jobName(@Nonnull Job job) {
        return job.isRepair() ? "Repair" : job.isUpgrade() ? "Upgrade" : "Building";
    }

    // ------------------------------------------------------------------------------------------------------------
    // Deposits and starting

    /** Why a repair has not started. */
    public enum Blocker {
        /** The repaired building's plans are not on this server. */
        NO_PLANS,
        /** The bill is not worked out yet: the ruin is not fully loaded. */
        NOT_LOADED,
        KEYSTONE,
        MATERIALS,
        CREW
    }

    @Nullable
    public static Blocker blocker(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        Job job = jobOf(town, outpost);
        if (job == null) {
            return Blocker.NO_PLANS;
        }
        PlotInstance plot = job.plot();
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null || PrefabResolveUtil.resolvePrefabBuffer(def.getPrefabPath()) == null) {
            return Blocker.NO_PLANS;
        }
        OutpostRecord.Repair r = job.progress();
        if (r.bill == null) {
            return Blocker.NOT_LOADED;
        }
        String keystone = job.isRepair() ? keystoneOf(world, outpost) : null;
        if (keystone != null
            && PlotMaterialDepositService.depositedCount(plot, MaterialRequirement.ofItem(keystone, 1)) < 1) {
            return Blocker.KEYSTONE;
        }
        if (!PlotMaterialDepositService.allDeposited(plot, r.bill)) {
            return Blocker.MATERIALS;
        }
        return crewKeys(town, outpost).stream().noneMatch(OutpostRepairService::canRepair) ? Blocker.CREW : null;
    }

    /**
     * Moves everything the repair still wants from the player's bag into the plot's deposits.
     *
     * @return how many items were taken
     */
    public static int deposit(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> playerRef, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        return deposit(world, plugin, store, playerRef, town, outpost, null);
    }

    static String lineKey(MaterialRequirement line) {
        return line.getResourceTypeId() != null ? RESOURCE + line.getResourceTypeId() : line.getItemId();
    }

    static int deposit(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> playerRef, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nullable String selectedLine
    ) {
        Job job = jobOf(town, outpost);
        PlotInstance plot = job == null ? null : job.plot();
        if (plot == null || plot.getState() == PlotInstanceState.COMPLETE) {
            return 0;
        }
        ensureBill(world, plugin, town, outpost, job);
        CombinedItemContainer bag = InventoryComponent.getCombined(store, playerRef, InventoryComponent.HOTBAR_FIRST);
        if (bag == null) {
            return 0;
        }
        // In Creative the lines are filled for free; nothing leaves the bag.
        boolean free = isCreative(store, playerRef);
        int taken = 0;
        for (MaterialRequirement line : requirements(world, outpost, job)) {
            if (selectedLine == null || selectedLine.equals(lineKey(line))) {
                taken += free ? PlotMaterialDepositService.depositFree(plot, line)
                    : PlotMaterialDepositService.depositFromContainer(plot, line, bag);
            }
        }
        if (taken > 0) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            tm.updateTown(town);
            TownSaveCoordinator.requestImmediateSave(tm);
            OutpostFloatingList.invalidate(outpost.id());
            tryStart(world, plugin, town, outpost);
        }
        return taken;
    }

    /** True when the player's bag holds anything the repair still wants. */
    public static boolean bagHasWanted(
        @Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> playerRef,
        @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        Job job = jobOf(town, outpost);
        PlotInstance plot = job == null ? null : job.plot();
        CombinedItemContainer bag = InventoryComponent.getCombined(store, playerRef, InventoryComponent.HOTBAR_FIRST);
        if (plot == null || bag == null || plot.getState() == PlotInstanceState.COMPLETE) {
            return false;
        }
        boolean free = isCreative(store, playerRef);
        for (MaterialRequirement line : requirements(world, outpost, job)) {
            if (PlotMaterialDepositService.depositedCount(plot, line) < line.getCount()
                && (free || com.hexvane.aetherhaven.inventory.InventoryMaterials.count(bag, line) > 0)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCreative(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> playerRef) {
        com.hypixel.hytale.server.core.entity.entities.Player player =
            store.getComponent(playerRef, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
        return player != null && player.getGameMode() == com.hypixel.hytale.protocol.GameMode.Creative;
    }

    /** Starts the work once the keystone, the materials and a crew are all in. True when it started now. */
    public static boolean tryStart(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        Job job = jobOf(town, outpost);
        if (job == null) {
            return false;
        }
        PlotInstance plot = job.plot();
        OutpostRecord.Repair r = job.progress();
        if (plot.getState() != PlotInstanceState.BLUEPRINTING || blocker(world, plugin, town, outpost) != null) {
            return false;
        }
        UUID owner = outpost.claimedBy() != null ? outpost.claimedBy() : town.getOwnerUuid();
        if (owner == null) {
            return false;
        }
        PlotAssemblyJob assembly = PlotAssemblyService.startCrewOnlyAssembly(world, plugin, town, plot, owner);
        if (assembly == null) {
            LOG.atWarning().log("%s of %s could not start: the assembly job was refused", jobName(job), outpost);
            return false;
        }
        r.phase = OutpostRecord.Repair.WORKING;
        Runtime rt = runtime(outpost, plot);
        rt.clears = null;
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        tm.updateTown(town);
        TownSaveCoordinator.requestImmediateSave(tm);
        tellMembers(world, town, OutpostClaimService.text(job.isRepair() ? "repair.started" : job.isUpgrade() ? "upgrade.started" : "building.started")
            .param("name", outpostName(world, outpost)));
        LOG.atInfo().log("%s of %s started (plot %s): %d blocks of work, crew %s", jobName(job), outpost, plot.getPlotId(),
            r.workTotal, crewKeys(town, outpost));
        return true;
    }

    // ------------------------------------------------------------------------------------------------------------
    // The crew

    /** The keys of the townsfolk posted to this outpost as its repair crew. */
    @Nonnull
    public static List<String> crewKeys(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        List<String> out = new ArrayList<>();
        Map<String, NpcPosting> postings = town.getPostingsOrNull();
        if (postings == null) {
            return out;
        }
        for (NpcPosting p : postings.values()) {
            PostingPlace place = p.getPlace();
            if (p.getDuty() == PostingDuty.REPAIR_CREW && place != null && place.kind() == PostingPlace.Kind.OUTPOST
                && outpost.id().equalsIgnoreCase(place.id())) {
                out.add(p.getNpcKey());
            }
        }
        return out;
    }

    static boolean canRepair(String npcKey) {
        return !com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity.isKweebec(Postings.idOf(npcKey));
    }

    @Nonnull
    public static List<OutpostRepair.Worker> workers(
        @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        List<OutpostRepair.Worker> out = new ArrayList<>();
        for (String key : crewKeys(town, outpost)) {
            if (!canRepair(key)) continue;
            TownsfolkProgress progress = town.getTownsfolkProgress().get(Postings.idOf(key).toLowerCase(Locale.ROOT));
            int skill = progress == null ? TownsfolkProgress.UNTRAINED_SKILL : progress.skill(TownsfolkSkill.BUILDING);
            double kit = progress == null
                ? 1.0 : ProfessionKitService.workMultiplier(progress, TownsfolkSkill.BUILDING, plugin.getProfessionKits());
            out.add(new OutpostRepair.Worker(key, skill, kit));
        }
        return out;
    }

    /** One row of the crew page. */
    public record Candidate(
        @Nonnull String characterId, @Nonnull String name, @Nonnull String portrait, int buildingSkill,
        @Nonnull String posting, boolean onCrew, @Nullable OutpostRepair.Ineligible why, double rate
    ) {}

    /** The town's townsfolk as the crew page shows them, crew first, then by building skill. */
    @Nonnull
    public static List<Candidate> candidates(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        List<Candidate> out = new ArrayList<>();
        Set<String> crew = new HashSet<>();
        for (String key : crewKeys(town, outpost)) {
            crew.add(Postings.idOf(key).toLowerCase(Locale.ROOT));
        }
        int cap = OutpostRepair.crewCap(outpost.stage());
        String townId = town.getTownId().toString();
        for (TownsfolkPoolCheckoutRecord rec : TownsfolkPoolPersistence.getOrLoad(world, plugin).getCheckouts().values()) {
            if (!townId.equalsIgnoreCase(rec.getTownId().trim())
                || TownsfolkAssignmentKinds.isGuildHallAdventurer(rec.getAssignmentKind())) {
                continue;
            }
            String id = rec.getCharacterId();
            String lower = id.toLowerCase(Locale.ROOT);
            boolean guard = false;
            for (HiredGuardRecord g : town.getHiredGuardRecords()) {
                guard |= id.equalsIgnoreCase(g.getCharacterId());
            }
            boolean member = true;
            for (TouristRecord t : town.getTouristRecords()) {
                if (id.equalsIgnoreCase(t.getCharacterId()) && !t.isCitizen()) {
                    member = false;
                }
            }
            TownsfolkProgress progress = town.getTownsfolkProgress().get(lower);
            boolean employed = progress != null && progress.isEmployed();
            int skill = progress == null ? TownsfolkProgress.UNTRAINED_SKILL : progress.skill(TownsfolkSkill.BUILDING);
            double kit = progress == null
                ? 1.0 : ProfessionKitService.workMultiplier(progress, TownsfolkSkill.BUILDING, plugin.getProfessionKits());
            NpcPosting posting = Postings.postingOf(world, town.getTownId(), Postings.townsfolkKey(id));
            PostingPlace place = posting == null ? PostingPlace.TOWN : posting.getPlace();
            boolean here = crew.contains(lower);
            boolean elsewhere = !here && place != null && place.kind() != PostingPlace.Kind.TOWN;
            TownsfolkCharacterDefinition def = plugin.getTownsfolkCharacterCatalog().byId(id);
            String name = def != null && def.getDisplayName() != null && !def.getDisplayName().isBlank() ? def.getDisplayName().trim() : id;
            String portrait = def != null ? NpcPortraitProvider.portraitPathForTownsfolk(def) : NpcPortraitProvider.portraitPathForRoleId("");
            String postingLabel = here ? "here" : elsewhere ? place.kind().name().toLowerCase(Locale.ROOT) : "town";
            boolean canBuild = canRepair(Postings.townsfolkKey(id));
            out.add(new Candidate(id, name, portrait, skill, postingLabel, here,
                !canBuild && !here ? OutpostRepair.Ineligible.KWEEBEC : OutpostRepair.eligibility(employed, guard, member, here, elsewhere, crew.size(), cap),
                canBuild ? OutpostRepair.workerRate(skill, kit) : 0));
        }
        out.sort((a, b) -> a.onCrew() != b.onCrew() ? (a.onCrew() ? -1 : 1)
            : a.buildingSkill() != b.buildingSkill() ? Integer.compare(b.buildingSkill(), a.buildingSkill())
            : a.name().compareToIgnoreCase(b.name()));
        return out;
    }

    /** The answer to ticking or unticking a townsfolk on the crew page. */
    public record CrewChange(boolean ok, @Nonnull Message message) {}

    /**
     * Posts a townsfolk to the outpost as repair crew, or sends them back to town. They leave and arrive by the
     * portal burst (the Postings engine does both ends).
     */
    @Nonnull
    public static CrewChange setCrew(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town,
        @Nonnull OutpostRecord outpost, @Nonnull String characterId, boolean on
    ) {
        if (on && jobOf(town, outpost) == null) {
            // Nothing to build: the repair is done and no upgrade or building in the ring is waiting.
            return new CrewChange(false, OutpostClaimService.text("repair.crew.already_repaired"));
        }
        Candidate who = null;
        for (Candidate c : candidates(world, plugin, town, outpost)) {
            if (c.characterId().equalsIgnoreCase(characterId)) {
                who = c;
            }
        }
        if (who == null) {
            return new CrewChange(false, OutpostClaimService.text("repair.crew.unknown"));
        }
        String key = Postings.townsfolkKey(who.characterId());
        if (on == who.onCrew()) {
            return new CrewChange(true, OutpostClaimService.text(on ? "repair.crew.joined" : "repair.crew.left").param("name", who.name()));
        }
        if (on && who.why() != null) {
            return new CrewChange(false, OutpostClaimService.text("repair.crew.refuse." + who.why().name().toLowerCase(Locale.ROOT))
                .param("name", who.name()).param("cap", Integer.toString(OutpostRepair.crewCap(outpost.stage()))));
        }
        PostingReconciler.AssignResult result = on
            ? PostingEngine.assign(world, plugin, town, key, PostingPlace.outpost(outpost.id()), PostingDuty.REPAIR_CREW)
            : PostingEngine.assign(world, plugin, town, key, PostingPlace.TOWN, PostingDuty.RESIDENT);
        if (result != PostingReconciler.AssignResult.OK && result != PostingReconciler.AssignResult.UNCHANGED) {
            LOG.atWarning().log("Crew change refused for %s at %s: %s", key, outpost, result);
            return new CrewChange(false, OutpostClaimService.text("repair.crew.unknown"));
        }
        Job now = jobOf(town, outpost);
        if (now != null) {
            runtime(outpost, now.plot()).stands.remove(key);
        }
        if (on) {
            tryStart(world, plugin, town, outpost);
        }
        LOG.atInfo().log("Repair crew of %s: %s %s (crew now %s)", outpost, key, on ? "joined" : "left", crewKeys(town, outpost));
        return new CrewChange(true, OutpostClaimService.text(on ? "repair.crew.joined" : "repair.crew.left").param("name", who.name()));
    }

    /** Sends every crew member back to town: when the repair ends, and when the outpost is given up. */
    public static int releaseCrew(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        int released = 0;
        for (String key : crewKeys(town, outpost)) {
            PostingReconciler.AssignResult result =
                PostingEngine.assign(world, plugin, town, key, PostingPlace.TOWN, PostingDuty.RESIDENT);
            if (result == PostingReconciler.AssignResult.OK || result == PostingReconciler.AssignResult.UNCHANGED) {
                released++;
            } else {
                LOG.atWarning().log("Could not send %s home from %s: %s", key, outpost, result);
            }
        }
        if (released > 0) {
            LOG.atInfo().log("Repair crew of %s released: %d sent back to town", outpost, released);
        }
        return released;
    }

    // ------------------------------------------------------------------------------------------------------------
    /** Fix completed forts from before the prefab had connected wall states. Resolve against the player's actual neighbours. */
    private static boolean reconnectExistingVillageWalls(World world, AetherhavenPlugin plugin, PlotInstance plot) {
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null || !plot.hasStoredPrefabWorldAnchor()) {
            return false;
        }
        IPrefabBuffer prefab = PrefabResolveUtil.resolvePrefabBuffer(def.getPrefabPath());
        if (prefab == null) {
            return false;
        }
        Vector3i anchor = plot.getStoredPrefabWorldAnchor();
        Vector3i normal = new Vector3i();
        var types = BlockType.getAssetMap();
        for (PendingBlock block : ConstructionPasteOps.buildSequence(prefab, plot.resolvePrefabYaw()).pendingBlocks()) {
            BlockType expected = types.getAsset(block.blockId());
            if (expected == null || expected.getId() == null || !expected.getId().contains("Wood_Village_Wall_Full")) {
                continue;
            }
            Vector3i pos = new Vector3i(anchor).add(block.x(), block.y(), block.z());
            BlockType actual = ChunkSectionBlockUtil.blockType(world, pos.x, pos.y, pos.z);
            if (actual == null || !"Wood_Village_Wall_Full".equals(actual.getId())) {
                continue;
            }
            int rotation = ChunkSectionBlockUtil.rotationIndex(world, pos.x, pos.y, pos.z);
            var result = ConnectedBlocksUtil.getDesiredConnectedBlockType(world.getChunkStore(), pos, actual, rotation, normal, false);
            if (result.isPresent() && !actual.getId().equals(result.get().blockTypeKey())) {
                ChunkSectionBlockUtil.setBlockByKey(world, pos.x, pos.y, pos.z, result.get().blockTypeKey(), result.get().rotationIndex(), 0);
            }
        }
        return true;
    }

    // The tick: accrual, the catch up pass and visible work

    /** Runs twice a second for a world. Does nothing, at once, for a world whose towns have no outposts. */
    public static void tick(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm == null || world.getEntityStore() == null) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (TownRecord town : tm.allTowns()) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null || !world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (OutpostRecord outpost : new ArrayList<>(outposts)) {
                try {
                    tickOne(world, plugin, store, tm, town, outpost);
                } catch (RuntimeException e) {
                    LOG.atWarning().withCause(e).log("Outpost repair tick failed for %s", outpost);
                }
            }
        }
        deliverOwedToLandmarks(world);
    }

    private static void tickOne(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        PlotInstance fort = plotOf(town, outpost);
        int[] at = outpost.standardPos();
        if (fort == null || at == null) {
            return;
        }
        LandmarkRecord marker = landmarkOf(world, outpost);
        if (marker != null && com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.liftFromFloor(world, marker, OutpostClaimService.RAISED_BLOCK)) {
            outpost.setStandard(at[0], at[1] + 1, at[2], outpost.replacedBlock(), outpost.replacedRotation());
            at = outpost.standardPos();
            tm.updateTown(town);
        }
        boolean templeWithArms = marker != null && TempleAttachments.TYPE.equals(marker.type());
        if (templeWithArms && (outpost.needsTempleAttachmentPlan() || !outpost.templeAttachmentsDone)
            && ChunkSectionBlockUtil.isChunkInMemory(world, at[0], at[2])) {
            if (outpost.needsTempleAttachmentPlan()) {
                var pieces = TempleAttachments.discover(world, marker, outpost.templePieces);
                if (pieces != null) {
                    int radius = TempleAttachments.radius(pieces, outpost.centreX(), outpost.centreZ(), outpost.radius());
                    outpost.installTempleAttachmentPlan(pieces);
                    TempleAttachments.remember(world, marker, pieces);
                    if (radius > outpost.radius() && OutpostUpgrade.widen(outpost, radius,
                        tm.allTowns().stream().filter(t -> world.getName().equals(t.getWorldName())).toList(), town) == null) {
                        OutpostUpgradeService.moveRing(world, plugin, outpost);
                    }
                    tm.updateTown(town);
                }
            }
            if (fort.getState() == PlotInstanceState.COMPLETE && !outpost.needsTempleAttachmentPlan() && outpost.pendingRadius() == null) {
                int before = outpost.templeAttachmentCursor;
                if (TempleAttachments.finish(world, outpost)) outpost.templeAttachmentsDone = true;
                if (outpost.templeAttachmentsDone || before != outpost.templeAttachmentCursor) tm.updateTown(town);
            }
        }
        if (outpost.isRepaired() && fort.getState() == PlotInstanceState.COMPLETE
            && ChunkSectionBlockUtil.isChunkInMemory(world, at[0], at[2]) && PlotFootprintChunkUtil.isPlotFullyLoaded(world, fort)) {
            OutpostRecord.Repair repair = outpost.repairOrNull();
            if (repair != null && marker != null && TempleFinishes.isTemple(fort.getConstructionId())
                && !repair.templeFinishesChecked && TempleFinishes.finish(world, plugin, marker, fort)) {
                repair.templeFinishesChecked = true;
                tm.updateTown(town);
            }
            if (repair != null && !fort.getPlotId().toString().equals(repair.connectedWallPlot)
                && reconnectExistingVillageWalls(world, plugin, fort)) {
                repair.connectedWallPlot = fort.getPlotId().toString();
                tm.updateTown(town);
            }
            if (repair != null && repair.owedItems != null && !repair.owedItems.isEmpty()) {
                stockSalvage(outpost, repair.owedItems);
                tm.updateTown(town);
            }
        }
        OutpostUpgradeService.tickOutpost(world, plugin, tm, town, outpost);
        Job current = jobOf(town, outpost);
        if (current == null) {
            OutpostFloatingList.remove(outpost.id());
            return;
        }
        PlotInstance plot = current.plot();
        Runtime rt = runtime(outpost, plot);
        OutpostRecord.Repair r = current.progress();
        boolean loaded = ChunkSectionBlockUtil.isChunkInMemory(world, at[0], at[2])
            && PlotFootprintChunkUtil.isPlotFullyLoaded(world, plot);
        if (plot.getState() == PlotInstanceState.COMPLETE) {
            if (current.isRepair()) {
                if (!outpost.isRepaired()) {
                    if (templeWithArms && (outpost.needsTempleAttachmentPlan() || !outpost.templeAttachmentsDone)) return;
                    onRepaired(world, plugin, store, tm, town, outpost, plot);
                }
            } else {
                onWorkDone(world, plugin, store, tm, town, outpost, current);
            }
            OutpostFloatingList.remove(outpost.id());
            return;
        }
        if (loaded && r.bill == null) {
            ensureBill(world, plugin, town, outpost, current);
        }
        OutpostFloatingList.update(world, plugin, store, town, outpost, plot, loaded);
        if (plot.getState() == PlotInstanceState.BLUEPRINTING) {
            if (loaded) {
                tryStart(world, plugin, town, outpost);
            }
            return;
        }
        if (plot.getState() != PlotInstanceState.ASSEMBLING) {
            return;
        }
        if (!OutpostRecord.Repair.WORKING.equals(r.phase())) {
            r.phase = OutpostRecord.Repair.WORKING;
        }

        // Progress is a number. It accrues the same whether or not anything here is loaded.
        long simNow = store.getResource(TimeResource.getResourceType()).getNow().toEpochMilli();
        double seconds = rt.lastSimMs == 0L ? 0.0 : (simNow - rt.lastSimMs) / 1000.0;
        rt.lastSimMs = simNow;
        List<OutpostRepair.Worker> crew = workers(plugin, town, outpost);
        double rate = OutpostRepair.crewRate(crew);
        int hour = store.getResource(WorldTimeResource.getResourceType()).getCurrentHour();
        boolean member = TownEconomyPresence.hasMemberHere(store, town);
        double before = r.earned;
        r.earned = OutpostRepair.accrue(r.earned, rate, seconds, hour, member, r.workTotal);

        boolean near = loaded
            && com.hexvane.aetherhaven.posting.PostingPlaceResolver.anyPlayerWithin(
                world, new Vector3d(at[0] + 0.5, at[1], at[2] + 0.5), OutpostRepair.VISIBLE_RADIUS);
        boolean visible = near;
        int spentBefore = r.spent;
        if (visible) {
            PlotAssemblyJob job = PlotAssemblyService.ensureAssemblyJob(world, plugin, town, plot, store);
            if (job != null) {
                boolean arriving = !rt.wasVisible;
                long nowMs = System.currentTimeMillis();
                boolean atCap = r.earned >= r.workTotal && OutpostRepair.owed(r.earned, r.spent) == 0;
                if (arriving || (atCap && nowMs - rt.recountedAt > RECOUNT_MS)) {
                    // The footprint has just loaded with a player near, or the crew has done all that was counted
                    // and the building is still not finished. What the world still needs is counted again, so
                    // blocks somebody added or removed are neither lost nor owed twice.
                    rt.recountedAt = nowMs;
                    if (arriving) {
                        rt.clears = null;
                    }
                    Scan scan = scan(world, plugin, outpost, plot);
                    if (scan != null && scan.whole()) {
                        r.workTotal = r.spent + scan.work();
                        r.earned = Math.min(r.earned, r.workTotal);
                    } else {
                        // The ruin cannot be read yet: counted again in a moment, and nothing is concluded now.
                        rt.recountedAt = 0L;
                    }
                }
                int owed = OutpostRepair.owed(r.earned, r.spent);
                RepairStepper stepper = new RepairStepper(world, plugin, store, town, outpost, plot, job, rt, r, current.isRepair());
                int did = OutpostRepair.runPass(owed, stepper, arriving ? FREE_STEPS_CATCH_UP : FREE_STEPS);
                r.spent += did;
                stepper.drainFree(arriving ? FREE_STEPS_CATCH_UP : FREE_STEPS);
                stockSalvage(outpost, rt.salvage);
                if (arriving) {
                    rt.lastCatchUp = "catch up pass placed " + did + " of " + owed + " earned blocks";
                    LOG.atInfo().log("%s of %s: %s (earned %.2f, spent %d of %d)", jobName(current), outpost, rt.lastCatchUp,
                        r.earned, r.spent, r.workTotal);
                }
                if (OutpostRepair.isWorkHour(hour)) {
                    OutpostCrewVisuals.animate(world, plugin, store, town, outpost, plot, job, rt);
                }
            }
        }
        rt.wasVisible = visible;

        long now = System.currentTimeMillis();
        if (r.spent != spentBefore) {
            tm.updateTown(town);
            rt.lastSavedMs = now;
            OutpostFloatingList.invalidate(outpost.id());
        } else if (r.earned != before && now - rt.lastSavedMs > SAVE_EVERY_MS) {
            tm.markDirty(town);
            rt.lastSavedMs = now;
        }
    }

    /** One cell of work at a time, in the crew's order: clear what is in the way, then build from the bottom up. */
    private static final class RepairStepper implements OutpostRepair.Stepper {
        private final World world;
        private final AetherhavenPlugin plugin;
        private final Store<EntityStore> store;
        private final TownRecord town;
        private final OutpostRecord outpost;
        private final PlotInstance plot;
        private final PlotAssemblyJob job;
        private final Runtime rt;
        private final OutpostRecord.Repair r;
        private final Set<Long> keep;
        /** The repair reads the ruin's own blocks to tell them from a player's; later work has no ruin. */
        private final boolean repair;
        private final com.hypixel.hytale.assetstore.map.BlockTypeAssetMap<String, BlockType> blockTypes = BlockType.getAssetMap();
        /** Pieces somebody is standing in right now: passed over for this pass, tried again in the next. */
        private final it.unimi.dsi.fastutil.ints.IntOpenHashSet waiting = new it.unimi.dsi.fastutil.ints.IntOpenHashSet();
        private SiteBodies.Body blocker;

        RepairStepper(World world, AetherhavenPlugin plugin, Store<EntityStore> store, TownRecord town,
                      OutpostRecord outpost, PlotInstance plot, PlotAssemblyJob job, Runtime rt, OutpostRecord.Repair r,
                      boolean repair) {
            this.repair = repair;
            this.world = world;
            this.plugin = plugin;
            this.store = store;
            this.town = town;
            this.outpost = outpost;
            this.plot = plot;
            this.job = job;
            this.rt = rt;
            this.r = r;
            this.keep = protectedCells(world, outpost);
            // The finishing pass rewrites the whole prefab: it is told which cells to leave alone.
            PlotAssemblyService.setCompletionKeepCells(plot.getPlotId(), protectedCellList(world, outpost));
            long now = System.currentTimeMillis();
            if (rt.clears == null || now - rt.clearsScannedAt > RESCAN_CLEARS_MS) {
                rt.clears = scanClears();
                rt.clearsScannedAt = now;
            }
            if (!rt.ruinRead) {
                readRuin();
            }
        }

        /** Cells a several-cell block of the prefab will take up, by packed position, with that block's id. */
        private Map<Long, String> footprints;

        private Map<Long, String> footprints() {
            if (footprints == null) {
                footprints = new java.util.HashMap<>();
                Vector3i anchor = job.anchor();
                var types = BlockType.getAssetMap();
                for (PendingBlock pb : job.footprintCells()) {
                    if (pb.blockId() == 0 || pb.filler() == 0 && !ConstructionPasteOps.isInteractiveBlockEntityOrigin(pb, types)) {
                        continue;
                    }
                    String id = idOf(types.getAsset(pb.blockId()));
                    if (id != null) {
                        footprints.put(pack(anchor.x + pb.x(), anchor.y + pb.y(), anchor.z + pb.z()), id);
                    }
                }
            }
            return footprints;
        }

        /**
         * Prefab air cells that hold something, and cells a bed, door or other several-cell block needs that hold
         * something else, top down: rubble and terrain come off before walls go up.
         */
        private ArrayDeque<int[]> scanClears() {
            ArrayList<int[]> found = new ArrayList<>();
            Vector3i anchor = job.anchor();
            for (PendingBlock pb : job.footprintCells()) {
                if (!ConstructionPasteOps.isPureAirPrefabCell(pb)
                    && !footprints().containsKey(pack(anchor.x + pb.x(), anchor.y + pb.y(), anchor.z + pb.z()))) {
                    continue;
                }
                int x = anchor.x + pb.x();
                int y = anchor.y + pb.y();
                int z = anchor.z + pb.z();
                if (needsClear(x, y, z)) {
                    found.add(new int[] {x, y, z});
                }
            }
            found.sort((a, b) -> a[1] != b[1] ? Integer.compare(b[1], a[1]) : a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[2], b[2]));
            return new ArrayDeque<>(found);
        }

        private boolean needsClear(int x, int y, int z) {
            if (ChunkSectionBlockUtil.sectionRefAt(world, x, y, z) == null) {
                return false;
            }
            BlockType here = ChunkSectionBlockUtil.blockType(world, x, y, z);
            String takenBy = footprints().get(pack(x, y, z));
            if (takenBy != null) {
                String id = idOf(here);
                String base = id == null || here.getDefaultStateKey() == null ? id : here.getDefaultStateKey();
                return !keep.contains(pack(x, y, z)) && !OutpostResidentsService.isStockpile(here)
                    && OutpostRepair.blocksFootprint(base, takenBy);
            }
            return OutpostRepair.diff(idOf(here), 0, countsAsAir(plot, here), null, 0,
                keep.contains(pack(x, y, z))) == OutpostRepair.CellAction.CLEAR;
        }

        /** The untouched ruin's own blocks, so its rubble is told apart from what a player put in the way. */
        private void readRuin() {
            rt.ruinRead = true;
            rt.ruinTypes = null;
            if (!repair) {
                // An upgrade or a ring building stands on a lived-in fort and its land: no block there is a ruin's.
                // With no ruin known, plain rock and soil count as the ground's own and everything else is kept.
                return;
            }
            LandmarkRecord landmark = landmarkOf(world, outpost);
            LandmarkType type = landmark == null ? null : Landmarks.typeOf(landmark);
            if (type == null || type.prefabs().isEmpty()) {
                return;
            }
            IPrefabBuffer ruin = PrefabResolveUtil.resolvePrefabBuffer(type.prefabs().get(0));
            if (ruin == null) {
                return;
            }
            Set<String> types = new HashSet<>();
            for (PendingBlock pb : ConstructionPasteOps.buildSequence(ruin, job.yaw()).pendingBlocks()) {
                BlockType t = pb.blockId() == 0 ? null : blockTypes.getAsset(pb.blockId());
                String id = idOf(t);
                if (id != null) {
                    types.add(id);
                }
            }
            rt.ruinTypes = types;
        }

        private void noteSalvage(int x, int y, int z, @Nullable BlockType was) {
            String id = idOf(was);
            if (OutpostBorderPosts.POST_BLOCK.equals(id)) {
                // An old boundary post inside the grown fort: the town's own marker, not a player's block.
                return;
            }
            if (!OutpostRepair.salvages(id, AssemblyObstructionUtil.isSoftClearingSkippedBlock(was), rt.ruinTypes)) {
                return;
            }
            for (MaterialRequirement line : plugin.getPrefabMaterialsService().generateFromBlockCounts(Map.of(id, 1))) {
                String item = line.getItemId();
                if (item != null && Item.getAssetMap().getAsset(item) != null) {
                    rt.salvage.merge(item, line.getCount(), Integer::sum);
                }
            }
        }

        /**
         * Whatever a container in this cell holds goes to the stockpile before the crew clears or builds over it:
         * a lived-in fort has chests a ruin never had, and their goods are never voided. The stockpile keeps its goods
         * on the outpost's record and is left alone.
         */
        private boolean drainContainer(int x, int y, int z) {
            BlockType here = ChunkSectionBlockUtil.blockType(world, x, y, z);
            if (here == null || here == BlockType.EMPTY || OutpostResidentsService.isStockpile(here)) {
                return true;
            }
            com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore> ref =
                ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z);
            if (ref == null || !ref.isValid()) {
                return true;
            }
            ItemContainerBlock box = world.getChunkStore().getStore().getComponent(ref, ItemContainerBlock.getComponentType());
            ItemContainer container = box == null ? null : box.getItemContainer();
            if (container == null) {
                return true;
            }
            int moved = 0;
            for (short i = 0; i < container.getCapacity(); i++) {
                ItemStack stack = container.getItemStack(i);
                if (!ItemStack.isEmpty(stack)) {
                    if (!container.setItemStackForSlot(i, ItemStack.EMPTY).succeeded()) {
                        return false;
                    }
                    if (stack.isStackableWith(new ItemStack(stack.getItemId(), 1))) {
                        rt.salvage.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
                    } else {
                        // The stockpile counts fungible goods. Set down the original stack to retain wear and metadata.
                        int[] at = outpost.standardPos();
                        Vector3d pos = at == null ? new Vector3d(x + 0.5, y + 1, z + 0.5)
                            : new Vector3d(at[0] + 0.5, at[1] + 0.5, at[2] + 0.5);
                        if (!ShopSpotItemDelivery.dropOnGround(store, List.of(stack), pos)) {
                            container.setItemStackForSlot(i, stack);
                            return false;
                        }
                    }
                    moved += stack.getQuantity();
                }
            }
            if (moved > 0) {
                LOG.atInfo().log("Crew of %s emptied a %s at %d,%d,%d before building there: %d items to salvage", outpost,
                    here.getId(), x, y, z, moved);
            }
            return true;
        }

        private void noteUsed(@Nonnull PendingBlock pb) {
            BlockType target = blockTypes.getAsset(pb.blockId());
            String id = idOf(target);
            if (id == null) {
                return;
            }
            if (r.used == null) {
                r.used = new LinkedHashMap<>();
            }
            for (MaterialRequirement line : plugin.getPrefabMaterialsService().generateFromBlockCounts(Map.of(id, 1))) {
                if (line.getResourceTypeId() != null && !line.getResourceTypeId().isBlank()) {
                    r.used.merge(RESOURCE + line.getResourceTypeId().trim(), line.getCount(), Integer::sum);
                } else if (line.getItemId() != null) {
                    r.used.merge(line.getItemId(), line.getCount(), Integer::sum);
                }
            }
        }

        /** The next cell to clear, with cells that no longer need it dropped; null when clearing is done. */
        @Nullable
        private int[] nextClear() {
            while (!rt.clears.isEmpty()) {
                int[] c = rt.clears.peek();
                if (needsClear(c[0], c[1], c[2])) {
                    return c;
                }
                rt.clears.poll();
            }
            return null;
        }

        /** The next piece on the growth frontier, or -1. */
        private int nextPick() {
            PlotAssemblyFrontierRuntime frontier = AssemblyWorldRegistry.frontierRuntime(world, plot.getPlotId());
            return frontier == null || plot.getState() != PlotInstanceState.ASSEMBLING ? -1 : frontier.smallestPlacementIndex(waiting);
        }

        private boolean pickIsFree(int pick) {
            PendingBlock pb = job.pendingBlocks().get(pick);
            Vector3i a = job.anchor();
            if (ChunkSectionBlockUtil.sectionRefAt(world, a.x + pb.x(), a.y + pb.y(), a.z + pb.z()) == null) {
                return false;
            }
            return keep.contains(pack(a.x + pb.x(), a.y + pb.y(), a.z + pb.z()))
                || ConstructionPasteOps.isAssemblyPlacementNoOp(world, a, pb, blockTypes);
        }

        @Nonnull
        @Override
        public OutpostRepair.Step next() {
            int[] clear = nextClear();
            if (clear != null) {
                BlockType was = ChunkSectionBlockUtil.blockType(world, clear[0], clear[1], clear[2]);
                List<SiteBodies.Body> near = SiteBodies.near(store, clear[0] + 0.5, clear[1] + 0.5, clear[2] + 0.5, 3.0);
                // Never dig the footing out from under somebody: the block's own box, a little taller.
                if (SiteBodies.blocker(near, clear[0], clear[1], clear[2],
                    new com.hypixel.hytale.math.shape.Box(0, 0, 0, 1, 1.1, 1)) != null && ++rt.blockedPasses < 12) {
                    return OutpostRepair.Step.STOP;
                }
                rt.blockedPasses = 0;
                if (!drainContainer(clear[0], clear[1], clear[2])) {
                    return OutpostRepair.Step.STOP;
                }
                ChunkSectionBlockUtil.setBlockEmpty(world, clear[0], clear[1], clear[2], ConstructionPasteOps.SET_BLOCK_SETTINGS_CLEAR);
                rt.clears.poll();
                noteSalvage(clear[0], clear[1], clear[2], was);
                rt.lastCell = clear;
                return OutpostRepair.Step.WORKED;
            }
            int pick = nextPick();
            if (pick < 0) {
                if (!waiting.isEmpty()) {
                    // Somebody stands in every piece that could go in now. A villager who stays is walked out of the
                    // way; a cell a player stands in simply waits for them to move.
                    if (++rt.blockedPasses > 8 && blocker != null) {
                        SiteRefuge.moveOut(world, store, blocker, null, "standing where an outpost wall is going up");
                        rt.blockedPasses = 0;
                    }
                } else if (plot.getState() == PlotInstanceState.ASSEMBLING) {
                    PlotAssemblyService.finalizeCrewAssemblyWhenDone(world, plugin, town, plot, job);
                }
                return OutpostRepair.Step.STOP;
            }
            List<PendingBlock> pending = job.pendingBlocks();
            PendingBlock pb = pending.get(pick);
            Vector3i a = job.anchor();
            int x = a.x + pb.x();
            int y = a.y + pb.y();
            int z = a.z + pb.z();
            if (keep.contains(pack(x, y, z))) {
                // The standard's own cell: counted as done, never written.
                PlotAssemblyFrontierRuntime frontier = AssemblyWorldRegistry.frontierRuntime(world, plot.getPlotId());
                plot.addAssemblyPlacedIndex(pick);
                if (frontier != null) {
                    frontier.onBlockPlaced(pick, pending, plot);
                }
                return OutpostRepair.Step.FREE;
            }
            if (ChunkSectionBlockUtil.sectionRefAt(world, x, y, z) == null) {
                // In memory but not readable yet: wait rather than write over what cannot be seen.
                return OutpostRepair.Step.STOP;
            }
            BlockType was = ChunkSectionBlockUtil.blockType(world, x, y, z);
            if (!ConstructionPasteOps.isAssemblyPlacementNoOp(world, a, pb, blockTypes) && !drainContainer(x, y, z)) {
                return OutpostRepair.Step.STOP;
            }
            PlotAssemblyService.PlacementAdvanceOutcome outcome =
                PlotAssemblyService.advanceCrewPlacementAtIndex(world, plugin, store, town, plot, job, pick, false);
            if (outcome.bodyInTheWay()) {
                // Somebody stands where this piece goes: it is left for later and the crew takes another piece.
                waiting.add(pick);
                blocker = outcome.blocker();
                return OutpostRepair.Step.FREE;
            }
            if (!outcome.progressed()) {
                return OutpostRepair.Step.STOP;
            }
            rt.blockedPasses = 0;
            if (!outcome.wroteBlock()) {
                return OutpostRepair.Step.FREE;
            }
            noteSalvage(x, y, z, was);
            noteUsed(pb);
            rt.lastCell = new int[] {x, y, z};
            return OutpostRepair.Step.WORKED;
        }

        /** Passes over cells that already hold their block, so the next real piece (or the end) is reached. */
        void drainFree(int max) {
            for (int i = 0; i < max; i++) {
                if (nextClear() != null) {
                    return;
                }
                int pick = nextPick();
                if (pick < 0) {
                    if (plot.getState() == PlotInstanceState.ASSEMBLING
                        && plot.getAssemblyPlacedBlockCount() >= job.pendingBlocks().size()) {
                        PlotAssemblyService.finalizeCrewAssemblyWhenDone(world, plugin, town, plot, job);
                    }
                    return;
                }
                if (!pickIsFree(pick) || next() != OutpostRepair.Step.FREE) {
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Completion

    private static void onRepaired(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot
    ) {
        OutpostRecord.Repair r = outpost.repair();
        r.phase = OutpostRecord.Repair.DONE;
        r.earned = r.spent;
        r.workTotal = r.spent;
        outpost.setStage(OutpostRecord.STAGE_CAMP);
        // What was deposited is in the walls now. Anything over the bill goes back to the stockpile.
        List<MaterialRequirement> over = excessDeposits(plot, requirements(world, outpost, new Job(plot, r, null)));
        PlotMaterialDepositService.clearDeposits(plot);
        owe(r, over);
        // The standard still stands in its cell, whatever the finishing pass wrote.
        int[] at = outpost.standardPos();
        if (at != null && ChunkSectionBlockUtil.isChunkInMemory(world, at[0], at[2])) {
            BlockType here = ChunkSectionBlockUtil.blockType(world, at[0], at[1], at[2]);
            if (here == null || !OutpostClaimService.RAISED_BLOCK.equals(here.getId())) {
                LOG.atWarning().log("Repair of %s wrote over the standard's cell; the standard is set back", outpost);
                ChunkSectionBlockUtil.setBlockByKey(world, at[0], at[1], at[2], OutpostClaimService.RAISED_BLOCK, outpost.replacedRotation(), 0);
            }
        }
        releaseCrew(world, plugin, town, outpost);
        tm.updateTown(town);
        TownSaveCoordinator.requestImmediateSave(tm);
        LandmarkRecord landmark = landmarkOf(world, outpost);
        if (landmark != null) {
            LandmarkRegistry.postEvent(CuriosityEvents.OUTPOST_REPAIRED, landmark, town.getTownId(), outpost.claimedBy(),
                Map.of("outpostId", outpost.id(), "plotId", plot.getPlotId().toString(), "stage", outpost.stage()));
        }
        Message name = outpostName(world, outpost);
        for (PlayerRef player : world.getPlayerRefs()) {
            if (town.hasMemberOrOwner(player.getUuid())) {
                EventTitleUtil.showEventTitleToPlayer(player, OutpostClaimService.text("repair.title"),
                    OutpostClaimService.text("repair.subtitle").param("name", name).param("town", town.getDisplayName()),
                    EventTitleStyle.Major, null, 4.0F, 0.7F, 0.9F);
                player.sendMessage(OutpostClaimService.text("repair.done").param("name", name));
            }
        }
        RUNTIME.remove(outpost.id() + "/" + plot.getPlotId());
        PlotAssemblyService.setCompletionKeepCells(plot.getPlotId(), null);
        LOG.atInfo().log("Repair of %s finished: outpost of %s is now %s", outpost, town.getDisplayName(), outpost.stage());
    }

    /**
     * An upgrade or a building in the ring is finished: deposits over the bill go to the stockpile, the crew goes home
     * when nothing else waits, and {@link OutpostUpgradeService#onWorkDone} does what the work was for (the stage, the
     * fort plot swap, the wider ring). Runs from the tick, so a restart mid way still finishes it.
     */
    private static void onWorkDone(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull Job job
    ) {
        OutpostRecord.Work work = job.work();
        PlotInstance plot = job.plot();
        OutpostRecord.Repair r = job.progress();
        r.phase = OutpostRecord.Repair.DONE;
        r.earned = r.spent;
        List<MaterialRequirement> over = excessDeposits(plot, requirements(world, outpost, job));
        PlotMaterialDepositService.clearDeposits(plot);
        // What is still owed to the town from this work moves to the outpost's own record, which outlives the work.
        owe(outpost.repair(), over);
        if (r.owedItems != null) {
            r.owedItems.forEach((k, v) -> outpost.repair().owedItems = mergeOwed(outpost.repair().owedItems, k, v));
            r.owedItems = null;
        }
        Runtime rt = RUNTIME.remove(outpost.id() + "/" + plot.getPlotId());
        if (rt != null && !rt.salvage.isEmpty()) {
            rt.salvage.forEach((k, v) -> outpost.repair().owedItems = mergeOwed(outpost.repair().owedItems, k, v));
        }
        PlotAssemblyService.setCompletionKeepCells(plot.getPlotId(), null);
        outpost.removeWork(work);
        OutpostUpgradeService.onWorkDone(world, plugin, store, tm, town, outpost, work, plot);
        if (jobOf(town, outpost) == null) {
            releaseCrew(world, plugin, town, outpost);
        }
        tm.updateTown(town);
        TownSaveCoordinator.requestImmediateSave(tm);
    }

    @Nonnull
    private static LinkedHashMap<String, Integer> mergeOwed(@Nullable LinkedHashMap<String, Integer> owed, @Nonnull String item, int count) {
        LinkedHashMap<String, Integer> out = owed == null ? new LinkedHashMap<>() : owed;
        out.merge(item, count, Integer::sum);
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Giving up: refund, the crew home, the plot removed, the ruin left as it stands

    /**
     * Called first when an outpost is lowered, abandoned or its town dissolved. The crew goes home, every deposit
     * not yet built into the walls is refunded (to the player who lowered it, otherwise to a crate by the standard,
     * and when that chunk is away, noted on the landmark until it loads), and the plot leaves the town's books.
     * No block of the ruin is touched.
     */
    public static void onAbandon(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost,
        @Nullable UUID playerUuid
    ) {
        // Residents go home and the stockpile's goods join the refund below.
        OutpostResidentsService.onAbandon(world, plugin, town, outpost);
        releaseCrew(world, plugin, town, outpost);
        PlotInstance plot = plotOf(town, outpost);
        OutpostRecord.Repair r = outpost.repairOrNull();
        Map<String, Integer> items = new LinkedHashMap<>();
        // Upgrades and ring buildings not yet finished: every deposit not built in, and an upgrade's gold, go back.
        items.putAll(OutpostUpgradeService.onAbandon(world, plugin, town, outpost));
        if (plot != null && plot.getState() != PlotInstanceState.COMPLETE) {
            List<MaterialRequirement> deposited = PlotMaterialDepositService.refundAll(plot);
            List<MaterialRequirement> back = r != null && Boolean.TRUE.equals(r.billFromPlan)
                ? OutpostRepair.refundByShare(deposited, r.spent, r.workTotal, keystoneOf(world, outpost))
                : OutpostRepair.refund(deposited, usedByItem(deposited, r == null ? null : r.used));
            for (MaterialRequirement m : back) {
                items.merge(m.getItemId(), m.getCount(), Integer::sum);
            }
        }
        if (r != null && r.owedItems != null) {
            r.owedItems.forEach((k, v) -> items.merge(k, v, Integer::sum));
            r.owedItems = null;
        }
        Runtime rt = RUNTIME.get(outpost.id());
        if (rt != null) {
            rt.salvage.forEach((k, v) -> items.merge(k, v, Integer::sum));
            rt.salvage.clear();
        }
        int total = items.values().stream().mapToInt(Integer::intValue).sum();
        if (!items.isEmpty()) {
            Store<EntityStore> store = world.getEntityStore().getStore();
            Ref<EntityStore> ref = playerUuid == null ? null : store.getExternalData().getRefFromUUID(playerUuid);
            Player player = ref == null || !ref.isValid() ? null : store.getComponent(ref, Player.getComponentType());
            int[] at = outpost.standardPos();
            if (player != null) {
                List<MaterialRequirement> mats = new ArrayList<>();
                items.forEach((k, v) -> mats.add(MaterialRequirement.ofItem(k, v)));
                Vector3d drop = at == null ? new Vector3d(outpost.centreX(), 0, outpost.centreZ()) : new Vector3d(at[0] + 0.5, at[1] + 1.0, at[2] + 0.5);
                var transform = store.getComponent(ref, com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType());
                if (transform != null) {
                    drop = new Vector3d(transform.getPosition());
                }
                PlotMaterialDepositService.refundToPlayer(player, ref, store, mats, drop);
                LOG.atInfo().log("Repair refund for %s: %d items back to player %s: %s", outpost, total, playerUuid, items);
            } else {
                Map<String, Integer> left = at == null || plot == null ? items
                    : storeInCrates(world, at, plot.toFootprint(), items);
                if (!left.isEmpty()) {
                    noteOwedOnLandmark(world, outpost, left);
                }
                int[] crate = lastCrate(world);
                LOG.atInfo().log("Repair refund for %s: %d items to a crate by the standard at %s (%d still owed): %s",
                    outpost, total, crate == null ? "nowhere yet" : crate[0] + "," + crate[1] + "," + crate[2],
                    left.values().stream().mapToInt(Integer::intValue).sum(), items);
            }
        }
        if (plot != null) {
            PlotAssemblyService.setCompletionKeepCells(plot.getPlotId(), null);
            AssemblyWorldRegistry.remove(world, plot.getPlotId());
            if (plot.getState() == PlotInstanceState.COMPLETE) {
                AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin).unregisterByPlotId(plot.getPlotId());
            }
            town.removePlotInstance(plot.getPlotId());
        }
        forget(outpost);
    }

    /** Marks a used count kept for a resource type line ("any soil") rather than one item. */
    private static final String RESOURCE = "resource:";

    /**
     * What was used, by item id. A line that takes any item of a resource type was paid with whatever the player
     * brought, so its used count is taken from the deposited items of that type.
     */
    @Nullable
    static Map<String, Integer> usedByItem(@Nonnull List<MaterialRequirement> deposited, @Nullable Map<String, Integer> used) {
        if (used == null) {
            return null;
        }
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : used.entrySet()) {
            if (!e.getKey().startsWith(RESOURCE)) {
                out.merge(e.getKey(), e.getValue(), Integer::sum);
                continue;
            }
            String type = e.getKey().substring(RESOURCE.length());
            int left = e.getValue();
            for (MaterialRequirement d : deposited) {
                String item = d.getItemId();
                if (left <= 0 || item == null || item.isBlank()
                    || !com.hexvane.aetherhaven.inventory.InventoryMaterials.itemStackHasResourceType(new ItemStack(item, 1), type)) {
                    continue;
                }
                int take = Math.min(left, d.getCount() - out.getOrDefault(item, 0));
                if (take > 0) {
                    out.merge(item, take, Integer::sum);
                    left -= take;
                }
            }
        }
        return out;
    }

    private static List<MaterialRequirement> excessDeposits(PlotInstance plot, List<MaterialRequirement> bill) {
        Map<String, Integer> costs = new LinkedHashMap<>();
        // Reserve exact item requirements before assigning the remaining stacks to resource requirements.
        for (MaterialRequirement line : bill) {
            if (line.getResourceTypeId() == null) {
                costs.merge(lineKey(line), line.getCount(), Integer::sum);
            }
        }
        for (MaterialRequirement line : bill) {
            if (line.getResourceTypeId() != null) {
                costs.merge(lineKey(line), line.getCount(), Integer::sum);
            }
        }
        return OutpostRepair.refund(plot.getDepositedMaterials(), usedByItem(plot.getDepositedMaterials(), costs));
    }

    private static void owe(@Nonnull OutpostRecord.Repair r, @Nonnull List<MaterialRequirement> items) {
        for (MaterialRequirement m : items) {
            if (m.getItemId() == null || m.getCount() <= 0) {
                continue;
            }
            if (r.owedItems == null) {
                r.owedItems = new LinkedHashMap<>();
            }
            r.owedItems.merge(m.getItemId(), m.getCount(), Integer::sum);
        }
    }

    /** Preserve salvage in the outpost's saved stockpile, accessible from the standard. */
    static void stockSalvage(@Nonnull OutpostRecord outpost, @Nonnull Map<String, Integer> items) {
        if (!items.isEmpty()) {
            Map<String, Integer> stock = outpost.production().stock();
            items.forEach((item, amount) -> stock.merge(item, amount, Integer::sum));
            items.clear();
        }
    }

    /**
     * Puts items into salvage crates set on the ground just outside the building's box, nearest the standard first.
     * A crate is only ever set in an empty cell with ground under it, in a loaded chunk.
     *
     * @return what found no room; never dropped or lost
     */
    @Nonnull
    static Map<String, Integer> storeInCrates(
        @Nonnull World world, @Nonnull int[] standard, @Nonnull PlotFootprintRecord avoid, @Nonnull Map<String, Integer> items
    ) {
        Map<String, Integer> left = new LinkedHashMap<>(items);
        left.values().removeIf(v -> v == null || v <= 0);
        if (left.isEmpty() || !ChunkSectionBlockUtil.isChunkInMemory(world, standard[0], standard[2])) {
            return left;
        }
        List<int[]> spots = new ArrayList<>();
        for (int x = avoid.getMinX() - 2; x <= avoid.getMaxX() + 2; x++) {
            for (int z = avoid.getMinZ() - 2; z <= avoid.getMaxZ() + 2; z++) {
                boolean outside = x < avoid.getMinX() - 1 || x > avoid.getMaxX() + 1 || z < avoid.getMinZ() - 1 || z > avoid.getMaxZ() + 1;
                if (outside) {
                    spots.add(new int[] {x, z});
                }
            }
        }
        spots.sort((a, b) -> Long.compare(dist2(a, standard), dist2(b, standard)));
        int tried = 0;
        for (int[] spot : spots) {
            if (left.isEmpty() || tried >= 24) {
                break;
            }
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, spot[0], spot[1])) {
                continue;
            }
            int[] cell = crateCell(world, spot[0], spot[1], standard[1]);
            if (cell == null) {
                continue;
            }
            tried++;
            BlockType here = ChunkSectionBlockUtil.blockType(world, cell[0], cell[1], cell[2]);
            if (here == null || !SALVAGE_CRATE_BLOCK.equals(here.getId())) {
                ChunkSectionBlockUtil.setBlockByKey(world, cell[0], cell[1], cell[2], SALVAGE_CRATE_BLOCK, 0, 0);
            }
            ItemContainerBlock box = FloatingGiftChestUtil.ensureItemContainer(world, cell[0], cell[1], cell[2]);
            ItemContainer container = box == null ? null : box.getItemContainer();
            if (container == null) {
                continue;
            }
            LAST_CRATE.put(world.getName(), cell);
            for (Map.Entry<String, Integer> e : new ArrayList<>(left.entrySet())) {
                int remaining = e.getValue();
                while (remaining > 0) {
                    int n = Math.min(remaining, 100);
                    ItemStackTransaction tx = container.addItemStack(new ItemStack(e.getKey(), n));
                    ItemStack rest = tx.getRemainder();
                    int notAdded = !tx.succeeded() ? n : ItemStack.isEmpty(rest) ? 0 : rest.getQuantity();
                    remaining -= n - notAdded;
                    if (notAdded > 0) {
                        break;
                    }
                }
                if (remaining <= 0) {
                    left.remove(e.getKey());
                } else {
                    left.put(e.getKey(), remaining);
                }
            }
        }
        return left;
    }

    /** Where the last salvage crate of a world was filled, so logs and the admin command can point at it. */
    private static final Map<String, int[]> LAST_CRATE = new ConcurrentHashMap<>();

    @Nullable
    static int[] lastCrate(@Nonnull World world) {
        return LAST_CRATE.get(world.getName());
    }

    /** What a container block holds, as "item x count" pairs; empty when the cell holds no container. */
    @Nonnull
    static List<String> crateContents(@Nonnull World world, int x, int y, int z) {
        List<String> out = new ArrayList<>();
        BlockType here = ChunkSectionBlockUtil.isChunkInMemory(world, x, z) ? ChunkSectionBlockUtil.blockType(world, x, y, z) : null;
        if (here == null || !SALVAGE_CRATE_BLOCK.equals(here.getId())) {
            return out;
        }
        ItemContainerBlock box = FloatingGiftChestUtil.ensureItemContainer(world, x, y, z);
        ItemContainer container = box == null ? null : box.getItemContainer();
        if (container != null) {
            for (short i = 0; i < container.getCapacity(); i++) {
                ItemStack stack = container.getItemStack(i);
                if (!ItemStack.isEmpty(stack)) {
                    out.add(stack.getItemId() + " x " + stack.getQuantity());
                }
            }
        }
        return out;
    }

    private static long dist2(int[] xz, int[] standard) {
        long dx = xz[0] - standard[0];
        long dz = xz[1] - standard[2];
        return dx * dx + dz * dz;
    }

    /** The cell for a crate in this column: an existing crate, or the first empty cell on solid ground near y. */
    @Nullable
    private static int[] crateCell(@Nonnull World world, int x, int z, int nearY) {
        for (int y = nearY + 6; y >= nearY - 8; y--) {
            if (ChunkSectionBlockUtil.sectionRefAt(world, x, y, z) == null || ChunkSectionBlockUtil.sectionRefAt(world, x, y - 1, z) == null) {
                continue;
            }
            BlockType here = ChunkSectionBlockUtil.blockType(world, x, y, z);
            if (here != null && SALVAGE_CRATE_BLOCK.equals(here.getId())) {
                return new int[] {x, y, z};
            }
            BlockType below = ChunkSectionBlockUtil.blockType(world, x, y - 1, z);
            boolean empty = here == null || here == BlockType.EMPTY || AssemblyObstructionUtil.isSoftClearingSkippedBlock(here);
            boolean ground = below != null && below != BlockType.EMPTY && !AssemblyObstructionUtil.isSoftClearingSkippedBlock(below)
                && below.getMaterial() == com.hypixel.hytale.protocol.BlockMaterial.Solid
                && !SALVAGE_CRATE_BLOCK.equals(below.getId());
            if (empty && ground) {
                return new int[] {x, y, z};
            }
        }
        return null;
    }

    private static void noteOwedOnLandmark(@Nonnull World world, @Nonnull OutpostRecord outpost, @Nonnull Map<String, Integer> items) {
        LandmarkRecord landmark = landmarkOf(world, outpost);
        int[] at = outpost.standardPos();
        if (landmark == null || at == null) {
            LOG.atWarning().log("Refund for %s could not be noted anywhere: %s", outpost, items);
            return;
        }
        LandmarkRegistry.edit(world, landmark.id(), edit -> {
            JsonObject data = edit.addonData(OutpostClaimService.ADDON_NAMESPACE);
            JsonObject owed = data.has(OWED) && data.get(OWED).isJsonObject() ? data.getAsJsonObject(OWED) : new JsonObject();
            JsonObject list = owed.has("items") && owed.get("items").isJsonObject() ? owed.getAsJsonObject("items") : new JsonObject();
            for (Map.Entry<String, Integer> e : items.entrySet()) {
                int have = list.has(e.getKey()) ? list.get(e.getKey()).getAsInt() : 0;
                list.addProperty(e.getKey(), have + e.getValue());
            }
            owed.add("items", list);
            com.google.gson.JsonArray pos = new com.google.gson.JsonArray();
            pos.add(at[0]);
            pos.add(at[1]);
            pos.add(at[2]);
            owed.add("at", pos);
            data.add(OWED, owed);
        });
        ModScheduler.execute(LandmarkRegistry::saveAll);
        OWED_WORLDS.add(world.getName());
    }

    /** Worlds that have a landmark with a refund waiting. */
    private static final Set<String> OWED_WORLDS = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> OWED_LOOK = new ConcurrentHashMap<>();
    private static final Map<String, Long> OWED_NEXT = new ConcurrentHashMap<>();

    /**
     * True when a landmark of this world may still hold a refund for a town that gave its outpost up from afar. A
     * world with none is looked through once a minute; otherwise it is one set lookup. World thread.
     */
    static boolean hasOwedRefund(@Nonnull World world) {
        String name = world.getName();
        long now = System.currentTimeMillis();
        // Looked for again once a minute: the landmarks of a world may load a little after its towns.
        if (!OWED_WORLDS.contains(name) && now >= OWED_LOOK.getOrDefault(name, 0L)) {
            OWED_LOOK.put(name, now + 60_000L);
            for (LandmarkRecord landmark : LandmarkRegistry.all(world)) {
                JsonObject data = landmark.addonDataView().get(OutpostClaimService.ADDON_NAMESPACE);
                if (data != null && data.has(OWED)) {
                    OWED_WORLDS.add(name);
                    break;
                }
            }
        }
        return OWED_WORLDS.contains(name);
    }

    /** A refund noted on a landmark is set down in a crate as soon as the old standard's chunk is loaded. */
    private static void deliverOwedToLandmarks(@Nonnull World world) {
        String name = world.getName();
        long now = System.currentTimeMillis();
        if (!hasOwedRefund(world) || now < OWED_NEXT.getOrDefault(name, 0L)) {
            return;
        }
        OWED_NEXT.put(name, now + 3_000L);
        boolean any = false;
        for (LandmarkRecord landmark : LandmarkRegistry.all(world)) {
            JsonObject data = landmark.addonDataView().get(OutpostClaimService.ADDON_NAMESPACE);
            if (data == null || !data.has(OWED) || !data.get(OWED).isJsonObject()) {
                continue;
            }
            JsonObject owed = data.getAsJsonObject(OWED);
            if (!owed.has("items") || !owed.has("at") || owed.getAsJsonArray("at").size() < 3) {
                continue;
            }
            any = true;
            int[] at = {owed.getAsJsonArray("at").get(0).getAsInt(), owed.getAsJsonArray("at").get(1).getAsInt(), owed.getAsJsonArray("at").get(2).getAsInt()};
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, at[0], at[2])) {
                continue;
            }
            Map<String, Integer> items = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> e : owed.getAsJsonObject("items").entrySet()) {
                items.put(e.getKey(), e.getValue().getAsInt());
            }
            LandmarkBox b = landmark.bounds();
            Map<String, Integer> left = storeInCrates(world, at,
                new PlotFootprintRecord(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()), items);
            if (left.equals(items)) {
                continue;
            }
            LandmarkRegistry.edit(world, landmark.id(), edit -> {
                JsonObject d = edit.addonData(OutpostClaimService.ADDON_NAMESPACE);
                if (left.isEmpty()) {
                    d.remove(OWED);
                } else {
                    JsonObject list = new JsonObject();
                    left.forEach(list::addProperty);
                    d.getAsJsonObject(OWED).add("items", list);
                }
            });
            ModScheduler.execute(LandmarkRegistry::saveAll);
            LOG.atInfo().log("Refund waiting at landmark %s set down in a crate (%d kinds still owed)", landmark, left.size());
        }
        if (!any) {
            OWED_WORLDS.remove(name);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Small things

    @Nonnull
    static Message outpostName(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        LandmarkRecord landmark = landmarkOf(world, outpost);
        LandmarkType type = landmark == null ? null : Landmarks.typeOf(landmark);
        return type == null ? OutpostClaimService.text("outpost.unnamed") : Message.translation(type.nameKey());
    }

    private static void tellMembers(@Nonnull World world, @Nonnull TownRecord town, @Nonnull Message message) {
        for (PlayerRef player : world.getPlayerRefs()) {
            if (town.hasMemberOrOwner(player.getUuid())) {
                player.sendMessage(message);
            }
        }
    }

    /** One line for the admin command and the logs: where the repair stands. */
    @Nonnull
    public static String describe(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        Job job = jobOf(town, outpost);
        PlotInstance plot = job == null ? plotOf(town, outpost) : job.plot();
        OutpostRecord.Repair r = job == null ? outpost.repairOrNull() : job.progress();
        if (plot == null || r == null) {
            return "no repair plot";
        }
        Runtime rt = runtime(outpost, plot);
        Scan scan = scan(world, plugin, outpost, plot);
        double rate = OutpostRepair.crewRate(workers(plugin, town, outpost));
        return String.format(Locale.ROOT,
            "job=%s plot=%s state=%s phase=%s stage=%s radius=%d pending=%s earned=%.2f spent=%d workTotal=%d crew=%s rate=%.3f/s blocker=%s "
                + "remaining=%s placedIndices=%d deposited=%s used=%s owed=%s visible=%s %s",
            job == null ? "none" : jobName(job), plot.getPlotId(), plot.getState(), r.phase(), outpost.stage(), outpost.radius(),
            outpost.pendingRadius(), r.earned, r.spent, r.workTotal,
            crewKeys(town, outpost), rate, plot.getState() == PlotInstanceState.COMPLETE ? "-" : blocker(world, plugin, town, outpost),
            scan == null ? "not loaded (" + loadedWhy(world, outpost, plot) + ")"
                : (scan.clears() + " clear + " + scan.places() + " place" + (scan.whole() ? "" : " + " + scan.unread() + " unread")),
            plot.getAssemblyPlacedBlockCount(), describe(plot.getDepositedMaterials()), r.used, r.owedItems,
            rt.wasVisible, rt.lastCatchUp);
    }

    /** Why the repair counts as not loaded right now, for the admin command. */
    @Nonnull
    private static String loadedWhy(@Nonnull World world, @Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot) {
        int[] at = outpost.standardPos();
        return "standardChunk=" + (at != null && ChunkSectionBlockUtil.isChunkInMemory(world, at[0], at[2]))
            + " footprint=" + PlotFootprintChunkUtil.isPlotFullyLoaded(world, plot)
            + " playerNear=" + (at != null && com.hexvane.aetherhaven.posting.PostingPlaceResolver.anyPlayerWithin(
                world, new Vector3d(at[0] + 0.5, at[1], at[2] + 0.5), OutpostRepair.VISIBLE_RADIUS));
    }

    @Nonnull
    private static String describe(@Nonnull List<MaterialRequirement> mats) {
        StringBuilder sb = new StringBuilder("{");
        for (MaterialRequirement m : mats) {
            sb.append(sb.length() > 1 ? ", " : "").append(m.getItemId()).append('=').append(m.getCount());
        }
        return sb.append('}').toString();
    }
}
