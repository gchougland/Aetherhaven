package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumDisplayService;
import com.hexvane.aetherhaven.museum.MuseumMount;
import com.hexvane.aetherhaven.museum.MuseumSeat;
import com.hexvane.aetherhaven.museum.MuseumShows;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The {@code block} way of DESIGN 3.1: the real block (an ore, a flower, a crystal, a painting, a relic) set by code
 * in the seat's own cell. OWNER: m2-mounts.
 *
 * <p>The exhibit cell is the cell that holds the seat point: one above the anchor for a Seam Frame, a Planter Bed, a
 * Geode Cradle or a Floor Roundel, one in front of it for a Picture Frame. The room leaves it air. The block itself is
 * the stored state: reconcile reads the cell and sets or empties it to match the record, with no block update, so a
 * flower set on our own bed is not asked for soil at that moment (spike C). 0 entities.
 *
 * <p>Which block: the exhibit's {@code showBlock}, else the item's own block. An exhibit whose item is no block is
 * shown as its item by {@code ShowItem} instead. The block is turned like its fixture (the anchor's own rotation).
 */
public final class ShowBlock implements MuseumShow {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    @Nonnull
    @Override
    public String word() {
        return MuseumShows.BLOCK;
    }

    /** The cell a seat's block stands in. */
    @Nonnull
    public static int[] cellOf(@Nonnull MuseumSeat seat) {
        return new int[] {(int) Math.floor(seat.x()), (int) Math.floor(seat.y()), (int) Math.floor(seat.z())};
    }

    @Nullable
    private static String blockAt(World world, int[] cell) {
        BlockType type = ChunkSectionBlockUtil.blockType(world, cell[0], cell[1], cell[2]);
        return type == null ? null : type.getId();
    }

    private static boolean air(@Nullable String blockId) {
        return blockId != null && (blockId.equals(BlockType.EMPTY.getId()) || blockId.equals("Empty"));
    }

    /** Whether a seat may ever stand as a block: a {@code block} seat, or a {@code posed} seat (a block item on it). */
    private static boolean mine(MuseumSeat seat) {
        return seat.itemId() != null && (MuseumShows.BLOCK.equals(seat.show()) || MuseumShows.POSED.equals(seat.show()));
    }

    @Nonnull
    @Override
    public Result reconcile(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return Result.NONE;
        }
        World world = context.interior();
        int set = 0;
        int emptied = 0;
        int kept = 0;
        // Every seat on every call: a block is cheap to read, and a placing elsewhere must never leave one wrong.
        for (MuseumSeat seat : context.plan().seats()) {
            if (!mine(seat)) {
                continue;
            }
            String itemId = MuseumDisplayService.shownItemId(context, seat);
            String block = itemId == null ? null : MuseumDisplayService.blockOf(seat.wingId(), seat.itemId(), itemId);
            if (block == null) {
                continue;
            }
            int[] cell = cellOf(seat);
            String now = blockAt(world, cell);
            if (now == null) {
                continue; // the section is not in memory: nothing can be read or written here now
            }
            boolean wanted = context.shown(seat) && MuseumShows.BLOCK.equals(MuseumDisplayService.wayOf(context, seat));
            if (wanted) {
                if (block.equals(now)) {
                    kept++;
                } else if (!air(now)) {
                    LOG.atWarning().log("Museum: the exhibit cell %s %s %s of %s holds %s; %s is not set there", cell[0], cell[1], cell[2], seat.key(), now, block);
                } else if (ChunkSectionBlockUtil.setBlockByKey(world, cell[0], cell[1], cell[2], block, turnOf(context, seat), 0)) {
                    set++;
                    if (seat.equals(context.placed())) {
                        MuseumDisplayService.placingEffect(context, seat);
                    }
                }
            } else if (block.equals(now) && ChunkSectionBlockUtil.setBlockEmpty(world, cell[0], cell[1], cell[2], 0)) {
                emptied++;
            }
        }
        return new Result(set, emptied, kept);
    }

    /** The exhibit block is turned like its fixture: the rotation index standing in the mount's anchor cell. */
    private static int turnOf(Context context, MuseumSeat seat) {
        MuseumMount mount = seat.mountId() == null ? null : context.plan().mount(seat.roomId(), seat.mountId());
        if (mount == null) {
            return 0;
        }
        int turn = ChunkSectionBlockUtil.rotationIndex(context.interior(), mount.x(), mount.y(), mount.z());
        return Math.max(0, turn);
    }

    /** A block that should not stand is emptied by {@link #reconcile}; there is nothing else of this way to sweep. */
    @Override
    public int sweep(@Nonnull Context context) {
        return 0;
    }

    @Override
    public int count(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return 0;
        }
        int count = 0;
        for (MuseumSeat seat : context.plan().seats()) {
            if (!mine(seat) || !context.shown(seat)) {
                continue;
            }
            String itemId = MuseumDisplayService.shownItemId(context, seat);
            String block = itemId == null ? null : MuseumDisplayService.blockOf(seat.wingId(), seat.itemId(), itemId);
            if (block != null && block.equals(blockAt(context.interior(), cellOf(seat)))) {
                count++;
            }
        }
        return count;
    }
}
