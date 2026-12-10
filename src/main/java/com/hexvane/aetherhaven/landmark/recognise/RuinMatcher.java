package com.hexvane.aetherhaven.landmark.recognise;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;
import javax.annotation.Nonnull;

/**
 * Works out which ruin stands where, from blocks alone. No engine types: the same code runs in the unit tests over
 * the real prefab files and on the server over loaded chunk sections.
 *
 * <ol>
 *   <li><b>Vote.</b> Every key block seen (worked quartzite brick or cobble, planks) votes for each origin that would
 *       put one of a fingerprint's key cells on it, for each of the four rotations. A real ruin collects a vote from
 *       nearly every key cell at one origin; anything else collects far fewer. Origins below
 *       {@link RuinFingerprint#minVotes()} are dropped.</li>
 *   <li><b>Score.</b> Each surviving reading (ruin, rotation, origin) is checked against every cell of the
 *       fingerprint. The score is the share of cells that hold exactly the expected block, leaving out the soft
 *       cells (halves, stairs, beams) that the hillside fills: the generator never wrote those.</li>
 *   <li><b>Decide.</b> A reading is accepted only when its score reaches {@link RuinFingerprint#minScore()} and it
 *       stands at least {@link RuinFingerprint#margin()} above every other reading whose footprint overlaps it. No
 *       clear winner means nothing is recognised.</li>
 * </ol>
 *
 * <p>The numbers behind the thresholds are printed by {@code RuinMatcherTest}, which runs this over the real prefab
 * files of the installed game: every ruin at every rotation, buried and damaged, and every other vanilla structure.
 */
public final class RuinMatcher {
    /** Readings kept per ruin and rotation, and in all. More than a real ruin and its near misses ever make. */
    static final int KEEP_PER_PASS = 12;
    static final int KEEP_TOTAL = 48;

    private static final int OFFSET = 1 << 25;
    /** The id of air in every block id space the matcher is given (the engine's {@code BlockType.EMPTY_ID}). */
    static final int AIR = 0;

    private RuinMatcher() {}

    /** A fingerprint bound to the block ids of the running server and to its type's prefab-local footprint. */
    public static final class Bound {
        private final RuinFingerprint fingerprint;
        private final LandmarkBox localFootprint;
        private final int[] paletteIds;
        private final Int2IntOpenHashMap keyPaletteById = new Int2IntOpenHashMap();
        /** Ids of everything a ruin is made of: the palette and the mass. */
        private final IntOpenHashSet ruinIds = new IntOpenHashSet();

        /**
         * @param idOf the server's id for a block name, negative when there is no such block
         * @throws IllegalArgumentException when a block of the palette does not exist
         */
        public Bound(@Nonnull RuinFingerprint fingerprint, @Nonnull LandmarkBox localFootprint, @Nonnull ToIntFunction<String> idOf) {
            this.fingerprint = fingerprint;
            this.localFootprint = localFootprint;
            this.paletteIds = new int[fingerprint.paletteSize()];
            keyPaletteById.defaultReturnValue(-1);
            for (int i = 0; i < paletteIds.length; i++) {
                int id = idOf.applyAsInt(fingerprint.paletteName(i));
                if (id < 0) {
                    throw new IllegalArgumentException("no block named " + fingerprint.paletteName(i));
                }
                paletteIds[i] = id;
                ruinIds.add(id);
                if (fingerprint.isKey(i)) {
                    keyPaletteById.put(id, i);
                }
            }
            for (String name : fingerprint.mass()) {
                int id = idOf.applyAsInt(name);
                if (id >= 0) {
                    ruinIds.add(id);
                }
            }
        }

        @Nonnull
        public RuinFingerprint fingerprint() {
            return fingerprint;
        }

        @Nonnull
        public LandmarkBox localFootprint() {
            return localFootprint;
        }

        /** The server block id of a palette entry. */
        public int blockId(int paletteIndex) {
            return paletteIds[paletteIndex];
        }

        /** The ids of the key blocks, for finding them in a chunk section. */
        @Nonnull
        public int[] keyBlockIds() {
            return keyPaletteById.keySet().toIntArray();
        }
    }

    /** One reading: this ruin, turned this way, with its prefab origin here. */
    public record Hypothesis(@Nonnull Bound ruin, int rotation, int x, int y, int z, int votes) {
        /** The ruin's footprint in world blocks under this reading. */
        @Nonnull
        public LandmarkBox box() {
            return ruin.localFootprint().placed(x, y, z, rotation);
        }

        @Nonnull
        public String typeId() {
            return ruin.fingerprint().typeId();
        }

        public boolean sameReading(@Nonnull Hypothesis o) {
            return ruin == o.ruin && rotation == o.rotation && x == o.x && y == o.y && z == o.z;
        }
    }

