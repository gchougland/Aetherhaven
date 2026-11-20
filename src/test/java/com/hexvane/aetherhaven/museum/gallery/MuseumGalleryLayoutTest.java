package com.hexvane.aetherhaven.museum.gallery;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The gallery prefabs and the layout data that names their cells are written by one build script. This reads what
 * shipped and checks they still agree, for every wing: each exhibit has exactly one display of the stated kind, no two
 * displays share a cell, every room can be walked into from the arrival cell and none leaks to the outside.
 */
class MuseumGalleryLayoutTest {
    private static final String INTERIOR = "Server/Aetherhaven/Museum/Interior/";
    private static final List<String> WINGS = List.of(
        "relics", "minerals", "flora", "bestiary", "treasures", "vivarium", "trophies", "culinary", "angler", "smithing");
    private static final Map<String, String> KIND_BLOCK = Map.of(
        "plinth", "Aetherhaven_Museum_Plinth",
        "case", "Aetherhaven_Museum_Display_Case",
        "wall", "Aetherhaven_Museum_Wall_Mount",
        "tank", "Aetherhaven_Museum_Vivarium_Tank",
        "shelf", "Aetherhaven_Museum_Trophy_Shelf");
    private static final Map<String, Integer> FACING_YAW = Map.of("south", 0, "east", 1, "north", 2, "west", 3);
    /** The floor of every room is at y 0, so a visitor stands in y 1 with their head in y 2. */
    private static final int FEET_Y = 1;

    @Test
    void everyExhibitOfTheOldInteriorHasExactlyOneSlotInWingOrderAndItsCellHoldsThatDisplay() throws Exception {
        Map<String, JsonObject> world = interiorBlocks();
        Set<String> cells = new HashSet<>();
        Map<String, Integer> slotsOfKind = new HashMap<>();
        for (String wingId : WINGS) {
            JsonObject wing = json("Server/Aetherhaven/Museum/Wings/" + wingId + ".json");
            JsonObject slots = json(INTERIOR + "slots_" + wingId + ".json");
            assertEquals(wingId, slots.get("wingId").getAsString());
            List<String> exhibits = new ArrayList<>();
            for (JsonElement e : wing.getAsJsonArray("exhibits")) exhibits.add(e.getAsJsonObject().get("itemId").getAsString());
            List<String> slotItems = new ArrayList<>();
            for (JsonElement e : slots.getAsJsonArray("slots")) {
                JsonObject slot = e.getAsJsonObject();
                String item = wingId + " " + slot.get("itemId").getAsString();
                slotItems.add(slot.get("itemId").getAsString());
                JsonArray at = slot.getAsJsonArray("cell");
                String cell = key(at);
                assertTrue(cells.add(cell), item + ": two slots share cell " + cell);
                String kind = slot.get("kind").getAsString();
                assertTrue(KIND_BLOCK.containsKey(kind), item + ": unknown kind " + kind);
                slotsOfKind.merge(kind, 1, Integer::sum);
                JsonObject block = world.get(cell);
                assertNotNull(block, item + ": no block at " + cell);
                assertEquals(KIND_BLOCK.get(kind), block.get("name").getAsString(), item + " at " + cell);
                int yaw = block.has("rotation") ? block.get("rotation").getAsInt() : 0;
                assertEquals(FACING_YAW.get(slot.get("facing").getAsString()), yaw, item + " facing");
                // the exhibit goes on or in the display: the cell above is free, or is the display's own upper cell
                JsonObject above = world.get(above(at));
                if (kind.equals("case") || kind.equals("shelf")) {
                    assertNotNull(above, item + ": a " + kind + " is two cells tall");
                    assertEquals("filler:" + KIND_BLOCK.get(kind), above.get("name").getAsString(), item + ": cell above");
                } else {
                    assertNull(above, item + ": the cell above a " + kind + " must be free");
                }
                // wall pieces hang on a wall: the cell behind them is a full cube
                if (kind.equals("wall") || kind.equals("shelf")) {
                    int[] back = BACK[yaw];
                    String behind = (at.get(0).getAsInt() + back[0]) + "," + at.get(1).getAsInt() + "," + (at.get(2).getAsInt() + back[1]);
                    assertTrue(fullCube(world.get(behind)), item + ": no wall behind it at " + behind);
                }
            }
            // Museum 2 grew the wings; this old interior keeps a slot for each of today's exhibits, which lead each wing file
            // in their old order. The new exhibits get their places from the Museum 2 rooms.
            assertTrue(slotItems.size() <= exhibits.size(), wingId + ": more slots than exhibits");
            assertEquals(exhibits.subList(0, slotItems.size()), slotItems, wingId + ": the slots are the wing's leading exhibits, in order");
            assertEquals(new HashSet<>(exhibits).size(), exhibits.size(), wingId + ": an exhibit is listed twice");
        }
        // no display block stands anywhere without a slot
        for (Map.Entry<String, String> kind : KIND_BLOCK.entrySet()) {
            long placed = world.values().stream().filter(b -> kind.getValue().equals(b.get("name").getAsString())).count();
            assertEquals(slotsOfKind.getOrDefault(kind.getKey(), 0).longValue(), placed, "a " + kind.getKey() + " without a slot");
        }
    }

