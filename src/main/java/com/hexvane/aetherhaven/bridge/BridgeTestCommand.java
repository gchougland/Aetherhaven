package com.hexvane.aetherhaven.bridge;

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
        return CompletableFuture.supplyAsync(() -> {
            try {
                return runWorld(world);
            } catch (RuntimeException e) {
                return "Bridge world check: FAIL at run: " + e;
            }
        }, world).handle((result, error) -> {
            report(ctx, error != null ? "Bridge world check: FAIL at run: " + error : result);
            return null;
        });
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