    /**
     * A reading checked against the world.
     *
     * @param matched cells holding exactly the expected block
     * @param unloaded cells whose chunk section is not in memory
     * @param buried soft cells filled by something that is no part of a ruin (the hillside): left out of the score
     * @param footprintLoaded whether every section the ruin's footprint touches is in memory
     */
    public record Scored(@Nonnull Hypothesis hypothesis, int matched, int unloaded, int buried, boolean footprintLoaded) {
        /** The cells that count: every cell of the fingerprint but the buried soft ones. */
        public int total() {
            return hypothesis.ruin().fingerprint().size() - buried;
        }

        /** The share of cells that match; cells that are not loaded count as not matching. */
        public double score() {
            return matched / (double) total();
        }

        /** The best this reading could still score once everything is loaded. */
        public double ceiling() {
            return (matched + unloaded) / (double) total();
        }

        public boolean complete() {
            return unloaded == 0 && footprintLoaded;
        }
    }

    public enum Verdict {
        /** A clear winner: register it. */
        ACCEPT,
        /** Too few cells match: not this ruin (or too badly damaged to tell). */
        WEAK,
        /** It matches, but another reading of the same place is too close behind: refuse rather than guess. */
        AMBIGUOUS,
        /** It may still be accepted once more of the world is loaded. */
        WAIT
    }

    /** @param rival the best score any overlapping reading could reach; 0 with no rival */
    public record Decision(@Nonnull Scored scored, @Nonnull Verdict verdict, double rival) {}

    /**
     * The voting step, made to be run a slice at a time so a tick never stalls. {@code observed} holds the key blocks
     * seen, four numbers each: x, y, z, block id.
     */
    public static final class Vote {
        private final List<Bound> ruins;
        private final int[] observed;
        private final int count;
        private final Long2IntOpenHashMap tally = new Long2IntOpenHashMap();
        private final List<Hypothesis> found = new ArrayList<>();
        private int ruin;
        private int rotation;
        private int at;
        private long work;
        private boolean done;

        public Vote(@Nonnull List<Bound> ruins, @Nonnull int[] observed, int count) {
            this.ruins = List.copyOf(ruins);
            this.observed = observed;
            this.count = count;
            this.done = ruins.isEmpty() || count == 0;
        }

        /**
         * Does up to {@code budget} votes.
         *
         * @return true once every vote has been cast and {@link #hypotheses()} is ready
         */
        public boolean step(int budget) {
            int left = budget;
            while (!done && left > 0) {
                Bound b = ruins.get(ruin);
                RuinFingerprint f = b.fingerprint;
                while (at < count && left > 0) {
                    int o = at * 4;
                    int palette = b.keyPaletteById.get(observed[o + 3]);
                    if (palette >= 0) {
                        int[] cells = f.keyCells(palette);
                        int wx = observed[o];
                        int wy = observed[o + 1];
                        int wz = observed[o + 2];
                        for (int c : cells) {
                            tally.addTo(pack(wx - f.turnedX(rotation, c), wy - f.localY(c), wz - f.turnedZ(rotation, c)), 1);
                        }
                        left -= cells.length;
                        work += cells.length;
                    }
                    left--;
                    at++;
                }
                if (at >= count) {
                    endPass(b);
                }
            }
            return done;
        }

        private void endPass(@Nonnull Bound b) {
            int min = b.fingerprint.minVotes();
            List<Hypothesis> pass = new ArrayList<>();
            for (Long2IntMap.Entry e : tally.long2IntEntrySet()) {
                if (e.getIntValue() >= min) {
                    long k = e.getLongKey();
                    pass.add(new Hypothesis(b, rotation, unpackX(k), unpackY(k), unpackZ(k), e.getIntValue()));
                }
            }
            pass.sort(BY_VOTES);
            found.addAll(pass.size() > KEEP_PER_PASS ? pass.subList(0, KEEP_PER_PASS) : pass);
            tally.clear();
            at = 0;
            if (++rotation == 4) {
                rotation = 0;
                if (++ruin == ruins.size()) {
                    done = true;
                    tally.trim();
                }
            }
        }

        /** The readings with enough votes, most votes first. Only after {@link #step} has returned true. */
        @Nonnull
        public List<Hypothesis> hypotheses() {
            List<Hypothesis> out = new ArrayList<>(found);
            out.sort(BY_VOTES);
            return out.size() > KEEP_TOTAL ? new ArrayList<>(out.subList(0, KEEP_TOTAL)) : out;
        }

        /** Votes cast so far, for the log. */
        public long work() {
            return work;
        }
    }

    private static final Comparator<Hypothesis> BY_VOTES = Comparator
        .comparingInt(Hypothesis::votes).reversed()
        .thenComparing(Hypothesis::typeId)
        .thenComparingInt(Hypothesis::rotation)
        .thenComparingInt(Hypothesis::x)
        .thenComparingInt(Hypothesis::y)
        .thenComparingInt(Hypothesis::z);

