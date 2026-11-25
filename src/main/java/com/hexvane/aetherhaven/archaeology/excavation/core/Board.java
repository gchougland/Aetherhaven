package com.hexvane.aetherhaven.archaeology.excavation.core;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The excavation board: a grid of dig columns, each a stack of layers from the surface down, over a bed. Every layer is
 * one real block in the pit. Saved whole by Gson (plain fields, a no-argument constructor), so a pit comes back
 * exactly as it was left after a restart.
 *
 * <p>Rows: {@link #ABOVE_ROW} is the cell above the ground (pennants stand there before a column is touched), rows 0
 * to {@link #LAYERS}-1 are the dig layers, {@link #BED_ROW} is the bed. A find column has one more layer than its rows:
 * under its crust the encrusted find sits in the same bottom row, so brushing the crust shows the encrusted find in
 * place, and brushing that clears the cell down to the bed.
 */
public final class Board {
    public static final int WIDTH = 4;
    public static final int LENGTH = 4;
    public static final int LAYERS = 3;
    public static final int ABOVE_ROW = -1;
    public static final int BED_ROW = LAYERS;
    public static final int START_PATIENCE = 24;
    public static final int START_PROBES = 3;

    /** What a stroke did. */
    public enum Outcome {
        REMOVED,
        /** A find cell was finished and the last one with it: the find stands in the pit. */
        UNCOVERED,
        PROBED,
        /** The column had already been probed; the old reading is shown again for free. */
        PROBED_AGAIN,
        NOTHING_LEFT,
        /** Roots for the brush, or an encrusted find for the trowel. Nothing changed, nothing spent. */
        WRONG_TOOL,
        NO_PROBES,
        TIRED,
        ALREADY_UNCOVERED
    }

    /** The result of one stroke. {@code reading} is the probe distance, or -1. */
    public record Stroke(@Nonnull Outcome outcome, int layers, int patienceSpent, int conditionLost, int reading) {
        public boolean changed() {
            return layers > 0 || outcome == Outcome.PROBED;
        }
    }

    private List<List<Material>> columns;
    private int[] depth;
    private int[] probe;
    private List<Integer> findCells;
    private int anchor;
    private int patience;
    private int probes;
    private int condition;
    private boolean pried;
    private boolean lifted;

    public Board() {}

    /** A board with these columns (top to bottom) and find cells. Find columns must end in CRUST, ENCRUSTED. */
    public Board(@Nonnull List<List<Material>> columns, @Nonnull List<Integer> findCells, int patience, int probes) {
        if (columns.size() != WIDTH * LENGTH) {
            throw new IllegalArgumentException("a board has " + WIDTH * LENGTH + " columns");
        }
        this.columns = new ArrayList<>();
        for (List<Material> column : columns) {
            this.columns.add(new ArrayList<>(column));
        }
        this.findCells = new ArrayList<>(findCells);
        this.anchor = findCells.isEmpty() ? 0 : findCells.getFirst();
        this.depth = new int[WIDTH * LENGTH];
        this.probe = new int[WIDTH * LENGTH];
        java.util.Arrays.fill(this.probe, -1);
        this.patience = patience;
        this.probes = probes;
        this.condition = Condition.PERFECT;
    }

    public static int column(int dx, int dz) {
        return dx + dz * WIDTH;
    }

    public static int dx(int column) {
        return column % WIDTH;
    }

    public static int dz(int column) {
        return column / WIDTH;
    }

    public static boolean inside(int dx, int dz) {
        return dx >= 0 && dx < WIDTH && dz >= 0 && dz < LENGTH;
    }

    /** Steps between two columns, a diagonal step counting as one. */
    public static int steps(int a, int b) {
        return Math.max(Math.abs(dx(a) - dx(b)), Math.abs(dz(a) - dz(b)));
    }

    @Nonnull
    public List<Material> layers(int column) {
        return columns.get(column);
    }

    public int depth(int column) {
        return depth[column];
    }

    /** The probe reading on this column, or -1 when it was never probed. */
    public int probe(int column) {
        return probe == null ? -1 : probe[column];
    }

    @Nonnull
    public List<Integer> findCells() {
        return findCells == null ? List.of() : findCells;
    }

    public boolean isFindCell(int column) {
        return findCells().contains(column);
    }

    /** The find column the find stands in once it is uncovered. */
    public int anchor() {
        return anchor;
    }

    public int patience() {
        return Math.max(0, patience);
    }

    public int probesLeft() {
        return Math.max(0, probes);
    }

    public int condition() {
        return Condition.clamp(condition);
    }

    public boolean tired() {
        return patience() <= 0 && !uncovered();
    }

    public boolean pried() {
        return pried;
    }

    /** True once every find cell is clear down to the bed. */
    public boolean uncovered() {
        for (int cell : findCells()) {
            if (depth[cell] < columns.get(cell).size()) {
                return false;
            }
        }
        return !findCells().isEmpty();
    }

    /** Find cells cleared to the bed. */
    public int uncoveredCells() {
        int n = 0;
        for (int cell : findCells()) {
            if (depth[cell] >= columns.get(cell).size()) {
                n++;
            }
        }
        return n;
    }

    /** Nearest find cell to this column, in steps. */
    public int distanceToFind(int column) {
        int best = Integer.MAX_VALUE;
        for (int cell : findCells()) {
            best = Math.min(best, steps(column, cell));
        }
        return best == Integer.MAX_VALUE ? 99 : best;
    }

    static int rowOf(int layerIndex) {
        return Math.min(layerIndex, LAYERS - 1);
    }

    /** The material showing on top of a column, or null when it is dug to the bed. */
    @Nullable
    public Material top(int column) {
        List<Material> layers = columns.get(column);
        return depth[column] < layers.size() ? layers.get(depth[column]) : null;
    }

    /** The row of the topmost block of a column: its top layer, or the bed. */
    public int topRow(int column) {
        List<Material> layers = columns.get(column);
        return depth[column] < layers.size() ? rowOf(depth[column]) : BED_ROW;
    }

    /** What stands in this cell now. Rows run from {@link #ABOVE_ROW} to {@link #BED_ROW}. */
    @Nonnull
    public Slot slot(int column, int row) {
        if (row == BED_ROW) {
            return Slot.BED;
        }
        if (row >= 0 && row < LAYERS) {
            List<Material> layers = columns.get(column);
            for (int i = depth[column]; i < layers.size(); i++) {
                int r = rowOf(i);
                if (r == row) {
                    return Slot.of(layers.get(i));
                }
                if (r > row) {
                    break;
                }
            }
        }
        if (uncovered() && !lifted && column == anchor) {
            return row == LAYERS - 1 ? Slot.FIND : Slot.AIR;
        }
        int reading = probe(column);
        if (reading >= 0 && !(isFindCell(column) && depth[column] >= columns.get(column).size())
            && row == topRow(column) - 1) {
            return Slot.pennant(reading);
        }
        return Slot.AIR;
    }

    /** Works one column with one tool. Nothing is spent when nothing changes. */
    @Nonnull
    public Stroke stroke(int column, @Nonnull Tool tool) {
        if (uncovered()) {
            return new Stroke(Outcome.ALREADY_UNCOVERED, 0, 0, 0, -1);
        }
        if (tool == Tool.ROD) {
            if (probe[column] >= 0) {
                return new Stroke(Outcome.PROBED_AGAIN, 0, 0, 0, probe[column]);
            }
            if (probes <= 0) {
                return new Stroke(Outcome.NO_PROBES, 0, 0, 0, -1);
            }
            probes--;
            probe[column] = distanceToFind(column);
            return new Stroke(Outcome.PROBED, 0, 0, 0, probe[column]);
        }
        if (patience <= 0) {
            return new Stroke(Outcome.TIRED, 0, 0, 0, -1);
        }
        Material first = top(column);
        if (first == null) {
            return new Stroke(Outcome.NOTHING_LEFT, 0, 0, 0, -1);
        }
        int removed = 0;
        int lost = 0;
        if (tool == Tool.BRUSH) {
            if (!first.brushable()) {
                return new Stroke(Outcome.WRONG_TOOL, 0, 0, 0, -1);
            }
            depth[column]++;
            removed = 1;
        } else {
            if (first == Material.ENCRUSTED) {
                return new Stroke(Outcome.WRONG_TOOL, 0, 0, 0, -1);
            }
            while (removed < 2) {
                Material m = top(column);
                if (m == null || m == Material.ENCRUSTED) {
                    break;
                }
                if (m == Material.ROOTS && removed > 0) {
                    break;
                }
                depth[column]++;
                removed++;
                if (m == Material.CRUST) {
                    lost += Condition.TROWEL_SCRATCH;
                    break;
                }
                if (m == Material.ROOTS) {
                    break;
                }
            }
        }
        patience--;
        int before = condition();
        condition = Condition.clamp(condition - lost);
        int actuallyLost = before - condition;
        Outcome outcome = uncovered() ? Outcome.UNCOVERED : Outcome.REMOVED;
        return new Stroke(outcome, removed, 1, actuallyLost, -1);
    }

    /**
     * Out of Patience: the find is worked loose anyway, losing condition for every cell still covered. A find with no
     * cell uncovered at all comes out Worn at best. Returns the condition lost.
     */
    public int pryLoose() {
        if (uncovered()) {
            return 0;
        }
        int covered = findCells().size() - uncoveredCells();
        int before = condition();
        int next = condition - covered * Condition.PRY_PER_COVERED_CELL;
        if (uncoveredCells() == 0) {
            next = Math.min(next, Condition.PRIED_BLIND_CAP);
        }
        condition = Condition.clamp(next);
        for (int cell : findCells()) {
            depth[cell] = columns.get(cell).size();
        }
        pried = true;
        return before - condition;
    }

    /** True once the find has been lifted out: it no longer stands in the pit. */
    public boolean lifted() {
        return lifted;
    }

    public void markLifted() {
        lifted = true;
    }

    /** Starts the find at this condition: a find that went back into the ground keeps what it had reached. */
    public void startCondition(int startCondition) {
        this.condition = Condition.clamp(startCondition);
    }

    /** A deep copy, for solvers and tests. */
    @Nonnull
    public Board copy() {
        Board b = new Board(columns, findCells(), patience, probes);
        b.anchor = anchor;
        b.depth = depth.clone();
        b.probe = probe.clone();
        b.condition = condition;
        b.pried = pried;
        b.lifted = lifted;
        return b;
    }
}
