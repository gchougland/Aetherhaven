package com.hexvane.aetherhaven.bridge;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.placement.PlotPlacementCommit;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.pathtool.PathDebugPreviewUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.WallSegmentRecord;
import com.hexvane.aetherhaven.ui.AetherhavenLanguage;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.packets.interface_.BlockChange;
import com.hypixel.hytale.protocol.packets.player.ShowTriggerVolumePastePrefabPreview;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import java.util.ArrayList;
import java.util.List;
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
    /** The guide line from the first end: green while the player stands straight across from it, red otherwise. */
    private static final Vector3f LINE_STRAIGHT = new Vector3f(0.35f, 0.85f, 0.35f);
    private static final Vector3f LINE_CROOKED = new Vector3f(0.85f, 0.25f, 0.2f);
    private static final double LINE_THICKNESS = 0.06;
    private static final long LINE_REDRAW_MILLIS = 150L;

    /**
     * Draws the line from the marked first end to the player, so they can see whether the far bank they are about to
     * mark is straight across. Only debug shapes are sent; nothing in the world changes.
     */
    static void drawGuide(@Nonnull PlayerRef player, @Nonnull BridgeSessions.Session session, @Nonnull Vector3d at) {
        BridgeSessions.End end = session.first;
        if (end == null || session.second != null) {
            hideGuide(player, session);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - session.guideDrawnAtMillis < LINE_REDRAW_MILLIS) {
            return;
        }
        session.guideDrawnAtMillis = now;
        int bx = (int) Math.floor(at.x());
        int bz = (int) Math.floor(at.z());
        boolean straight = (bx == end.x()) != (bz == end.z());
        Vector3d from = new Vector3d(end.x() + 0.5, end.y() + 1.05, end.z() + 0.5);
        Vector3d to = new Vector3d(at.x(), at.y() + 0.1, at.z());
        PathDebugPreviewUtil.clear(player);
        PathDebugPreviewUtil.drawLine(player, from, to, straight ? LINE_STRAIGHT : LINE_CROOKED, LINE_THICKNESS);
        session.guideShown = true;
    }

    static void hideGuide(@Nonnull PlayerRef player, @Nonnull BridgeSessions.Session session) {
        if (session.guideShown) {
            PathDebugPreviewUtil.clear(player);
            session.guideShown = false;
        }
    }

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
        return refusalAt(world, towns, x, y, z, null);
    }

    /** As above, with the bridge's own plot left out of the plots it must keep clear of. */
    @Nonnull
    static BridgeObstacles.Refusal refusalAt(
        @Nonnull World world, @Nullable TownManager towns, int x, int y, int z, @Nullable UUID ownPlot
    ) {
        boolean insidePlot = towns != null && insidePlot(world, towns, x, y, z, ownPlot);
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
        return firstBlocker(world, towns, plan.cells(), null);
    }

    @Nullable
    static Blocker firstBlocker(
        @Nonnull World world, @Nullable TownManager towns, @Nonnull List<BridgePlan.Cell> cells, @Nullable UUID ownPlot
    ) {
        for (BridgePlan.Cell cell : cells) {
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, cell.x(), cell.z())) {
                continue;
            }
            BridgeObstacles.Refusal refusal = refusalAt(world, towns, cell.x(), cell.y(), cell.z(), ownPlot);
            if (refusal != BridgeObstacles.Refusal.NONE) {
                return new Blocker(refusal, cell.x(), cell.y(), cell.z());
            }
        }
        return null;
    }

    private static boolean insidePlot(
        @Nonnull World world, @Nonnull TownManager towns, int x, int y, int z, @Nullable UUID ownPlot
    ) {
        // A bridge out in the wild is filed with a town whose land it is not on: look at every bridge waiting or being built.
        for (TownRecord any : towns.allTownsAndPublicWorks()) {
            for (PlotInstance plot : any.getPlotInstances()) {
                if (plot.getBridgeSite() != null && !plot.getPlotId().equals(ownPlot) && plot.toFootprint().containsBlock(x, y, z)) {
                    return true;
                }
            }
        }
        TownRecord town = towns.findTownContainingBlock(world.getName(), x, z);
        if (town == null) {
            return false;
        }
        for (PlotInstance plot : town.getPlotInstances()) {
            if (ownPlot != null && ownPlot.equals(plot.getPlotId())) {
                continue;
            }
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
            session.preview = markerPreview(end);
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
        String cost = bill(new BridgeSite(plan, style, 1.0));
        session.plannedLength = plan.length();
        session.plannedCost = cost;
        session.plannedBlocker = blocker == null ? null : blocker.message();
        session.revision++;
        PathDebugPreviewUtil.clear(player);
        session.preview = preview(plan, a, b, part -> BlockType.getAssetMap().getIndex(style.blockId(part)), markerIndex());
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

    /** The planned bridge as a hologram, with a boundary flag standing on each marked end. */
    static ShowTriggerVolumePastePrefabPreview preview(BridgePlan plan, BridgeSessions.End a, @Nullable BridgeSessions.End b,
                                                       ToIntFunction<BridgePlan.Part> blockIndex, int markerIndex) {
        var preview = emptyPreview(a);
        List<BlockChange> changes = new ArrayList<>();
        for (BridgePlan.Cell cell : plan.cells()) {
            changes.add(new BlockChange(
                cell.x() - a.x(), cell.y() - a.y(), cell.z() - a.z(),
                blockIndex.applyAsInt(cell.part()), (byte) rotation(cell.part(), plan.alongZ())
            ));
        }
        addMarker(changes, a, a, markerIndex);
        if (b != null) {
            addMarker(changes, a, b, markerIndex);
        }
        preview.blocksChange = changes.toArray(BlockChange[]::new);
        return preview;
    }

    /** The flag the outposts mark their boundary with, shown (never placed) on a marked end. */
    static final String MARKER_BLOCK = "Aetherhaven_Boundary_Post";

    @Nonnull
    static ShowTriggerVolumePastePrefabPreview markerPreview(@Nonnull BridgeSessions.End end) {
        var preview = emptyPreview(end);
        List<BlockChange> changes = new ArrayList<>();
        addMarker(changes, end, end, markerIndex());
        preview.blocksChange = changes.toArray(BlockChange[]::new);
        return preview;
    }

    private static ShowTriggerVolumePastePrefabPreview emptyPreview(@Nonnull BridgeSessions.End origin) {
        var preview = new ShowTriggerVolumePastePrefabPreview();
        preview.position = new Vector3f(origin.x(), origin.y(), origin.z());
        preview.biomeTint = 0xffffff;
        preview.waterTint = 0xffffff;
        return preview;
    }

    static int markerIndex() {
        return BlockType.getAssetMap().getIndex(MARKER_BLOCK);
    }

    private static void addMarker(
        @Nonnull List<BlockChange> changes, @Nonnull BridgeSessions.End origin, @Nonnull BridgeSessions.End end, int id
    ) {
        if (id < 0) {
            return;
        }
        changes.add(new BlockChange(end.x() - origin.x(), end.y() + 1 - origin.y(), end.z() - origin.z(), id, (byte) RotationTuple.NONE_INDEX));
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

    /**
     * Checks everything first, then puts up the bridge's sign beside its first end. The bridge belongs to no town: any
     * player may deposit at its sign and raise it with the Building Staff. Nothing is spent here.
     */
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
            // Inside a town a bridge needs what a wall needs: a member with the right to place plots. Membership is
            // asked first: the permission alone answers yes for a stranger.
            TownRecord town = towns.findTownContainingBlock(world.getName(), cell.x(), cell.z());
            if (town != null) {
                if (!BridgeAccess.mayBuildInTown(town.hasMemberOrOwner(playerId), town.playerCanPlacePlots(playerId))) {
                    player.sendMessage(Message.translation(LANG + "noPermission"));
                    return;
                }
            }
        }
        // Every bridge belongs to no town: its sign is for anyone who passes by.
        TownRecord holder = towns.publicWorks();
        Store<EntityStore> store = ref.getStore();
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        Rotation signYaw = transform == null ? Rotation.None : cardinal(transform.getRotation().yaw());
        PlotInstance plot = fileBridge(world, towns, holder, plan, style, a, b, session.width, signYaw, playerId, store);
        if (plot == null) {
            player.sendMessage(Message.translation(LANG + "noSignSpot"));
            return;
        }
        BridgeSite site = plot.getBridgeSite();
        session.clearEnds();
        PathDebugPreviewUtil.clear(player);
        player.sendMessage(Message.translation(LANG + "signPlaced").param("materials", bill(site)));
    }

    /**
     * Puts up the sign and files the bridge with the world's public works as a plot waiting for its materials.
     *
     * @return the new plot, or null when there is no room for the sign on either bank
     */
    @Nullable
    static PlotInstance fileBridge(
        @Nonnull World world, @Nonnull TownManager towns, @Nonnull TownRecord holder, @Nonnull BridgePlan plan,
        @Nonnull BridgeStyle style, @Nonnull BridgeSessions.End a, @Nonnull BridgeSessions.End b, int width,
        @Nonnull Rotation signYaw, @Nullable UUID markedBy, @Nonnull Store<EntityStore> store
    ) {
        Vector3i sign = signSpot(world, plan, a, b, width, signYaw);
        if (sign == null) {
            return null;
        }
        UUID plotId = UUID.randomUUID();
        if (!PlotPlacementCommit.placePlotSign(world, sign.x, sign.y, sign.z, signYaw, BridgePlots.CONSTRUCTION_ID, plotId, store)) {
            return null;
        }
        PlotInstance plot = new PlotInstance(
            plotId, BridgePlots.CONSTRUCTION_ID, PlotInstanceState.BLUEPRINTING, footprint(plan, sign),
            sign.x, sign.y, sign.z, System.currentTimeMillis()
        );
        plot.setPrefabWorldPlacement(a.x(), a.y(), a.z(), Rotation.None);
        BridgeSite site = new BridgeSite(plan, style, 1.0);
        site.setMarkedBy(markedBy);
        plot.setBridgeSite(site);
        holder.addPlotInstance(plot);
        towns.updateTown(holder);
        return plot;
    }

    /** What a sign asks for, as the plot screen names it: "40 Any Wood". */
    @Nonnull
    static String bill(@Nonnull BridgeSite site) {
        List<String> parts = new ArrayList<>();
        for (MaterialRequirement line : site.materials()) {
            parts.add(line.getCount() + " " + com.hexvane.aetherhaven.ui.UiMaterialLabels.displayLabelFor(line));
        }
        return String.join(", ", parts);
    }

    private static Rotation cardinal(float yawRadians) {
        int quarter = Math.floorMod((int) Math.round(yawRadians / (Math.PI * 0.5)), 4);
        return switch (quarter) {
            case 1 -> Rotation.Ninety;
            case 2 -> Rotation.OneEighty;
            case 3 -> Rotation.TwoSeventy;
            default -> Rotation.None;
        };
    }

    /** Every cell of the bridge, and its sign. */
    @Nonnull
    private static PlotFootprintRecord footprint(@Nonnull BridgePlan plan, @Nonnull Vector3i sign) {
        int minX = sign.x, minY = sign.y, minZ = sign.z, maxX = sign.x, maxY = sign.y, maxZ = sign.z;
        for (BridgePlan.Cell cell : plan.cells()) {
            minX = Math.min(minX, cell.x());
            minY = Math.min(minY, cell.y());
            minZ = Math.min(minZ, cell.z());
            maxX = Math.max(maxX, cell.x());
            maxY = Math.max(maxY, cell.y());
            maxZ = Math.max(maxZ, cell.z());
        }
        return new PlotFootprintRecord(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Where the sign goes: on the bank beside an end, just outside the railing so it never stands on the way onto the
     * bridge. The first end is tried before the far one, and a spot a block higher or lower before giving up.
     */
    @Nullable
    private static Vector3i signSpot(
        @Nonnull World world, @Nonnull BridgePlan plan, @Nonnull BridgeSessions.End a, @Nonnull BridgeSessions.End b,
        int width, @Nonnull Rotation yaw
    ) {
        int stepX = Integer.signum(b.x() - a.x());
        int stepZ = Integer.signum(b.z() - a.z());
        int sideX = stepX == 0 ? 1 : 0;
        int sideZ = stepZ == 0 ? 1 : 0;
        int out = width / 2 + 1;
        java.util.Set<Long> taken = new java.util.HashSet<>();
        for (BridgePlan.Cell cell : plan.cells()) {
            taken.add(cellKey(cell.x(), cell.y(), cell.z()));
        }
        BridgeSessions.End[] ends = {a, b};
        // Away from the gap: behind the first end, beyond the far one.
        int[] towardLand = {-1, 1};
        for (int e = 0; e < 2; e++) {
            BridgeSessions.End end = ends[e];
            int backX = stepX * towardLand[e];
            int backZ = stepZ * towardLand[e];
            int[][] offsets = {
                {sideX * out, sideZ * out}, {-sideX * out, -sideZ * out},
                {sideX * out + backX, sideZ * out + backZ}, {-sideX * out + backX, -sideZ * out + backZ}
            };
            for (int dy : new int[] {1, 2, 0}) {
                for (int[] offset : offsets) {
                    int x = end.x() + offset[0];
                    int z = end.z() + offset[1];
                    int y = end.y() + dy;
                    if (taken.contains(cellKey(x, y, z)) || !ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
                        continue;
                    }
                    if (open(world, x, y - 1, z)) {
                        continue;
                    }
                    Vector3i spot = new Vector3i(x, y, z);
                    if (PlotPlacementCommit.canPlacePlotSign(world, spot, yaw)) {
                        return spot;
                    }
                }
            }
        }
        return null;
    }

    private static long cellKey(int x, int y, int z) {
        return (((long) x & 0x1fffff) << 42) | (((long) y & 0x1fffff) << 21) | ((long) z & 0x1fffff);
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
        joinRails(world, plan.cells());
    }

    static void joinRails(@Nonnull World world, @Nonnull List<BridgePlan.Cell> cells) {
        for (BridgePlan.Cell cell : cells) {
            if (cell.part() == BridgePlan.Part.RAIL) {
                ChunkSectionBlockUtil.performBlockUpdate(world, cell.x(), cell.y(), cell.z(), false);
            }
        }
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

    /** A translated name in this player's language, or the fallback when there is none. */
    @Nonnull
    private static String name(@Nonnull PlayerRef player, @Nullable String key, @Nonnull String fallback) {
        String text = key == null ? null : AetherhavenLanguage.message(player, key);
        return text == null || text.isBlank() ? fallback : text;
    }
}
