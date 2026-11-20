package com.hexvane.aetherhaven.museum.gallery;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The gallery prefabs and the layout data that names their cells are written by one build script. This reads what
 * shipped and checks they still agree: every relic has one plinth, and the door, ledger and crate are where the
 * layout says.
 */
class MuseumGalleryLayoutTest {
    private static final String INTERIOR = "Server/Aetherhaven/Museum/Interior/";
    private static final Map<String, String> KIND_BLOCK = Map.of(
        "plinth", "Aetherhaven_Museum_Plinth",
        "case", "Aetherhaven_Museum_Display_Case",
        "wall", "Aetherhaven_Museum_Wall_Mount",
        "tank", "Aetherhaven_Museum_Vivarium_Tank",
        "shelf", "Aetherhaven_Museum_Trophy_Shelf");
    private static final Map<String, Integer> FACING_YAW = Map.of("south", 0, "east", 1, "north", 2, "west", 3);

    @Test
    void everyRelicHasExactlyOneSlotInWingOrderAndItsCellHoldsThatDisplay() throws Exception {
        JsonObject wing = json("Server/Aetherhaven/Museum/Wings/relics.json");
        JsonObject slots = json(INTERIOR + "slots_relics.json");
        assertEquals("relics", slots.get("wingId").getAsString());
        List<String> exhibits = new ArrayList<>();
        for (JsonElement e : wing.getAsJsonArray("exhibits")) exhibits.add(e.getAsJsonObject().get("itemId").getAsString());
        List<String> slotItems = new ArrayList<>();
        Set<String> cells = new HashSet<>();
        Map<String, JsonObject> world = interiorBlocks();
        for (JsonElement e : slots.getAsJsonArray("slots")) {
            JsonObject slot = e.getAsJsonObject();
            String item = slot.get("itemId").getAsString();
            slotItems.add(item);
            String cell = key(slot.getAsJsonArray("cell"));
            assertTrue(cells.add(cell), "two slots share cell " + cell);
            String kind = slot.get("kind").getAsString();
            assertTrue(KIND_BLOCK.containsKey(kind), "unknown kind " + kind);
            JsonObject block = world.get(cell);
            assertNotNull(block, item + ": no block at " + cell);
            assertEquals(KIND_BLOCK.get(kind), block.get("name").getAsString(), item + " at " + cell);
            int yaw = block.has("rotation") ? block.get("rotation").getAsInt() : 0;
            assertEquals(FACING_YAW.get(slot.get("facing").getAsString()), yaw, item + " facing");
            assertFalse(world.containsKey(above(slot.getAsJsonArray("cell"))), item + ": the cell above the plinth must be free");
        }
        assertEquals(exhibits, slotItems, "one slot per relic, in the order of relics.json");
        assertEquals(12, slotItems.size());
        long plinths = world.values().stream().filter(b -> "Aetherhaven_Museum_Plinth".equals(b.get("name").getAsString())).count();
        assertEquals(slotItems.size(), plinths, "no plinth without a slot");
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
        Set<String> wings = new HashSet<>();
        for (JsonElement m : interior.getAsJsonArray("modules")) {
            JsonObject module = m.getAsJsonObject();
            if (module.has("wingId")) wings.add(module.get("wingId").getAsString());
        }
        assertEquals(Set.of("relics"), wings);
    }

    /**
     * The interior stands in an empty world. Walking (and seeing) from the arrival cell through everything that is
     * not a full cube must never leave the build, and must reach a cell beside every plinth, the door, the ledger
     * and the crate. Pillars, beams, slabs, lanterns and museum fittings count as open, so a thin block set in a wall fails.
     */
    @Test
    void theInteriorIsSealedAndEveryFittingCanBeReachedFromTheArrivalCell() throws Exception {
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
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(new int[] {arrival.get(0).getAsInt(), arrival.get(1).getAsInt(), arrival.get(2).getAsInt()});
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
        List<JsonArray> fittings = new ArrayList<>();
        fittings.add(interior.getAsJsonArray("exitDoor"));
        fittings.add(interior.getAsJsonArray("ledger"));
        fittings.add(interior.getAsJsonArray("donationCrate"));
        for (JsonElement e : json(INTERIOR + "slots_relics.json").getAsJsonArray("slots")) {
            fittings.add(e.getAsJsonObject().getAsJsonArray("cell"));
        }
        for (JsonArray f : fittings) {
            int x = f.get(0).getAsInt(), y = f.get(1).getAsInt(), z = f.get(2).getAsInt();
            boolean standable = false;
            for (int[] s : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                String feet = (x + s[0]) + "," + y + "," + (z + s[1]);
                String head = (x + s[0]) + "," + (y + 1) + "," + (z + s[1]);
                standable |= seen.contains(feet) && !world.containsKey(feet) && !world.containsKey(head);
            }
            assertTrue(standable, "nowhere to stand beside " + key(f));
        }
    }

    private static boolean fullCube(JsonObject block) {
        if (block == null) return false;
        String name = block.get("name").getAsString();
        boolean material = name.startsWith("Rock_") || name.startsWith("Wood_") || name.startsWith("Cloth_");
        return material && !name.contains("Pillar") && !name.contains("_Beam") && !name.endsWith("_Half") && !name.contains("Stairs");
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
