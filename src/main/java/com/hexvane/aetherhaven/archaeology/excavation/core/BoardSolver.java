package com.hexvane.aetherhaven.archaeology.excavation.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;

/**
 * A careful player who cannot see under the ground: probes three columns, then digs the columns the readings point
 * at, using only the brush and the trowel, never the trowel where it could reach crust. Used by the generator as the
 * fairness check (every board must be cleared with Patience to spare) and by the tests as a test player.
 */
public final class BoardSolver {
    /** The order the careful player probes in when nothing narrows it yet: the four middle columns first. */
    private static final int[] PROBE_ORDER = {5, 10, 6, 9, 0, 15, 3, 12, 1, 2, 4, 7, 8, 11, 13, 14};

    /** What one careful game came to. */
    public record Result(boolean uncovered, int patienceLeft, int condition, int strokes) {}

    private BoardSolver() {}

    /** True when a careful player clears the find with enough Patience left and no damage. */
    public static boolean fair(@Nonnull Board board) {
        Result r = play(board.copy());
        return r.uncovered()
            && r.condition() == Condition.PERFECT
            && r.patienceLeft() >= Math.ceil(Board.START_PATIENCE * BoardGenerator.MIN_PATIENCE_LEFT);
    }

    /** Plays the board to the end (it is changed). */
    @Nonnull
    public static Result play(@Nonnull Board board) {
        int strokes = 0;
        List<Integer> probed = new ArrayList<>();
        Set<Integer> tested = new LinkedHashSet<>();
        List<Integer> found = new ArrayList<>();
        // Probe while charges last, each time where the candidates are still most spread out.
        while (board.probesLeft() > 0) {
            int next = -1;
            for (int c : PROBE_ORDER) {
                if (board.probe(c) < 0 && possible(board, probed, c)) {
                    next = c;
                    break;
                }
            }
            if (next < 0) {
                break;
            }
            board.stroke(next, Tool.ROD);
            probed.add(next);
            strokes++;
            if (board.probe(next) == 0) {
                break;
            }
        }
        while (!board.uncovered() && board.patience() > 0) {
            int column = pick(board, probed, tested, found);
            if (column < 0) {
                break;
            }
            tested.add(column);
            strokes += dig(board, column);
            if (board.isFindCell(column) && board.top(column) == null) {
                found.add(column);
            }
        }
        return new Result(board.uncovered(), board.patience(), board.condition(), strokes);
    }

    /** A column can hold a find cell when no probe says the find is further away from it than it is. */
    static boolean possible(@Nonnull Board board, @Nonnull List<Integer> probed, int column) {
        for (int p : probed) {
            if (Board.steps(p, column) < board.probe(p)) {
                return false;
            }
        }
        return true;
    }

    private static int pick(@Nonnull Board board, @Nonnull List<Integer> probed, @Nonnull Set<Integer> tested, @Nonnull List<Integer> found) {
        int best = -1;
        int bestScore = Integer.MIN_VALUE;
        for (int c = 0; c < Board.WIDTH * Board.LENGTH; c++) {
            if (tested.contains(c) || !possible(board, probed, c)) {
                continue;
            }
            int score = 0;
            for (int f : found) {
                int ddx = Math.abs(Board.dx(f) - Board.dx(c));
                int ddz = Math.abs(Board.dz(f) - Board.dz(c));
                if (ddx + ddz == 1) {
                    score += 100;
                }
            }
            for (int p : probed) {
                if (Board.steps(p, c) == board.probe(p)) {
                    score += 10;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best;
    }

    /** Digs one column carefully: down to the bottom row, then brushes through crust and find. Returns strokes. */
    private static int dig(@Nonnull Board board, int column) {
        int strokes = 0;
        while (board.patience() > 0 && board.top(column) != null) {
            Material top = board.top(column);
            int depth = board.depth(column);
            Tool tool;
            if (top == Material.ROOTS) {
                tool = Tool.TROWEL;
            } else if (depth >= Board.LAYERS - 1) {
                if (top != Material.CRUST && top != Material.ENCRUSTED) {
                    // An ordinary bottom layer: this is no find column, stop here.
                    return strokes;
                }
                tool = Tool.BRUSH;
            } else if (depth == Board.LAYERS - 2) {
                tool = Tool.BRUSH;
            } else {
                tool = Tool.TROWEL;
            }
            board.stroke(column, tool);
            strokes++;
        }
        return strokes;
    }
}
