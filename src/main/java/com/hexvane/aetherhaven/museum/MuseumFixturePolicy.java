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

    // ------------------------------------------------------------------------------------ set pieces (Museum 2)

    /** The highest {@code "schema"} of a set piece file this Aetherhaven reads. */
    public static final int SET_PIECE_SCHEMA = 1;
    /** A set piece {@code room} that means "every placed room, counting that room's own wing" (banners, signs). */
    public static final String EVERY_ROOM = "*";

    /**
     * A set piece as read from its file, plus what only this reader knows: {@code base}, the block a cell found by
     * scanning shows at stage 0 (for an {@link #EVERY_ROOM} piece with no {@code cell}: its cells are every cell of the
     * room holding {@code base} or one of {@code blocks}).
     */
    public record ReadPiece(@Nonnull MuseumSetPiece piece, @Nullable String base, @Nonnull String source) {
        public boolean scans() {
            return piece.cell() == null && base != null && !piece.blocks().isEmpty();
        }

        /** Every block the piece may leave standing in a cell: base first, then one per stage. */
        @Nonnull
        public List<String> family() {
            List<String> family = new ArrayList<>();
            if (base != null) {
                family.add(base);
            }
            for (String block : piece.blocks()) {
                if (!family.contains(block)) {
                    family.add(block);
                }
            }
            return family;
        }

        public int stages() {
            return scans() ? piece.blocks().size() : piece.stages();
        }
    }

    /**
     * Reads one set piece file: either one piece ({@code {"schema": 1, "id": ...}}) or several
     * ({@code {"schema": 1, "setPieces": [ ... ]}}). Every piece left out adds ONE line to {@code refusals} naming the
     * file and the id. Never throws.
     */
    @Nonnull
    public static List<ReadPiece> parseSetPieces(@Nullable Reader reader, @Nonnull String source, @Nonnull List<String> refusals) {
        List<ReadPiece> out = new ArrayList<>();
        if (reader == null) {
            return out;
        }
        JsonElement root;
        try {
            root = JsonParser.parseReader(reader);
        } catch (RuntimeException e) {
            refusals.add("Museum: " + source + " is not readable JSON; left out");
            return out;
        }
        if (!root.isJsonObject()) {
            refusals.add("Museum: " + source + " is not a set piece object; left out");
            return out;
        }
        JsonObject file = root.getAsJsonObject();
        int fileSchema = intOr(file, "schema", 1);
        if (fileSchema > SET_PIECE_SCHEMA) {
            refusals.add("Museum: " + source + " is schema " + fileSchema + ", this Aetherhaven reads up to " + SET_PIECE_SCHEMA + "; left out");
            return out;
        }
        List<JsonObject> pieces = new ArrayList<>();
        if (file.has("setPieces") && file.get("setPieces").isJsonArray()) {
            for (JsonElement element : file.getAsJsonArray("setPieces")) {
                if (element.isJsonObject()) {
                    pieces.add(element.getAsJsonObject());
                }
            }
        } else {
            pieces.add(file);
        }
        for (JsonObject object : pieces) {
            String id = stringOr(object, "id");
            try {
                int schema = intOr(object, "schema", fileSchema);
                if (schema > SET_PIECE_SCHEMA) {
                    refusals.add("Museum: " + source + " is schema " + schema + ", this Aetherhaven reads up to " + SET_PIECE_SCHEMA + "; left out (" + id + ")");
                    continue;
                }
                String why = null;
                MuseumSetPiece.When when = parseWhen(object.get("when"));
                if (when == null) {
                    why = "its when names no condition or more than one";
                }
                List<String> blocks = new ArrayList<>();
                if (object.has("blocks") && object.get("blocks").isJsonArray()) {
                    for (JsonElement block : object.getAsJsonArray("blocks")) {
                        blocks.add(block.getAsString());
                    }
                }
                List<List<MuseumSetPiece.Write>> writes = new ArrayList<>();
                if (object.has("writes") && object.get("writes").isJsonArray()) {
                    for (JsonElement stage : object.getAsJsonArray("writes")) {
                        List<MuseumSetPiece.Write> list = new ArrayList<>();
                        for (JsonElement write : stage.getAsJsonArray()) {
                            JsonArray w = write.getAsJsonArray();
                            if (w.size() != 4 && w.size() != 5) {
                                throw new IllegalArgumentException("a write is not [x, y, z, \"Block\"] or [x, y, z, \"Block\", \"facing\"]");
                            }
                            String facing = w.size() == 5 ? w.get(4).getAsString() : null;
                            if (facing != null && !List.of("south", "east", "north", "west").contains(facing)) {
                                throw new IllegalArgumentException("a write faces " + facing + ", not south, east, north or west");
                            }
                            list.add(new MuseumSetPiece.Write(w.get(0).getAsInt(), w.get(1).getAsInt(), w.get(2).getAsInt(), w.get(3).getAsString(), facing));
                        }
                        writes.add(list);
                    }
                }
                MuseumSetPiece.Specimen specimen = null;
                if (object.has("specimen") && object.get("specimen").isJsonObject()) {
                    JsonObject s = object.getAsJsonObject("specimen");
                    specimen = new MuseumSetPiece.Specimen(stringOr(s, "model"), doubleOr(s, "x", 0), doubleOr(s, "y", 0), doubleOr(s, "z", 0),
                        (float) doubleOr(s, "yawDegrees", 0), doubleOr(s, "scale", 0),
                        s.has("posed") && s.get("posed").isJsonPrimitive() && s.get("posed").getAsBoolean());
                }
                int[] cell = null;
                if (object.has("cell") && object.get("cell").isJsonArray()) {
                    JsonArray c = object.getAsJsonArray("cell");
                    cell = c.size() == 3 ? new int[] {c.get(0).getAsInt(), c.get(1).getAsInt(), c.get(2).getAsInt()} : null;
                }
                boolean sticky = !object.has("sticky") || object.get("sticky").getAsBoolean();
                MuseumSetPiece piece = new MuseumSetPiece(schema, id, stringOr(object, "room"), stringOr(object, "wing"), sticky,
                    when == null ? MuseumSetPiece.When.NEVER : when, cell, stringOr(object, "facing"), blocks, writes, specimen);
                String base = stringOr(object, "base");
                ReadPiece read = new ReadPiece(piece, base == null || base.isBlank() ? null : base.trim(), source);
                if (why == null && (piece.id().isEmpty() || piece.room().isEmpty())) {
                    why = "it has no id or no room";
                }
                if (why == null && read.stages() <= 0) {
                    why = "it has no effect (blocks with a cell or a base, writes, or a specimen)";
                }
                if (why == null && EVERY_ROOM.equals(piece.room()) && !read.scans()) {
                    why = "a piece for every room needs a base block and blocks, and no cell";
                }
                if (why != null) {
                    refusals.add("Museum: set piece " + (id == null || id.isEmpty() ? "(no id)" : id) + " in " + source + " left out: " + why);
                    continue;
                }
                out.add(read);
            } catch (RuntimeException e) {
                refusals.add("Museum: set piece " + (id == null || id.isEmpty() ? "(no id)" : id) + " in " + source + " left out: " + e.getMessage());
            }
        }
        return out;
    }

    /** The one condition of a {@code when}, or null when it names none or more than one. */
    @Nullable
    static MuseumSetPiece.When parseWhen(@Nullable JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        JsonObject when = element.getAsJsonObject();
        int named = 0;
        double[] museum = null;
        double[] wing = null;
        String wingComplete = null;
        String setComplete = null;
        String mountComplete = null;
        java.util.Map<String, int[]> habitat = new java.util.LinkedHashMap<>();
        List<String> allOf = new ArrayList<>();
        String boss = null;
        for (var entry : when.entrySet()) {
            JsonElement v = entry.getValue();
            switch (entry.getKey()) {
                case "museumFraction" -> { museum = doubles(v); named++; }
                case "wingFraction" -> { wing = doubles(v); named++; }
                case "wingComplete" -> { wingComplete = v.getAsString(); named++; }
                case "setComplete" -> { setComplete = v.getAsString(); named++; }
                case "mountComplete" -> { mountComplete = v.getAsString(); named++; }
                case "habitatCount" -> {
                    for (var h : v.getAsJsonObject().entrySet()) {
                        JsonArray a = h.getValue().getAsJsonArray();
                        int[] counts = new int[a.size()];
                        for (int i = 0; i < counts.length; i++) {
                            counts[i] = a.get(i).getAsInt();
                        }
                        habitat.put(h.getKey(), counts);
                    }
                    if (habitat.size() != 1) {
                        return null;
                    }
                    named++;
                }
                case "allOf" -> {
                    for (JsonElement item : v.getAsJsonArray()) {
                        allOf.add(item.getAsString());
                    }
                    if (allOf.isEmpty()) {
                        return null;
                    }
                    named++;
                }
                case "bossDefeated" -> {
                    // One memory id, or a list of them (any one defeated counts: a boss's normal and hard roles).
                    List<String> ids = new ArrayList<>();
                    if (v.isJsonArray()) {
                        for (JsonElement item : v.getAsJsonArray()) {
                            ids.add(item.getAsString().trim());
                        }
                    } else {
                        ids.add(v.getAsString().trim());
                    }
                    if (ids.isEmpty() || ids.stream().anyMatch(id -> id.isEmpty() || id.contains(MuseumSetPiece.BOSS_SEPARATOR))) {
                        return null;
                    }
                    boss = String.join(MuseumSetPiece.BOSS_SEPARATOR, ids);
                    named++;
                }
                default -> { return null; }
            }
        }
        return named == 1 ? new MuseumSetPiece.When(museum, wing, wingComplete, setComplete, mountComplete, habitat, allOf, boss) : null;
    }

    /** What the conditions count, over the town record, the catalogue and the plan. Pure answers, any source. */
    public interface Facts {
        int museumShown();

        int museumTotal();

        int wingShown(@Nonnull String wingId);

        int wingTotal(@Nonnull String wingId);

        /** The sticky completed flag, or every exhibit on show now. */
        boolean wingComplete(@Nonnull String wingId);

        /** Every exhibit of the set on show (false for a set with no exhibits). */
        boolean setComplete(@Nonnull String wingId, @Nonnull String setId);

        /** Every bound seat of the mount filled (false for an unknown mount or one with no bound seat). */
        boolean mountComplete(@Nonnull String roomId, @Nonnull String mountId);

        int habitatCount(@Nonnull String roomId, @Nonnull String habitatId);

        boolean shown(@Nonnull String wingId, @Nonnull String itemId);

        /** A member of the town has helped defeat the boss with this memory id. */
        default boolean bossDefeated(@Nonnull String bossId) {
            return false;
        }
    }

    /**
     * The stage a piece's condition gives right now (0 = nothing changed), capped at {@code stages}. {@code roomId} and
     * {@code wingId} are the room the piece stands in and the wing it counts (the piece's own {@code wing}, else the
     * room's); a wing condition with no wing gives 0. A fraction of 1.0 or more is reached only when everything is on
     * show, never by rounding.
     */
    public static int stage(@Nonnull MuseumSetPiece.When when, int stages, @Nonnull String roomId, @Nullable String wingId, @Nonnull Facts facts) {
        int stage;
        if (when.museumFraction() != null) {
            stage = reached(when.museumFraction(), facts.museumShown(), facts.museumTotal());
        } else if (when.wingFraction() != null) {
            stage = wingId == null ? 0 : reached(when.wingFraction(), facts.wingShown(wingId), facts.wingTotal(wingId));
        } else if (when.wingComplete() != null) {
            String wing = when.wingComplete().isBlank() || "*".equals(when.wingComplete()) ? wingId : when.wingComplete();
            stage = wing != null && facts.wingComplete(wing) ? 1 : 0;
        } else if (when.setComplete() != null) {
            stage = wingId != null && facts.setComplete(wingId, when.setComplete()) ? 1 : 0;
        } else if (when.mountComplete() != null) {
            stage = facts.mountComplete(roomId, when.mountComplete()) ? 1 : 0;
        } else if (!when.habitatCount().isEmpty()) {
            var entry = when.habitatCount().entrySet().iterator().next();
            int count = facts.habitatCount(roomId, entry.getKey());
            stage = 0;
            for (int threshold : entry.getValue()) {
                if (count >= threshold) {
                    stage++;
                }
            }
        } else if (!when.allOf().isEmpty()) {
            boolean all = wingId != null;
            for (String item : when.allOf()) {
                all &= wingId != null && facts.shown(wingId, item);
            }
            stage = all ? 1 : 0;
        } else if (when.bossDefeated() != null) {
            stage = 0;
            for (String bossId : MuseumSetPiece.bossIds(when.bossDefeated())) {
                if (facts.bossDefeated(bossId)) {
                    stage = 1;
                    break;
                }
            }
        } else {
            stage = 0;
        }
        return Math.max(0, Math.min(stages, stage));
    }

    /** How many thresholds {@code shown / total} has reached. 0.0 is always reached; 1.0 needs everything. */
    static int reached(@Nonnull double[] thresholds, int shown, int total) {
        int stage = 0;
        for (double threshold : thresholds) {
            boolean ok;
            if (threshold <= 0) {
                ok = true;
            } else if (threshold >= 1.0) {
                ok = total > 0 && shown >= total;
            } else {
                ok = total > 0 && (double) shown / total >= threshold;
            }
            if (ok) {
                stage++;
            }
        }
        return stage;
    }

    /** The stage a sticky piece shows: the higher of now and the stored high-water. A non-sticky one shows now. */
    public static int shownStage(boolean sticky, int now, int stored) {
        return sticky ? Math.max(now, stored) : now;
    }

    /** Every stage strictly above {@code from} up to {@code to}, for one event per stage crossed. */
    @Nonnull
    public static List<Integer> crossed(int from, int to) {
        List<Integer> out = new ArrayList<>();
        for (int s = Math.max(0, from) + 1; s <= to; s++) {
            out.add(s);
        }
        return out;
    }

    @Nullable
    private static double[] doubles(@Nonnull JsonElement element) {
        JsonArray array = element.getAsJsonArray();
        double[] out = new double[array.size()];
        double last = -1;
        for (int i = 0; i < out.length; i++) {
            out[i] = array.get(i).getAsDouble();
            if (!(out[i] > last)) {
                throw new IllegalArgumentException("its thresholds do not rise");
            }
            last = out[i];
        }
        return out;
    }

    private static int intOr(@Nonnull JsonObject object, @Nonnull String key, int fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsInt() : fallback;
    }

    private static double doubleOr(@Nonnull JsonObject object, @Nonnull String key, double fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsDouble() : fallback;
    }

    @Nullable
    private static String stringOr(@Nonnull JsonObject object, @Nonnull String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : null;
    }
}
