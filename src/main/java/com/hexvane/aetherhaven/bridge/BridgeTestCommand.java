package com.hexvane.aetherhaven.bridge;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.construction.SiteSupplyPlanner;
import com.hexvane.aetherhaven.construction.assembly.AssemblyWorldRegistry;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyBuildStartResult;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyJob;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import org.joml.Vector3i;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * {@code /ah test bridge}. It writes to the default world and puts it back. First the plan for a 12 block span and every style's blocks. Then, in the default world,
 * high in the sky above spawn: two banks with soil, stone, grass, a log and water in the span between them. The bridge
 * must build straight through all of it and clear the water, and a bedrock block, a town block and a chest must each
 * be refused. Every block the check put there or built is taken away again at the end.
 */
final class BridgeTestCommand extends AbstractAsyncCommand {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int X0 = 8;
    private static final int Z0 = 8;
    private static final int SPAN = 13;
    private static final int GROUND_DROP = 3;

    BridgeTestCommand() {
        super("bridge", "Check the Bridge Builder plan, its blocks, and that it builds through terrain");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String planResult;
        try {
            planResult = runPlan();
        } catch (RuntimeException e) {
            planResult = "Bridge check: FAIL at run: " + e;
        }
        report(ctx, planResult);
        if (!planResult.contains("PASS")) {
            return CompletableFuture.completedFuture(null);
        }
        World world = Universe.get().getDefaultWorld();
        if (world == null) {
            report(ctx, "Bridge world check: FAIL at setup: no default world");
            return CompletableFuture.completedFuture(null);
        }
        // The test area must be in memory and ticking, even on a server nobody has joined.
        List<CompletableFuture<?>> sections = new ArrayList<>();
        for (int cy = 5; cy <= 9; cy++) {
            sections.add(world.getChunkStore().getChunkSectionReferenceAsync(0, cy, 0, GetChunkFlags.SET_TICKING));
        }
        return CompletableFuture.allOf(sections.toArray(CompletableFuture[]::new)).thenApplyAsync(ignored -> {
            try {
                return runWorld(world);
            } catch (RuntimeException e) {
                return "Bridge world check: FAIL at run: " + e;
            }
        }, world).handle((result, error) -> {
            report(ctx, error != null ? "Bridge world check: FAIL at run: " + error : result);
            return result != null && result.contains("PASS");
        }).thenCompose(passed -> !passed ? CompletableFuture.completedFuture(null) : CompletableFuture.supplyAsync(() -> {
            try {
                return runPlot(world);
            } catch (RuntimeException e) {
                return "Bridge plot check: FAIL at run: " + e;
            }
        }, world).handle((result, error) -> {
            report(ctx, error != null ? "Bridge plot check: FAIL at run: " + error : result);
            return null;
        }));
    }

