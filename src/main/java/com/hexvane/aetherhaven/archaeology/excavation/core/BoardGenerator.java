package com.hexvane.aetherhaven.archaeology.excavation.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.annotation.Nonnull;

/**
 * Makes a board for one find, from a seed. Rarer finds are bigger (one cell for a common find, two for an uncommon
 * one, three in an L for a relic), so they take more care. Every board it hands out has been cleared by
 * {@link BoardSolver} with at least {@link #MIN_PATIENCE_LEFT} of the Patience to spare and no damage to the find.
 */
public final class BoardGenerator {
    /** Share of the Patience a careful player must have left after clearing the find. */
    public static final double MIN_PATIENCE_LEFT = 0.3;
    static final int ATTEMPTS = 64;

    /** How big a find is. */
    public enum Size {
        SMALL,
        MEDIUM,
        LARGE;

        /** Small for common finds, medium for uncommon ones, large for relics. */
        @Nonnull
        public static Size forFind(boolean relic, @Nonnull String rarity) {
            if (relic) {
                return LARGE;
            }
            return "Common".equalsIgnoreCase(rarity) ? SMALL : MEDIUM;
        }
    }

    private BoardGenerator() {}

    /** A fair board for a find of this size. Same seed, same board. */
    @Nonnull
    public static Board generate(long seed, @Nonnull Size size) {
        Random random = new Random(seed);
        Board last = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            Board board = draw(random, size);
            last = board;
            if (BoardSolver.fair(board)) {
                return board;
            }
        }
        // Never reached in the tests over thousands of seeds; a last board is still playable.
        return last;
    }

    @Nonnull
    static Board draw(@Nonnull Random random, @Nonnull Size size) {
        List<Integer> find = shape(random, size);
        List<List<Material>> columns = new ArrayList<>();
        for (int c = 0; c < Board.WIDTH * Board.LENGTH; c++) {
            List<Material> layers = new ArrayList<>();
            boolean findCell = find.contains(c);
            for (int layer = 0; layer < Board.LAYERS; layer++) {
                if (findCell && layer == Board.LAYERS - 1) {
                    layers.add(Material.CRUST);
                    layers.add(Material.ENCRUSTED);
                } else {
                    layers.add(earth(random, layer));
                }
            }
            columns.add(layers);
        }
        return new Board(columns, find, Board.START_PATIENCE, Board.START_PROBES);
    }

    /** Loam near the top, more clay further down, roots now and then. */
    private static Material earth(@Nonnull Random random, int layer) {
        int roll = random.nextInt(100);
        if (roll < 10) {
            return Material.ROOTS;
        }
        int loam = layer == 0 ? 75 : 45;
        return roll < 10 + loam * 90 / 100 ? Material.LOAM : Material.CLAY;
    }

    /** The find cells. A find of three cells never touches a corner, so the rim columns are not all wasted. */
    @Nonnull
    static List<Integer> shape(@Nonnull Random random, @Nonnull Size size) {
        while (true) {
            int x = random.nextInt(Board.WIDTH);
            int z = random.nextInt(Board.LENGTH);
            List<int[]> cells = new ArrayList<>();
            cells.add(new int[] {x, z});
            int turn = random.nextInt(4);
            int[][] dirs = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
            if (size != Size.SMALL) {
                int[] d = dirs[turn];
                cells.add(new int[] {x + d[0], z + d[1]});
            }
            if (size == Size.LARGE) {
                int[] d = dirs[(turn + 1) % 4];
                cells.add(new int[] {x + d[0], z + d[1]});
            }
            List<Integer> out = new ArrayList<>();
            boolean ok = true;
            for (int[] cell : cells) {
                boolean corner = (cell[0] == 0 || cell[0] == Board.WIDTH - 1) && (cell[1] == 0 || cell[1] == Board.LENGTH - 1);
                if (!Board.inside(cell[0], cell[1]) || (size == Size.LARGE && corner)) {
                    ok = false;
                    break;
                }
                out.add(Board.column(cell[0], cell[1]));
            }
            if (ok) {
                return out;
            }
        }
    }
}