    /** Every reading with enough votes, cast in one go (tests and small inputs). */
    @Nonnull
    public static List<Hypothesis> vote(@Nonnull List<Bound> ruins, @Nonnull int[] observed, int count) {
        Vote v = new Vote(ruins, observed, count);
        while (!v.step(1 << 20)) {
            // keep going
        }
        return v.hypotheses();
    }

    /** Checks one reading against the world. */
    @Nonnull
    public static Scored score(@Nonnull Hypothesis h, @Nonnull BlockView view) {
        Bound b = h.ruin();
        RuinFingerprint f = b.fingerprint;
        int matched = 0;
        int unloaded = 0;
        int buried = 0;
        int r = h.rotation();
        for (int i = 0, n = f.size(); i < n; i++) {
            int id = view.blockId(h.x() + f.turnedX(r, i), h.y() + f.localY(i), h.z() + f.turnedZ(r, i));
            int palette = f.paletteOf(i);
            if (id == BlockView.NOT_LOADED) {
                unloaded++;
            } else if (id == b.paletteIds[palette]) {
                matched++;
            } else if (f.isRequired(palette)) {
                // For example, the older grasslands story scenery shares the temple masonry but has no portal.
                return new Scored(h, 0, 0, 0, view.boxLoaded(h.box()));
            } else if (id != AIR && f.isSoft(palette) && !b.ruinIds.contains(id)) {
                // The generator writes this block only into air, and something that is no part of a ruin is here:
                // the hillside was. Neither for nor against.
                buried++;
            }
        }
        return new Scored(h, matched, unloaded, buried, view.boxLoaded(h.box()));
    }

    /**
     * Decides which readings stand. Each accepted reading is a clear winner over everything overlapping it; readings
     * that overlap an accepted one are explained by it and get no decision of their own.
     */
    @Nonnull
    public static List<Decision> decide(@Nonnull List<Scored> scored) {
        List<Scored> order = new ArrayList<>(scored);
        order.sort(Comparator.comparingDouble(Scored::score).reversed()
            .thenComparing(Scored::hypothesis, BY_VOTES));
        boolean[] explained = new boolean[order.size()];
        List<Decision> out = new ArrayList<>();
        for (int i = 0; i < order.size(); i++) {
            if (explained[i]) {
                continue;
            }
            Scored c = order.get(i);
            RuinFingerprint f = c.hypothesis().ruin().fingerprint();
            if (c.score() < f.minScore()) {
                out.add(new Decision(c, c.ceiling() >= f.minScore() ? Verdict.WAIT : Verdict.WEAK, 0));
                continue;
            }
            LandmarkBox box = c.hypothesis().box();
            double rival = 0;
            boolean rivalUnloaded = false;
            List<Integer> overlapping = new ArrayList<>();
            for (int j = 0; j < order.size(); j++) {
                if (j == i) {
                    continue;
                }
                Scored o = order.get(j);
                if (!overlaps(box, o.hypothesis().box())) {
                    continue;
                }
                overlapping.add(j);
                if (o.ceiling() > rival) {
                    rival = o.ceiling();
                    rivalUnloaded = o.unloaded() > 0;
                }
            }
            if (c.score() - rival >= f.margin()) {
                if (!c.complete()) {
                    out.add(new Decision(c, Verdict.WAIT, rival));
                    for (int j : overlapping) {
                        explained[j] = true;
                    }
                    continue;
                }
                out.add(new Decision(c, Verdict.ACCEPT, rival));
                for (int j : overlapping) {
                    explained[j] = true;
                }
            } else {
                out.add(new Decision(c, rivalUnloaded || !c.complete() ? Verdict.WAIT : Verdict.AMBIGUOUS, rival));
                if (!rivalUnloaded && c.complete()) {
                    // A refusal covers the whole place: its rivals are part of the same doubt.
                    for (int j : overlapping) {
                        explained[j] = true;
                    }
                }
            }
        }
        return out;
    }

    static boolean overlaps(@Nonnull LandmarkBox a, @Nonnull LandmarkBox b) {
        return a.minX() <= b.maxX() && a.maxX() >= b.minX()
            && a.minY() <= b.maxY() && a.maxY() >= b.minY()
            && a.minZ() <= b.maxZ() && a.maxZ() >= b.minZ();
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x + OFFSET) << 38) | ((long) (z + OFFSET) << 12) | (y + 2048);
    }

    private static int unpackX(long k) {
        return (int) (k >>> 38) - OFFSET;
    }

    private static int unpackZ(long k) {
        return (int) ((k >>> 12) & 0x3FFFFFF) - OFFSET;
    }

    private static int unpackY(long k) {
        return (int) (k & 0xFFF) - 2048;
    }
}
