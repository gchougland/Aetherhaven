package com.hexvane.aetherhaven.landmark.recognise;

import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Puts a recognised ruin's claim socket into the world, once, and takes it out again when the landmark is forgotten.
 * This is the only code of the recognition that writes blocks.
 *
 * <p>The rules, each of which is a reason to place nothing:
 * <ul>
 *   <li>the Landmarks feature is off;</li>
 *   <li>the ruin lies in a town's land, by the record's own flag or as the land stands now;</li>
 *   <li>the record already carries a socket (so there is never a second one, across restarts too);</li>
 *   <li>the landmark is claimed or abandoned (its socket cell belongs to whoever raised a standard there);</li>
 *   <li>a socket block already stands where one could have been put: it is recorded, not doubled;</li>
 *   <li>no cell fits {@link SocketPlanner}'s rules (a plain floor block with free air above, never a block with
 *       data, never a dirt path column).</li>
 * </ul>
 * Every placement is logged with its position and the block it replaced, and both are saved on the record
 * ({@link LandmarkSockets#of}), which is what {@code /ah landmark forget} uses to put the floor back.
 */
final class SocketPlacer {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** A quiet swap: no break particles or sound, nothing dropped. */
    private static final int QUIET = SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_SEND_AUDIO
        | SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;
    /** Floors a socket may take the place of: the ruins' own stone and planks, and the natural ground of a yard. */
    private static final String[] FLOOR_PREFIXES = {
        "Rock_Quartzite", "Rock_Stone", "Soil_Grass", "Soil_Dirt", "Wood_Softwood_Planks"
    };
    private static final String[] NOT_FLOOR = {"_Half", "_Stairs", "_Beam", "_Wall", "_Fence", "_Roof", "_Slab", "_Pathway"};
    private static final Set<String> SAID = ConcurrentHashMap.newKeySet();

    private SocketPlacer() {}

    /** Places the record's socket if it has none and may have one. World thread. */
    static void ensure(@Nonnull World world, @Nonnull LandmarkRecord record, @Nonnull LandmarkType type, @Nonnull RuinFingerprint fingerprint) {
        if (!LandmarksFeature.enabled() || LandmarkSockets.of(record) != null || type.sockets().isEmpty()) {
            return;
        }
        if (record.state() != LandmarkState.WILD && record.state() != LandmarkState.CLEARED) {
            return;
        }
        if (record.insideTown() || LandmarkRegistry.liesInTownLand(world, record.bounds())) {
            sayOnce("town " + record.id(), "Landmark %s lies in a town's land: no socket is placed", record);
            return;
        }
        if (BlockType.getAssetMap().getIndex(LandmarkSockets.BLOCK_ID) < 0) {
            sayOnce("noblock", "The socket block %s is not loaded: no socket is placed", LandmarkSockets.BLOCK_ID);
            return;
        }
        LandmarkRotation.Placement placement =
            new LandmarkRotation.Placement(record.originX(), record.originY(), record.originZ(), record.rotation());
        WorldCells cells = new WorldCells(world);
        SocketPlanner.Plan plan = SocketPlanner.plan(type.sockets(), placement, fingerprint::avoidsColumn, LandmarkSockets.BLOCK_ID, cells);
        switch (plan.kind()) {
            case NOT_LOADED -> {
                // Decided the next time the ruin is looked at.
            }
            case NONE -> sayOnce("nofloor " + record.id(),
                "Landmark %s has no free floor cell for its socket (both spots are built over or buried): none placed", record);
            case ADOPT -> {
                save(world, record, new LandmarkSockets.Placed(plan.x(), plan.y(), plan.z(), plan.yaw(), plan.socketIndex(), true,
                    null, 0, null, 0, System.currentTimeMillis()));
                LOG.atInfo().log("Landmark %s: a socket already stands at %d, %d, %d; recorded, nothing placed",
                    record, plan.x(), plan.y(), plan.z());
            }
            case PLACE -> place(world, record, plan, cells);
        }
    }

    private static void place(@Nonnull World world, @Nonnull LandmarkRecord record, @Nonnull SocketPlanner.Plan plan, @Nonnull WorldCells cells) {
        int x = plan.x();
        int y = plan.y();
        int z = plan.z();
        int rotation = RotationTuple.index(Rotation.NORMAL[plan.yaw() & 3], Rotation.None, Rotation.None);
        if (!ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, LandmarkSockets.BLOCK_ID, rotation, QUIET)
            || !LandmarkSockets.BLOCK_ID.equals(cells.blockName(x, y, z))) {
            LOG.atWarning().log("Landmark %s: the socket could not be placed at %d, %d, %d", record, x, y, z);
            return;
        }
        if (plan.clearedAbove() != null) {
            ChunkSectionBlockUtil.setBlockEmpty(world, x, y + 1, z, QUIET);
        }
        save(world, record, new LandmarkSockets.Placed(x, y, z, plan.yaw(), plan.socketIndex(), false,
            plan.replaced(), plan.replacedRotation(), plan.clearedAbove(), plan.clearedAboveRotation(), System.currentTimeMillis()));
        LOG.atInfo().log("Placed the socket of landmark %s at %d, %d, %d (socket %d, yaw %d), replacing %s (rotation %d)%s",
            record, x, y, z, plan.socketIndex(), LandmarkRotation.toDegrees(plan.yaw()), plan.replaced(), plan.replacedRotation(),
            plan.clearedAbove() == null ? "" : " and clearing " + plan.clearedAbove() + " above it");
    }

    private static void save(@Nonnull World world, @Nonnull LandmarkRecord record, @Nonnull LandmarkSockets.Placed placed) {
        LandmarkRegistry.edit(world, record.id(), edit -> LandmarkSockets.write(edit.addonData(LandmarkSockets.ADDON_NAMESPACE), placed));
    }

    /**
     * Puts back what the socket replaced. Called when a landmark is forgotten, with the record's last state. Changes
     * nothing unless the saved cell is loaded and still holds the socket block.
     */
    static void restore(@Nonnull World world, @Nonnull LandmarkRecord record) {
        LandmarkSockets.Placed placed = LandmarkSockets.of(record);
        if (placed == null) {
            return;
        }
        WorldCells cells = new WorldCells(world);
        String now = cells.blockName(placed.x(), placed.y(), placed.z());
        if (now == null) {
            LOG.atInfo().log("Forgotten landmark %s: its socket at %d, %d, %d is not loaded and stays where it is",
                record, placed.x(), placed.y(), placed.z());
            return;
        }
        if (!LandmarkSockets.BLOCK_ID.equals(now)) {
            LOG.atInfo().log("Forgotten landmark %s: %d, %d, %d now holds %s, not its socket; left alone",
                record, placed.x(), placed.y(), placed.z(), now);
            return;
        }
        if (placed.replacedBlock() == null) {
            LOG.atInfo().log("Forgotten landmark %s: the socket at %d, %d, %d was found, not placed, so what it replaced is not known; left in place",
                record, placed.x(), placed.y(), placed.z());
            return;
        }
        boolean back = ChunkSectionBlockUtil.setBlockByKey(world, placed.x(), placed.y(), placed.z(), placed.replacedBlock(),
            placed.replacedRotation(), QUIET);
        if (!back) {
            ChunkSectionBlockUtil.setBlockEmpty(world, placed.x(), placed.y(), placed.z(), QUIET);
        }
        if (placed.clearedAbove() != null && SocketPlanner.AIR.equals(cells.blockName(placed.x(), placed.y() + 1, placed.z()))) {
            ChunkSectionBlockUtil.setBlockByKey(world, placed.x(), placed.y() + 1, placed.z(), placed.clearedAbove(),
                placed.clearedAboveRotation(), QUIET);
        }
        LOG.atInfo().log("Forgotten landmark %s: socket at %d, %d, %d removed, %s put back",
            record, placed.x(), placed.y(), placed.z(), back ? placed.replacedBlock() : "nothing (the block no longer exists)");
    }

    private static void sayOnce(@Nonnull String what, @Nonnull String format, Object... args) {
        if (SAID.size() > 4096) {
            SAID.clear();
        }
        if (SAID.add(what)) {
            LOG.atInfo().log(format, args);
        }
    }

    /** Whether a block is a plain full cube a floor is made of, with no data of its own by type. */
    static boolean plainFloorType(@Nonnull String name, @Nullable BlockType type) {
        if (type == null || type.isUnknown() || type.getDrawType() != DrawType.Cube || type.getBlockEntity() != null) {
            return false;
        }
        return plainFloorName(name);
    }

    /** The name half of the floor rule, shared with the tests. */
    static boolean plainFloorName(@Nonnull String name) {
        boolean listed = false;
        for (String prefix : FLOOR_PREFIXES) {
            if (name.startsWith(prefix)) {
                listed = true;
                break;
            }
        }
        if (!listed) {
            return false;
        }
        for (String part : NOT_FLOOR) {
            if (name.contains(part)) {
                return false;
            }
        }
        return true;
    }

    static boolean smallPlantName(@Nonnull String name) {
        return name.startsWith("Plant_Grass_");
    }

    /** The planner's view of a world: loaded sections only, never a load. */
    static final class WorldCells implements SocketPlanner.Cells {
        private final World world;
        private final WorldBlockView view;

        WorldCells(@Nonnull World world) {
            this.world = world;
            this.view = new WorldBlockView(world);
        }

        @Nullable
        @Override
        public String blockName(int x, int y, int z) {
            if (y < ChunkSectionBlockUtil.MIN_Y) {
                return null;
            }
            int id = view.blockId(x, y, z);
            if (id == BlockView.NOT_LOADED) {
                return null;
            }
            if (id == BlockType.EMPTY_ID) {
                return SocketPlanner.AIR;
            }
            BlockType type = BlockType.getAssetMap().getAsset(id);
            return type == null || type.getId() == null ? "?" : type.getId();
        }

        @Override
        public int rotationIndex(int x, int y, int z) {
            BlockSection section = view.section(x >> 5, y >> 5, z >> 5);
            return section == null ? RotationTuple.NONE_INDEX : section.getRotationIndex(x, y, z);
        }

        @Override
        public boolean hasBlockData(int x, int y, int z) {
            BlockComponentSection section = ChunkSectionBlockUtil.blockComponentSectionAt(world, x, y, z);
            if (section == null) {
                return false;
            }
            int index = ChunkUtil.indexBlock(x, y, z);
            return section.getBlockReference(index) != null || section.getBlockHolder(index) != null;
        }

        @Override
        public boolean plainFloor(@Nonnull String blockName) {
            int index = BlockType.getAssetMap().getIndex(blockName);
            return index >= 0 && plainFloorType(blockName, BlockType.getAssetMap().getAsset(index));
        }

        @Override
        public boolean smallPlant(@Nonnull String blockName) {
            return smallPlantName(blockName);
        }
    }
}
