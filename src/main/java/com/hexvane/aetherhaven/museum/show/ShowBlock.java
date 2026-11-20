package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumDisplayService;
import com.hexvane.aetherhaven.museum.MuseumMount;
import com.hexvane.aetherhaven.museum.MuseumSeat;
import com.hexvane.aetherhaven.museum.MuseumShows;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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

    /**
     * m2-game2: the cell a seat's real block stands in, without the Level 2 offset the plan may have added to its
     * point (an entry shows the seat as an item display at the moved point; the block it replaces stood here).
     */
    @Nonnull
    public static int[] cellOf(@Nonnull com.hexvane.aetherhaven.museum.MuseumPlanGenerator.Plan plan, @Nonnull MuseumSeat seat) {
        double[] shift = com.hexvane.aetherhaven.museum.MuseumPlanGenerator.level2Shift(plan, seat);
        if (shift[0] == 0 && shift[1] == 0 && shift[2] == 0) {
            return cellOf(seat);
        }
        // The un-shifted point is a whole number on most block seats (up = 1.0): a float residue must not drop it a cell.
        return new int[] {(int) Math.floor(seat.x() - shift[0] + 1e-6), (int) Math.floor(seat.y() - shift[1] + 1e-6), (int) Math.floor(seat.z() - shift[2] + 1e-6)};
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

    /** m2-fix-sleep: every block a block seat's cell held that was neither air nor its own exhibit, as emptied, for the checks. */
    private static final List<String> FOREIGN = new ArrayList<>();

    /** For the checks: what {@link #reconcile} found in block seats' cells and emptied (seat, cell, block), oldest first. */
    @Nonnull
    public static List<String> foreignEmptied() {
        synchronized (FOREIGN) {
            return List.copyOf(FOREIGN);
        }
    }

    public static void clearForeign() {
        synchronized (FOREIGN) {
            FOREIGN.clear();
        }
    }

    private static void foreign(MuseumSeat seat, int[] cell, String held) {
        String line = (seat.key() != null ? seat.key() : seat.roomId() + "/" + seat.mountId() + "#" + seat.seat()) + " at " + cell[0] + "," + cell[1] + ","
            + cell[2] + " held " + held;
        synchronized (FOREIGN) {
            if (FOREIGN.size() < 200) {
                FOREIGN.add(line);
            }
        }
        LOG.atInfo().log("Museum: the exhibit cell of block seat %s; emptied", line);
    }

    private static long keyOf(int[] cell) {
        return ((long) (cell[0] + 4096) << 40) | ((long) (cell[1] + 4096) << 20) | (cell[2] + 4096);
    }

    /** Whether this cell is the seat's own fixture (its anchor or another of its cells): never emptied as a stray. */
    private static boolean fixtureCell(Context context, MuseumSeat seat, int[] cell) {
        MuseumMount mount = seat.mountId() == null ? null : context.plan().mount(seat.roomId(), seat.mountId());
        if (mount == null) {
            return seat.mountId() != null;
        }
        if (mount.x() == cell[0] && mount.y() == cell[1] && mount.z() == cell[2]) {
            return true;
        }
        for (int[] c : mount.cells()) {
            if (c[0] == cell[0] && c[1] == cell[1] && c[2] == cell[2]) {
                return true;
            }
        }
        return false;
    }

    @Nonnull
    @Override
    public Result reconcile(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return Result.NONE;
        }
        World world = context.interior();
        MuseumSeat placed = context.placed();
        int set = 0;
        int emptied = 0;
        int kept = 0;
        // The cells a shown exhibit stands in, so a seat sharing a cell with it never empties it.
        Set<Long> wantedCells = new HashSet<>();
        for (MuseumSeat seat : context.plan().seats()) {
            if (mine(seat) && context.shown(seat) && MuseumShows.BLOCK.equals(MuseumDisplayService.wayOf(context, seat))) {
                wantedCells.add(keyOf(cellOf(context.plan(), seat)));
            }
        }
        for (MuseumSeat seat : context.plan().seats()) {
            // m2-fix-sleep (hunt2_worlds 8): a placing or a take-back touches its own seat only. It works from a
            // snapshot of the record that may be older than another placing's, and must never empty that one's
            // block; every other seat is put right by the next full reconcile.
            if (placed != null && !seat.equals(placed)) {
                continue;
            }
            // m2-fix-sleep (hunt2_saves 2): a seat the plan shows as a block is looked at even when it holds no
            // exhibit (a spare), and whatever stands in its cell that is not its exhibit is emptied: the rooms leave
            // that cell free (contract 4.3), so anything there is an exhibit whose seat moved, or a pack's block left
            // behind. A posed seat keeps the old rule: its cell is emptied only of its own block.
            boolean blockSeat = MuseumShows.BLOCK.equals(seat.show());
            if (!mine(seat) && !blockSeat) {
                continue;
            }
            String itemId = seat.itemId() == null ? null : MuseumDisplayService.shownItemId(context, seat);
            String block = itemId == null ? null : MuseumDisplayService.blockOf(seat.wingId(), seat.itemId(), itemId);
            if (block == null && !blockSeat) {
                continue;
            }
            int[] cell = cellOf(context.plan(), seat);
            String now = blockAt(world, cell);
            if (now == null) {
                continue; // the section is not in memory: nothing can be read or written here now
            }
            boolean wanted = block != null && context.shown(seat) && MuseumShows.BLOCK.equals(MuseumDisplayService.wayOf(context, seat));
            if (wanted) {
                if (block.equals(now)) {
                    kept++;
                    continue;
                }
                if (!air(now)) {
                    if (!blockSeat || fixtureCell(context, seat, cell) || !ChunkSectionBlockUtil.setBlockEmpty(world, cell[0], cell[1], cell[2], 0)) {
                        LOG.atWarning().log("Museum: the exhibit cell %s %s %s of %s holds %s; %s is not set there", cell[0], cell[1], cell[2], seat.key(), now, block);
                        continue;
                    }
                    foreign(seat, cell, now);
                    emptied++;
                }
                if (ChunkSectionBlockUtil.setBlockByKey(world, cell[0], cell[1], cell[2], block, turnOf(context, seat), 0)) {
                    set++;
                    if (seat.equals(placed)) {
                        MuseumDisplayService.placingEffect(context, seat);
                    }
                }
            } else if (block != null && block.equals(now)) {
                if (!wantedCells.contains(keyOf(cell)) && ChunkSectionBlockUtil.setBlockEmpty(world, cell[0], cell[1], cell[2], 0)) {
                    emptied++;
                }
            } else if (blockSeat && !air(now) && !wantedCells.contains(keyOf(cell)) && !fixtureCell(context, seat, cell)
                && ChunkSectionBlockUtil.setBlockEmpty(world, cell[0], cell[1], cell[2], 0)) {
                foreign(seat, cell, now);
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
            if (block != null && block.equals(blockAt(context.interior(), cellOf(context.plan(), seat)))) {
                count++;
            }
        }
        return count;
    }
}
