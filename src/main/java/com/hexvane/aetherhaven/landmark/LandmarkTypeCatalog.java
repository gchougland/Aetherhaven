package com.hexvane.aetherhaven.landmark;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every {@link LandmarkType}, loaded the Critters way: the mod's own files from the classpath first, then every
 * asset pack's {@code Server/Aetherhaven/Landmarks/*.json}; a later definition with the same id replaces an earlier
 * one, which is how a pack retunes a base type. The mod's own pack is skipped in the pack pass (its files are the
 * classpath ones), so the base always loads first. Each row is checked on its own and a bad one is skipped with a log
 * line; the rest still load. Immutable once built; {@link #get()} is safe from any thread.
 *
 * <p>A file holds one type (an object with {@code "id"}) or several ({@code {"types": [...]}}).
 */
public final class LandmarkTypeCatalog {
    public static final String PATH = "Server/Aetherhaven/Landmarks";
    /** The newest file schema this build reads. */
    public static final int SCHEMA = 1;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** The name the engine gives the mod's own asset pack (seen in the server log). */
    private static final String OWN_PACK = AetherhavenPluginIds.GROUP + ":Aetherhaven";
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private static volatile LandmarkTypeCatalog current = new LandmarkTypeCatalog(List.of());

    private final Map<String, LandmarkType> byId;
    private final List<LandmarkType> all;

    public LandmarkTypeCatalog(@Nonnull Collection<LandmarkType> types) {
        Map<String, LandmarkType> map = new LinkedHashMap<>();
        for (LandmarkType t : types) {
            map.put(t.id(), t);
        }
        byId = Map.copyOf(map);
        all = List.copyOf(map.values());
    }

    @Nonnull
    public static LandmarkTypeCatalog get() {
        return current;
    }

    static void set(@Nonnull LandmarkTypeCatalog catalog) {
        current = catalog;
    }

    @Nonnull
    public List<LandmarkType> all() {
        return all;
    }

    @Nullable
    public LandmarkType byId(@Nullable String id) {
        return id == null ? null : byId.get(id.trim().toLowerCase(Locale.ROOT));
    }

    /** One data file to read, in load order. */
    interface Source {
        @Nonnull
        String name();

        @Nonnull
        Reader open() throws IOException;
    }

    @Nonnull
    public static LandmarkTypeCatalog load(@Nonnull ClassLoader loader) {
        List<Source> sources = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            sources.add(new Source() {
                @Nonnull
                @Override
                public String name() {
                    return path;
                }

                @Nonnull
                @Override
                public Reader open() throws IOException {
                    InputStream in = loader.getResourceAsStream(path);
                    if (in == null) {
                        throw new IOException("missing " + path);
                    }
                    return new InputStreamReader(in, StandardCharsets.UTF_8);
                }
            });
        }
        addAddonTypes(sources);
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            // The mod's own pack holds the classpath files again. Read it there only, so every other pack overrides
            // the base types whatever order the engine lists the packs in.
            if (OWN_PACK.equals(file.packName())) {
                continue;
            }
            sources.add(new Source() {
                @Nonnull
                @Override
                public String name() {
                    return file.packName() + ":" + file.absolutePath();
                }

                @Nonnull
                @Override
                public Reader open() throws IOException {
                    return Files.newBufferedReader(file.absolutePath(), StandardCharsets.UTF_8);
                }
            });
        }
        LandmarkTypeCatalog catalog = fromSources(sources);
        LOG.atInfo().log("Loaded %d landmark types", catalog.all().size());
        return catalog;
    }

    /** The loader of the last {@link #reload}, so addon types given later can rebuild the catalog. */
    @Nullable
    private static volatile ClassLoader lastLoader;

    /** Loads and installs the catalog (asset reloads, while the feature is on). */
    public static synchronized void reload(@Nonnull ClassLoader loader) {
        lastLoader = loader;
        set(load(loader));
    }

    /** Rebuilds the catalog after an addon added or removed a type; nothing before the first load or with the feature off. */
    public static synchronized void reloadIfLoaded() {
        ClassLoader loader = lastLoader;
        if (loader != null && LandmarksFeature.enabled()) {
            set(load(loader));
        }
    }

    /** Types given from code ({@code AddonLandmarks.registerType}): after the base's files, before the packs. */
    static void addAddonTypes(@Nonnull List<Source> sources) {
        for (com.hexvane.aetherhaven.api.AddonLandmarks.TypeDefinition d : com.hexvane.aetherhaven.api.AddonLandmarks.typeDefinitions()) {
            String text = d.json().toString();
            sources.add(new Source() {
                @Nonnull
                @Override
                public String name() {
                    return "addon " + d.origin();
                }

                @Nonnull
                @Override
                public Reader open() {
                    return new java.io.StringReader(text);
                }
            });
        }
    }

    /** Builds a catalog from sources in load order; later ids replace earlier ones. */
    @Nonnull
    static LandmarkTypeCatalog fromSources(@Nonnull List<Source> sources) {
        Map<String, LandmarkType> types = new LinkedHashMap<>();
        for (Source source : sources) {
            try (Reader reader = source.open()) {
                read(reader, source.name(), types);
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read landmark file %s", source.name());
            }
        }
        return new LandmarkTypeCatalog(types.values());
    }

    /** Reads one file into {@code into}, replacing types with the same id and skipping bad rows. */
    static void read(@Nonnull Reader reader, @Nonnull String source, @Nonnull Map<String, LandmarkType> into) {
        JsonElement root = JsonParser.parseReader(reader);
        if (root == null || !root.isJsonObject()) {
            LOG.atWarning().log("Landmark file %s is not a JSON object", source);
            return;
        }
        JsonObject obj = root.getAsJsonObject();
        List<JsonObject> rows = new ArrayList<>();
        if (obj.has("types")) {
            JsonElement list = obj.get("types");
            if (!list.isJsonArray()) {
                LOG.atWarning().log("Landmark file %s: \"types\" is not a list", source);
                return;
            }
            int fileSchema = intOr(obj, "schema", SCHEMA);
            for (JsonElement e : list.getAsJsonArray()) {
                if (e != null && e.isJsonObject()) {
                    JsonObject row = e.getAsJsonObject();
                    if (!row.has("schema")) {
                        row.addProperty("schema", fileSchema);
                    }
                    rows.add(row);
                } else {
                    LOG.atWarning().log("Skipping a landmark type in %s: not an object", source);
                }
            }
        } else {
            rows.add(obj);
        }
        for (JsonObject row : rows) {
            try {
                LandmarkType type = parse(row, source);
                LandmarkType previous = into.put(type.id(), type);
                if (previous != null) {
                    LOG.atInfo().log("Landmark type %s from %s replaces the one from %s", type.id(), source, previous.source());
                }
            } catch (BadRow bad) {
                LOG.atWarning().log("Skipping landmark type %s in %s: %s", describe(row), source, bad.getMessage());
            }
        }
    }

    /** A row that cannot be used; the message says why. */
    static final class BadRow extends Exception {
        BadRow(@Nonnull String why) {
            super(why, null, false, false);
        }
    }

    @Nonnull
    static LandmarkType parse(@Nonnull JsonObject row, @Nonnull String source) throws BadRow {
        int schema = intOr(row, "schema", SCHEMA);
        if (schema > SCHEMA) {
            throw new BadRow("schema " + schema + " is newer than this build reads (" + SCHEMA + ")");
        }
        String id = requireString(row, "id").toLowerCase(Locale.ROOT);
        if (!ID.matcher(id).matches()) {
            throw new BadRow("id must be namespaced, like mymod:crypt");
        }
        String nameKey = requireString(row, "nameKey");
        String descriptionKey = optString(row, "descriptionKey");
        Set<String> tags = new LinkedHashSet<>();
        for (String tag : stringList(row, "tags")) {
            tags.add(tag.toLowerCase(Locale.ROOT));
        }
        String knownIcon = null;
        String clearedIcon = null;
        if (row.has("icons")) {
            JsonObject icons = object(row, "icons");
            knownIcon = optString(icons, "known");
            clearedIcon = optString(icons, "cleared");
        }
        List<String> prefabs = stringList(row, "prefabs");
        List<LandmarkType.Socket> sockets = new ArrayList<>();
        if (row.has("socket")) {
            sockets.add(socket(object(row, "socket")));
        }
        if (row.has("sockets")) {
            JsonElement list = row.get("sockets");
            if (!list.isJsonArray()) {
                throw new BadRow("sockets is not a list");
            }
            for (JsonElement e : list.getAsJsonArray()) {
                if (e == null || !e.isJsonObject()) {
                    throw new BadRow("a socket is not an object");
                }
                sockets.add(socket(e.getAsJsonObject()));
            }
        }
        if (!row.has("footprint")) {
            throw new BadRow("footprint is missing");
        }
        LandmarkBox footprint = box(object(row, "footprint"), "footprint");
        LandmarkBox entry = row.has("entry") ? box(object(row, "entry"), "entry") : footprint;
        JsonObject roster = row.has("roster") && row.get("roster").isJsonObject() ? row.getAsJsonObject("roster").deepCopy() : null;
        JsonObject hosts = row.has("hosts") && row.get("hosts").isJsonObject() ? row.getAsJsonObject("hosts").deepCopy() : null;
        boolean clearable = boolOr(row, "clearable", true);
        String respawn = optString(row, "respawn");
        OutpostPlan outpost = null;
        if (row.has("outpost") && !row.get("outpost").isJsonNull()) {
            JsonElement o = row.get("outpost");
            if (!o.isJsonObject()) {
                throw new BadRow("outpost must be the plan itself (an object)");
            }
            outpost = plan(o.getAsJsonObject(), id);
        }
        boolean claimable = boolOr(row, "claimable", outpost != null);
        if (claimable && outpost == null) {
            LOG.atWarning().log("Landmark type %s in %s is claimable but has no outpost plan; it cannot be claimed", id, source);
            claimable = false;
        }
        boolean placeOnDemand = boolOr(row, "placeOnDemand", false);
        return new LandmarkType(id, nameKey, descriptionKey, tags, knownIcon, clearedIcon, prefabs, sockets, footprint,
            entry, roster, authoredGuardians(roster), clearable, respawn, hosts, claimable, outpost, placeOnDemand, source);
    }

    private static List<LandmarkType.Guardian> authoredGuardians(@Nullable JsonObject roster) throws BadRow {
        if (roster == null || !"authored_guardians".equals(optString(roster, "rule"))) return List.of();
        if (!roster.has("slots") || !roster.get("slots").isJsonArray() || roster.getAsJsonArray("slots").isEmpty()) {
            throw new BadRow("authored_guardians needs guardian slots");
        }
        List<LandmarkType.Guardian> slots = new ArrayList<>();
        for (JsonElement e : roster.getAsJsonArray("slots")) {
            if (!e.isJsonObject()) throw new BadRow("guardian slot must be an object");
            JsonObject slot = e.getAsJsonObject();
            JsonElement pos = slot.get("localPos");
            if (pos == null || !pos.isJsonArray() || pos.getAsJsonArray().size() != 3) throw new BadRow("guardian needs localPos");
            double[] xyz = new double[3];
            for (int i = 0; i < 3; i++) {
                JsonElement value = pos.getAsJsonArray().get(i);
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                    || !Double.isFinite(xyz[i] = value.getAsDouble())) throw new BadRow("invalid guardian coordinate");
            }
            slots.add(new LandmarkType.Guardian(requireString(slot, "marker"), xyz[0], xyz[1], xyz[2]));
        }
        return List.copyOf(slots);
    }

    @Nonnull
    private static OutpostPlan plan(@Nonnull JsonObject o, @Nonnull String typeId) throws BadRow {
        String id = optString(o, "id");
        int beds = intOr(o, "beds", 0);
        if (beds < 0) {
            throw new BadRow("outpost beds is below zero");
        }
        List<OutpostPlan.Stage> stages = new ArrayList<>();
        if (!o.has("stages") || !o.get("stages").isJsonArray() || o.getAsJsonArray("stages").size() == 0) {
            throw new BadRow("outpost stages is missing or empty");
        }
        Set<String> stageIds = new LinkedHashSet<>();
        for (JsonElement e : o.getAsJsonArray("stages")) {
            if (e == null || !e.isJsonObject()) {
                throw new BadRow("an outpost stage is not an object");
            }
            JsonObject s = e.getAsJsonObject();
            String stageId;
            try {
                stageId = requireString(s, "id");
            } catch (BadRow bad) {
                throw new BadRow("an outpost stage has no id");
            }
            if (!stageIds.add(stageId)) {
                throw new BadRow("outpost stage " + stageId + " is listed twice");
            }
            int radius = intOr(s, "radius", 0);
            if (radius <= 0) {
                throw new BadRow("outpost stage " + stageId + " needs a radius above zero");
            }
            int gold = intOr(s, "gold", 0);
            if (gold < 0) {
                throw new BadRow("outpost stage " + stageId + " has gold below zero");
            }
            int stageBeds = intOr(s, "beds", 0);
            if (stageBeds < 0) {
                throw new BadRow("outpost stage " + stageId + " has beds below zero");
            }
            stages.add(new OutpostPlan.Stage(stageId, radius, optString(s, "prefab"), gold, materials(s),
                stringList(s, "plotKinds"), optString(s, "constructionId"), stageBeds));
        }
        int price = 0;
        if (o.has("purchaseGold")) {
            if (!isNumber(o.get("purchaseGold"))) {
                throw new BadRow("purchaseGold must be a positive whole number");
            }
            try {
                price = o.get("purchaseGold").getAsBigDecimal().intValueExact();
            } catch (ArithmeticException ex) {
                throw new BadRow("purchaseGold must be a positive whole number");
            }
            if (price <= 0 || optString(o, "constructionId") != null || optString(o, "repairedPrefab") != null) {
                throw new BadRow("a purchased outpost needs a positive price and no repair construction");
            }
        }
        return new OutpostPlan(id != null ? id : typeId, optString(o, "repairedPrefab"), optString(o, "constructionId"),
            beds, optString(o, "keystone"), materials(o), optString(o, "product"), stringList(o, "specialties"), stages, price);
    }

    @Nonnull
    private static List<OutpostPlan.Material> materials(@Nonnull JsonObject o) throws BadRow {
        List<OutpostPlan.Material> out = new ArrayList<>();
        if (!o.has("materials")) {
            return out;
        }
        if (!o.get("materials").isJsonArray()) {
            throw new BadRow("materials is not a list");
        }
        for (JsonElement e : o.getAsJsonArray("materials")) {
            if (e == null || !e.isJsonObject()) {
                throw new BadRow("a material is not an object");
            }
            JsonObject m = e.getAsJsonObject();
            String item = requireString(m, "item");
            int count = intOr(m, "count", 0);
            if (count <= 0) {
                throw new BadRow("material " + item + " needs a count above zero");
            }
            out.add(new OutpostPlan.Material(item, count));
        }
        return out;
    }

    @Nonnull
    private static LandmarkType.Socket socket(@Nonnull JsonObject o) throws BadRow {
        int[] pos = ints(o, "localPos");
        int yawDegrees = intOr(o, "yaw", 0);
        int quarter = LandmarkRotation.fromDegrees(yawDegrees);
        if (quarter < 0) {
            throw new BadRow("socket yaw " + yawDegrees + " is not 0, 90, 180 or 270");
        }
        return new LandmarkType.Socket(pos[0], pos[1], pos[2], quarter);
    }

    @Nonnull
    private static LandmarkBox box(@Nonnull JsonObject o, @Nonnull String what) throws BadRow {
        int[] min = ints(o, "min");
        int[] max = ints(o, "max");
        if (min[0] > max[0] || min[1] > max[1] || min[2] > max[2]) {
            throw new BadRow(what + " min is above its max");
        }
        return new LandmarkBox(min[0], min[1], min[2], max[0], max[1], max[2]);
    }

    @Nonnull
    private static int[] ints(@Nonnull JsonObject o, @Nonnull String key) throws BadRow {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 3) {
            throw new BadRow(key + " must be three whole numbers");
        }
        JsonArray a = e.getAsJsonArray();
        int[] out = new int[3];
        for (int i = 0; i < 3; i++) {
            JsonElement v = a.get(i);
            if (!isNumber(v)) {
                throw new BadRow(key + " must be three whole numbers");
            }
            double d = v.getAsDouble();
            if (d != Math.rint(d)) {
                throw new BadRow(key + " must be three whole numbers");
            }
            out[i] = (int) d;
        }
        return out;
    }

    @Nonnull
    private static JsonObject object(@Nonnull JsonObject o, @Nonnull String key) throws BadRow {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonObject()) {
            throw new BadRow(key + " is not an object");
        }
        return e.getAsJsonObject();
    }

    @Nonnull
    private static String requireString(@Nonnull JsonObject o, @Nonnull String key) throws BadRow {
        String s = optString(o, key);
        if (s == null) {
            throw new BadRow(key + " is missing");
        }
        return s;
    }

    @Nullable
    private static String optString(@Nonnull JsonObject o, @Nonnull String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return null;
        }
        String s = e.getAsString().trim();
        return s.isEmpty() ? null : s;
    }

    @Nonnull
    private static List<String> stringList(@Nonnull JsonObject o, @Nonnull String key) throws BadRow {
        List<String> out = new ArrayList<>();
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            return out;
        }
        if (!e.isJsonArray()) {
            throw new BadRow(key + " is not a list");
        }
        for (JsonElement v : e.getAsJsonArray()) {
            if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString() || v.getAsString().isBlank()) {
                throw new BadRow(key + " must hold only words");
            }
            out.add(v.getAsString().trim());
        }
        return out;
    }

    private static int intOr(@Nonnull JsonObject o, @Nonnull String key, int fallback) {
        JsonElement e = o.get(key);
        return isNumber(e) ? e.getAsInt() : fallback;
    }

    private static boolean boolOr(@Nonnull JsonObject o, @Nonnull String key, boolean fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : fallback;
    }

    private static boolean isNumber(@Nullable JsonElement e) {
        return e != null && e.isJsonPrimitive() && ((JsonPrimitive) e).isNumber();
    }

    @Nonnull
    private static String describe(@Nonnull JsonObject row) {
        String id = optString(row, "id");
        return id != null ? id : "(no id)";
    }
}