    @Test
    void everyWingFileHasARoomAndEveryRoomHasABannerByItsDoorway() throws Exception {
        JsonObject interior = json(INTERIOR + "interior.json");
        assertEquals(4, interior.get("layoutVersion").getAsInt());
        Map<String, JsonObject> world = interiorBlocks();
        Set<String> wings = new HashSet<>();
        for (JsonElement m : interior.getAsJsonArray("modules")) {
            JsonObject module = m.getAsJsonObject();
            if (!module.has("wingId")) continue;
            assertTrue(wings.add(module.get("wingId").getAsString()), "two rooms for one wing");
            JsonArray at = module.getAsJsonArray("at");
            long banners = 0;
            for (JsonElement b : json("Server/Prefabs/" + module.get("prefab").getAsString()).getAsJsonArray("blocks")) {
                JsonObject block = b.getAsJsonObject();
                boolean filler = block.has("filler") && block.get("filler").getAsInt() != 0;
                if (!filler && "Aetherhaven_Museum_Banner_Furled".equals(block.get("name").getAsString())) banners++;
            }
            assertEquals(2, banners, module.get("wingId").getAsString() + ": a furled banner either side of the doorway at " + at);
        }
        assertEquals(new HashSet<>(WINGS), wings);
        assertEquals(10, wings.size());
        assertNotNull(world);
    }

    @Test
    void doorLedgerCrateAndArrivalAreWhereTheLayoutSays() throws Exception {
        JsonObject interior = json(INTERIOR + "interior.json");
        Map<String, JsonObject> world = interiorBlocks();
        assertEquals("Aetherhaven_Museum_Door", world.get(key(interior.getAsJsonArray("exitDoor"))).get("name").getAsString());
        assertEquals("Aetherhaven_Museum_Ledger", world.get(key(interior.getAsJsonArray("ledger"))).get("name").getAsString());
        assertEquals("Aetherhaven_Museum_Donation_Crate",
            world.get(key(interior.getAsJsonArray("donationCrate"))).get("name").getAsString());
        JsonArray arrival = interior.getAsJsonObject("arrival").getAsJsonArray("cell");
        assertFalse(world.containsKey(key(arrival)), "arrival cell must be air");
        assertFalse(world.containsKey(above(arrival)), "arrival head room must be air");
        assertTrue(world.containsKey(below(arrival)), "arrival must have a floor");
        JsonArray dais = interior.getAsJsonArray("fossilDais");
        assertFalse(world.containsKey(key(dais)), "the dais top must be empty");
        assertTrue(world.containsKey(below(dais)), "the dais must be under its cell");
    }

