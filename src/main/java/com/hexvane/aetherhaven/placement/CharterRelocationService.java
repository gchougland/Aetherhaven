package com.hexvane.aetherhaven.placement;

import com.hexvane.aetherhaven.pathtool.PathCementService;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.map.TownMapMarkerCache;
import com.hexvane.aetherhaven.plot.CharterBlock;
import com.hexvane.aetherhaven.plot.PlotBlockRotationUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import org.joml.Vector3i;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockEntity;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class CharterRelocationService {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Bit 2 skips automatic block-entity attachment in {@code placeBlock}; we attach explicitly. */
    private static final int PLACE_SETTINGS = 10;
    private static final int BREAK_SETTINGS = 10;

    public enum LinkRepairResult {
        ALREADY_OK,
        RELINKED,
        PLACED,
        SKIPPED_CHUNK_UNLOADED,
        FAILED_BLOCKED,
        FAILED
    }

    private CharterRelocationService() {}

    public static boolean tryCommit(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull CharterRelocationSession session,
        @Nonnull UUID playerUuid
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return false;
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.getTown(session.getTownId());
        if (town == null) {
            sendError(store, ref, "Town not found.");
            return false;
        }
        if (!world.getName().equals(town.getWorldName())) {
            sendError(store, ref, "Town is not in this world.");
            return false;
        }
        if (!town.isOwner(playerUuid)) {
            sendError(store, ref, "Only the town owner can move the charter.");
            return false;
        }
        Vector3i a = session.getAnchor();
        int ox = town.getCharterX();
        int oy = town.getCharterY();
        int oz = town.getCharterZ();
        int deltaCx = ChunkUtil.chunkCoordinate(a.x) - ChunkUtil.chunkCoordinate(ox);
        int deltaCz = ChunkUtil.chunkCoordinate(a.z) - ChunkUtil.chunkCoordinate(oz);
        if (a.x == ox && a.y == oy && a.z == oz) {
            sendError(store, ref, "Choose a different block than the current charter position.");
            return false;
        }
        PlotInstance outside = tm.firstPlotOutsideAfterClaimShift(town, deltaCx, deltaCz);
        if (outside != null) {
            sendError(
                store,
                ref,
                "Moving the charter here would leave " + describe(outside) + " outside your territory. Try a position closer to it."
            );
            return false;
        }
        TownRecord overlap = tm.findTerritoryOverlapAfterClaimShift(town, deltaCx, deltaCz);
        if (overlap != null) {
            sendError(
                store,
                ref,
                "Too close to "
                    + overlap.getDisplayName()
                    + ". Your town border would overlap theirs."
            );
            return false;
        }
        if (!isReplaceableForCharter(world, a.x, a.y, a.z)) {
            sendError(store, ref, "That spot is blocked. Choose an empty or replaceable block for the charter.");
            return false;
        }
        if (CharterFootprintGuard.charterInsideAnyPlot(town, a.x, a.y, a.z)) {
            sendError(store, ref, "That spot is inside a building plot. Choose a spot outside your buildings.");
            return false;
        }
        WorldChunk chunk = ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(a.x, a.z));
        if (chunk == null) {
            sendError(store, ref, "Chunk not loaded for that position.");
            return false;
        }
        Rotation yaw = session.getBlockHorizontalRotation();
        if (!placeAndLinkCharter(world, chunk, a.x, a.y, a.z, yaw, town.getTownId().toString())) {
            sendError(store, ref, "Charter block failed to link (see server log).");
            return false;
        }

        ChunkSectionBlockUtil.breakBlock(world, ox, oy, oz, BREAK_SETTINGS);

        TownTerritoryClaims.shiftAllClaims(town, deltaCx, deltaCz);
        town.setCharterPosition(a.x, a.y, a.z);
        tm.updateTown(town);
        TownMapMarkerCache.scheduleRebuild(world);

        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        if (pr != null) {
            pr.sendMessage(Message.translation("aetherhaven_ui_town.aetherhaven.ui.chartertown.charterMoved"));
        }
        return true;
    }

    /**
     * Restore a missing or unlinked charter block at the {@link TownRecord}'s saved charter coordinates only (owner or
     * {@link com.hexvane.aetherhaven.AetherhavenConstants#PERMISSION_TOWN_ADMIN} / creative). One exception: when a
     * building was put over the old spot, the charter goes to the nearest free spot beside it. Otherwise does not change charter
     * position or territory ÃƒÆ’Ã‚Â¢ÃƒÂ¢Ã¢â‚¬Å¡Ã‚Â¬ÃƒÂ¢Ã¢â€šÂ¬Ã‚Â use the charter UI relocation flow to move the anchor.
     */
    public static boolean tryReplaceCharter(
        @Nonnull World world,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull Rotation horizontalYaw,
        @Nonnull UUID actorUuid,
        boolean actorMayBypassOwnership,
        @Nullable PlayerRef feedback
    ) {
        if (!town.isOwner(actorUuid) && !actorMayBypassOwnership) {
            sendReplaceMsg(feedback, "aetherhaven_town.aetherhaven.town.charterReplace.notOwner");
            return false;
        }
        if (!world.getName().equals(town.getWorldName())) {
            sendReplaceMsg(feedback, "aetherhaven_town.aetherhaven.town.charterReplace.wrongWorld");
            return false;
        }

        LinkRepairResult result = repairCharterLink(world, town, horizontalYaw);
        if ((result == LinkRepairResult.FAILED || result == LinkRepairResult.FAILED_BLOCKED) && builtOver(world, town)) {
            // A building now stands where the charter was: put the charter back at the nearest free spot instead.
            return replaceBesideBuilding(world, tm, town, horizontalYaw, feedback);
        }
        return switch (result) {
            case ALREADY_OK -> {
                sendReplaceMsg(feedback, "aetherhaven_town.aetherhaven.town.charterReplace.alreadyOk");
                yield true;
            }
            case RELINKED, PLACED -> {
                tm.updateTown(town);
                sendReplaceDone(feedback, town);
                yield true;
            }
            case SKIPPED_CHUNK_UNLOADED -> {
                sendReplaceMsg(feedback, "aetherhaven_town.aetherhaven.town.charterReplace.chunkNotLoaded");
                yield false;
            }
            case FAILED_BLOCKED -> {
                sendReplaceMsg(feedback, "aetherhaven_town.aetherhaven.town.charterReplace.clearFirst");
                yield false;
            }
            case FAILED -> {
                sendReplaceMsg(feedback, "aetherhaven_town.aetherhaven.town.charterReplace.linkFailed");
                yield false;
            }
        };
    }

    /** How far, in blocks, the replace command looks for a free spot when a building covers the old one. */
    static final int REPLACE_SEARCH_RADIUS = 10;
    static final int REPLACE_SEARCH_HEIGHT = 4;
    /** Upper bound when the covering building is large. */
    static final int REPLACE_SEARCH_MAX_RADIUS = 48;
    /** How far below the old spot the search may go to reach the ground beside a tall building. */
    static final int REPLACE_SEARCH_MAX_DROP = 24;

    /**
     * True when the saved charter spot cannot take the charter because something was built over it: the spot is
     * inside a plot, or a block stands in the cells the charter's tall model needs above its own cell.
     */
    private static boolean builtOver(@Nonnull World world, @Nonnull TownRecord town) {
        if (world.isInThread()) {
            return builtOverOnWorldThread(world, town);
        }
        return CompletableFuture.supplyAsync(() -> builtOverOnWorldThread(world, town), world).join();
    }

    private static boolean builtOverOnWorldThread(@Nonnull World world, @Nonnull TownRecord town) {
        int cx = town.getCharterX();
        int cy = town.getCharterY();
        int cz = town.getCharterZ();
        BlockType at = ChunkSectionBlockUtil.blockType(world, cx, cy, cz);
        if (at != null && AetherhavenConstants.CHARTER_BLOCK_TYPE_ID.equals(at.getId())) {
            return false;
        }
        if (CharterFootprintGuard.charterInsideAnyPlot(town, cx, cy, cz)) {
            return true;
        }
        for (int dy = 1; dy < CharterFootprintGuard.CHARTER_HEIGHT; dy++) {
            if (!isReplaceableForCharter(world, cx, cy + dy, cz)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Places the charter at the free spot nearest its old one (same chunk first, so the territory stays as it is) and
     * moves the town's charter position there. A spot in another chunk shifts the territory exactly as moving the
     * charter does, with the same checks.
     */
    private static boolean replaceBesideBuilding(
        @Nonnull World world,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull Rotation horizontalYaw,
        @Nullable PlayerRef feedback
    ) {
        int[] placed = world.isInThread()
            ? replaceBesideBuildingOnWorldThread(world, tm, town, horizontalYaw)
            : CompletableFuture.supplyAsync(() -> replaceBesideBuildingOnWorldThread(world, tm, town, horizontalYaw), world).join();
        if (placed == null) {
            LOGGER.atWarning().log(
                "Charter replace: the old spot %s,%s,%s is built over and no free spot was found nearby (town %s)",
                town.getCharterX(), town.getCharterY(), town.getCharterZ(), town.getTownId()
            );
            sendReplaceMsg(feedback, "aetherhaven_town.aetherhaven.town.charterReplace.noFreeSpot");
            return false;
        }
        tm.updateTown(town);
        TownMapMarkerCache.scheduleRebuild(world);
        if (feedback != null) {
            feedback.sendMessage(
                Message.translation("aetherhaven_town.aetherhaven.town.charterReplace.movedBeside")
                    .param("town", town.getDisplayName())
                    .param("x", String.valueOf(placed[0]))
                    .param("y", String.valueOf(placed[1]))
                    .param("z", String.valueOf(placed[2]))
            );
        }
        return true;
    }

    @Nullable
    private static int[] replaceBesideBuildingOnWorldThread(
        @Nonnull World world, @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull Rotation horizontalYaw
    ) {
        int ox = town.getCharterX();
        int oy = town.getCharterY();
        int oz = town.getCharterZ();
        int oldChunkX = ChunkUtil.chunkCoordinate(ox);
        int oldChunkZ = ChunkUtil.chunkCoordinate(oz);
        // Far enough to step out of whatever building covers the old spot, whatever its size.
        int radius = REPLACE_SEARCH_RADIUS;
        int lowY = oy - REPLACE_SEARCH_HEIGHT;
        for (PlotInstance plot : town.getPlotInstances()) {
            PlotFootprintRecord fp = plot == null ? null : plot.toFootprint();
            if (fp != null && CharterFootprintGuard.boxCoversCharter(fp, ox, oy, oz)) {
                int out = Math.max(Math.max(ox - fp.getMinX(), fp.getMaxX() - ox), Math.max(oz - fp.getMinZ(), fp.getMaxZ() - oz));
                radius = Math.max(radius, Math.min(REPLACE_SEARCH_MAX_RADIUS, out + 3));
                // The ground beside a building is near its lowest layer, wherever the old spot was inside it.
                lowY = Math.min(lowY, Math.max(oy - REPLACE_SEARCH_MAX_DROP, fp.getMinY() - REPLACE_SEARCH_HEIGHT));
            }
        }
        List<int[]> candidates = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int y = lowY; y <= oy + REPLACE_SEARCH_HEIGHT; y++) {
                    candidates.add(new int[] {ox + dx, y, oz + dz});
                }
            }
        }
        candidates.sort(
            Comparator.<int[]>comparingInt(
                    c -> ChunkUtil.chunkCoordinate(c[0]) == oldChunkX && ChunkUtil.chunkCoordinate(c[2]) == oldChunkZ ? 0 : 1
                )
                .thenComparingInt(c -> (c[0] - ox) * (c[0] - ox) + (c[2] - oz) * (c[2] - oz) + 2 * (c[1] - oy) * (c[1] - oy))
        );
        String townIdStr = town.getTownId().toString();
        for (int[] c : candidates) {
            if (!charterFitsAt(world, town, tm, c[0], c[1], c[2])) {
                continue;
            }
            int deltaCx = ChunkUtil.chunkCoordinate(c[0]) - oldChunkX;
            int deltaCz = ChunkUtil.chunkCoordinate(c[2]) - oldChunkZ;
            boolean shifts = deltaCx != 0 || deltaCz != 0;
            if (shifts
                && (!tm.allPlotFootprintsFitAfterClaimShift(town, deltaCx, deltaCz)
                    || tm.findTerritoryOverlapAfterClaimShift(town, deltaCx, deltaCz) != null)) {
                continue;
            }
            WorldChunk chunk = ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(c[0], c[2]));
            if (chunk == null || !placeAndLinkCharter(world, chunk, c[0], c[1], c[2], horizontalYaw, townIdStr)) {
                continue;
            }
            if (shifts) {
                TownTerritoryClaims.shiftAllClaims(town, deltaCx, deltaCz);
            }
            town.setCharterPosition(c[0], c[1], c[2]);
            LOGGER.atInfo().log(
                "Charter replace: old spot %s,%s,%s is built over; charter placed at %s,%s,%s for town %s",
                ox, oy, oz, c[0], c[1], c[2], townIdStr
            );
            return c;
        }
        return null;
    }

    /** Empty cells for the whole charter, firm ground under it, inside the territory and outside every plot. */
    private static boolean charterFitsAt(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull TownManager tm, int x, int y, int z
    ) {
        if (ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(x, z)) == null) {
            return false;
        }
        for (int dy = 0; dy < CharterFootprintGuard.CHARTER_HEIGHT; dy++) {
            if (!isReplaceableForCharter(world, x, y + dy, z)) {
                return false;
            }
        }
        BlockType below = ChunkSectionBlockUtil.blockType(world, x, y - 1, z);
        if (below == null || below.getMaterial() != BlockMaterial.Solid) {
            return false;
        }
        return tm.isInsideTerritory(town, x, z) && !CharterFootprintGuard.charterInsideAnyPlot(town, x, y, z);
    }

    /**
     * Re-links or re-places the charter at the town's saved coordinates. Used by {@code /ah plots repair} and
     * {@link #tryReplaceCharter}. Does not enforce ownership.
     */
    @Nonnull
    public static LinkRepairResult repairCharterLink(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull Rotation horizontalYaw
    ) {
        if (!world.getName().equals(town.getWorldName())) {
            return LinkRepairResult.FAILED;
        }
        if (world.isInThread()) {
            return repairCharterLinkOnWorldThread(world, town, horizontalYaw);
        }
        return CompletableFuture.supplyAsync(
                () -> repairCharterLinkOnWorldThread(world, town, horizontalYaw),
                world
            )
            .join();
    }

    @Nonnull
    private static LinkRepairResult repairCharterLinkOnWorldThread(
        @Nonnull World world, @Nonnull TownRecord town, @Nonnull Rotation horizontalYaw
    ) {
        String townIdStr = town.getTownId().toString();
        int cx = town.getCharterX();
        int cy = town.getCharterY();
        int cz = town.getCharterZ();

        WorldChunk chunk = ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunkFromBlock(cx, cz));
        if (chunk == null) {
            return LinkRepairResult.SKIPPED_CHUNK_UNLOADED;
        }

        BlockType atType = ChunkSectionBlockUtil.blockType(world, cx, cy, cz);
        boolean blockIsCharter =
            atType != null && AetherhavenConstants.CHARTER_BLOCK_TYPE_ID.equals(atType.getId());

        if (blockIsCharter) {
            if (isCharterLinked(world, cx, cy, cz, townIdStr)) {
                return LinkRepairResult.ALREADY_OK;
            }
            if (!ensureCharterBlockEntity(world, chunk, cx, cy, cz, townIdStr)) {
                LOGGER.atWarning().log(
                    "Charter link repair failed at %s,%s,%s town=%s (block entity attach)",
                    cx,
                    cy,
                    cz,
                    townIdStr
                );
                return LinkRepairResult.FAILED;
            }
            town.setCharterPosition(cx, cy, cz);
            return LinkRepairResult.RELINKED;
        }

        if (!isReplaceableForCharter(world, cx, cy, cz)) {
            return LinkRepairResult.FAILED_BLOCKED;
        }
        if (!placeAndLinkCharter(world, chunk, cx, cy, cz, horizontalYaw, townIdStr)) {
            return LinkRepairResult.FAILED;
        }
        town.setCharterPosition(cx, cy, cz);
        return LinkRepairResult.PLACED;
    }

    private static boolean placeAndLinkCharter(
        @Nonnull World world,
        @Nonnull WorldChunk chunk,
        int x,
        int y,
        int z,
        @Nonnull Rotation horizontalYaw,
        @Nonnull String townIdStr
    ) {
        BlockType blockType = BlockType.getAssetMap().getAsset(AetherhavenConstants.CHARTER_ITEM_ID);
        if (blockType == null) {
            LOGGER.atWarning().log("Charter block type missing: %s", AetherhavenConstants.CHARTER_ITEM_ID);
            return false;
        }
        RotationTuple rt = RotationTuple.of(horizontalYaw, Rotation.None, Rotation.None);
        boolean placed = PathCementService.placePathBlock(world, x, y, z, AetherhavenConstants.CHARTER_ITEM_ID, rt.index(), PLACE_SETTINGS);
        if (!placed) {
            LOGGER.atWarning().log("Charter placeBlock failed at %s,%s,%s", x, y, z);
            return false;
        }
        ChunkSectionBlockUtil.setTicking(world, x, y, z, true);
        if (!ensureCharterBlockEntity(world, chunk, x, y, z, townIdStr)) {
            ChunkSectionBlockUtil.breakBlock(world, x, y, z, BREAK_SETTINGS);
            LOGGER.atWarning().log(
                "Charter placed at %s,%s,%s but block entity attach failed town=%s",
                x,
                y,
                z,
                townIdStr
            );
            return false;
        }
        return true;
    }

    private static boolean isCharterLinked(
        @Nonnull World world, int x, int y, int z, @Nonnull String townIdStr
    ) {
        Ref<ChunkStore> blockRef = ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z);
        if (blockRef == null || !blockRef.isValid()) {
            return false;
        }
        CharterBlock existing = blockRef.getStore().getComponent(blockRef, CharterBlock.getComponentType());
        return existing != null && townIdStr.equals(existing.getTownId());
    }

    /**
     * Attaches {@link CharterBlock} via {@link BlockEntity#setBlockEntity} when missing (PLACE_SETTINGS skips
     * automatic attachment), then writes town id on the live ref or pending holder.
     */
    private static boolean ensureCharterBlockEntity(
        @Nonnull World world,
        @Nonnull WorldChunk chunk,
        int x,
        int y,
        int z,
        @Nonnull String townIdStr
    ) {
        BlockType blockType = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (blockType == null || !AetherhavenConstants.CHARTER_BLOCK_TYPE_ID.equals(blockType.getId())) {
            return false;
        }
        BlockComponentSection blockComponentSection = ChunkSectionBlockUtil.blockComponentSectionAt(world, x, y, z);
        if (blockComponentSection == null) {
            return false;
        }
        ChunkSectionBlockUtil.setTicking(world, x, y, z, true);
        Ref<ChunkStore> liveRef = ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z);
        if (liveRef == null || !liveRef.isValid()) {
            Holder<ChunkStore> template = blockType.getBlockEntity();
            if (template == null) {
                return false;
            }
            Holder<ChunkStore> holder = template.clone();
            holder.putComponent(CharterBlock.getComponentType(), new CharterBlock(townIdStr));
            Ref<ChunkStore> sectionRef = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
            if (sectionRef == null || !sectionRef.isValid() || world.getChunkStore() == null) {
                return false;
            }
            BlockEntity.setBlockEntity(
                world.getChunkStore().getStore(),
                sectionRef,
                blockComponentSection,
                x,
                y,
                z,
                blockType,
                PlotBlockRotationUtil.readBlockRotationIndex(world, new Vector3i(x, y, z)),
                holder
            );
        }
        liveRef = ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z);
        if (liveRef == null || !liveRef.isValid()) {
            return false;
        }
        liveRef.getStore().putComponent(liveRef, CharterBlock.getComponentType(), new CharterBlock(townIdStr));
        return true;
    }

    private static void sendReplaceDone(@Nullable PlayerRef feedback, @Nonnull TownRecord town) {
        if (feedback != null) {
            feedback.sendMessage(
                Message.translation("aetherhaven_town.aetherhaven.town.charterReplace.done")
                    .param("town", town.getDisplayName())
            );
        }
    }

    private static void sendReplaceMsg(@Nullable PlayerRef feedback, @Nonnull String translationKey) {
        if (feedback != null) {
            feedback.sendMessage(Message.translation(translationKey));
        }
    }

    private static boolean isReplaceableForCharter(@Nonnull World world, int x, int y, int z) {
        BlockType t = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return t == null || t.getMaterial() == BlockMaterial.Empty;
    }

    /** A building as the charter's error names it: "the Bakery at 120, -40". */
    @Nonnull
    public static String describe(@Nonnull PlotInstance plot) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        ConstructionDefinition def = plugin == null ? null : plugin.getConstructionCatalog().get(plot.getConstructionId());
        String name = def == null || def.getDisplayName() == null || def.getDisplayName().isBlank() ? plot.getConstructionId() : def.getDisplayName();
        return "the " + name + " at " + plot.getSignX() + ", " + plot.getSignZ();
    }

    private static void sendError(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String text) {
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        if (pr != null) {
            pr.sendMessage(Message.raw(text));
        }
    }
}
