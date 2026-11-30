package com.hexvane.aetherhaven.bridge;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.crafter.PatternBookPayment;
import com.hexvane.aetherhaven.pathtool.PathDebugPreviewUtil;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.WallSegmentRecord;
import com.hexvane.aetherhaven.ui.AetherhavenLanguage;
import com.hexvane.aetherhaven.warehouse.TownWarehouse;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.packets.interface_.BlockChange;
import com.hypixel.hytale.protocol.packets.player.ShowTriggerVolumePastePrefabPreview;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToIntFunction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3i;

/**
 * What the Bridge Builder does in the world. Every method runs on the world thread, handed over by
 * {@link BridgeBuilderInteraction} with {@code world.execute}, never from inside a tick system.
 */
final class BridgeBuildService {
    private static final String LANG = "aetherhaven_bridge.msg.";
    /** The block-set settings the Path Designer places its blocks with. */
    private static final int PLACE_SETTINGS = 2;
    /** How far below a pressed plant the bank is looked for. */
    private static final int MAX_PLANT_DROP = 3;
    private static final Vector3f END_COLOR = new Vector3f(1.0f, 0.78f, 0.2f);

    private BridgeBuildService() {}

    /**
     * The live world as the plan reads it, to send posts down to the ground. A cell whose chunk is not in memory
     * counts as ground. Whether the bridge may take a cell is a separate question: {@link #refusalAt}.
     */
    @Nonnull
    static BridgePlan.Terrain terrain(@Nonnull World world) {
        return (x, y, z) -> open(world, x, y, z);
    }

    static boolean open(@Nonnull World world, int x, int y, int z) {
        if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
            return false;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (type == null || type == BlockType.EMPTY) {
            return true;
        }
        return BridgeObstacles.passable(type.getId(), type.getMaterial() == BlockMaterial.Solid);
    }

    /** A cell of a plan that must not be built through, and why. */
    record Blocker(@Nonnull BridgeObstacles.Refusal refusal, int x, int y, int z) {
        @Nonnull
        Message message() {
            return Message.translation(LANG + BridgeObstacles.messageKey(refusal))
                .param("x", Integer.toString(x))
                .param("y", Integer.toString(y))
                .param("z", Integer.toString(z));
        }
    }

    /**
     * Whether the bridge may take this cell. Terrain, plants, water and loose blocks are built through; see
     * {@link BridgeObstacles} for what is refused. A cell of a block that fills several cells is judged by that
     * block. With no town manager, plot footprints are not looked at.
     */
    @Nonnull
    static BridgeObstacles.Refusal refusalAt(@Nonnull World world, @Nullable TownManager towns, int x, int y, int z) {
        boolean insidePlot = towns != null && insidePlot(world, towns, x, y, z);
        Vector3i main = mainCell(world, x, y, z);
        BlockType type = ChunkSectionBlockUtil.blockType(world, main.x(), main.y(), main.z());
        if (type == null) {
            // Not a block this game knows: leave it alone.
            return BridgeObstacles.refusal("Unknown", false, false, insidePlot);
        }
        if (type == BlockType.EMPTY) {
            return BridgeObstacles.refusal(null, true, false, insidePlot);
        }
        return BridgeObstacles.refusal(
            type.getId(), breakable(type), holdsItems(world, type, main.x(), main.y(), main.z()), insidePlot
        );
    }

    /**
     * Whether the game lets this block be removed at all. Only a solid block with no way to be gathered counts as
     * unbreakable (bedrock, barriers). Soft wild things without one (roots, trash, a dead fish) and fluid blocks are
     * terrain like any other.
     */
    static boolean breakable(@Nonnull BlockType type) {
        String id = type.getId();
        return type.getGathering() != null || type.getMaterial() != BlockMaterial.Solid || (id != null && id.startsWith("Fluid_"));
    }

