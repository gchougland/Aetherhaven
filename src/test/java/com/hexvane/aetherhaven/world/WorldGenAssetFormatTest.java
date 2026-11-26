package com.hexvane.aetherhaven.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The game (0.8) generates the overworld only from the asset stores under {@code Server/WorldGen}; the retired JSON
 * generator's {@code Server/World} folder and the old {@code WorldGen/Modifier} files are never read, so the geode cave
 * silently vanished when the mod moved to 0.8. This keeps world generation files in folders the game reads, and keeps
 * the geode cave (the only place the Crystal Keeper rescue generates) reachable from every Zone 1 tier.
 */
class WorldGenAssetFormatTest {
    static final Path RES = Path.of("src/main/resources");
    static final Path SUBPLUGINS = Path.of("subplugin-assets");
    static final Path WORLDGEN = RES.resolve("Server/WorldGen");

    /** The stores the asset generator registers ({@code WorldGenPlugin} setPath calls) plus its mask images. */
    static final Set<String> READ_STORES = Set.of(
        "Biomes", "BlockMasks", "CaveNodes", "CaveTypes", "ClimateMasks", "Covers", "Layers", "MaskImages", "Noises",
        "PrefabPatterns", "UniquePrefabs", "Worlds", "Zones");

    /** The vanilla Zone 1 tiers' cave configs (each vanilla Zone1_TierN zone names its own). */
    static final List<String> GEODE_CAVE_CONFIGS = List.of("Zone1_Tier1", "Zone1_Tier2", "Zone1_Tier3");
    static final String GEODE_PREFAB = "Geode_Cave";
    static final String RESCUE_BLOCK = "Aetherhaven_Crystallized_Person";

    @Test void theGameStillHasTheAssetGenerator() throws ClassNotFoundException {
        // If this class disappears the game changed generators again and the stores above need re-checking.
        Class.forName("com.hypixel.hytale.builtin.worldgen.assets.cave.CaveTypeAsset");
    }

    @Test void noPackShipsWorldGenerationInFoldersTheGameDoesNotRead() throws IOException {
        Set<Path> packs = new TreeSet<>();
        packs.add(RES);
        if (Files.isDirectory(SUBPLUGINS)) {
            try (Stream<Path> s = Files.list(SUBPLUGINS)) {
                s.filter(Files::isDirectory).forEach(packs::add);
            }
        }
        for (Path pack : packs) {
            assertFalse(Files.exists(pack.resolve("Server/World")),
                pack + "/Server/World is the retired JSON generator's folder; 0.8 never reads it");
            Path worldgen = pack.resolve("Server/WorldGen");
            if (!Files.isDirectory(worldgen)) continue;
            try (Stream<Path> s = Files.list(worldgen)) {
                for (Path child : s.toList()) {
                    String name = child.getFileName().toString();
                    assertTrue(Files.isDirectory(child) && READ_STORES.contains(name),
                        worldgen + "/" + name + " is not a world generation store the game reads");
                }
            }
        }
    }

    @Test void theGeodeCaveIsReachableFromEveryZoneOneTier() throws IOException {
        Map<String, Path> nodes = keyed(WORLDGEN.resolve("CaveNodes"));
        Map<String, Path> types = keyed(WORLDGEN.resolve("CaveTypes"));
        Set<String> configsReached = new HashSet<>();
        for (Map.Entry<String, Path> type : types.entrySet()) {
            JsonObject cave = read(type.getValue());
            String entry = cave.get("Entry").getAsString();
            if (!entry.startsWith("Aetherhaven_Geode_Entry")) continue;
            assertFalse(cave.get("SeedName").getAsString().isEmpty(), type.getKey());
            assertNotNull(cave.get("EntryPoints"), type.getKey());
            for (JsonElement m : cave.getAsJsonArray("CaveConfigs")) {
                JsonObject membership = m.getAsJsonObject();
                for (String pin : List.of("Order", "ConvertedPin", "Rank", "SeedIndex")) {
                    assertFalse(membership.has(pin), type.getKey() + " copies the vanilla pin " + pin);
                }
                configsReached.add(membership.get("CaveConfig").getAsString());
            }
            JsonObject entryNode = read(require(nodes, entry, type.getKey()));
            String entryType = entryNode.get("Type").getAsString();
            assertTrue(entryType.equals("PREFAB") || entryType.equals("EMPTY_LINE"),
                entry + ": a cave type's entry must be a PREFAB or EMPTY_LINE node, not " + entryType);
            assertEquals(GEODE_PREFAB, entryNode.getAsJsonArray("Prefab").get(0).getAsString(), entry);
            walk(entry, nodes);
        }
        assertEquals(new TreeSet<>(GEODE_CAVE_CONFIGS), new TreeSet<>(configsReached),
            "the geode cave must join every Zone 1 tier's cave config");

        Path prefab = RES.resolve("Server/Prefabs/" + GEODE_PREFAB + ".prefab.json");
        assertTrue(Files.readString(prefab, StandardCharsets.UTF_8).contains("\"" + RESCUE_BLOCK + "\""),
            "the geode chamber holds the Crystal Keeper rescue");
    }

    /** Every node the entry reaches exists, has a Type and a SeedName (an anonymous node drops the whole cave type). */
    static void walk(String entry, Map<String, Path> nodes) throws IOException {
        ArrayDeque<String> queue = new ArrayDeque<>(List.of(entry));
        Set<String> seen = new HashSet<>();
        while (!queue.isEmpty()) {
            String key = queue.pop();
            if (!seen.add(key)) continue;
            JsonObject node = read(require(nodes, key, entry));
            assertTrue(node.has("Type"), key + " has no Type");
            assertTrue(node.has("SeedName") && !node.get("SeedName").getAsString().isEmpty(), key + " has no SeedName");
            if (!node.has("Children")) continue;
            for (JsonElement c : node.getAsJsonArray("Children")) {
                for (JsonElement n : c.getAsJsonObject().getAsJsonArray("Node")) {
                    if (!n.isJsonPrimitive()) fail(key + ": inline child nodes are not expected in the geode cave");
                    queue.add(n.getAsString());
                }
            }
        }
    }

    static Path require(Map<String, Path> nodes, String key, String from) {
        Path p = nodes.get(key);
        assertNotNull(p, from + " names the cave node " + key + ", which no file defines");
        return p;
    }

    /** Assets are keyed by file name (without .json) anywhere under their store folder. */
    static Map<String, Path> keyed(Path store) throws IOException {
        Map<String, Path> out = new HashMap<>();
        try (Stream<Path> s = Files.walk(store)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".json")).toList()) {
                String key = p.getFileName().toString().replaceFirst("\\.json$", "");
                assertTrue(out.put(key, p) == null, "duplicate asset key " + key);
            }
        }
        return out;
    }

    static JsonObject read(Path p) throws IOException {
        byte[] bytes = Files.readAllBytes(p);
        assertFalse(bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF, p + " starts with a BOM");
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
