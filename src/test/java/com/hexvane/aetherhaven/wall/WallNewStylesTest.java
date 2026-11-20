package com.hexvane.aetherhaven.wall;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.joml.Vector3i;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The wall styles added in 5.0. Each must bring every piece the wand needs, on the same footprint and connection cells
 * as the built in style, so a player can swap styles half way along a wall and every piece still lines up.
 */
@Tag("wall-placement")
@Tag("curiosities")
class WallNewStylesTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Path BUILDINGS = RESOURCES.resolve("Server/Aetherhaven/Buildings");
    private static final Path PREFABS = RESOURCES.resolve("Server/Prefabs");
    private static final Path LANG = RESOURCES.resolve("Server/Languages/en-US/aetherhaven_walls.lang");
    private static final String LANG_BUNDLE = "aetherhaven_walls.";
    /** Rows of solid foundation under the walking level, as in the built in pieces. */
    private static final int FOUNDATION_ROWS = 3;

    private static final Map<String, String> ID_PREFIX_BY_STYLE =
        Map.of("timber_palisade", "plot_wall_palisade_", "mossy_rampart", "plot_wall_rampart_");

    @Test
    void timberPalisadeHasEveryPieceOnTheBuiltInFootprint() throws IOException {
        assertStyle("timber_palisade");
    }

    @Test
    void mossyRampartHasEveryPieceOnTheBuiltInFootprint() throws IOException {
        assertStyle("mossy_rampart");
    }

    private static void assertStyle(String styleId) throws IOException {
        Map<String, JsonObject> raw = readStyle(styleId);
        assertEquals(WallPieceRole.AUTHORING_ORDER.length, raw.size(), styleId + " piece count");

        Gson gson = new Gson();
        Map<String, ConstructionDefinition> byId = new LinkedHashMap<>();
        for (Map.Entry<String, JsonObject> e : raw.entrySet()) {
            byId.put(e.getKey(), gson.fromJson(e.getValue(), ConstructionDefinition.class));
        }
        WallStyle style = WallStyleCatalog.from(ConstructionCatalog.forTests(byId)).style(styleId);
        assertNotNull(style, styleId + " is not a wall style");
        assertTrue(style.isComplete(), styleId + " is missing a piece");

        WallStyle core = WallStyleFixtures.coreStyle();
        Set<String> langKeys = langKeys();
        for (WallPieceRole role : WallPieceRole.AUTHORING_ORDER) {
            WallStyle.Piece piece = style.piece(role);
            WallStyle.Piece corePiece = core.piece(role);
            assertNotNull(piece, styleId + " " + role);
            assertNotNull(corePiece, "core " + role);
            String id = piece.constructionId();
            WallPieceDefinition def = piece.definition();
            WallPieceDefinition coreDef = corePiece.definition();

            // Same footprint and the same connection cells as the built in piece for this role.
            assertEquals(coreDef.boundsMinLocal().x, def.boundsMinLocal().x, id + " min x");
            assertEquals(coreDef.boundsMinLocal().z, def.boundsMinLocal().z, id + " min z");
            assertEquals(coreDef.boundsMaxLocal().x, def.boundsMaxLocal().x, id + " max x");
            assertEquals(coreDef.boundsMaxLocal().z, def.boundsMaxLocal().z, id + " max z");
            assertEquals(coreDef.localFaces(), def.localFaces(), id + " connection faces");
            for (WallCardinal face : def.localFaces()) {
                assertEquals(coreDef.localConnection(face), def.localConnection(face), id + " " + face);
            }

            JsonObject json = raw.get(id);
            Prefab prefab = Prefab.read(PREFABS.resolve(json.get("prefabPath").getAsString()));
            // The prefab fills exactly the box the building declares, so the wand's overlap checks are honest.
            assertEquals(def.boundsMinLocal(), prefab.min, id + " prefab min");
            assertEquals(def.boundsMaxLocal(), prefab.max, id + " prefab max");
            assertEquals(new Vector3i(0, 0, 0), prefab.anchor, id + " anchor");
            // A connection cell is the last solid cell on its face.
            for (WallCardinal face : def.localFaces()) {
                Vector3i cell = def.localConnection(face);
                assertNotNull(cell);
                assertTrue(
                    prefab.solidAbove(cell.x, cell.z, FOUNDATION_ROWS), id + " has nothing to join on its " + face + " side"
                );
            }
            // The foundation is solid over the whole footprint, so a wall never digs a trench beside itself.
            for (int x = prefab.min.x; x <= prefab.max.x; x++) {
                for (int z = prefab.min.z; z <= prefab.max.z; z++) {
                    for (int y = 0; y < FOUNDATION_ROWS; y++) {
                        assertTrue(prefab.solid.contains(key(x, y, z)), id + " foundation gap at " + x + "," + y + "," + z);
                    }
                }
            }

            assertTrue(id.startsWith(ID_PREFIX_BY_STYLE.get(styleId)), id + " id prefix");
            assertTrue(json.get("wallSegment").getAsBoolean(), id + " wallSegment");
            assertEquals(0, json.get("treasuryGoldCoinCost").getAsInt() % 5, id + " gold cost");
            JsonArray materials = json.getAsJsonArray("materials");
            assertTrue(materials.size() > 0, id + " materials");
            for (JsonElement material : materials) {
                assertEquals(0, material.getAsJsonObject().get("count").getAsInt() % 5, id + " material count");
            }
            String langKey = json.get("displayNameLangKey").getAsString();
            assertTrue(langKey.startsWith(LANG_BUNDLE), id + " lang bundle");
            assertTrue(langKeys.contains(langKey.substring(LANG_BUNDLE.length())), id + " has no name in the lang file");
        }

        // Two runs joined end to end sit exactly one piece apart, in both directions the wand may turn them.
        WallPieceDefinition segment = style.piece(WallPieceRole.SEGMENT).definition();
        for (int turned : new int[] {0, 2}) {
            Vector3i next =
                WallPieceGeometry.joinedSignAnchor(segment, new Vector3i(0, 0, 0), 0, WallCardinal.SOUTH, segment, turned);
            assertNotNull(next);
            assertEquals(0, next.x, styleId + " run drifts sideways");
            assertTrue(Math.abs(next.z) >= 15 && Math.abs(next.z) <= 17, styleId + " run spacing " + next.z);
        }
        assertEquals(16, WallPieceGeometry.segmentChainSpan(style), styleId + " run length");
    }

    private static Map<String, JsonObject> readStyle(String styleId) throws IOException {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        try (var files = Files.list(BUILDINGS)) {
            for (Path file : files.filter(p -> p.getFileName().toString().startsWith("plot_wall_")).sorted().toList()) {
                JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                if (json.has("styleId") && styleId.equals(json.get("styleId").getAsString())) {
                    out.put(json.get("id").getAsString(), json);
                }
            }
        }
        return out;
    }

    private static Set<String> langKeys() throws IOException {
        Set<String> keys = new HashSet<>();
        for (String line : Files.readAllLines(LANG, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#") && !line.substring(eq + 1).isBlank()) {
                keys.add(line.substring(0, eq).trim());
            }
        }
        return keys;
    }

    private static String key(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    /** The cells of a prefab file: its full extent and which cells hold a block. */
    private static final class Prefab {
        final Vector3i min = new Vector3i(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        final Vector3i max = new Vector3i(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);
        final Vector3i anchor = new Vector3i();
        final Set<String> solid = new HashSet<>();

        static Prefab read(Path path) throws IOException {
            JsonObject json = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
            Prefab out = new Prefab();
            out.anchor.set(json.get("anchorX").getAsInt(), json.get("anchorY").getAsInt(), json.get("anchorZ").getAsInt());
            for (JsonElement element : json.getAsJsonArray("blocks")) {
                JsonObject block = element.getAsJsonObject();
                int x = block.get("x").getAsInt();
                int y = block.get("y").getAsInt();
                int z = block.get("z").getAsInt();
                out.min.set(Math.min(out.min.x, x), Math.min(out.min.y, y), Math.min(out.min.z, z));
                out.max.set(Math.max(out.max.x, x), Math.max(out.max.y, y), Math.max(out.max.z, z));
                if (!"Empty".equals(block.get("name").getAsString())) {
                    out.solid.add(key(x, y, z));
                }
            }
            return out;
        }

        boolean solidAbove(int x, int z, int fromY) {
            for (int y = fromY; y <= max.y; y++) {
                if (solid.contains(key(x, y, z))) {
                    return true;
                }
            }
            return false;
        }
    }
}
