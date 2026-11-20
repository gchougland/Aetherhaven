package com.hexvane.aetherhaven.lockpick;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.annotation.Nonnull;

/**
 * One strongbox lock, played in beats. Every pin hides a height from 1 to {@code heights}. A beat presses one cell (a
 * pin and a height) and the pin answers set, too low or too high. A wrong probe adds tension; when the tension reaches
 * the capacity a lockpick breaks, the tension resets and one set pin slips back (the player still knows where it sits).
 *
 * <p>Engine free and seeded, so the same seed always gives the same lock and the same slips.
 */
public final class LockPuzzle {
    /** What a pin said to one probe. */
    public enum Answer { SET, TOO_LOW, TOO_HIGH, IGNORED }

    /** What the player knows about one cell. */
    public enum Cell { UNKNOWN, TOO_LOW, TOO_HIGH, SET, KNOWN }

    /** The outcome of one beat. {@code slippedPin} is -1 when no pin slipped. */
    public record Beat(@Nonnull Answer answer, boolean pickBroke, int slippedPin, boolean opened) {}

    private static final Beat NOTHING = new Beat(Answer.IGNORED, false, -1, false);

    private final int pins;
    private final int heights;
    private final int capacity;
    private final long seed;
    private final Random random;
    private final int[] secret;
    private final boolean[] set;
    private final boolean[] found;
    /** Highest height known to be too low, 0 when none. */
    private final int[] floor;
    /** Lowest height known to be too high, heights + 1 when none. */
    private final int[] ceiling;
    private int tension;
    private int brokenPicks;
    private int beats;
    private int wrongProbes;

    public LockPuzzle(int pins, int heights, int capacity, long seed) {
        this.pins = Math.max(1, pins);
        this.heights = Math.max(2, heights);
        this.capacity = Math.max(1, capacity);
        this.seed = seed;
        this.random = new Random(seed);
        this.secret = new int[this.pins];
        this.set = new boolean[this.pins];
        this.found = new boolean[this.pins];
        this.floor = new int[this.pins];
        this.ceiling = new int[this.pins];
        for (int pin = 0; pin < this.pins; pin++) {
            secret[pin] = 1 + random.nextInt(this.heights);
            ceiling[pin] = this.heights + 1;
        }
    }

    public int pins() { return pins; }
    public int heights() { return heights; }
    /** Wrong probes that fill the tension bar: the pick breaks on the probe that fills it. */
    public int capacity() { return capacity; }
    public long seed() { return seed; }
    public int tension() { return tension; }
    public int brokenPicks() { return brokenPicks; }
    public int beats() { return beats; }
    public int wrongProbes() { return wrongProbes; }
    public boolean isSet(int pin) { return pin >= 0 && pin < pins && set[pin]; }
    /** True once the height of the pin has been found, also after it slipped. */
    public boolean isFound(int pin) { return pin >= 0 && pin < pins && found[pin]; }

    public int setCount() {
        int count = 0;
        for (boolean one : set) {
            if (one) count++;
        }
        return count;
    }

    public boolean opened() { return setCount() == pins; }
    /** A clean open: the box is open and no pick broke on the way. */
    public boolean clean() { return opened() && brokenPicks == 0; }

    /** What the player may know about a cell. Heights count from 1. */
    @Nonnull
    public Cell cell(int pin, int height) {
        if (pin < 0 || pin >= pins || height < 1 || height > heights) {
            return Cell.UNKNOWN;
        }
        if (found[pin]) {
            if (height == secret[pin]) {
                return set[pin] ? Cell.SET : Cell.KNOWN;
            }
            return height < secret[pin] ? Cell.TOO_LOW : Cell.TOO_HIGH;
        }
        if (height <= floor[pin]) return Cell.TOO_LOW;
        if (height >= ceiling[pin]) return Cell.TOO_HIGH;
        return Cell.UNKNOWN;
    }

    /** Whether pressing this cell does anything. Cells already ruled out cost nothing and do nothing. */
    public boolean canProbe(int pin, int height) {
        if (opened() || pin < 0 || pin >= pins || height < 1 || height > heights) return false;
        Cell cell = cell(pin, height);
        return cell == Cell.UNKNOWN || cell == Cell.KNOWN;
    }

    /** How many heights a pin could still sit at. */
    public int candidates(int pin) {
        int count = 0;
        for (int height = 1; height <= heights; height++) {
            Cell cell = cell(pin, height);
            if (cell == Cell.UNKNOWN || cell == Cell.KNOWN) count++;
        }
        return count;
    }

    /** Plays one beat. The caller makes sure the player holds a lockpick first. */
    @Nonnull
    public Beat probe(int pin, int height) {
        if (!canProbe(pin, height)) {
            return NOTHING;
        }
        beats++;
        if (height == secret[pin]) {
            set[pin] = true;
            found[pin] = true;
            return new Beat(Answer.SET, false, -1, opened());
        }
        Answer answer;
        if (height < secret[pin]) {
            floor[pin] = Math.max(floor[pin], height);
            answer = Answer.TOO_LOW;
        } else {
            ceiling[pin] = Math.min(ceiling[pin], height);
            answer = Answer.TOO_HIGH;
        }
        wrongProbes++;
        tension++;
        if (tension < capacity) {
            return new Beat(answer, false, -1, false);
        }
        tension = 0;
        brokenPicks++;
        List<Integer> held = new ArrayList<>();
        for (int other = 0; other < pins; other++) {
            if (set[other]) held.add(other);
        }
        int slipped = -1;
        if (!held.isEmpty()) {
            slipped = held.get(random.nextInt(held.size()));
            set[slipped] = false;
        }
        return new Beat(answer, true, slipped, false);
    }
}
