package com.hexvane.aetherhaven.museum;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Engine-free rules for the gallery fixtures: which fossil stage the collection has earned, and what each stage adds.
 * The thresholds come from {@code fixtures.json} as fractions of the whole catalog, so a pack that adds a wing does
 * not break them.
 */
public final class MuseumFixturePolicy {
    public static final String FOSSIL_PREFIX = "Aetherhaven_Museum_Fossil_Stage_";
    public static final int FOSSIL_STAGES = 5;
    public static final String BANNER_FURLED = "Aetherhaven_Museum_Banner_Furled";
    public static final String BANNER_UNFURLED = "Aetherhaven_Museum_Banner_Unfurled";
    public static final String LANG = "aetherhaven_museum_fixtures.";
    /** Fraction of the catalog on show that raises the fossil to stages 2, 3 and 4. Stage 5 needs everything. */
    public static final List<Double> DEFAULT_THRESHOLDS = List.of(0.08, 0.35, 0.65);

    private MuseumFixturePolicy() {}

    @Nonnull
    public static String fossilBlock(int stage) {
        return FOSSIL_PREFIX + Math.max(1, Math.min(FOSSIL_STAGES, stage));
    }

    /** The stage of a fossil block id, or 0 when it is not one. */
    public static int stageOf(@Nullable String blockId) {
        if (blockId == null || !blockId.startsWith(FOSSIL_PREFIX)) {
            return 0;
        }
        try {
            int stage = Integer.parseInt(blockId.substring(FOSSIL_PREFIX.length()));
            return stage >= 1 && stage <= FOSSIL_STAGES ? stage : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * The stage the dais should show. Stage 1 (the empty mount) from the first visit; stage 5 only when every exhibit
     * of the catalog is on show, never by rounding; in between, one stage per threshold reached.
     */
    public static int stage(int shown, int total, @Nonnull List<Double> thresholds) {
        if (total <= 0 || shown <= 0) {
            return 1;
        }
        if (shown >= total) {
            return FOSSIL_STAGES;
        }
        double fraction = (double) shown / total;
        int stage = 1;
        for (int i = 0; i < thresholds.size() && i < FOSSIL_STAGES - 2; i++) {
            if (fraction >= thresholds.get(i)) {
                stage = i + 2;
            }
        }
        return stage;
    }

    /** The fewest exhibits on show that give {@code stage}, or -1 when no count does. */
    public static int neededFor(int stage, int total, @Nonnull List<Double> thresholds) {
        for (int shown = 0; shown <= total; shown++) {
            if (stage(shown, total, thresholds) >= stage) {
                return shown;
            }
        }
        return -1;
    }

    /** Town log key naming what a stage mounted. */
    @Nonnull
    public static String logKey(int stage) {
        return LANG + "stage" + Math.max(2, Math.min(FOSSIL_STAGES, stage)) + ".townLog";
    }

    /** Line told to everyone in the galleries when a stage is mounted. */
    @Nonnull
    public static String chatKey(int stage) {
        return LANG + "stage" + Math.max(2, Math.min(FOSSIL_STAGES, stage)) + ".galleries";
    }

    /**
     * Thresholds from {@code fixtures.json}: {@code {"fossil": {"stageThresholds": [0.08, 0.35, 0.65]}}}. Anything
     * missing, out of order or outside (0, 1) gives the defaults, so a broken file never stalls or skips a stage.
     */
    @Nonnull
    public static List<Double> parseThresholds(@Nullable Reader reader) {
        if (reader == null) {
            return DEFAULT_THRESHOLDS;
        }
        try {
            JsonElement root = JsonParser.parseReader(reader);
            if (!root.isJsonObject() || !root.getAsJsonObject().has("fossil")) {
                return DEFAULT_THRESHOLDS;
            }
            JsonObject fossil = root.getAsJsonObject().getAsJsonObject("fossil");
            if (fossil == null || !fossil.has("stageThresholds")) {
                return DEFAULT_THRESHOLDS;
            }
            JsonArray array = fossil.getAsJsonArray("stageThresholds");
            List<Double> out = new ArrayList<>();
            double last = 0;
            for (JsonElement element : array) {
                double value = element.getAsDouble();
                if (!(value > last) || !(value < 1.0)) {
                    return DEFAULT_THRESHOLDS;
                }
                out.add(value);
                last = value;
            }
            return out.size() == FOSSIL_STAGES - 2 ? List.copyOf(out) : DEFAULT_THRESHOLDS;
        } catch (RuntimeException e) {
            return DEFAULT_THRESHOLDS;
        }
    }

    /** One cell of a multi-cell block: where it is and which filler offset it carries (0 for the origin). */
    public record Cell(int x, int y, int z, int filler) {}

    /** What one cell holds now. {@code block} is the block id string, or null for anything not a fixture. */
    public record Seen(@Nullable String block, int rotation, int filler) {}

    @FunctionalInterface
    public interface Reader3 {
        @Nullable
        Seen read(int x, int y, int z);
    }

    /**
     * True when the wanted block stands in exactly its cells (id, turn and filler) and no other fixture block from
     * {@code family} is left in any of {@code scan}. Unloaded cells (null reads) count as not right.
     */
    public static boolean standsRight(
        @Nonnull String wanted, int rotation, @Nonnull List<Cell> wantedCells, @Nonnull List<Cell> scan,
        @Nonnull java.util.function.Predicate<String> family, @Nonnull Reader3 reader
    ) {
        java.util.Set<Long> mine = new java.util.HashSet<>();
        for (Cell cell : wantedCells) {
            Seen seen = reader.read(cell.x(), cell.y(), cell.z());
            if (seen == null || !wanted.equals(seen.block()) || seen.rotation() != rotation || seen.filler() != cell.filler()) {
                return false;
            }
            mine.add(key(cell.x(), cell.y(), cell.z()));
        }
        for (Cell cell : scan) {
            if (mine.contains(key(cell.x(), cell.y(), cell.z()))) {
                continue;
            }
            Seen seen = reader.read(cell.x(), cell.y(), cell.z());
            if (seen == null || (seen.block() != null && family.test(seen.block()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * The order of fixture passes. A ticket is taken together with the record read (home thread), so tickets follow the
     * record's order. A pass may write only when its ticket is not older than the newest one already admitted for the
     * same town: an older read is stale and would undo what a newer one set. Thread safe.
     */
    public static final class PassOrder {
        private final java.util.concurrent.atomic.AtomicLong tickets = new java.util.concurrent.atomic.AtomicLong();
        private final java.util.concurrent.ConcurrentHashMap<java.util.UUID, Long> admitted = new java.util.concurrent.ConcurrentHashMap<>();

        public long ticket() {
            return tickets.incrementAndGet();
        }

        /** True, and remembered, when {@code ticket} is at least the newest admitted for {@code town}. */
        public boolean admit(@Nonnull java.util.UUID town, long ticket) {
            boolean[] ok = {false};
            admitted.compute(town, (id, last) -> {
                if (last == null || ticket >= last) {
                    ok[0] = true;
                    return ticket;
                }
                return last;
            });
            return ok[0];
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }
}
