package com.hexvane.aetherhaven.construction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The 5.0 house designs: each is a real house a resident can live in, not only a prefab on disk. */
@Tag("curiosities")
class NewHouseDesignsTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final List<String> HOUSES = List.of("plot_house_cottage", "plot_house_townhouse", "plot_house_longhouse");
    private static final String HOUSE = "plot_house";
    private static final String MANAGEMENT_BLOCK = "Aetherhaven_Management_Block";

    private record Cell(int x, int y, int z) {
        Cell add(int dx, int dy, int dz) {
            return new Cell(x + dx, y + dy, z + dz);
        }
    }

    private static JsonObject read(Path path) throws Exception {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

    private static JsonObject definition(String id) throws Exception {
        return read(RESOURCES.resolve("Server/Aetherhaven/Buildings/" + id + ".json"));
    }

    private static Cell point(JsonArray a) {
        return new Cell(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }

    private static int signed(int n) {
        return (n & 16) != 0 ? n - 32 : n;
    }

    private static boolean isFiller(JsonObject block) {
        return block.has("filler") && block.get("filler").getAsInt() != 0;
    }

    private static Map<Cell, JsonObject> cells(String id) throws Exception {
        JsonObject prefab = read(RESOURCES.resolve("Server/Prefabs/" + definition(id).get("prefabPath").getAsString()));
        Map<Cell, JsonObject> map = new HashMap<>();
        for (JsonElement e : prefab.getAsJsonArray("blocks")) {
            JsonObject b = e.getAsJsonObject();
            Cell cell = new Cell(b.get("x").getAsInt(), b.get("y").getAsInt(), b.get("z").getAsInt());
            assertNull(map.put(cell, b), id + " has two blocks in " + cell);
        }
        return map;
    }

    private static String name(Map<Cell, JsonObject> cells, Cell cell) {
        JsonObject block = cells.get(cell);
        return block == null ? "Empty" : block.get("name").getAsString();
    }

    @Test
    void eachHouseLoadsThroughTheCatalogAndCountsAsAHouse() throws Exception {
        ConstructionCatalog catalog = ConstructionCatalog.loadFromAssetPacksOrClasspath(getClass().getClassLoader());
        assertNotNull(catalog.get(HOUSE), "the standard house must still load");
        for (String id : HOUSES) {
            ConstructionDefinition def = catalog.get(id);
            assertNotNull(def, id + " is not in the construction catalog");
            assertTrue(catalog.matchesGameplayConstruction(id, HOUSE), id + " must count as a house for quests and homes");
            assertEquals(List.of(HOUSE), catalog.resolveGameplayConstructionIds(id), id);
            assertEquals(HOUSE, catalog.resolveGameplayConstructionId(id), id);
            assertEquals(1, def.getMaxHomeResidents(), id + " has one bed, so one resident");
            assertEquals("Aetherhaven_Plot_Token", def.getPlotTokenItemId(), id + " is crafted as a variant on the shared plot token");
            assertTrue(def.consumesPlotToken(), id + " must be craftable at the plot crafting bench");
            assertFalse(def.isLegacyPlotSupport(), id);
            assertFalse(def.isWallSegment(), id);
            assertNotNull(def.getBoundsLocalMin(), id + " needs authored bounds");
            assertNotNull(def.getBoundsLocalMax(), id + " needs authored bounds");
            // A core style house would be handed out at random by house quests in place of the standard house.
            assertNotEquals("core", def.getStyleId(), id + " must not replace the standard house in quest rewards");
            assertEquals(0, def.getTreasuryGoldCoinCost() % 5, id + " gold is a multiple of five");

            JsonObject raw = definition(id);
            assertEquals(id, raw.get("id").getAsString());
            for (JsonElement e : raw.getAsJsonArray("materials")) {
                assertEquals(0, e.getAsJsonObject().get("count").getAsInt() % 5, id + " material counts are multiples of five");
            }
            String key = raw.get("displayNameLangKey").getAsString();
            assertTrue(key.startsWith("aetherhaven_houses."), id + " name lives in the houses bundle");
            String line = key.substring("aetherhaven_houses.".length()) + "=";
            assertTrue(
                Files.readAllLines(RESOURCES.resolve("Server/Languages/en-US/aetherhaven_houses.lang")).stream()
                    .anyMatch(l -> l.startsWith(line) && l.length() > line.length()),
                id + " has no English name"
            );
            Path icon = RESOURCES.resolve("Common/Icons/ItemsGenerated/Aetherhaven_Token_" + id + ".png");
            assertTrue(Files.isRegularFile(icon), id + " has no plot crafting bench icon at " + icon);
            byte[] png = Files.readAllBytes(icon);
            assertTrue(png.length > 200 && (png[0] & 0xFF) == 0x89 && png[1] == 'P' && png[2] == 'N' && png[3] == 'G', id + " icon is not a PNG");
        }
    }

    @Test
    void eachPrefabFitsItsBoundsAndUsesOnlyVanillaBlocksPlusTheRecordsShelf() throws Exception {
        for (String id : HOUSES) {
            JsonObject def = definition(id);
            Map<Cell, JsonObject> cells = cells(id);
            Cell min = point(def.getAsJsonObject("boundsLocal").getAsJsonArray("min"));
            Cell max = point(def.getAsJsonObject("boundsLocal").getAsJsonArray("max"));
            int managementBlocks = 0;
            for (Map.Entry<Cell, JsonObject> entry : cells.entrySet()) {
                Cell p = entry.getKey();
                JsonObject block = entry.getValue();
                String blockName = block.get("name").getAsString();
                assertTrue(
                    p.x() >= min.x() && p.x() <= max.x() && p.y() >= min.y() && p.y() <= max.y() && p.z() >= min.z() && p.z() <= max.z(),
                    id + " block outside boundsLocal at " + p
                );
                if (MANAGEMENT_BLOCK.equals(blockName)) {
                    managementBlocks++;
                } else {
                    assertFalse(blockName.startsWith("Aetherhaven_") || blockName.startsWith("Bench_"), id + " may only use vanilla blocks, found " + blockName);
                }
                if (isFiller(block)) {
                    int f = block.get("filler").getAsInt();
                    Cell anchor = p.add(-signed(f & 31), -signed((f >> 10) & 31), -signed((f >> 5) & 31));
                    assertEquals(blockName, name(cells, anchor), id + " filler at " + p + " has no main block at " + anchor);
                    assertFalse(isFiller(cells.get(anchor)), id + " filler points at a filler " + anchor);
                }
            }
            assertEquals(1, managementBlocks, id + " carries exactly one management block");
            Cell management = point(def.getAsJsonArray("managementBlockLocalPos"));
            assertEquals(MANAGEMENT_BLOCK, name(cells, management), id + " managementBlockLocalPos");
            assertTrue(
                cells.get(management).getAsJsonObject("components").getAsJsonObject("Components").has("AetherhavenManagementBlock"),
                id + " management block has lost its component"
            );
            // The whole box is written (Empty included) so assembly clears the site, as the standard house does.
            long volume = (long) (max.x() - min.x() + 1) * (max.y() - min.y() + 1) * (max.z() - min.z() + 1);
            assertEquals(volume, cells.size(), id + " must write every cell of its bounds");
        }
    }

    @Test
    void eachHouseHasABedAResidentCanWalkToAndTheBasicsOfAHome() throws Exception {
        for (String id : HOUSES) {
            JsonObject def = definition(id);
            Map<Cell, JsonObject> cells = cells(id);
            Cell bed = null;
            for (JsonElement e : def.getAsJsonArray("pois")) {
                JsonObject poi = e.getAsJsonObject();
                if (!"SLEEP".equals(poi.get("interactionKind").getAsString())) continue;
                bed = new Cell(poi.get("localX").getAsInt(), poi.get("localY").getAsInt(), poi.get("localZ").getAsInt());
                assertEquals(poi.get("blockTypeId").getAsString(), name(cells, bed), id + " SLEEP position is not on its bed");
                assertFalse(isFiller(cells.get(bed)), id + " SLEEP position must be the bed's main cell, as in the standard house");
            }
            assertNotNull(bed, id + " has no SLEEP position");

            Cell door = null;
            Set<String> names = new HashSet<>();
            int stairs = 0;
            for (Map.Entry<Cell, JsonObject> entry : cells.entrySet()) {
                String blockName = entry.getValue().get("name").getAsString();
                names.add(blockName);
                if (blockName.contains("_Door_") && !isFiller(entry.getValue())) door = entry.getKey();
                if (blockName.endsWith("_Stairs")) stairs++;
            }
            assertNotNull(door, id + " has no door");
            assertTrue(names.contains("Furniture_Village_Table"), id + " needs a table");
            assertTrue(names.contains("Furniture_Village_Stool"), id + " needs a seat");
            assertTrue(names.contains("Furniture_Village_Chest_Small"), id + " needs storage");
            assertTrue(names.contains("Deco_Lantern_Ceiling") || names.contains("Furniture_Village_Brazier"), id + " needs a light inside");

            Set<Cell> reached = walkFrom(cells, door);
            boolean besideBed = false;
            for (Cell stand : reached) {
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    Cell side = stand.add(d[0], 0, d[1]);
                    if ("Furniture_Village_Bed".equals(name(cells, side)) && side.y() == bed.y()) besideBed = true;
                }
            }
            assertTrue(besideBed, id + ": nobody can walk from the door to the bed");
            if (id.equals("plot_house_townhouse")) {
                assertTrue(bed.y() >= 5, "the townhouse bedroom is upstairs");
                assertTrue(stairs >= 4, "the townhouse needs a real staircase");
            }
        }
    }

    /** Cells a person can stand in, walking from the door one block at a time and stepping up or down one block. */
    private static Set<Cell> walkFrom(Map<Cell, JsonObject> cells, Cell door) {
        Set<Cell> seen = new HashSet<>();
        ArrayDeque<Cell> open = new ArrayDeque<>();
        seen.add(door);
        open.add(door);
        while (!open.isEmpty()) {
            Cell at = open.poll();
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                for (int dy = -1; dy <= 1; dy++) {
                    Cell next = at.add(d[0], dy, d[1]);
                    if (seen.contains(next) || !canStand(cells, next)) continue;
                    // Stepping up needs headroom over the cell being left; stepping down over the cell being entered.
                    if (dy > 0 && !isAir(cells, at.add(0, 2, 0))) continue;
                    if (dy < 0 && !isAir(cells, next.add(0, 2, 0))) continue;
                    seen.add(next);
                    open.add(next);
                }
            }
        }
        return seen;
    }

    private static boolean isAir(Map<Cell, JsonObject> cells, Cell cell) {
        String n = name(cells, cell);
        return n.equals("Empty") || n.contains("_Door_");
    }

    private static boolean canStand(Map<Cell, JsonObject> cells, Cell cell) {
        if (!cells.containsKey(cell)) return false;
        String below = name(cells, cell.add(0, -1, 0));
        boolean floor = !below.equals("Empty") && !below.startsWith("Furniture_") && !below.startsWith("Deco_") && !below.startsWith("Plant_");
        return floor && isAir(cells, cell) && isAir(cells, cell.add(0, 1, 0));
    }
}
