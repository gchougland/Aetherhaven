package com.hexvane.aetherhaven.landmark.recognise;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Test support: the real vanilla prefab files read from the installed pre-release game, and a small block world to
 * paste them into the way the generator does (rotation about the anchor, {@code Empty} cells carving air, the dirt
 * path child pasted at its spawner cell).
 */
final class RuinTestWorld implements BlockView, SocketPlanner.Cells {
    static final String OUTPOSTS = "Server/Prefabs/Monuments/Encounter/Zone1/Tier1/Outpost/Encounter_Zone1_Tier1_";
    static final String[] VARIANTS = {"001", "002", "003", "004"};
    static final Path RESOURCES = Path.of("src/main/resources");

    /** A block of a prefab, relative to the prefab's anchor. */
    record Block(int x, int y, int z, String name, boolean data) {}

    /** @param childAt the anchor-relative cell of the Prefab_Spawner_Block, or null */
    record Prefab(String entry, List<Block> blocks, String child, int[] childAt) {}

    private static final Map<String, Prefab> CACHE = new HashMap<>();

    // ---- the installed game ----

    static Path assets() {
        String appData = System.getenv("APPDATA");
        return appData == null ? null : Path.of(appData, "Hytale/install/pre-release/package/game/latest/Assets.zip");
    }

    static boolean installed() {
        Path assets = assets();
        return assets != null && Files.isRegularFile(assets);
    }

    static Prefab prefab(ZipFile zip, String entry) throws IOException {
        Prefab cached = CACHE.get(entry);
        if (cached != null) {
            return cached;
        }
        ZipEntry e = zip.getEntry(entry);
        if (e == null) {
            throw new IOException("no " + entry);
        }
        Prefab p = parse(entry, new String(zip.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8));
        CACHE.put(entry, p);
        return p;
    }

