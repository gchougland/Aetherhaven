package com.hexvane.aetherhaven.museum;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Level 2 of the Museum Exhibit Editor (its DESIGN 4.8): a pose for ONE item on ONE kind of fixture, read from
 * {@code Server/Aetherhaven/Museum/Poses/*.json} of this mod and of every pack. The editor looks for this file by its
 * name to know the game reads these files; keep the name.
 *
 * <pre>
 * { "schema": 1,
 *   "poses": [ { "kind": "sword_hanger", "itemId": "Weapon_Sword_Mithril", "offset": [0, 0.0313, 0],
 *                "pitch": 0, "yaw": 90, "roll": 12.5, "scale": 0 } ] }
 * </pre>
 *
 * <ul>
 *   <li>{@code offset} {right, up, front} in blocks of the fixture frame, ADDED to the seat point (the plan's seat loop).</li>
 *   <li>{@code pitch}, {@code yaw}, {@code roll} in degrees REPLACE the pose that way reads, whole; {@code scale} 0 means
 *       not set (the next source of the scale chain is taken). Missing fields read as 0, missing offset as [0,0,0].</li>
 *   <li>Bounds: each offset in [-4, 4]; angles in [-360, 360]; scale 0 or in [0.05, 8]. An entry outside them, without
 *       a known kind or exhibit item, or with a wrong type is refused with ONE named log line ({@link #refusals()}).</li>
 *   <li>Order: this mod's files sorted by name, then each pack's (sorted); the FIRST entry for a (kind, itemId) wins. A
 *       later one is skipped with a line, except the second sight of this mod's own file (the jar is also a pack).</li>
 *   <li>m2-scale: a live creature reads only the {@code scale} of its entry (0: the fit of today). A habitat resident's
 *       entry is keyed by its habitat's Keeper's Hatch or Release Gate kind ({@code ShowHabitat.kindOf}), a caged
 *       creature's by its tank's kind. Their {@code offset} and angles are read and checked like any other but not
 *       used: the game places and turns living things itself.</li>
 *   <li>No folder, no file: nothing is posed and nothing is logged. This mod ships no Poses file; the editor creates
 *       {@code core.json} on its first save.</li>
 * </ul>
 * Loaded from MuseumBootstrap.reloadCatalogs, after the catalogue and the fixture kinds it checks against and before
 * the plan, whose seat loop adds the offsets.
 */
public final class MuseumPoses {
    public static final String PATH = "Server/Aetherhaven/Museum/Poses";
    public static final int SCHEMA = 1;
    static final double OFFSET_LIMIT = 4.0;
    static final double ANGLE_LIMIT = 360.0;
    static final double SCALE_MIN = 0.05;
    static final double SCALE_MAX = 8.0;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** One read entry. {@code source} is the file it came from (a jar path, or {@code pack:file}). */
    public record Entry(
        @Nonnull String kind, @Nonnull String itemId, @Nonnull double[] offset, double pitch, double yaw, double roll, double scale,
        @Nonnull String source
    ) {
        public Entry {
            offset = offset.clone();
        }

        /** The entry's angles and scale as a pose (the scale 0 still means "not set"). */
        @Nonnull
        public MuseumFixtureKind.Pose pose() {
            return new MuseumFixtureKind.Pose(pitch, yaw, roll, scale);
        }
    }

    /** What one reload read. */
    public record Table(@Nonnull Map<String, Entry> entries, @Nonnull List<String> refusals, @Nonnull List<String> files) {
        public static final Table EMPTY = new Table(Map.of(), List.of(), List.of());
    }

    private static volatile Table current = Table.EMPTY;

    private MuseumPoses() {}

    static String key(@Nonnull String kind, @Nonnull String itemId) {
        return kind + "|" + itemId;
    }

    /** The entry for an exhibit's OWN item id on a kind, or null. An alias given in its place is not a key. */
    @Nullable
    public static Entry entry(@Nullable String kind, @Nullable String itemId) {
        if (kind == null || itemId == null) {
            return null;
        }
        return current.entries().get(key(kind, itemId));
    }

    /**
     * Whether a Level 2 offset moves a seat shown this way: the four ways with a position handle (item, posed,
     * specimen, figure). A block's cell, a stage, a habitat or a caged creature is never moved by one.
     */
    public static boolean movesSeat(@Nullable String show) {
        return MuseumShows.ITEM.equals(show) || MuseumShows.POSED.equals(show) || MuseumShows.SPECIMEN.equals(show) || MuseumShows.FIGURE.equals(show);
    }

    /**
     * m2-game2: whether the plan adds a Level 2 offset to a seat of this kind's way: the four of {@link #movesSeat},
     * and a block seat, which an entry turns into an item display (MuseumDisplayService.wayOf). The block's own cell is
     * then worked out without the offset (ShowBlock.cellOf with the plan), so the real block is emptied where it stood.
     */
    public static boolean offsetsSeat(@Nullable String show) {
        return movesSeat(show) || MuseumShows.BLOCK.equals(show);
    }

    /** Every entry in force, in the order read. */
    @Nonnull
    public static List<Entry> entries() {
        return List.copyOf(current.entries().values());
    }

    /** The named line of every entry or file the last reload refused. */
    @Nonnull
    public static List<String> refusals() {
        return current.refusals();
    }

    /** Every file the last reload read, in order. */
    @Nonnull
    public static List<String> files() {
        return current.files();
    }

    @Nonnull
    public static Table table() {
        return current;
    }

    /** Called from MuseumBootstrap.reloadCatalogs: this mod's Poses files (sorted), then every pack's. */
    public static void reload(@Nonnull ClassLoader loader) {
        reload(loader, MuseumPoses::knownKind, MuseumPoses::knownExhibit);
    }

    /** The reload with the two lookups given (the unit tests run it over a folder class loader without a server). */
    static void reload(@Nonnull ClassLoader loader, @Nonnull Predicate<String> knownKind, @Nonnull BiPredicate<String, String> knownExhibit) {
        Reading reading = new Reading(knownKind, knownExhibit);
        List<String> paths = new ArrayList<>(com.hexvane.aetherhaven.asset.ClasspathResourceScanner.listJsonFiles(loader, PATH + "/"));
        Collections.sort(paths);
        // This mod's jar (or folder) is on the class path AND registered as a pack: its files are seen twice. A pack file
        // with the same name and the same text as one already read from the mod is that second sight and is skipped whole.
        Map<String, String> modTexts = new LinkedHashMap<>();
        for (String path : paths) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    modTexts.put(Reading.fileName(path), text);
                    reading.read(new java.io.StringReader(text), path, true);
                }
            } catch (Exception unreadable) {
                reading.refuse("Museum poses: " + path + " could not be read (" + unreadable.getMessage() + "); left out");
            }
        }
        for (var file : com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            String source = file.packName() + ":" + file.absolutePath().getFileName();
            try {
                String text = Files.readString(file.absolutePath(), StandardCharsets.UTF_8);
                if (text.equals(modTexts.get(Reading.fileName(source)))) {
                    continue;
                }
                reading.read(new java.io.StringReader(text), source, false);
            } catch (Exception unreadable) {
                reading.refuse("Museum poses: " + source + " could not be read (" + unreadable.getMessage() + "); left out");
            }
        }
        Table read = reading.table();
        current = read;
        for (String line : read.refusals()) {
            LOG.atWarning().log("%s", line);
        }
        if (!read.files().isEmpty()) {
            LOG.atInfo().log("Museum poses: %s entries from %s files %s, %s refused", read.entries().size(), read.files().size(), read.files(),
                read.refusals().size());
        }
    }

    /** For the checks and tests: replaces the table in force. */
    static void set(@Nonnull Table table) {
        current = table;
    }

    private static boolean knownKind(String kind) {
        return MuseumFixtureKinds.of(kind) != null;
    }

    private static boolean knownExhibit(String kind, String itemId) {
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            if (wing.exhibit(itemId) != null) {
                return true;
            }
        }
        return false;
    }

    /** One reload's state. Package-private so the unit tests read files without a server. */
    static final class Reading {
        private final Predicate<String> kinds;
        private final BiPredicate<String, String> exhibits;
        private final Map<String, Entry> entries = new LinkedHashMap<>();
        private final List<String> refusals = new ArrayList<>();
        private final List<String> files = new ArrayList<>();
        /** File names already read from this mod's own jar: a pack file of the same name is its second sight. */
        private final List<String> modFileNames = new ArrayList<>();

        Reading(@Nonnull Predicate<String> kinds, @Nonnull BiPredicate<String, String> exhibits) {
            this.kinds = kinds;
            this.exhibits = exhibits;
        }

        void refuse(@Nonnull String line) {
            refusals.add(line);
        }

        @Nonnull
        Table table() {
            return new Table(Collections.unmodifiableMap(new LinkedHashMap<>(entries)), List.copyOf(refusals), List.copyOf(files));
        }

        private static String fileName(String source) {
            String s = source.replace('\\', '/');
            int colon = s.lastIndexOf(':');
            int slash = s.lastIndexOf('/');
            return s.substring(Math.max(colon, slash) + 1);
        }

        void read(@Nonnull Reader in, @Nonnull String source, boolean fromMod) {
            boolean secondSight = !fromMod && modFileNames.contains(fileName(source));
            JsonElement root;
            try {
                root = JsonParser.parseReader(in);
            } catch (RuntimeException bad) {
                refuse("Museum poses: " + source + " is not JSON (" + bad.getMessage() + "); left out");
                return;
            }
            if (root == null || !root.isJsonObject()) {
                refuse("Museum poses: " + source + " is not a JSON object; left out");
                return;
            }
            JsonObject json = root.getAsJsonObject();
            JsonElement schema = json.get("schema");
            if (schema == null || !schema.isJsonPrimitive() || !schema.getAsJsonPrimitive().isNumber() || schema.getAsDouble() != SCHEMA) {
                refuse("Museum poses: " + source + " has schema " + schema + ", this Aetherhaven reads schema " + SCHEMA + "; left out");
                return;
            }
            JsonElement poses = json.get("poses");
            if (poses == null || !poses.isJsonArray()) {
                refuse("Museum poses: " + source + " has no \"poses\" array; left out");
                return;
            }
            if (fromMod) {
                modFileNames.add(fileName(source));
            }
            files.add(source);
            JsonArray list = poses.getAsJsonArray();
            for (int index = 0; index < list.size(); index++) {
                String where = "Museum poses: entry " + index + " of " + source;
                JsonElement element = list.get(index);
                if (!element.isJsonObject()) {
                    refuse(where + " is not an object; refused");
                    continue;
                }
                JsonObject e = element.getAsJsonObject();
                String kind = text(e, "kind");
                String itemId = text(e, "itemId");
                if (kind == null || itemId == null) {
                    refuse(where + " has no kind or no itemId; refused");
                    continue;
                }
                where = "Museum poses: " + kind + " / " + itemId + " (entry " + index + " of " + source + ")";
                if (!kinds.test(kind)) {
                    refuse(where + ": kind " + kind + " is not a fixture kind of this server; refused");
                    continue;
                }
                if (!exhibits.test(kind, itemId)) {
                    refuse(where + ": " + itemId + " is not an exhibit's item id (an alias is not a key); refused");
                    continue;
                }
                double[] offset = {0, 0, 0};
                JsonElement off = e.get("offset");
                if (off != null && !off.isJsonNull()) {
                    double[] read = triple(off);
                    if (read == null) {
                        refuse(where + ": offset " + off + " is not three numbers; refused");
                        continue;
                    }
                    offset = read;
                }
                String problem = null;
                for (int axis = 0; axis < 3 && problem == null; axis++) {
                    if (!(Math.abs(offset[axis]) <= OFFSET_LIMIT)) {
                        problem = "offset " + offset[axis] + " is outside [-4, 4] blocks";
                    }
                }
                double[] angles = new double[3];
                String[] names = {"pitch", "yaw", "roll"};
                for (int a = 0; a < 3 && problem == null; a++) {
                    Double value = number(e, names[a]);
                    if (value == null) {
                        problem = names[a] + " " + e.get(names[a]) + " is not a number";
                    } else if (!(Math.abs(value) <= ANGLE_LIMIT)) {
                        problem = names[a] + " " + value + " is outside [-360, 360] degrees";
                    } else {
                        angles[a] = value;
                    }
                }
                double scale = 0;
                if (problem == null) {
                    Double value = number(e, "scale");
                    if (value == null) {
                        problem = "scale " + e.get("scale") + " is not a number";
                    } else if (value != 0 && !(value >= SCALE_MIN && value <= SCALE_MAX)) {
                        problem = "scale " + value + " is neither 0 (not set) nor inside [0.05, 8]";
                    } else {
                        scale = value;
                    }
                }
                if (problem != null) {
                    refuse(where + ": " + problem + "; refused");
                    continue;
                }
                String k = key(kind, itemId);
                Entry first = entries.get(k);
                if (first != null) {
                    if (!secondSight || !fileName(first.source()).equals(fileName(source))) {
                        LOG.atInfo().log("%s: already posed by %s, which wins; skipped", where, first.source());
                    }
                    continue;
                }
                entries.put(k, new Entry(kind, itemId, offset, angles[0], angles[1], angles[2], scale, source));
            }
        }

        @Nullable
        private static String text(JsonObject json, String name) {
            JsonElement value = json.get(name);
            return value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().isBlank()
                ? null : value.getAsString().trim();
        }

        /** The number of a field; 0 when missing or null; null when present and not a finite number. */
        @Nullable
        private static Double number(JsonObject json, String name) {
            JsonElement value = json.get(name);
            if (value == null || value.isJsonNull()) {
                return 0.0;
            }
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                return null;
            }
            double d = value.getAsDouble();
            return Double.isFinite(d) ? d : null;
        }

        @Nullable
        private static double[] triple(JsonElement value) {
            if (!value.isJsonArray() || value.getAsJsonArray().size() != 3) {
                return null;
            }
            double[] out = new double[3];
            for (int i = 0; i < 3; i++) {
                JsonElement n = value.getAsJsonArray().get(i);
                if (!n.isJsonPrimitive() || !n.getAsJsonPrimitive().isNumber() || !Double.isFinite(n.getAsDouble())) {
                    return null;
                }
                out[i] = n.getAsDouble();
            }
            return out;
        }
    }
}
