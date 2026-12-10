package com.hexvane.aetherhaven.archaeology.excavation.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nonnull;

/**
 * Opening, keeping and filling in a pit, over any {@link PitWorld}. The order is what makes it safe: the originals are
 * captured (and the caller saves them) before the pit is written; the pit is rewritten from its record whenever it
 * differs (the record wins); filling in writes the originals back and is only done when the chunk is in memory and
 * nobody stands in the pit.
 */
public final class PitLifecycle {
    /** How a fill-in went. */
    public enum Restore {
        DONE,
        NOT_LOADED,
        PLAYER_INSIDE
    }

    private PitLifecycle() {}

    /** The current block of every cell of the pit. Read before anything is written. */
    @Nonnull
    public static List<PitSite.Original> capture(@Nonnull PitWorld world, @Nonnull PitLayout layout) {
        return capture(world, layout, null);
    }

    /**
     * As {@link #capture(PitWorld, PitLayout)}, but a block with the id {@code asAir} (the dig spot the pit was staked
     * on) is remembered as air: the mound is used up, and filling the pit in must not bring it back.
     */
    @Nonnull
    public static List<PitSite.Original> capture(@Nonnull PitWorld world, @Nonnull PitLayout layout, @javax.annotation.Nullable String asAir) {
        List<PitSite.Original> out = new ArrayList<>();
        for (int[] cell : layout.cells()) {
            String key = world.blockKey(cell[0], cell[1], cell[2]);
            boolean air = asAir != null && asAir.equals(key);
            out.add(new PitSite.Original(cell[0], cell[1], cell[2], air ? PitWorld.EMPTY : key,
                air ? 0 : world.rotation(cell[0], cell[1], cell[2])));
        }
        return out;
    }

    /** Writes the whole board into the world. Returns the number of cells written. */
    public static int apply(@Nonnull PitWorld world, @Nonnull PitSite site, @Nonnull Function<Slot, String> keys) {
        int written = 0;
        PitLayout layout = site.layout();
        for (int c = 0; c < Board.WIDTH * Board.LENGTH; c++) {
            written += applyColumn(world, layout, site.board(), c, keys, false);
        }
        return written;
    }

    /** Writes one column where it differs from the board. */
    public static int applyColumn(
        @Nonnull PitWorld world, @Nonnull PitLayout layout, @Nonnull Board board, int column,
        @Nonnull Function<Slot, String> keys, boolean onlyDifferent
    ) {
        int written = 0;
        int x = layout.x0() + Board.dx(column);
        int z = layout.z0() + Board.dz(column);
        for (int row = Board.BED_ROW; row >= Board.ABOVE_ROW; row--) {
            int y = layout.y(row);
            String want = keys.apply(board.slot(column, row));
            if (onlyDifferent && want.equals(world.blockKey(x, y, z))) {
                continue;
            }
            if (world.set(x, y, z, want, 0)) {
                written++;
            }
        }
        return written;
    }

    /**
     * Puts back any cell of an open pit that does not match its record, as long as what is there now is air or one of
     * the pit's own blocks. Something foreign that got into an empty cell is left alone (the fill-in writes the
     * originals over it in the end). Returns the number of cells rewritten.
     */
    public static int reconcile(
        @Nonnull PitWorld world, @Nonnull PitSite site, @Nonnull Function<Slot, String> keys, @Nonnull Predicate<String> ours
    ) {
        PitLayout layout = site.layout();
        if (!world.loaded(layout.x0(), layout.z0())) {
            return 0;
        }
        int written = 0;
        for (int[] cell : layout.cells()) {
            String want = keys.apply(site.board().slot(cell[3], cell[4]));
            String have = world.blockKey(cell[0], cell[1], cell[2]);
            if (want.equals(have) || !(PitWorld.EMPTY.equals(have) || ours.test(have))) {
                continue;
            }
            if (world.set(cell[0], cell[1], cell[2], want, 0)) {
                written++;
            }
        }
        return written;
    }

    /**
     * A cell beside the pit where a player can stand: on ground, with two empty cells above it. The middle of each
     * side is tried in turn; failing all, the cell just above the pit's middle.
     */
    @Nonnull
    public static int[] rim(@Nonnull PitWorld world, @Nonnull PitLayout layout) {
        int y = layout.topY() + 1;
        int[][] sides = {
            {layout.x0() - 1, layout.z0() + 1}, {layout.maxX() + 1, layout.z0() + 2},
            {layout.x0() + 1, layout.z0() - 1}, {layout.x0() + 2, layout.maxZ() + 1}
        };
        for (int[] side : sides) {
            if (PitWorld.EMPTY.equals(world.blockKey(side[0], y, side[1]))
                && PitWorld.EMPTY.equals(world.blockKey(side[0], y + 1, side[1]))
                && !PitWorld.EMPTY.equals(world.blockKey(side[0], y - 1, side[1]))) {
                return new int[] {side[0], y, side[1]};
            }
        }
        return new int[] {layout.x0() + 2, y + 1, layout.z0() + 2};
    }

    /** Fills the pit in with exactly what was there before, bottom up, and clears any fluid that got in. */
    @Nonnull
    public static Restore restore(@Nonnull PitWorld world, @Nonnull PitSite site) {
        PitLayout layout = site.layout();
        if (!world.loaded(layout.x0(), layout.z0())) {
            return Restore.NOT_LOADED;
        }
        if (world.playerInside(layout.x0(), layout.minY(), layout.z0(), layout.maxX(), layout.maxY() + 1, layout.maxZ())) {
            // Never fill earth in on a player: lift them out to the rim, and fill in on the next pass.
            int[] rim = rim(world, layout);
            world.movePlayersOut(layout.x0(), layout.minY(), layout.z0(), layout.maxX(), layout.maxY() + 1, layout.maxZ(),
                rim[0], rim[1], rim[2]);
            return Restore.PLAYER_INSIDE;
        }
        List<PitSite.Original> cells = new ArrayList<>(site.originals());
        cells.sort(Comparator.comparingInt((PitSite.Original o) -> o.y));
        for (PitSite.Original o : cells) {
            // A column can be in memory with some of its sections missing: fill in only when every cell can be written.
            if (!world.loaded(o.x, o.y, o.z)) {
                return Restore.NOT_LOADED;
            }
        }
        for (PitSite.Original o : cells) {
            world.clearFluid(o.x, o.y, o.z);
            world.set(o.x, o.y, o.z, o.key == null ? PitWorld.EMPTY : o.key, o.rotation);
        }
        return Restore.DONE;
    }
}
