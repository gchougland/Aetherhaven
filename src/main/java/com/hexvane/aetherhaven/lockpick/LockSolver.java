package com.hexvane.aetherhaven.lockpick;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Sensible play: press the known height of a pin that slipped, otherwise halve what is left of it. Used by the tests
 * and by the in-server check to prove a lock can always be opened within its pick budget.
 */
public final class LockSolver {
    /** How a solved lock went. */
    public record Result(boolean opened, int beats, int brokenPicks, int wrongProbes) {}

    private LockSolver() {}

    /** The cell sensible play presses next, as {pin, height}, or null when the lock is open. */
    @Nullable
    public static int[] nextMove(@Nonnull LockPuzzle puzzle) {
        for (int pin = 0; pin < puzzle.pins(); pin++) {
            if (puzzle.isSet(pin)) continue;
            int low = 0;
            int high = 0;
            for (int height = 1; height <= puzzle.heights(); height++) {
                LockPuzzle.Cell cell = puzzle.cell(pin, height);
                if (cell == LockPuzzle.Cell.KNOWN) return new int[] {pin, height};
                if (cell == LockPuzzle.Cell.UNKNOWN) {
                    if (low == 0) low = height;
                    high = height;
                }
            }
            if (low > 0) return new int[] {pin, (low + high) / 2};
        }
        return null;
    }

    @Nonnull
    public static Result solve(@Nonnull LockPuzzle puzzle) {
        int guard = puzzle.pins() * puzzle.heights() * 4;
        while (!puzzle.opened() && guard-- > 0) {
            int[] move = nextMove(puzzle);
            if (move == null) break;
            puzzle.probe(move[0], move[1]);
        }
        return new Result(puzzle.opened(), puzzle.beats(), puzzle.brokenPicks(), puzzle.wrongProbes());
    }
}