    /**
     * The interior stands in an empty world. Seeing from the arrival cell through everything that is not a full cube
     * must never leave the build (so every room is closed to the outside; pillars, beams, slabs, plants, lanterns and
     * museum fittings count as open, so a thin block set in a wall fails). Walking from the arrival cell, two cells of
     * free height over a floor, one step at a time, must reach a place to stand beside every display of every wing
     * (so every doorway is open), and the door, the ledger and the crate. A display behind a rope line is reached
     * from the far side of the rope.
     */
    @Test
    void theInteriorIsSealedAndEveryDisplayCanBeWalkedToFromTheArrivalCell() throws Exception {
        JsonObject interior = json(INTERIOR + "interior.json");
        Map<String, JsonObject> world = interiorBlocks();
        int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (String cell : world.keySet()) {
            int[] c = parse(cell);
            for (int i = 0; i < 3; i++) {
                min[i] = Math.min(min[i], c[i]);
                max[i] = Math.max(max[i], c[i]);
            }
        }
        JsonArray arrival = interior.getAsJsonObject("arrival").getAsJsonArray("cell");
        int[] start = {arrival.get(0).getAsInt(), arrival.get(1).getAsInt(), arrival.get(2).getAsInt()};
        assertEquals(FEET_Y, start[1]);
        // seeing: the flood through everything that is not a full cube stays inside the build
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(start);
        seen.add(key(arrival));
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int[] s : steps) {
                int[] n = {c[0] + s[0], c[1] + s[1], c[2] + s[2]};
                String k = n[0] + "," + n[1] + "," + n[2];
                if (seen.contains(k) || fullCube(world.get(k))) continue;
                for (int i = 0; i < 3; i++) {
                    assertTrue(n[i] >= min[i] && n[i] <= max[i], "the interior leaks to the outside at " + k);
                }
                seen.add(k);
                queue.add(n);
            }
        }
        // walking: rooms now have stages, decks and daises, so the walk is in three dimensions. Feet and head free and
        // not in water, a full cube, a stair or a half slab underfoot; one block up or down per step, and a step up
        // needs head room over the cell it starts from.
        Set<String> water = interiorFluids();
        Set<String> walked = new HashSet<>();
        ArrayDeque<int[]> walk = new ArrayDeque<>();
        walk.add(start.clone());
        walked.add(start[0] + "," + start[1] + "," + start[2]);
        while (!walk.isEmpty()) {
            int[] c = walk.poll();
            for (int[] s : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                for (int dy = -1; dy <= 1; dy++) {
                    int x = c[0] + s[0], y = c[1] + dy, z = c[2] + s[1];
                    String k = x + "," + y + "," + z;
                    if (walked.contains(k) || !standable(world, water, x, y, z)) continue;
                    if (dy > 0 && world.containsKey(c[0] + "," + (c[1] + 2) + "," + c[2])) continue;
                    if (dy < 0 && world.containsKey(x + "," + (y + 2) + "," + z)) continue;
                    // a change of level is a step only where the higher cell stands on a stair or half slab; a full
                    // block ledge would be a jump (onto a stage) or a drop (off a deck)
                    if (dy != 0 && !onStep(world, dy > 0 ? x : c[0], Math.max(y, c[1]), dy > 0 ? z : c[2])) continue;
                    walked.add(k);
                    walk.add(new int[] {x, y, z});
                }
            }
        }
        Map<String, JsonArray> fittings = new HashMap<>();
        fittings.put("exitDoor", interior.getAsJsonArray("exitDoor"));
        fittings.put("ledger", interior.getAsJsonArray("ledger"));
        fittings.put("donationCrate", interior.getAsJsonArray("donationCrate"));
        for (String wingId : WINGS) {
            int reached = 0;
            for (JsonElement e : json(INTERIOR + "slots_" + wingId + ".json").getAsJsonArray("slots")) {
                JsonObject slot = e.getAsJsonObject();
                fittings.put(wingId + " " + slot.get("itemId").getAsString(), slot.getAsJsonArray("cell"));
                reached++;
            }
            assertTrue(reached > 0, wingId + " has no slots");
        }
        for (Map.Entry<String, JsonArray> f : fittings.entrySet()) {
            int x = f.getValue().get(0).getAsInt(), y = f.getValue().get(1).getAsInt(), z = f.getValue().get(2).getAsInt();
            boolean beside = false;
            // a visitor stands level with the display or one below it (a wall mount or tank hangs at head height)
            for (int feet = y - 1; feet <= y; feet++) {
                for (int[] s : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    beside |= walked.contains((x + s[0]) + "," + feet + "," + (z + s[1]));
                    // a roped-off row: standing at the rope, one cell further, still counts
                    JsonObject between = world.get((x + s[0]) + "," + feet + "," + (z + s[1]));
                    boolean rope = between != null && between.get("name").getAsString().startsWith("Aetherhaven_Museum_Rope_Post");
                    beside |= rope && walked.contains((x + 2 * s[0]) + "," + feet + "," + (z + 2 * s[1]));
                }
            }
            assertTrue(beside, "nowhere to stand beside " + f.getKey() + " at " + key(f.getValue()));
        }
    }

    /** Every rope run is finished with an end post at both ends: a plain post has a rope post either side of it along x. */
    @Test
    void everyRopeRunEndsInEndPosts() throws Exception {
        Map<String, JsonObject> world = interiorBlocks();
        int plain = 0, ends = 0;
        for (Map.Entry<String, JsonObject> e : world.entrySet()) {
            String name = e.getValue().get("name").getAsString();
            if (name.equals("Aetherhaven_Museum_Rope_Post_End")) ends++;
            if (!name.equals("Aetherhaven_Museum_Rope_Post")) continue;
            plain++;
            int[] c = parse(e.getKey());
            for (int dx : new int[] {-1, 1}) {
                JsonObject n = world.get((c[0] + dx) + "," + c[1] + "," + c[2]);
                assertTrue(n != null && n.get("name").getAsString().startsWith("Aetherhaven_Museum_Rope_Post"),
                    "a rope post at " + e.getKey() + " carries its rope into nothing on " + (dx < 0 ? "the west" : "the east"));
            }
        }
        assertTrue(plain > 0, "no rope runs found");
        assertEquals(0, ends % 2, "a rope run with one end post");
    }

    /** The cell behind a wall piece, by its yaw: a piece facing south (yaw 0) has its back to the north. */
    private static final int[][] BACK = {{0, -1}, {-1, 0}, {0, 1}, {1, 0}};

    private static boolean standable(Map<String, JsonObject> world, Set<String> water, int x, int y, int z) {
        String feet = x + "," + y + "," + z;
        if (world.containsKey(feet) || water.contains(feet) || world.containsKey(x + "," + (y + 1) + "," + z)) return false;
        JsonObject floor = world.get(x + "," + (y - 1) + "," + z);
        if (fullCube(floor)) return true;
        if (floor == null) return false;
        String name = floor.get("name").getAsString();
        return name.contains("Stairs") || name.endsWith("_Half");
    }

    private static boolean onStep(Map<String, JsonObject> world, int x, int feetY, int z) {
        JsonObject floor = world.get(x + "," + (feetY - 1) + "," + z);
        if (floor == null) return false;
        String name = floor.get("name").getAsString();
        return name.contains("Stairs") || name.endsWith("_Half");
    }

    /** Every fluid cell of every module, in interior coordinates. Nobody stands in water. */
    private static Set<String> interiorFluids() throws Exception {
        JsonObject interior = json(INTERIOR + "interior.json");
        Set<String> out = new HashSet<>();
        for (JsonElement m : interior.getAsJsonArray("modules")) {
            JsonObject module = m.getAsJsonObject();
            JsonArray at = module.getAsJsonArray("at");
            JsonObject prefab = json("Server/Prefabs/" + module.get("prefab").getAsString());
            if (!prefab.has("fluids")) continue;
            for (JsonElement f : prefab.getAsJsonArray("fluids")) {
                JsonObject fluid = f.getAsJsonObject();
                out.add((fluid.get("x").getAsInt() + at.get(0).getAsInt()) + "," + (fluid.get("y").getAsInt() + at.get(1).getAsInt())
                    + "," + (fluid.get("z").getAsInt() + at.get(2).getAsInt()));
            }
        }
        return out;
    }

    private static boolean fullCube(JsonObject block) {
        if (block == null) return false;
        String name = block.get("name").getAsString();
        boolean material = name.startsWith("Rock_") || name.startsWith("Wood_") || name.startsWith("Cloth_") || name.equals("Soil_Clay_Brick");
        boolean shaped = name.contains("Pillar") || name.contains("_Beam") || name.endsWith("_Half") || name.contains("Stairs")
            || name.endsWith("_Large") || name.endsWith("_Medium") || name.endsWith("_Small");
        return material && !shaped;
    }

    private static int[] parse(String cell) {
        String[] p = cell.split(",");
        return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
    }

    /** Every main (non filler) block of every module, keyed by its interior cell. Two modules may not share a cell. */
    private static Map<String, JsonObject> interiorBlocks() throws Exception {
        JsonObject interior = json(INTERIOR + "interior.json");
        Map<String, JsonObject> out = new HashMap<>();
        Set<String> filled = new HashSet<>();
        for (JsonElement m : interior.getAsJsonArray("modules")) {
            JsonObject module = m.getAsJsonObject();
            JsonArray at = module.getAsJsonArray("at");
            JsonObject prefab = json("Server/Prefabs/" + module.get("prefab").getAsString());
            assertEquals(0, prefab.get("anchorX").getAsInt() + prefab.get("anchorY").getAsInt() + prefab.get("anchorZ").getAsInt());
            for (JsonElement b : prefab.getAsJsonArray("blocks")) {
                JsonObject block = b.getAsJsonObject();
                String cell = (block.get("x").getAsInt() + at.get(0).getAsInt()) + "," + (block.get("y").getAsInt() + at.get(1).getAsInt())
                    + "," + (block.get("z").getAsInt() + at.get(2).getAsInt());
                assertTrue(filled.add(cell), "two modules fill " + cell);
                if (block.has("filler") && block.get("filler").getAsInt() != 0) {
                    out.putIfAbsent(cell, filler(block));
                    continue;
                }
                out.put(cell, block);
            }
        }
        return out;
    }

    private static JsonObject filler(JsonObject block) {
        JsonObject f = new JsonObject();
        f.addProperty("name", "filler:" + block.get("name").getAsString());
        return f;
    }

    private static String key(JsonArray c) {
        return c.get(0).getAsInt() + "," + c.get(1).getAsInt() + "," + c.get(2).getAsInt();
    }

    private static String above(JsonArray c) {
        return c.get(0).getAsInt() + "," + (c.get(1).getAsInt() + 1) + "," + c.get(2).getAsInt();
    }

    private static String below(JsonArray c) {
        return c.get(0).getAsInt() + "," + (c.get(1).getAsInt() - 1) + "," + c.get(2).getAsInt();
    }

    private static JsonObject json(String resource) throws Exception {
        try (var in = MuseumGalleryLayoutTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "missing resource " + resource);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