    /**
     * A confirmed bridge goes through the building flow without any town: it is filed with the world's public works,
     * which no player belongs to and which owns no land. A sign with a wood or stone bill, deposits, the Build click by
     * a stranger, a job that survives being forgotten (as after a restart), and completion, which removes the plot and
     * leaves every block of the bridge in place.
     */
    @Nonnull
    private static String runPlot(@Nonnull World world) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return "Bridge plot check: FAIL at setup: no plugin";
        }
        int y = findClearHeight(world);
        if (y < 0) {
            return "Bridge plot check: FAIL at setup: no clear sky above spawn";
        }
        TownManager towns = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        UUID marker = UUID.randomUUID();
        UUID owner = UUID.randomUUID(); // a passer-by who did not mark the bridge builds it
        TownRecord town = towns.publicWorks();
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<int[]> cells = new ArrayList<>();
        StringBuilder facts = new StringBuilder();
        UUID plotId = null;
        try {
            if (!town.isPublicWorks() || towns.allTowns().contains(town) || towns.findTownForPlayerInWorld(owner) != null
                || towns.findTownContainingBlock(world.getName(), X0, Z0) == town) {
                return "Bridge plot check: FAIL at setup: the public works shows up as a town";
            }
            if (!town.playerCanManageConstructions(owner)) {
                return "Bridge plot check: FAIL at setup: a passer-by may not build public works";
            }
            for (int x = X0 - 2; x <= X0 + SPAN + 2; x++) {
                for (int z = Z0 - 3; z <= Z0 + 3; z++) {
                    put(world, cells, x, y - GROUND_DROP, z, "Soil_Dirt");
                }
            }
            for (int z = Z0 - 3; z <= Z0 + 3; z++) {
                for (int x : new int[] {X0 - 1, X0, X0 + SPAN, X0 + SPAN + 1}) {
                    put(world, cells, x, y, z, "Rock_Stone");
                    for (int dy = 1; dy <= 3; dy++) {
                        cells.add(new int[] {x, y + dy, z});
                    }
                }
            }
            BridgeSessions.End a = new BridgeSessions.End(X0, y, Z0);
            BridgeSessions.End b = new BridgeSessions.End(X0 + SPAN, y, Z0);
            BridgePlan plan = BridgePlan.plan(a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), BridgePlan.DECK_WIDTH, BridgeBuildService.terrain(world));
            for (BridgePlan.Cell cell : plan.cells()) {
                cells.add(new int[] {cell.x(), cell.y(), cell.z()});
            }
            // Something in the way for the staff to clear, and water the deck must take out.
            BridgePlan.Cell soilCell = plan.cells().stream().filter(c -> c.part() == BridgePlan.Part.DECK).findFirst().orElseThrow();
            put(world, cells, soilCell.x(), soilCell.y(), soilCell.z(), "Soil_Dirt");
            BridgePlan.Cell wetCell = plan.cells().stream()
                .filter(c -> c.part() == BridgePlan.Part.DECK && c.x() == X0 + 5 && c.z() == Z0).findFirst().orElseThrow();
            int water = Fluid.getAssetMap().getIndex("Water_Source");
            ConstructionPasteOps.applyPrefabFluidForCell(world, wetCell.x(), wetCell.y(), wetCell.z(), water, 1);
            BridgeStyle style = BridgeStyleCatalog.get().at(0);
            if (style == null) {
                return "Bridge plot check: FAIL at style: none loaded";
            }

            PlotInstance plot = BridgeBuildService.fileBridge(world, towns, town, plan, style, a, b, BridgePlan.DECK_WIDTH, Rotation.None, marker, store);
            if (plot == null) {
                return "Bridge plot check: FAIL at sign: no room for the sign beside either end";
            }
            plotId = plot.getPlotId();
            Vector3i sign = new Vector3i(plot.getSignX(), plot.getSignY(), plot.getSignZ());
            cells.add(new int[] {sign.x, sign.y, sign.z});
            if (!AetherhavenConstants.PLOT_SIGN_ITEM_ID.equals(idAt(world, sign.x, sign.y, sign.z))) {
                return "Bridge plot check: FAIL at sign: " + idAt(world, sign.x, sign.y, sign.z) + " at the sign spot";
            }
            if (plan.cells().stream().anyMatch(c -> c.x() == sign.x && c.y() == sign.y && c.z() == sign.z)) {
                return "Bridge plot check: FAIL at sign: the sign stands on the bridge";
            }
            if (!plot.getBridgeSite().mayCancel(marker) || plot.getBridgeSite().mayCancel(owner)) {
                return "Bridge plot check: FAIL at sign: only the player who marked it may take it down";
            }
            List<MaterialRequirement> bill = SiteSupplyPlanner.required(town, plugin, plot);
            if (bill.size() != 1 || !style.resourceTypeId().equals(bill.getFirst().getResourceTypeId())
                || bill.getFirst().getCount() != BridgeCost.count(plan.cells().size(), 1.0)) {
                return "Bridge plot check: FAIL at bill: " + bill.size() + " lines, expected one line of " + style.resourceTypeId();
            }
            if (PlotMaterialDepositService.allDeposited(plot, bill)) {
                return "Bridge plot check: FAIL at bill: an empty sign counts as paid";
            }
            PlotMaterialDepositService.depositFree(plot, bill.getFirst());
            if (!PlotMaterialDepositService.allDeposited(plot, bill)) {
                return "Bridge plot check: FAIL at deposit: the bill is not met after depositing it";
            }
            facts.append("Sign at ").append(sign.x).append(", ").append(sign.y).append(", ").append(sign.z)
                .append(" asks for ").append(bill.getFirst().getCount()).append(' ').append(style.resourceTypeId())
                .append(" for ").append(plan.cells().size()).append(" blocks. ");
            if (BridgePlots.blockerAtBuild(world, plot) != null) {
                return "Bridge plot check: FAIL at build: the bridge refuses its own plot";
            }

            ConstructionDefinition def = plugin.getConstructionCatalog().get(BridgePlots.CONSTRUCTION_ID);
            if (def == null) {
                return "Bridge plot check: FAIL at setup: the bridge building is not in the catalog";
            }
            Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
            IPrefabBuffer buffer = BridgePlots.bufferFor(plot, anchor);
            PlotAssemblyBuildStartResult started = PlotAssemblyService.startFromBuildClick(
                plugin, world, town, plot, sign, owner, anchor, Rotation.None, def, buffer, 0L, true
            );
            if (started != PlotAssemblyBuildStartResult.OK) {
                return "Bridge plot check: FAIL at build: " + started;
            }
            if (AetherhavenConstants.PLOT_SIGN_ITEM_ID.equals(idAt(world, sign.x, sign.y, sign.z))) {
                return "Bridge plot check: FAIL at build: the sign is still up";
            }
            // As after a restart: the job is forgotten and must come back from what the plot saved.
            AssemblyWorldRegistry.remove(world, plotId);
            PlotAssemblyJob job = PlotAssemblyService.ensureAssemblyJob(world, plugin, town, plot, store);
            if (job == null) {
                return "Bridge plot check: FAIL at reload: the job did not come back";
            }
            if (job.pendingBlocks().size() != plan.cells().size()) {
                return "Bridge plot check: FAIL at reload: " + job.pendingBlocks().size() + " blocks, expected " + plan.cells().size();
            }
            if (!PlotAssemblyService.instantCompleteJob(world, plugin, store, town, plot, job)) {
                return "Bridge plot check: FAIL at finish: the job did not complete";
            }
            if (town.findPlotById(plotId) != null) {
                return "Bridge plot check: FAIL at finish: the plot is still filed";
            }
            for (BridgePlan.Cell cell : plan.cells()) {
                String want = style.blockId(cell.part());
                String have = idAt(world, cell.x(), cell.y(), cell.z());
                if (!want.equals(have)) {
                    return "Bridge plot check: FAIL at finish: " + cell.part() + " at " + cell.x() + ", " + cell.y() + ", "
                        + cell.z() + " is " + have + ", expected " + want;
                }
            }
            int wet = fluidAt(world, wetCell.x(), wetCell.y(), wetCell.z());
            if (wet != 0) {
                return "Bridge plot check: FAIL at water: the deck cell still holds fluid " + wet;
            }
            facts.append("Built, forgotten, brought back and finished: all ").append(plan.cells().size())
                .append(" blocks in place, the soil in the way gone, no water in the deck, the plot removed. No town involved: a")
                .append(" stranger built it and only its marker could have taken it down.");
            return "Bridge plot check: PASS. " + facts;
        } finally {
            if (plotId != null) {
                AssemblyWorldRegistry.remove(world, plotId);
            }
            if (plotId != null && town.findPlotById(plotId) != null) {
                town.removePlotInstance(plotId);
                towns.updateTown(town);
            }
            Set<String> done = new LinkedHashSet<>();
            for (int[] c : cells) {
                if (done.add(c[0] + "," + c[1] + "," + c[2])) {
                    ChunkSectionBlockUtil.setBlockEmpty(world, c[0], c[1], c[2], 2);
                    clearFluidAt(world, c[0], c[1], c[2]);
                }
            }
        }
    }

    private static void report(@Nonnull CommandContext ctx, @Nonnull String line) {
        ctx.sendMessage(Message.raw(line));
        LOGGER.atInfo().log(line);
    }

    @Nonnull
    private static String runPlan() {
        // Ends 13 apart leave 12 open blocks; the ground lies four blocks under the banks.
        BridgePlan plan = BridgePlan.plan(0, 64, 0, 13, 64, 0, (x, y, z) -> y > 60);
        int deck = plan.count(BridgePlan.Part.DECK);
        int rail = plan.count(BridgePlan.Part.RAIL);
        int post = plan.count(BridgePlan.Part.POST);
        if (plan.length() != 12 || deck != 36 || rail != 24 || post != 8) {
            return "Bridge check: FAIL at plan: a 12 block span gave length " + plan.length() + ", deck " + deck
                + ", rail " + rail + ", post " + post + " (expected 12, 36, 24, 8)";
        }
        List<BridgeStyle> styles = BridgeStyleCatalog.get().all();
        if (styles.size() < 3) {
            return "Bridge check: FAIL at styles: " + styles.size() + " styles loaded, expected at least 3";
        }
        for (BridgeStyle style : styles) {
            List<String> missing = BridgeBuildService.missingBlocks(style);
            if (!missing.isEmpty()) {
                return "Bridge check: FAIL at blocks: style " + style.id() + " names unknown blocks " + missing;
            }
            for (BridgePlan.Part part : BridgePlan.Part.values()) {
                if (Item.getAssetMap().getAsset(style.blockId(part)) == null) {
                    return "Bridge check: FAIL at items: style " + style.id() + " charges unknown item " + style.blockId(part);
                }
            }
        }
        if (Item.getAssetMap().getAsset(BridgeBuilderInteraction.ITEM_ID) == null) {
            return "Bridge check: FAIL at item: " + BridgeBuilderInteraction.ITEM_ID + " is not loaded";
        }
        return "Bridge check: PASS. A 12 block span plans " + deck + " deck, " + rail + " railing and " + post
            + " post blocks; " + styles.size() + " styles, every block and item exists.";
    }

    /** Runs on the world thread. */
    @Nonnull
    private static String runWorld(@Nonnull World world) {
        for (int x = X0 - 1; x <= X0 + SPAN + 1; x++) {
            for (int z = Z0 - 2; z <= Z0 + 2; z++) {
                if (ChunkSectionBlockUtil.loadBlockChunk(world, x, z) == null) {
                    return "Bridge world check: FAIL at setup: chunk at " + x + ", " + z + " did not load";
                }
            }
        }
        int y = findClearHeight(world);
        if (y < 0) {
            return "Bridge world check: FAIL at setup: no clear sky above spawn";
        }
        List<int[]> cells = new ArrayList<>();
        StringBuilder facts = new StringBuilder();
        try {
            // Banks, and the ground the posts stand on.
            put(world, cells, X0, y, Z0, "Rock_Stone");
            put(world, cells, X0 + SPAN, y, Z0, "Rock_Stone");
            for (int x = X0; x <= X0 + SPAN; x++) {
                for (int z = Z0 - 1; z <= Z0 + 1; z++) {
                    put(world, cells, x, y - GROUND_DROP, z, "Soil_Dirt");
                }
            }
            // What used to stop a bridge: soil and stone in the deck, grass on it, a log where the railing goes,
            // and water. Deck blocks 3 to 8 of a 12 block span are lifted one by the arch.
            put(world, cells, X0 + 2, y, Z0, "Soil_Dirt");
            put(world, cells, X0 + 4, y + 1, Z0, "Rock_Stone");
            put(world, cells, X0 + 3, y, Z0 + 1, "Plant_Grass_Lush_Short");
            put(world, cells, X0 + 7, y + 2, Z0 + 1, "Wood_Oak_Trunk");
            int water = Fluid.getAssetMap().getIndex("Water_Source");
            if (water < 0) {
                return "Bridge world check: FAIL at setup: no Water_Source fluid";
            }
            ConstructionPasteOps.applyPrefabFluidForCell(world, X0 + 5, y + 1, Z0 - 1, water, 1);
            cells.add(new int[] {X0 + 5, y + 1, Z0 - 1});
            // A dig spot (a mod block the world places by itself) and a bed, a block that fills two cells.
            put(world, cells, X0 + 10, y, Z0 + 1, "Aetherhaven_Dig_Spot");
            for (int x = X0 + 7; x <= X0 + 11; x++) {
                for (int z = Z0 - 3; z <= Z0 + 1; z++) {
                    for (int dy = 0; dy <= 3; dy++) {
                        cells.add(new int[] {x, y + dy, z});
                    }
                }
            }
            put(world, cells, X0 + 9, y + 1, Z0 - 1, "Furniture_Crude_Bed");
            int bedCells = countCells(world, y, "Furniture_Crude_Bed");

            BridgePlan plan = BridgePlan.plan(X0, y, Z0, X0 + SPAN, y, Z0, BridgeBuildService.terrain(world));
            for (BridgePlan.Cell cell : plan.cells()) {
                cells.add(new int[] {cell.x(), cell.y(), cell.z()});
            }
            int posts = plan.count(BridgePlan.Part.POST);
            if (posts != 2 * (GROUND_DROP - 1) && posts != 2 * GROUND_DROP) {
                return "Bridge world check: FAIL at posts: " + posts + " post blocks, expected them to stop on the ground";
            }
            BridgeBuildService.Blocker blocker = BridgeBuildService.firstBlocker(world, null, plan);
            if (blocker != null) {
                return "Bridge world check: FAIL at terrain: refused " + blocker.refusal() + " at " + blocker.x() + ", "
                    + blocker.y() + ", " + blocker.z() + " in a span of soil, stone, grass, a log and water";
            }
            BridgeStyle style = BridgeStyleCatalog.get().at(0);
            if (style == null) {
                return "Bridge world check: FAIL at style: none loaded";
            }
            int placed = 0;
            for (BridgePlan.Cell cell : plan.cells()) {
                if (BridgeBuildService.placeCell(world, null, cell, style.blockId(cell.part()), plan.alongZ())) {
                    placed++;
                }
            }
            BridgeBuildService.joinRails(world, plan);
            for (BridgePlan.Cell cell : plan.cells()) {
                String want = style.blockId(cell.part());
                String have = idAt(world, cell.x(), cell.y(), cell.z());
                if (!want.equals(have)) {
                    return "Bridge world check: FAIL at build: " + cell.part() + " at " + cell.x() + ", " + cell.y() + ", "
                        + cell.z() + " is " + have + ", expected " + want;
                }
            }
            int fluidLeft = fluidAt(world, X0 + 5, y + 1, Z0 - 1);
            if (fluidLeft != 0) {
                return "Bridge world check: FAIL at water: the deck cell still holds fluid " + fluidLeft;
            }
            int bedLeft = countCells(world, y, "Furniture_Crude_Bed");
            if (bedLeft != 0) {
                return "Bridge world check: FAIL at bed: " + bedLeft + " cells of the bed are left after the bridge took it";
            }
            facts.append(placed).append(" of ").append(plan.cells().size())
                .append(" blocks built through soil, stone, grass, a log, water, a dig spot and a bed of ").append(bedCells)
                .append(" cells (none left); the water is gone. ");

            // What must still stop a bridge.
            String[][] protectedBlocks = {
                {"Rock_Bedrock", "UNBREAKABLE"},
                {"Aetherhaven_Strongbox_Wooden", "TOWN_BLOCK"},
                {"Furniture_Crude_Chest_Small", "HOLDS_ITEMS"}
            };
            for (int i = 0; i < protectedBlocks.length; i++) {
                int x = X0 + 1 + i;
                put(world, cells, x, y, Z0, protectedBlocks[i][0]);
                BridgeObstacles.Refusal refusal = BridgeBuildService.refusalAt(world, null, x, y, Z0);
                facts.append(protectedBlocks[i][0]).append(": ").append(refusal).append(". ");
                if (!refusal.name().equals(protectedBlocks[i][1])) {
                    return "Bridge world check: FAIL at protection: " + protectedBlocks[i][0] + " gave " + refusal
                        + ", expected " + protectedBlocks[i][1] + ". " + facts;
                }
                BridgePlan.Cell cell = new BridgePlan.Cell(x, y, Z0, BridgePlan.Part.DECK);
                if (BridgeBuildService.placeCell(world, null, cell, style.deckBlockId(), plan.alongZ())
                    || !protectedBlocks[i][0].equals(idAt(world, x, y, Z0))) {
                    return "Bridge world check: FAIL at protection: the bridge replaced " + protectedBlocks[i][0];
                }
            }
            // Every block the game has that would count as unbreakable: none may be ordinary terrain.
            List<String> unbreakable = new ArrayList<>();
            for (BlockType type : BlockType.getAssetMap().getAssetMap().values()) {
                if (type != null && type != BlockType.EMPTY && !BridgeBuildService.breakable(type) && type.getId() != null) {
                    unbreakable.add(type.getId());
                }
            }
            java.util.Collections.sort(unbreakable);
            LOGGER.atInfo().log("Bridge sweep: %d block types count as unbreakable: %s", unbreakable.size(), unbreakable);
            for (String id : unbreakable) {
                if (id.matches("(Soil|Rock|Wood|Plant)_.*") && !id.startsWith("Rock_Bedrock")) {
                    return "Bridge world check: FAIL at rules: terrain block " + id + " would count as unbreakable";
                }
            }
            facts.append(unbreakable.size()).append(" block types count as unbreakable, none of them terrain. ");
            return "Bridge world check: PASS. " + facts.toString().trim();
        } finally {
            Set<String> done = new LinkedHashSet<>();
            for (int[] c : cells) {
                if (done.add(c[0] + "," + c[1] + "," + c[2])) {
                    ChunkSectionBlockUtil.setBlockEmpty(world, c[0], c[1], c[2], 2);
                    clearFluidAt(world, c[0], c[1], c[2]);
                }
            }
        }
    }

    /** Cells of the test area holding this block, its fillers included. */
    private static int countCells(@Nonnull World world, int y, @Nonnull String id) {
        int count = 0;
        for (int x = X0 + 6; x <= X0 + 12; x++) {
            for (int z = Z0 - 4; z <= Z0 + 2; z++) {
                for (int dy = -1; dy <= 4; dy++) {
                    if (id.equals(idAt(world, x, y + dy, z))) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    /** A height where the whole test area is empty sky, or -1. */
    private static int findClearHeight(@Nonnull World world) {
        for (int y = 200; y <= 280; y += 16) {
            boolean clear = true;
            for (int x = X0 - 1; x <= X0 + SPAN + 1 && clear; x++) {
                for (int z = Z0 - 2; z <= Z0 + 2 && clear; z++) {
                    for (int dy = -GROUND_DROP - 1; dy <= 4 && clear; dy++) {
                        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y + dy, z);
                        clear = type == null || type == BlockType.EMPTY;
                    }
                }
            }
            if (clear) {
                return y;
            }
        }
        return -1;
    }

    private static void put(@Nonnull World world, @Nonnull List<int[]> cells, int x, int y, int z, @Nonnull String id) {
        cells.add(new int[] {x, y, z});
        if (!ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, id, 2)) {
            throw new IllegalStateException("could not place " + id + " at " + x + ", " + y + ", " + z);
        }
    }

    @Nullable
    private static String idAt(@Nonnull World world, int x, int y, int z) {
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type == null ? null : type.getId();
    }

    private static int fluidAt(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null) {
            return 0;
        }
        FluidSection fluids = world.getChunkStore().getStore().getComponent(section, FluidSection.getComponentType());
        return fluids == null ? 0 : fluids.getFluidId(x, y, z);
    }

    private static void clearFluidAt(@Nonnull World world, int x, int y, int z) {
        if (fluidAt(world, x, y, z) != 0) {
            ConstructionPasteOps.applyPrefabFluidForCell(world, x, y, z, 0, 0);
        }
    }
}