    /** The first cell of the plan the bridge may not take, or null when it may take them all. */
    @Nullable
    static Blocker firstBlocker(@Nonnull World world, @Nullable TownManager towns, @Nonnull BridgePlan plan) {
        for (BridgePlan.Cell cell : plan.cells()) {
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, cell.x(), cell.z())) {
                continue;
            }
            BridgeObstacles.Refusal refusal = refusalAt(world, towns, cell.x(), cell.y(), cell.z());
            if (refusal != BridgeObstacles.Refusal.NONE) {
                return new Blocker(refusal, cell.x(), cell.y(), cell.z());
            }
        }
        return null;
    }

    private static boolean insidePlot(@Nonnull World world, @Nonnull TownManager towns, int x, int y, int z) {
        TownRecord town = towns.findTownContainingBlock(world.getName(), x, z);
        if (town == null) {
            return false;
        }
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot.toFootprint().containsBlock(x, y, z)) {
                return true;
            }
        }
        for (WallSegmentRecord wall : town.getWallSegments()) {
            if (wall.toFootprint().containsBlock(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /** The cell a block that fills several cells is stored in; the cell itself for any other block. */
    @Nonnull
    private static Vector3i mainCell(@Nonnull World world, int x, int y, int z) {
        int filler = ChunkSectionBlockUtil.filler(world, x, y, z);
        if (filler == FillerBlockUtil.NO_FILLER) {
            return new Vector3i(x, y, z);
        }
        return new Vector3i(
            x - FillerBlockUtil.unpackX(filler), y - FillerBlockUtil.unpackY(filler), z - FillerBlockUtil.unpackZ(filler)
        );
    }

    /** A chest, barrel or any block whose kind keeps an inventory, whether or not its inventory exists yet. */
    private static boolean holdsItems(@Nonnull World world, @Nonnull BlockType type, int x, int y, int z) {
        Holder<ChunkStore> template = type.getBlockEntity();
        if (template != null && template.getComponent(ItemContainerBlock.getComponentType()) != null) {
            return true;
        }
        Ref<ChunkStore> block = ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z);
        return block != null && block.isValid()
            && world.getChunkStore().getStore().getComponent(block, ItemContainerBlock.getComponentType()) != null;
    }

    private static int rotation(BridgePlan.Part part, boolean alongZ) {
        return part == BridgePlan.Part.RAIL && alongZ
            ? RotationTuple.index(Rotation.Ninety, Rotation.None, Rotation.None)
            : RotationTuple.NONE_INDEX;
    }

    /**
     * Puts one bridge block in, taking the place of whatever was there unless it is protected. A block that fills
     * several cells is taken out whole first, so no stray part of it is left behind.
     *
     * @return whether the block went in
     */
    static boolean placeCell(
        @Nonnull World world, @Nullable TownManager towns, @Nonnull BridgePlan.Cell cell, @Nonnull String blockId, boolean alongZ
    ) {
        int x = cell.x();
        int y = cell.y();
        int z = cell.z();
        // The world may have changed since the check: never take what has become protected meanwhile.
        if (refusalAt(world, towns, x, y, z) != BridgeObstacles.Refusal.NONE) {
            return false;
        }
        BlockType there = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (there != null && there != BlockType.EMPTY) {
            Vector3i main = mainCell(world, x, y, z);
            ChunkSectionBlockUtil.setBlockEmpty(world, main.x(), main.y(), main.z(), PLACE_SETTINGS);
        }
        boolean placed = ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, blockId, rotation(cell.part(), alongZ), PLACE_SETTINGS);
        if (placed && cell.part() != BridgePlan.Part.RAIL) {
            clearFluid(world, x, y, z);
        }
        return placed;
    }

    static void markEnd(
        @Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nullable Vector3i pressed
    ) {
        BridgeSessions.Session session = BridgeSessions.of(player.getUuid());
        if (session.isBuilding()) {
            player.sendMessage(Message.translation(LANG + "busy"));
            return;
        }
        if (pressed == null || !ChunkSectionBlockUtil.isChunkInMemory(world, pressed.x(), pressed.z())) {
            player.sendMessage(Message.translation(LANG + "lookAtBlock"));
            return;
        }
        // The pressed block comes from the client: it has to be within the tool's reach of where the player stands.
        TransformComponent at = ref.isValid() ? ref.getStore().getComponent(ref, TransformComponent.getComponentType()) : null;
        Vector3d stand = at == null ? null : new Vector3d(at.getPosition());
        if (stand == null
            || !BridgeAccess.withinMarkDistance(stand.x(), stand.y(), stand.z(), pressed.x(), pressed.y(), pressed.z())) {
            player.sendMessage(Message.translation(LANG + "lookAtBlock"));
            return;
        }
        // Pressing on grass or a flower means the ground it grows on.
        int y = pressed.y();
        for (int drop = 0; drop < MAX_PLANT_DROP && open(world, pressed.x(), y, pressed.z()); drop++) {
            y--;
        }
        if (open(world, pressed.x(), y, pressed.z())) {
            player.sendMessage(Message.translation(LANG + "lookAtBlock"));
            return;
        }
        BridgeSessions.End end = new BridgeSessions.End(pressed.x(), y, pressed.z());
        if (!world.getName().equals(session.worldName)) {
            session.clearEnds();
            session.worldName = world.getName();
        }
        if (session.first == null || session.second != null) {
            session.first = end;
            session.second = null;
            session.clearPlan();
            PathDebugPreviewUtil.clear(player);
            PathDebugPreviewUtil.drawPlannedBlock(player, end.x(), end.y(), end.z(), END_COLOR, world);
            player.sendMessage(Message.translation(LANG + "firstEnd"));
            return;
        }
        BridgeSessions.End first = session.first;
        BridgeSpanRules.Verdict verdict = BridgeSpanRules.check(first.x(), first.y(), first.z(), end.x(), end.y(), end.z());
        if (verdict != BridgeSpanRules.Verdict.OK) {
            player.sendMessage(refusal(verdict));
            return;
        }
        session.second = end;
        showPlan(world, player, session);
    }

    @Nonnull
    private static Message refusal(@Nonnull BridgeSpanRules.Verdict verdict) {
        return switch (verdict) {
            case NOT_STRAIGHT -> Message.translation(LANG + "notStraight");
            case TOO_SHORT -> Message.translation(LANG + "tooShort").param("min", Integer.toString(BridgeSpanRules.MIN_LENGTH));
            case TOO_LONG -> Message.translation(LANG + "tooLong").param("max", Integer.toString(BridgeSpanRules.MAX_LENGTH));
            case TOO_STEEP -> Message.translation(LANG + "tooSteep").param("max", Integer.toString(BridgeSpanRules.MAX_RISE));
            case OK -> Message.translation(LANG + "firstEnd");
        };
    }

    /** Tells the player what a confirm would build and what it costs, and assembles the hologram from that same plan. */
    private static void showPlan(@Nonnull World world, @Nonnull PlayerRef player, @Nonnull BridgeSessions.Session session) {
        BridgeSessions.End a = session.first;
        BridgeSessions.End b = session.second;
        BridgeStyle style = BridgeStyleCatalog.get().at(session.styleIndex);
        if (a == null || b == null) {
            return;
        }
        if (style == null || !blocksExist(style)) {
            session.clearPlan();
            player.sendMessage(Message.translation(LANG + "noStyles"));
            return;
        }
        BridgePlan plan = BridgePlan.plan(a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), session.width, terrain(world));
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager towns = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Blocker blocker = firstBlocker(world, towns, plan);
        String cost = materials(player, plan.materials(style));
        session.plannedLength = plan.length();
        session.plannedCost = cost;
        session.plannedBlocker = blocker == null ? null : blocker.message();
        session.revision++;
        PathDebugPreviewUtil.clear(player);
        session.preview = preview(plan, a, part -> BlockType.getAssetMap().getIndex(style.blockId(part)));
        player.sendMessage(Message.translation(LANG + "planned")
            .param("length", Integer.toString(plan.length()))
            .param("style", name(player, style.nameLangKey(), style.id()))
            .param("materials", cost));
        if (blocker != null) {
            player.sendMessage(blocker.message());
        } else {
            player.sendMessage(Message.translation(LANG + "plannedHint"));
        }
    }

    static ShowTriggerVolumePastePrefabPreview preview(BridgePlan plan, BridgeSessions.End a,
                                                       ToIntFunction<BridgePlan.Part> blockIndex) {
        var preview = new ShowTriggerVolumePastePrefabPreview();
        preview.position = new Vector3f(a.x(), a.y(), a.z());
        preview.biomeTint = 0xffffff;
        preview.waterTint = 0xffffff;
        preview.blocksChange = plan.cells().stream().map(cell -> new BlockChange(
            cell.x() - a.x(), cell.y() - a.y(), cell.z() - a.z(),
            blockIndex.applyAsInt(cell.part()), (byte) rotation(cell.part(), plan.alongZ())
        )).toArray(BlockChange[]::new);
        return preview;
    }

    static void cancel(@Nonnull PlayerRef player) {
        BridgeSessions.Session session = BridgeSessions.of(player.getUuid());
        if (session.isBuilding()) {
            player.sendMessage(Message.translation(LANG + "busy"));
            return;
        }
        boolean had = session.first != null;
        session.clearEnds();
        PathDebugPreviewUtil.clear(player);
        player.sendMessage(Message.translation(LANG + (had ? "cancelled" : "nothingMarked")));
    }

    static void nextWidth(@Nonnull World world, @Nonnull PlayerRef player) {
        BridgeSessions.Session session = BridgeSessions.of(player.getUuid());
        if (session.isBuilding()) {
            return;
        }
        session.width = session.width == BridgePlan.MAX_WIDTH ? BridgePlan.DECK_WIDTH : session.width + 1;
        session.revision++;
        if (session.second != null && world.getName().equals(session.worldName)) {
            showPlan(world, player, session);
        }
    }

    static void nextStyle(@Nonnull World world, @Nonnull PlayerRef player) {
        BridgeSessions.Session session = BridgeSessions.of(player.getUuid());
        if (session.isBuilding()) {
            player.sendMessage(Message.translation(LANG + "busy"));
            return;
        }
        int count = BridgeStyleCatalog.get().all().size();
        if (count == 0) {
            player.sendMessage(Message.translation(LANG + "noStyles"));
            return;
        }
        session.styleIndex = Math.floorMod(session.styleIndex + 1, count);
        session.revision++;
        BridgeStyle style = BridgeStyleCatalog.get().at(session.styleIndex);
        if (style == null) {
            return;
        }
        player.sendMessage(Message.translation(LANG + "style").param("style", name(player, style.nameLangKey(), style.id())));
        if (session.second != null && world.getName().equals(session.worldName)) {
            showPlan(world, player, session);
        }
    }

    /** Checks everything first, then takes the materials, then places the blocks. A refusal costs nothing. */
    static void confirm(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player) {
        UUID playerId = player.getUuid();
        BridgeSessions.Session session = BridgeSessions.of(playerId);
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !ref.isValid()) {
            return;
        }
        if (session.isBuilding()) {
            player.sendMessage(Message.translation(LANG + "busy"));
            return;
        }
        BridgeSessions.End a = session.first;
        BridgeSessions.End b = session.second;
        if (a == null || b == null || !world.getName().equals(session.worldName)) {
            player.sendMessage(Message.translation(LANG + "needBothEnds"));
            return;
        }
        BridgeStyle style = BridgeStyleCatalog.get().at(session.styleIndex);
        if (style == null || !blocksExist(style)) {
            player.sendMessage(Message.translation(LANG + "noStyles"));
            return;
        }
        BridgePlan plan = BridgePlan.plan(a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), session.width, terrain(world));
        TownManager towns = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord bridgeTown = null;
        for (BridgePlan.Cell cell : plan.cells()) {
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, cell.x(), cell.z())) {
                player.sendMessage(Message.translation(LANG + "tooFar"));
                return;
            }
            BridgeObstacles.Refusal refusal = refusalAt(world, towns, cell.x(), cell.y(), cell.z());
            if (refusal != BridgeObstacles.Refusal.NONE) {
                player.sendMessage(new Blocker(refusal, cell.x(), cell.y(), cell.z()).message());
                return;
            }
            // Inside a town a bridge needs what a wall needs: a member with the right to place plots. In the wild
            // anyone may build. Membership is asked first: the permission alone answers yes for a stranger.
            TownRecord town = towns.findTownContainingBlock(world.getName(), cell.x(), cell.z());
            if (town != null) {
                if (!BridgeAccess.mayBuildInTown(town.hasMemberOrOwner(playerId), town.playerCanPlacePlots(playerId))) {
                    player.sendMessage(Message.translation(LANG + "noPermission"));
                    return;
                }
                if (bridgeTown == null) {
                    bridgeTown = town;
                }
            }
        }
        Store<EntityStore> store = ref.getStore();
        Player playerEntity = store.getComponent(ref, Player.getComponentType());
        boolean free = playerEntity != null && playerEntity.getGameMode() == GameMode.Creative;
        Map<String, Integer> cost = plan.materials(style);
        if (!free) {
            ItemContainer pack = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            if (pack == null) {
                return;
            }
            // The pack first, then the stores of the town the bridge stands in, when the player may open them.
            TownWarehouse stock = PatternBookPayment.stockFor(bridgeTown, playerId);
            Map<String, Integer> missing = new LinkedHashMap<>();
            for (Map.Entry<String, Integer> part : cost.entrySet()) {
                long have = PatternBookPayment.available(pack, stock, part.getKey());
                if (have < part.getValue()) {
                    missing.put(part.getKey(), (int) (part.getValue() - have));
                }
            }
            if (!missing.isEmpty()) {
                player.sendMessage(Message.translation(LANG + "missing").param("materials", materials(player, missing)));
                return;
            }
            if (!PatternBookPayment.pay(pack, stock, cost)) {
                player.sendMessage(Message.translation(LANG + "payFailed"));
                return;
            }
            if (stock != null && bridgeTown != null) {
                // Save what was taken from the town's stores, as every other payer from the warehouse does.
                towns.updateTown(bridgeTown);
            }
        }
        session.startBuilding();
        Job job = new Job(world, towns, ref, player, session, plan, style, bridgeTown == null ? null : bridgeTown.getTownId(), !free);
        placeBatch(job, 0);
    }

    /** One bridge being placed. {@code skipped} collects blocks that could not go in after all, by item id. */
    private record Job(
        @Nonnull World world,
        @Nonnull TownManager towns,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef player,
        @Nonnull BridgeSessions.Session session,
        @Nonnull BridgePlan plan,
        @Nonnull BridgeStyle style,
        @Nullable UUID townId,
        boolean charged,
        @Nonnull Map<String, Integer> skipped
    ) {
        Job(
            World world, TownManager towns, Ref<EntityStore> ref, PlayerRef player, BridgeSessions.Session session,
            BridgePlan plan, BridgeStyle style, UUID townId, boolean charged
        ) {
            this(world, towns, ref, player, session, plan, style, townId, charged, new LinkedHashMap<>());
        }
    }

    private static void placeBatch(@Nonnull Job job, int from) {
        List<BridgePlan.Cell> cells = job.plan().cells();
        // The whole bridge goes in within the one world task that took the payment, so a player
        // who leaves or a server that stops cannot be left with paid blocks that were never placed.
        int to = cells.size();
        try {
            for (int i = from; i < to; i++) {
                BridgePlan.Cell cell = cells.get(i);
                String blockId = job.style().blockId(cell.part());
                if (!placeCell(job.world(), job.towns(), cell, blockId, job.plan().alongZ())) {
                    job.skipped().merge(blockId, 1, Integer::sum);
                }
            }
        } catch (RuntimeException e) {
            job.session().stopBuilding();
            throw e;
        }
        if (to < cells.size()) {
            job.world().execute(() -> placeBatch(job, to));
        } else {
            finish(job);
        }
    }

    /**
     * Takes the water out of a cell a full block now fills, the way the plot clearing code empties a cell
     * ({@code PrefabFootprintClearUtil}). Railings are thin and keep the water around them.
     */
    private static void clearFluid(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null || !section.isValid()) {
            return;
        }
        FluidSection fluids = world.getChunkStore().getStore().ensureAndGetComponent(section, FluidSection.getComponentType());
        fluids.setFluid(x, y, z, 0, (byte) 0);
    }

    /** Fences and walls join their neighbours when the cells around them are updated. */
    static void joinRails(@Nonnull World world, @Nonnull BridgePlan plan) {
        for (BridgePlan.Cell cell : plan.cells()) {
            if (cell.part() == BridgePlan.Part.RAIL) {
                ChunkSectionBlockUtil.performBlockUpdate(world, cell.x(), cell.y(), cell.z(), false);
            }
        }
    }

    private static void finish(@Nonnull Job job) {
        job.session().stopBuilding();
        job.session().clearEnds();
        joinRails(job.world(), job.plan());
        if (job.charged() && !job.skipped().isEmpty() && job.ref().isValid()) {
            Store<EntityStore> store = job.ref().getStore();
            Player playerEntity = store.getComponent(job.ref(), Player.getComponentType());
            TransformComponent transform = store.getComponent(job.ref(), TransformComponent.getComponentType());
            if (playerEntity != null && transform != null) {
                // What does not fit in the pack is dropped at the player's feet, so a paid block is never lost.
                List<ItemStack> refund = new ArrayList<>();
                for (Map.Entry<String, Integer> part : job.skipped().entrySet()) {
                    refund.add(new ItemStack(part.getKey(), part.getValue()));
                }
                PlotMaterialDepositService.refundItemStacksToPlayer(
                    playerEntity, job.ref(), store, refund, new Vector3d(transform.getPosition())
                );
            }
        }
        PathDebugPreviewUtil.clear(job.player());
        job.player().sendMessage(Message.translation(LANG + "built").param("length", Integer.toString(job.plan().length())));
        CuriosityEvents.post(
            CuriosityEvents.BRIDGE_BUILT,
            job.townId(),
            job.player().getUuid(),
            Map.of("length", Integer.toString(job.plan().length()))
        );
    }

    static boolean blocksExist(@Nonnull BridgeStyle style) {
        return missingBlocks(style).isEmpty();
    }

    /** Block ids of a style that this game does not have. */
    @Nonnull
    static List<String> missingBlocks(@Nonnull BridgeStyle style) {
        List<String> missing = new ArrayList<>();
        for (BridgePlan.Part part : BridgePlan.Part.values()) {
            String id = style.blockId(part);
            if (BlockType.getAssetMap().getIndex(id) < 0 || BlockType.getAssetMap().getAsset(id) == null) {
                missing.add(id);
            }
        }
        return missing;
    }

    @Nonnull
    private static String materials(@Nonnull PlayerRef player, @Nonnull Map<String, Integer> cost) {
        List<String> parts = new ArrayList<>(cost.size());
        for (Map.Entry<String, Integer> part : cost.entrySet()) {
            Item item = Item.getAssetMap().getAsset(part.getKey());
            String key = item == null ? null : item.getTranslationKey();
            parts.add(part.getValue() + " " + name(player, key, part.getKey()));
        }
        return String.join(", ", parts);
    }

    /** A translated name in this player's language, or the fallback when there is none. */
    @Nonnull
    private static String name(@Nonnull PlayerRef player, @Nullable String key, @Nonnull String fallback) {
        String text = key == null ? null : AetherhavenLanguage.message(player, key);
        return text == null || text.isBlank() ? fallback : text;
    }
}