    static Prefab parse(String entry, String json) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        int ax = o.has("anchorX") ? o.get("anchorX").getAsInt() : 0;
        int ay = o.has("anchorY") ? o.get("anchorY").getAsInt() : 0;
        int az = o.has("anchorZ") ? o.get("anchorZ").getAsInt() : 0;
        List<Block> blocks = new ArrayList<>();
        String child = null;
        int[] childAt = null;
        JsonArray list = o.has("blocks") ? o.getAsJsonArray("blocks") : new JsonArray();
        for (JsonElement el : list) {
            JsonObject b = el.getAsJsonObject();
            String name = b.get("name").getAsString();
            int x = b.get("x").getAsInt() - ax;
            int y = b.get("y").getAsInt() - ay;
            int z = b.get("z").getAsInt() - az;
            blocks.add(new Block(x, y, z, name, b.has("components")));
            if (name.equals("Prefab_Spawner_Block") && b.has("components")) {
                JsonObject spawner = b.getAsJsonObject("components").getAsJsonObject("Components").getAsJsonObject("PrefabSpawner");
                if (spawner != null && spawner.has("PrefabPath")) {
                    child = "Server/Prefabs/" + spawner.get("PrefabPath").getAsString().replace('.', '/') + ".prefab.json";
                    childAt = new int[] {x, y, z};
                }
            }
        }
        return new Prefab(entry, blocks, child, childAt);
    }

    static Prefab ruin(ZipFile zip, String variant) throws IOException {
        return prefab(zip, OUTPOSTS + variant + ".prefab.json");
    }

    // ---- the mod's own files ----

    static JsonObject typeFile(String variant) throws IOException {
        return JsonParser.parseString(Files.readString(
            RESOURCES.resolve("Server/Aetherhaven/Landmarks/Quartzite_Outpost_" + variant + ".json"))).getAsJsonObject();
    }

    static LandmarkBox footprint(String variant) throws IOException {
        JsonObject f = typeFile(variant).getAsJsonObject("footprint");
        JsonArray min = f.getAsJsonArray("min");
        JsonArray max = f.getAsJsonArray("max");
        return new LandmarkBox(min.get(0).getAsInt(), min.get(1).getAsInt(), min.get(2).getAsInt(),
            max.get(0).getAsInt(), max.get(1).getAsInt(), max.get(2).getAsInt());
    }

    static List<LandmarkType.Socket> sockets(String variant) throws IOException {
        List<LandmarkType.Socket> out = new ArrayList<>();
        for (JsonElement e : typeFile(variant).getAsJsonArray("sockets")) {
            JsonArray at = e.getAsJsonObject().getAsJsonArray("localPos");
            out.add(new LandmarkType.Socket(at.get(0).getAsInt(), at.get(1).getAsInt(), at.get(2).getAsInt(),
                e.getAsJsonObject().get("yaw").getAsInt() / 90));
        }
        return out;
    }

    static RuinFingerprint fingerprint(String variant) throws Exception {
        Path file = RESOURCES.resolve(RuinFingerprintCatalog.PATH + "/Quartzite_Outpost_" + variant + ".json");
        return RuinFingerprint.parse(JsonParser.parseString(Files.readString(file)).getAsJsonObject(), file.toString());
    }

    // ---- the world ----

    private final Map<Long, String> cells = new HashMap<>();
    private final Map<Long, Integer> rotations = new HashMap<>();
    private final Set<Long> data = new HashSet<>();
    private final Map<String, Integer> ids = new LinkedHashMap<>();
    private final List<String> names = new ArrayList<>();
    private final Set<Long> unloadedSections = new HashSet<>();
    /** What an empty cell reads as: air, or solid rock to stand for a structure buried in a hillside. */
    private String emptyReadsAs = SocketPlanner.AIR;
    static final String MASK = "Server/WorldGen/BlockMasks/Shared/Replace_All_For_Plants_And_Quartzite_Rocks.json";

    /** The vanilla block mask the outposts are pasted with: [blocks written only where allowed, what they may replace]. */
    static List<Set<String>> mask(ZipFile zip) throws IOException {
        JsonObject o = JsonParser.parseString(new String(zip.getInputStream(zip.getEntry(MASK)).readAllBytes(), StandardCharsets.UTF_8))
            .getAsJsonObject().getAsJsonArray("Specific").get(0).getAsJsonObject();
        Set<String> blocks = new HashSet<>();
        Set<String> rule = new HashSet<>();
        for (JsonElement e : o.getAsJsonArray("Blocks")) {
            blocks.add(e.getAsJsonObject().get("Block").getAsString());
        }
        for (JsonElement e : o.getAsJsonArray("Rule")) {
            rule.add(e.getAsJsonObject().get("Block").getAsString());
        }
        return List.of(blocks, rule);
    }

    void emptyReadsAs(String name) {
        emptyReadsAs = name;
        id(name);
    }

    RuinTestWorld() {
        id(SocketPlanner.AIR);
    }

    /** This world's id for a block name (0 is air). */
    int id(String name) {
        Integer id = ids.get(name);
        if (id == null) {
            id = names.size();
            ids.put(name, id);
            names.add(name);
        }
        return id;
    }

    static long key(int x, int y, int z) {
        return ((long) (x + (1 << 25)) << 38) | ((long) (z + (1 << 25)) << 12) | (y + 2048);
    }

    private static long sectionKey(int sx, int sy, int sz) {
        return key(sx, sy, sz);
    }

    void set(int x, int y, int z, String name) {
        long k = key(x, y, z);
        data.remove(k);
        rotations.remove(k);
        if (name.equals(SocketPlanner.AIR)) {
            cells.remove(k);
        } else {
            cells.put(k, name);
            id(name);
        }
    }

    void setData(int x, int y, int z, boolean has) {
        if (has) {
            data.add(key(x, y, z));
        } else {
            data.remove(key(x, y, z));
        }
    }

    String get(int x, int y, int z) {
        return cells.getOrDefault(key(x, y, z), SocketPlanner.AIR);
    }

    int blockCount() {
        return cells.size();
    }

    void unloadSection(int sx, int sy, int sz) {
        unloadedSections.add(sectionKey(sx, sy, sz));
    }

    void loadEverything() {
        unloadedSections.clear();
    }

    /**
     * Pastes a prefab as the generator does: each cell at {@code origin + R(local)}, {@code Empty} carving air.
     *
     * @param childLift when the prefab has a dirt path child and {@code zip} is given, the child is pasted at its
     *     spawner cell raised by this many blocks (the real one follows the terrain column by column)
     */
    void paste(ZipFile zip, Prefab prefab, int ox, int oy, int oz, int rotation, int childLift) throws IOException {
        paste(zip, prefab, ox, oy, oz, rotation, childLift, null);
    }

    /**
     * @param mask the generator's block mask ({@link #mask}), or null to write every block: with it, a masked block is
     *     written only into a cell that is empty or holds one of the plants the mask lets it replace
     */
    void paste(ZipFile zip, Prefab prefab, int ox, int oy, int oz, int rotation, int childLift, List<Set<String>> mask)
        throws IOException {
        for (Block b : prefab.blocks()) {
            int[] w = LandmarkRotation.toWorld(ox, oy, oz, rotation, b.x(), b.y(), b.z());
            if (mask != null && mask.get(0).contains(b.name())) {
                String there = get(w[0], w[1], w[2]);
                if (!there.equals(SocketPlanner.AIR) && !mask.get(1).contains(there)) {
                    continue;
                }
            }
            if (b.name().equals("Empty")) {
                set(w[0], w[1], w[2], SocketPlanner.AIR);
            } else if (!b.name().equals("Prefab_Spawner_Block")) {
                set(w[0], w[1], w[2], b.name());
                setData(w[0], w[1], w[2], b.data());
            }
        }
        if (zip != null && prefab.child() != null) {
            Prefab child = prefab(zip, prefab.child());
            int[] at = prefab.childAt();
            for (Block b : child.blocks()) {
                if (b.name().equals("Empty")) {
                    continue;
                }
                int[] w = LandmarkRotation.toWorld(ox, oy, oz, rotation, at[0] + b.x(), at[1] + b.y() + childLift, at[2] + b.z());
                set(w[0], w[1], w[2], b.name());
            }
        }
    }

    /**
     * Flat natural ground under and around a pasted ruin: grass at {@code top}, dirt below it, in every column of the
     * box, wherever the world holds nothing yet. Lay it after the paste so the ruin's own cells and its carved air win.
     */
    void ground(Prefab prefab, int ox, int oy, int oz, int rotation, LandmarkBox box, int top, int depth) {
        Set<Long> carved = new HashSet<>();
        for (Block b : prefab.blocks()) {
            if (b.name().equals("Empty")) {
                int[] w = LandmarkRotation.toWorld(ox, oy, oz, rotation, b.x(), b.y(), b.z());
                carved.add(key(w[0], w[1], w[2]));
            }
        }
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int y = top; y > top - depth; y--) {
                    long k = key(x, y, z);
                    if (!cells.containsKey(k) && !carved.contains(k)) {
                        cells.put(k, y == top ? "Soil_Grass" : "Soil_Dirt");
                    }
                }
            }
        }
    }

    /** Every key block of the bound ruins that this world holds, as {@link RuinMatcher.Vote} wants them. */
    int[] observe(List<RuinMatcher.Bound> ruins) {
        Set<Integer> keys = new HashSet<>();
        for (RuinMatcher.Bound b : ruins) {
            for (int id : b.keyBlockIds()) {
                keys.add(id);
            }
        }
        List<Integer> out = new ArrayList<>();
        for (Map.Entry<Long, String> e : cells.entrySet()) {
            int id = ids.get(e.getValue());
            if (!keys.contains(id)) {
                continue;
            }
            long k = e.getKey();
            int x = (int) (k >>> 38) - (1 << 25);
            int z = (int) ((k >>> 12) & 0x3FFFFFF) - (1 << 25);
            int y = (int) (k & 0xFFF) - 2048;
            if (unloadedSections.contains(sectionKey(x >> 5, y >> 5, z >> 5))) {
                continue;
            }
            out.add(x);
            out.add(y);
            out.add(z);
            out.add(id);
        }
        int[] flat = new int[out.size()];
        for (int i = 0; i < flat.length; i++) {
            flat[i] = out.get(i);
        }
        return flat;
    }

    /** The cells of the world inside a box, for damage tests. */
    List<int[]> cellsIn(LandmarkBox box) {
        List<int[]> out = new ArrayList<>();
        for (long k : cells.keySet()) {
            int x = (int) (k >>> 38) - (1 << 25);
            int z = (int) ((k >>> 12) & 0x3FFFFFF) - (1 << 25);
            int y = (int) (k & 0xFFF) - 2048;
            if (box.contains(x, y, z)) {
                out.add(new int[] {x, y, z});
            }
        }
        out.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : a[1] != b[1] ? Integer.compare(a[1], b[1]) : Integer.compare(a[2], b[2]));
        return out;
    }

    // ---- BlockView ----

    @Override
    public int blockId(int x, int y, int z) {
        if (unloadedSections.contains(sectionKey(x >> 5, y >> 5, z >> 5))) {
            return NOT_LOADED;
        }
        String name = cells.get(key(x, y, z));
        return ids.get(name == null ? emptyReadsAs : name);
    }

    @Override
    public boolean sectionLoaded(int sectionX, int sectionY, int sectionZ) {
        return !unloadedSections.contains(sectionKey(sectionX, sectionY, sectionZ));
    }

    // ---- SocketPlanner.Cells ----

    @Override
    public String blockName(int x, int y, int z) {
        if (unloadedSections.contains(sectionKey(x >> 5, y >> 5, z >> 5))) {
            return null;
        }
        return get(x, y, z);
    }

    @Override
    public int rotationIndex(int x, int y, int z) {
        return rotations.getOrDefault(key(x, y, z), 0);
    }

    void setRotation(int x, int y, int z, int rotation) {
        rotations.put(key(x, y, z), rotation);
    }

    @Override
    public boolean hasBlockData(int x, int y, int z) {
        return data.contains(key(x, y, z));
    }

    @Override
    public boolean plainFloor(String blockName) {
        return SocketPlacer.plainFloorName(blockName);
    }

    @Override
    public boolean smallPlant(String blockName) {
        return SocketPlacer.smallPlantName(blockName);
    }
}
