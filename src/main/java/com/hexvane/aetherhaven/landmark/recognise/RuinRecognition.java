package com.hexvane.aetherhaven.landmark.recognise;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.LandmarkTypeCatalog;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Recognises vanilla ruins in the loaded world and registers them as landmarks. The mod overrides no vanilla prefab:
 * it reads the blocks the generator (any generator, in any version of the world) left behind.
 *
 * <p><b>How a ruin is found.</b> When a chunk section comes into memory, its palette is asked whether it holds any
 * key block of a fingerprint (worked quartzite brick or cobble, planks). Almost no section does, and that is the whole cost for
 * those. A section that does has its key blocks listed once and is queued. A few ticks later the queued sections and
 * their neighbours vote ({@link RuinMatcher}), the readings with enough votes are scored against the full fingerprint,
 * and a clear winner is registered with {@link LandmarkRegistry} and given its socket ({@link SocketPlacer}).
 *
 * <p><b>What it never does.</b> It never loads or generates a chunk: it only ever reads sections that are already in
 * memory, and a reading whose footprint is not all loaded waits (it is tried again twice a second for as long as its
 * sections stay loaded). It reads blocks only on the world thread. It does a bounded amount of work per
 * tick ({@link #VOTES_PER_TICK}, {@link #SCORES_PER_TICK}). With the Landmarks feature off none of it runs. It does
 * not look at spawn markers or mobs at all, so a ruin whose guardians are dead, or whose markers are parked in a
 * section nobody is near, is recognised the same.
 *
 * <p>All state is per world and touched only on that world's thread.
 */
public final class RuinRecognition {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** Votes cast per tick while a batch is being worked through (about a millisecond). */
    static final int VOTES_PER_TICK = 40_000;
    /** Readings scored per tick; each reads a few hundred blocks. */
    static final int SCORES_PER_TICK = 4;
    /** Ticks without a new section before a batch starts, so one arrival of chunks is one batch. */
    static final int QUIET_TICKS = 10;
    /** A batch starts after this many ticks even if sections keep arriving. */
    static final int MAX_PENDING_TICKS = 60;
    /** How often the waiting batches are looked at again. */
    static final int RETRY_TICKS = 15;

    private static final ConcurrentHashMap<String, State> STATES = new ConcurrentHashMap<>();
    @Nullable
    private static volatile Binding binding;
    /** Raised by tests and by the evidence runs to log every refusal, not only what registers. */
    private static volatile boolean verbose = Boolean.getBoolean("aetherhaven.landmarks.recogniseLog");

    private RuinRecognition() {}

    /** The fingerprints bound to this server's block ids, rebuilt whenever the landmark types are reloaded. */
    record Binding(
        @Nonnull LandmarkTypeCatalog types, @Nonnull List<RuinMatcher.Bound> ruins, @Nonnull IntArrayList keyIds,
        @Nonnull Map<String, RuinMatcher.Bound> byType
    ) {}

    /** One batch: sections whose key blocks voted, the readings that came out, and how often it has been tried. */
    private static final class Job {
        final LongOpenHashSet sections;
        @Nullable
        RuinMatcher.Vote vote;
        List<RuinMatcher.Hypothesis> hypotheses = List.of();
        final List<RuinMatcher.Scored> scored = new ArrayList<>();
        int tries;
        long votes;

        Job(@Nonnull LongOpenHashSet sections, @Nonnull RuinMatcher.Vote vote) {
            this.sections = sections;
            this.vote = vote;
        }
    }

    private static final class State {
        final WeakReference<World> world;
        @Nullable
        Binding binding;
        /** Loaded sections that hold key blocks: section key to x, y, z, block id of each. */
        final Long2ObjectOpenHashMap<int[]> observed = new Long2ObjectOpenHashMap<>();
        final LongOpenHashSet pending = new LongOpenHashSet();
        final List<Job> waiting = new ArrayList<>();
        final Set<String> said = new HashSet<>();
        /** Ruins an admin told the registry to forget: not registered again until the server restarts. */
        final Set<String> forgotten = new HashSet<>();
        @Nullable
        Job job;
        int quiet;
        int pendingAge;
        long tick;

        State(@Nonnull World world) {
            this.world = new WeakReference<>(world);
        }

        void reset() {
            observed.clear();
            pending.clear();
            waiting.clear();
            job = null;
            quiet = 0;
            pendingAge = 0;
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Entry points (world thread)

    /** A chunk section came into memory. Called from {@link RuinSectionWatchSystem}. */
    static void sectionLoaded(@Nonnull World world, @Nonnull ChunkSection where, @Nonnull BlockSection blocks) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        Binding b = binding();
        if (b.ruins().isEmpty()) {
            return;
        }
        State s = state(world);
        if (s.binding != b) {
            return; // the next tick binds and reads every loaded section, this one included
        }
        observe(s, b, where.getX(), where.getY(), where.getZ(), blocks);
    }

    /** A chunk section left memory. */
    static void sectionUnloaded(@Nonnull World world, @Nonnull ChunkSection where) {
        State s = STATES.get(world.getName());
        if (s == null || s.world.get() != world) {
            return;
        }
        long key = sectionKey(where.getX(), where.getY(), where.getZ());
        s.observed.remove(key);
        s.pending.remove(key);
    }

    /**
     * Whether {@link #tick} has anything to do this tick. With the feature off, or with nothing queued, the answer is
     * no and nothing else runs. Called every tick from {@link RuinRecognitionTickSystem}, so it is kept trivial.
     */
    static boolean wantsTick(@Nonnull World world) {
        if (!LandmarksFeature.enabled()) {
            if (!STATES.isEmpty()) {
                STATES.remove(world.getName());
            }
            return false;
        }
        State s = STATES.get(world.getName());
        if (s == null || s.world.get() != world || s.binding != binding()) {
            return true;
        }
        return s.job != null || !s.pending.isEmpty() || !s.waiting.isEmpty();
    }

    /** One slice of work, run as a world task (it may change blocks and records). World thread. */
    static void tick(@Nonnull World world, @Nonnull Store<ChunkStore> store) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        Binding b = binding();
        State s = state(world);
        if (s.binding != b) {
            s.reset();
            s.binding = b;
            if (!b.ruins().isEmpty()) {
                readLoadedSections(store, s, b);
            }
        }
        if (b.ruins().isEmpty()) {
            return;
        }
        s.tick++;
        if (s.job == null) {
            if (!s.pending.isEmpty()) {
                s.quiet++;
                s.pendingAge++;
                if (s.quiet >= QUIET_TICKS || s.pendingAge >= MAX_PENDING_TICKS) {
                    s.job = startBatch(s, b);
                }
            }
            if (s.job == null && !s.waiting.isEmpty() && s.tick % RETRY_TICKS == 0) {
                s.job = nextReady(world, s);
            }
        }
        if (s.job != null && work(world, s, s.job)) {
            s.job = null;
        }
    }

    /**
     * A landmark was forgotten by an admin. Its ruin still stands and is still loaded, so without this it would be
     * recognised again within the second. It is left alone for the rest of this server run; after a restart it is
     * found again like any other ruin. World thread.
     */
    static void forgotten(@Nonnull World world, @Nonnull LandmarkRecord record) {
        if (!"recognised".equals(record.source())) {
            return;
        }
        state(world).forgotten.add(record.type() + "@" + record.originX() + "," + record.originY() + "," + record.originZ());
    }

    /** Forgets everything (plugin shutdown, tests). */
    static void clearAll() {
        STATES.clear();
        binding = null;
    }

    static void setVerbose(boolean on) {
        verbose = on;
    }

    /**
     * Reads every loaded section of the world again and queues what holds key blocks: for an admin who wants a ruin
     * looked at again now (after repairing one by hand, say) rather than when its chunks next load. World thread.
     *
     * @return the number of loaded sections that hold key blocks
     */
    public static int rescan(@Nonnull World world) {
        if (!world.isInThread()) {
            throw new IllegalStateException("Landmarks must be used on the thread of world " + world.getName());
        }
        if (!LandmarksFeature.enabled()) {
            return 0;
        }
        Binding b = binding();
        State s = state(world);
        s.reset();
        s.binding = b;
        if (b.ruins().isEmpty()) {
            return 0;
        }
        readLoadedSections(world.getChunkStore().getStore(), s, b);
        return s.observed.size();
    }

    // ------------------------------------------------------------------------------------------------------------

    @Nonnull
    private static State state(@Nonnull World world) {
        State s = STATES.get(world.getName());
        if (s == null || s.world.get() != world) {
            s = new State(world);
            STATES.put(world.getName(), s);
        }
        return s;
    }

    /** The fingerprints for the landmark types now loaded. Rebuilt when the type catalog is replaced. */
    @Nonnull
    static Binding binding() {
        LandmarkTypeCatalog types = LandmarkTypeCatalog.get();
        Binding b = binding;
        if (b != null && b.types() == types) {
            return b;
        }
        synchronized (RuinRecognition.class) {
            b = binding;
            if (b != null && b.types() == types) {
                return b;
            }
            b = bind(types);
            binding = b;
            return b;
        }
    }

    @Nonnull
    private static Binding bind(@Nonnull LandmarkTypeCatalog types) {
        List<RuinMatcher.Bound> ruins = new ArrayList<>();
        Map<String, RuinMatcher.Bound> byType = new LinkedHashMap<>();
        IntArrayList keyIds = new IntArrayList();
        if (!types.all().isEmpty()) {
            RuinFingerprintCatalog catalog = RuinFingerprintCatalog.load(RuinRecognition.class.getClassLoader());
            var blocks = BlockType.getAssetMap();
            for (RuinFingerprint f : catalog.all()) {
                LandmarkType type = types.byId(f.typeId());
                if (type == null) {
                    LOG.atWarning().log("Landmark fingerprint %s is for %s, which is not a landmark type: not used",
                        f.source(), f.typeId());
                    continue;
                }
                try {
                    RuinMatcher.Bound bound = new RuinMatcher.Bound(f, type.footprint(), blocks::getIndex);
                    ruins.add(bound);
                    byType.put(f.typeId(), bound);
                    for (int id : bound.keyBlockIds()) {
                        if (!keyIds.contains(id)) {
                            keyIds.add(id);
                        }
                    }
                } catch (IllegalArgumentException e) {
                    LOG.atWarning().log("Landmark fingerprint %s cannot be used (%s): %s will not be recognised",
                        f.source(), e.getMessage(), f.typeId());
                }
            }
            LOG.atInfo().log("Ruin recognition ready: %d fingerprints, %d key block kinds", ruins.size(), keyIds.size());
        }
        return new Binding(types, List.copyOf(ruins), keyIds, byType);
    }

    private static void readLoadedSections(@Nonnull Store<ChunkStore> store, @Nonnull State s, @Nonnull Binding b) {
        var sectionType = ChunkSection.getComponentType();
        var blockType = BlockSection.getComponentType();
        store.forEachChunk(RuinSectionWatchSystem.QUERY, (chunk, buffer) -> {
            for (int i = 0, n = chunk.size(); i < n; i++) {
                ChunkSection where = chunk.getComponent(i, sectionType);
                BlockSection blocks = chunk.getComponent(i, blockType);
                if (where != null && blocks != null) {
                    observe(s, b, where.getX(), where.getY(), where.getZ(), blocks);
                }
            }
        });
    }

    private static void observe(@Nonnull State s, @Nonnull Binding b, int sx, int sy, int sz, @Nonnull BlockSection blocks) {
        long key = sectionKey(sx, sy, sz);
        if (!blocks.containsAny(b.keyIds())) {
            s.observed.remove(key);
            return;
        }
        IntArrayList cells = new IntArrayList();
        int baseX = sx << 5;
        int baseY = sy << 5;
        int baseZ = sz << 5;
        blocks.find(b.keyIds(), (index, blockId) -> {
            cells.add(baseX + ChunkUtil.xFromIndex(index));
            cells.add(baseY + ChunkUtil.yFromIndex(index));
            cells.add(baseZ + ChunkUtil.zFromIndex(index));
            cells.add(blockId);
        });
        if (cells.isEmpty()) {
            s.observed.remove(key);
            return;
        }
        s.observed.put(key, cells.toIntArray());
        s.pending.add(key);
        s.quiet = 0;
    }

    /**
     * The first waiting batch one of whose readings now has its whole footprint in memory: a cheap look (a few
     * section lookups each), so a batch is only scored again when that can change the answer. A batch none of whose
     * sections is still seen is dropped; its ruin is queued afresh when it loads again.
     */
    @Nullable
    private static Job nextReady(@Nonnull World world, @Nonnull State s) {
        WorldBlockView view = new WorldBlockView(world);
        for (var it = s.waiting.iterator(); it.hasNext();) {
            Job job = it.next();
            if (!stillSeen(s, job)) {
                it.remove();
                continue;
            }
            for (RuinMatcher.Hypothesis h : job.hypotheses) {
                if (view.boxLoaded(h.box())) {
                    it.remove();
                    return job;
                }
            }
        }
        return null;
    }

    /** Gathers the queued sections and every observed neighbour of them into one vote. */
    @Nonnull
    private static Job startBatch(@Nonnull State s, @Nonnull Binding b) {
        LongOpenHashSet sections = new LongOpenHashSet();
        var it = s.pending.iterator();
        while (it.hasNext()) {
            long key = it.nextLong();
            int sx = sectionX(key);
            int sy = sectionY(key);
            int sz = sectionZ(key);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long near = sectionKey(sx + dx, sy + dy, sz + dz);
                        if (s.observed.containsKey(near)) {
                            sections.add(near);
                        }
                    }
                }
            }
        }
        s.pending.clear();
        s.quiet = 0;
        s.pendingAge = 0;
        // This vote covers everything an older waiting batch saw of these sections: one batch per place, not a pile.
        s.waiting.removeIf(old -> intersects(old.sections, sections));
        IntArrayList all = new IntArrayList();
        var each = sections.iterator();
        while (each.hasNext()) {
            int[] cells = s.observed.get(each.nextLong());
            if (cells != null) {
                all.addElements(all.size(), cells);
            }
        }
        return new Job(sections, new RuinMatcher.Vote(b.ruins(), all.elements(), all.size() / 4));
    }

    /**
     * One tick's slice of a batch.
     *
     * @return true when the batch is finished or has been put aside to wait
     */
    private static boolean work(@Nonnull World world, @Nonnull State s, @Nonnull Job job) {
        if (job.vote != null) {
            if (!job.vote.step(VOTES_PER_TICK)) {
                return false;
            }
            job.hypotheses = job.vote.hypotheses();
            job.votes = job.vote.work();
            if (verbose) {
                LOG.atInfo().log("Recognition batch: %d sections, %d votes cast, %d readings to score", job.sections.size(),
                    job.votes, job.hypotheses.size());
            }
            job.vote = null;
            job.scored.clear();
        }
        if (job.hypotheses.isEmpty()) {
            return true;
        }
        if (job.scored.size() < job.hypotheses.size()) {
            WorldBlockView view = new WorldBlockView(world);
            for (int n = 0; n < SCORES_PER_TICK && job.scored.size() < job.hypotheses.size(); n++) {
                job.scored.add(RuinMatcher.score(job.hypotheses.get(job.scored.size()), view));
            }
            if (job.scored.size() < job.hypotheses.size()) {
                return false;
            }
        }
        boolean wait = false;
        for (RuinMatcher.Decision d : RuinMatcher.decide(job.scored)) {
            switch (d.verdict()) {
                case ACCEPT -> accept(world, s, d);
                case WAIT -> {
                    wait = true;
                    if (verbose) {
                        RuinMatcher.Hypothesis h = d.scored().hypothesis();
                        sayOnce(s, "wait " + key(h),
                            "Candidate %s at %d, %d, %d turned %d: %d of %d cells not loaded yet, footprint loaded %s, %d votes, nearest player %s blocks away",
                            h.typeId(), h.x(), h.y(), h.z(), LandmarkRotation.toDegrees(h.rotation()), d.scored().unloaded(),
                            d.scored().total(), d.scored().footprintLoaded(), h.votes(), nearestPlayer(world, h));
                    }
                }
                case WEAK, AMBIGUOUS -> refuse(s, d);
            }
        }
        if (wait && stillSeen(s, job)) {
            job.scored.clear();
            s.waiting.add(job);
        }
        return true;
    }

    private static boolean intersects(@Nonnull LongOpenHashSet a, @Nonnull LongOpenHashSet b) {
        var it = a.iterator();
        while (it.hasNext()) {
            if (b.contains(it.nextLong())) {
                return true;
            }
        }
        return false;
    }

    private static boolean stillSeen(@Nonnull State s, @Nonnull Job job) {
        var it = job.sections.iterator();
        while (it.hasNext()) {
            if (s.observed.containsKey(it.nextLong())) {
                return true;
            }
        }
        return false;
    }

    private static void accept(@Nonnull World world, @Nonnull State s, @Nonnull RuinMatcher.Decision d) {
        RuinMatcher.Hypothesis h = d.scored().hypothesis();
        LandmarkType type = LandmarkTypeCatalog.get().byId(h.typeId());
        if (type == null || !type.availableIn(world)) {
            // The Hidden Oasis instance reuses the desert village's chieftain lodge.
            return;
        }
        LandmarkBox box = h.box();
        // Never a second landmark on one spot: a ruin registered by hand or by an older reading stays as it is.
        LandmarkRecord same = null;
        for (int cx = box.minX() >> 5; cx <= box.maxX() >> 5; cx++) {
            for (int cz = box.minZ() >> 5; cz <= box.maxZ() >> 5; cz++) {
                for (LandmarkRecord r : LandmarkRegistry.inChunk(world, cx, cz)) {
                    if (!RuinMatcher.overlaps(box, r.bounds())) {
                        continue;
                    }
                    boolean identical = r.type().equals(h.typeId()) && r.originX() == h.x() && r.originY() == h.y()
                        && r.originZ() == h.z() && r.rotation() == h.rotation();
                    if (!identical) {
                        sayOnce(s, "taken " + key(h), "Recognised %s at %d, %d, %d turned %d, but landmark %s is already there: left as it is",
                            h.typeId(), h.x(), h.y(), h.z(), LandmarkRotation.toDegrees(h.rotation()), r);
                        return;
                    }
                    same = r;
                }
            }
        }
        LandmarkRecord record = same;
        if (record == null && s.forgotten.contains(h.typeId() + "@" + h.x() + "," + h.y() + "," + h.z())) {
            sayOnce(s, "forgot " + key(h), "%s at %d, %d, %d was forgotten by an admin: not registered again until the server restarts",
                h.typeId(), h.x(), h.y(), h.z());
            return;
        }
        if (record == null) {
            LandmarkRegistry.Result result =
                LandmarkRegistry.registerDetailed(world, h.typeId(), h.x(), h.y(), h.z(), h.rotation(), "recognised");
            record = result.record();
            if (record == null) {
                return;
            }
            if (result.status() == LandmarkRegistry.Status.CREATED) {
                LOG.atInfo().log(
                    "Recognised %s at %d, %d, %d turned %d: %d of %d cells match (%s), %d more buried in the hillside, next best reading %s, %d votes, nearest player %s blocks away",
                    h.typeId(), h.x(), h.y(), h.z(), LandmarkRotation.toDegrees(h.rotation()), d.scored().matched(),
                    d.scored().total(), percent(d.scored().score()), d.scored().buried(), percent(d.rival()), h.votes(),
                    nearestPlayer(world, h));
            }
        }
        SocketPlacer.ensure(world, record, type, h.ruin().fingerprint());
    }

    private static void refuse(@Nonnull State s, @Nonnull RuinMatcher.Decision d) {
        if (!verbose) {
            return;
        }
        RuinMatcher.Hypothesis h = d.scored().hypothesis();
        sayOnce(s, "no " + key(h),
            "Not recognised: %s at %d, %d, %d turned %d scores %s (needs %s), next best reading %s, %d votes: %s",
            h.typeId(), h.x(), h.y(), h.z(), LandmarkRotation.toDegrees(h.rotation()), percent(d.scored().score()),
            percent(h.ruin().fingerprint().minScore()), percent(d.rival()), h.votes(),
            d.verdict() == RuinMatcher.Verdict.AMBIGUOUS ? "no clear winner" : "too few cells match");
    }

    private static void sayOnce(@Nonnull State s, @Nonnull String what, @Nonnull String format, Object... args) {
        if (s.said.size() > 4096) {
            s.said.clear();
        }
        if (s.said.add(what)) {
            LOG.atInfo().log(String.format(Locale.ROOT, format, args));
        }
    }

    @Nonnull
    private static String key(@Nonnull RuinMatcher.Hypothesis h) {
        return h.typeId() + "@" + h.x() + "," + h.y() + "," + h.z() + "/" + h.rotation();
    }

    @Nonnull
    private static String percent(double share) {
        return String.format(Locale.ROOT, "%.1f%%", share * 100.0);
    }

    /** Distance in blocks from the ruin's origin to the nearest player of the world, for the log. */
    @Nonnull
    private static String nearestPlayer(@Nonnull World world, @Nonnull RuinMatcher.Hypothesis h) {
        double best = Double.MAX_VALUE;
        for (PlayerRef p : world.getPlayerRefs()) {
            var t = p.getTransform();
            if (t == null || t.getPosition() == null) {
                continue;
            }
            double dx = t.getPosition().x - (h.x() + 0.5);
            double dz = t.getPosition().z - (h.z() + 0.5);
            best = Math.min(best, Math.sqrt(dx * dx + dz * dz));
        }
        return best == Double.MAX_VALUE ? "no" : String.format(Locale.ROOT, "%.0f", best);
    }

    private static long sectionKey(int sx, int sy, int sz) {
        return ((long) (sx & 0x3FFFFFF) << 38) | ((long) (sz & 0x3FFFFFF) << 12) | (sy & 0xFFF);
    }

    private static int sectionX(long key) {
        return (int) (key >> 38);
    }

    private static int sectionZ(long key) {
        return (int) (key << 26 >> 38);
    }

    private static int sectionY(long key) {
        return (int) (key << 52 >> 52);
    }
}
