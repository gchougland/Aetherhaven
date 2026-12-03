package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.museum.show.ShowHabitat;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * The museum that ships, as the generator lays it out from {@code Interior/spine.json} and every {@code Rooms/*.json}
 * (m2-glue2: this used to read the first museum's one-file layout). It reads the prefabs cell by cell, turned as the
 * plan turns them, and checks what a visitor depends on: the Door, the Ledger, the Prep Desk and the arrival cell are
 * where the spine says; the galleries are closed to the void; every mount, hatch and gate can be walked up to from the
 * arrival cell and is not walled in; every wing's room carries its two banners, its sign and its emblem; nothing teal.
 * Nothing here pins how many rooms there are.
 */
class MuseumGalleryLayoutTest {
    private static final ClassLoader LOADER = MuseumGalleryLayoutTest.class.getClassLoader();
    private static final Map<String, List<MuseumPlanGenerator.PrefabCell>> READ = new HashMap<>();

    private static final MuseumPlanGenerator.Prefabs PREFABS = prefab -> READ.computeIfAbsent(prefab, path -> {
        try (InputStream in = LOADER.getResourceAsStream("Server/Prefabs/" + path)) {
            if (in == null) {
                return null;
            }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            List<MuseumPlanGenerator.PrefabCell> cells = new ArrayList<>();
            for (JsonElement element : root.getAsJsonArray("blocks")) {
                JsonObject b = element.getAsJsonObject();
                cells.add(new MuseumPlanGenerator.PrefabCell(b.get("x").getAsInt(), b.get("y").getAsInt(), b.get("z").getAsInt(), b.get("name").getAsString(),
                    b.has("rotation") ? b.get("rotation").getAsInt() : 0, b.has("filler") ? b.get("filler").getAsInt() : 0, false));
            }
            if (root.has("fluids")) {
                for (JsonElement element : root.getAsJsonArray("fluids")) {
                    JsonObject f = element.getAsJsonObject();
                    cells.add(new MuseumPlanGenerator.PrefabCell(f.get("x").getAsInt(), f.get("y").getAsInt(), f.get("z").getAsInt(), "", 0, 0, true));
                }
            }
            return cells;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    });

    /** The plan of the shipped files, on the shipped spine. */
    private static MuseumPlanGenerator.Generated shipped() {
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.Spine spine = MuseumPlanGenerator.readSpine(LOADER, lines);
        MuseumPlanGenerator.Generated made = MuseumPlanGenerator.generate(spine, MuseumPlanGenerator.readRooms(LOADER, lines), MuseumCatalog.readAll(LOADER, new ArrayList<>()),
            List.of(), PREFABS, 30, true, lines);
        assertTrue(made.checked());
        return made;
    }

    @Test
    void reefFishHaveHomesInBothSeparateTanks() {
        MuseumHabitat reef = shipped().plan().habitats().stream()
            .filter(h -> h.key().equals("core_angler_reef/reef")).findFirst().orElseThrow();
        assertEquals(2, reef.boxes().size());
        for (int[] tank : reef.boxes()) {
            long fish = reef.residents().stream().map(seat -> ShowHabitat.home(reef, seat))
                .filter(p -> p.x >= tank[0] && p.x < tank[3] + 1 && p.y >= tank[1] && p.y < tank[4] + 1
                    && p.z >= tank[2] && p.z < tank[5] + 1).count();
            assertEquals(3, fish, "each reef tank houses three of the six donated species");
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 4096) << 20) | (z + 4096);
    }

    /** Every block of every module where the plan pastes it: cell to block name, a filler cell as {@code filler:<name>}. */
    private static Map<Long, String> world(MuseumPlanGenerator.Generated made) {
        Map<Long, String> blocks = new HashMap<>();
        for (MuseumInteriorLayout.Module module : made.modules()) {
            List<MuseumPlanGenerator.PrefabCell> cells = PREFABS.cells(module.prefab());
            assertNotNull(cells, module.prefab());
            for (MuseumPlanGenerator.PrefabCell cell : cells) {
                if (cell.block().isEmpty()) {
                    continue;
                }
                int[] t = MuseumPlanGenerator.turnCell(module.rotation(), cell.x(), cell.z());
                String before = blocks.put(key(module.x() + t[0], module.y() + cell.y(), module.z() + t[1]), (cell.filler() != 0 ? "filler:" : "") + cell.block());
                assertTrue(before == null, "two modules fill " + (module.x() + t[0]) + "," + (module.y() + cell.y()) + "," + (module.z() + t[1]) + " (" + module.id() + ")");
            }
        }
        return blocks;
    }

    private static int[] at(MuseumPlanGenerator.Generated made, int[] cell) {
        int[] o = made.spine().origin();
        return new int[] {o[0] + cell[0], o[1] + cell[1], o[2] + cell[2]};
    }

    private static String name(Map<Long, String> world, int[] c) {
        return world.get(key(c[0], c[1], c[2]));
    }

    /**
     * Whether a block closes its whole cell, so that nobody walks, falls or sees the void through it: masonry, timber,
     * cloth, soil, metal, glass and leaves in their full form. Shaped pieces (pillars, beams, half slabs, stairs,
     * fences, trunks, branches, roofs), plants, lanterns, furniture and every museum fitting count as open.
     */
    private static boolean fullCube(String name) {
        if (name == null || name.startsWith("filler:")) {
            return false;
        }
        boolean material = name.startsWith("Rock_") || name.startsWith("Wood_") || name.startsWith("Cloth_Block") || name.startsWith("Soil_") || name.startsWith("Metal_")
            || name.startsWith("Glass_") || name.startsWith("Plant_Leaves_") || name.startsWith("Plant_Moss_Block") || name.startsWith("Plant_Hay_Bundle")
            || name.equals("Plant_Crop_Pumpkin_Block") || name.equals("Plant_Sunflower_Block")
            // an invisible solid Barrier holds the cell under a pane laid flat as a block entity (no test glass)
            || name.equals("Barrier");
        boolean shaped = name.contains("Pillar") || name.contains("_Beam") || name.endsWith("_Half") || name.contains("Stairs") || name.endsWith("_Large")
            || name.endsWith("_Medium") || name.endsWith("_Small") || name.contains("Fence") || name.endsWith("_Wall") || name.contains("Branch") || name.contains("Roots")
            || name.contains("Pipe") || name.contains("Stalactite") || name.contains("Tilled");
        return material && !shaped;
    }

    /**
     * Whether a block is part of the shell: building material in any shape (masonry, timber, cloth, soil, metal, glass,
     * a window, a hedge of leaves, a pane of tank or pen glass, a square or roundel set into the floor). Plants, props,
     * furniture and the museum's fittings are not: a wall made of them would be a hole.
     */
    private static boolean closes(String name) {
        if (name == null || name.startsWith("filler:")) {
            return false;
        }
        return name.startsWith("Rock_") || name.startsWith("Wood_") || name.startsWith("Cloth_") || name.startsWith("Soil_") || name.startsWith("Metal_")
            || name.startsWith("Glass_") || name.startsWith("Plant_Leaves_") || name.startsWith("Plant_Moss_Block") || name.equals("Furniture_Village_Window")
            || name.equals("Aetherhaven_Museum_Tank_Glass") || name.equals("Aetherhaven_Museum_Pen_Glass") || name.equals("Aetherhaven_Museum_Find_Square")
            || name.equals("Aetherhaven_Museum_Floor_Roundel") || name.equals("Barrier");
    }

    /** Something to stand on: a full cube, a stair, a half slab, or the flat top of a floor fitting set into the floor. */
    private static boolean floor(String name) {
        return name != null && (fullCube(name) || name.contains("Stairs") || name.endsWith("_Half") || name.contains("Tilled")
            || name.equals("Aetherhaven_Museum_Find_Square") || name.equals("Aetherhaven_Museum_Floor_Roundel"));
    }

    /** Thin things a visitor walks through or over: plants, rugs, rails, chains overhead are not, so only these few. */
    private static boolean passable(String name) {
        // The aquarium corner post occupies 1/16 of a block at the outer corner, clear of the walking line.
        if ("Aetherhaven_Museum_Tank_Glass_Post".equals(name)) {
            return true;
        }
        return name == null || name.startsWith("Plant_Grass") || name.startsWith("Plant_Moss_Rug") || name.startsWith("Plant_Moss_Short") || name.startsWith("Plant_Fern")
            || name.startsWith("Plant_Flower") || name.startsWith("Plant_Seaweed") || name.startsWith("Plant_Reeds") || name.startsWith("Plant_Vine") || name.startsWith("Rail");
    }

    private static boolean standable(Map<Long, String> world, Set<Long> water, int x, int y, int z) {
        return passable(world.get(key(x, y, z))) && passable(world.get(key(x, y + 1, z))) && !water.contains(key(x, y, z)) && floor(world.get(key(x, y - 1, z)));
    }

    /** Every cell a visitor's feet can reach from the arrival cell: level steps, and one cell up or down at a time. */
    private static Set<Long> walked(MuseumPlanGenerator.Generated made, Map<Long, String> world) {
        Set<Long> water = new HashSet<>();
        for (MuseumInteriorLayout.Module module : made.modules()) {
            for (MuseumPlanGenerator.PrefabCell cell : PREFABS.cells(module.prefab())) {
                if (cell.fluid()) {
                    int[] t = MuseumPlanGenerator.turnCell(module.rotation(), cell.x(), cell.z());
                    water.add(key(module.x() + t[0], module.y() + cell.y(), module.z() + t[1]));
                }
            }
        }
        int[] start = at(made, made.spine().arrival());
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        assertTrue(standable(world, water, start[0], start[1], start[2]), "the arrival cell is not a free floor cell");
        queue.add(start);
        seen.add(key(start[0], start[1], start[2]));
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int[] s : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                for (int dy = -1; dy <= 1; dy++) {
                    int x = c[0] + s[0], y = c[1] + dy, z = c[2] + s[1];
                    if (seen.contains(key(x, y, z)) || !standable(world, water, x, y, z)) {
                        continue;
                    }
                    // Head room for the step itself: going up, over the cell left; going down, over the cell entered.
                    if (dy > 0 && !passable(world.get(key(c[0], c[1] + 2, c[2])))) {
                        continue;
                    }
                    if (dy < 0 && !passable(world.get(key(x, y + 2, z)))) {
                        continue;
                    }
                    seen.add(key(x, y, z));
                    queue.add(new int[] {x, y, z});
                }
            }
        }
        return seen;
    }

    @Test
    void archStairsOpenTowardTheMiddleOfEachGalleryPassage() {
        MuseumPlanGenerator.Spine spine = shipped().spine();
        for (String prefab : List.of(spine.end(), spine.bay(), spine.hub(), spine.rotunda())) {
            boolean entranceRoom = prefab.equals(spine.hub()) || prefab.equals(spine.rotunda());
            List<MuseumPlanGenerator.PrefabCell> stairs = PREFABS.cells(prefab).stream()
                .filter(cell -> cell.block().equals("Rock_Marble_Brick_Stairs"))
                .filter(cell -> !prefab.equals(spine.bay()) || cell.y() >= 9) // Vault above the lantern shelves.
                .filter(cell -> !entranceRoom || cell.z() < 24) // The entrance door has an upright pediment.
                .toList();
            assertFalse(stairs.isEmpty(), prefab);
            for (var stair : stairs) {
                boolean sideArch = entranceRoom && stair.z() > 1;
                // With inverted stairs the full-depth half belongs against the jamb, the cutout toward the opening.
                int expected;
                if (sideArch) {
                    expected = stair.z() < 12.5 ? 10 : 8;
                } else {
                    double centerX = entranceRoom ? 12.5 : 5.5;
                    expected = stair.x() < centerX ? 11 : 9;
                }
                assertEquals(expected, stair.turn(), prefab + " " + stair);
            }
        }
    }

    @Test
    void glassBacksEveryResidentBoardInTheGlasshouse() {
        checkBoardBacking("Glasshouse", MuseumFixtureKinds.PEN_GLASS, false);
    }

    @Test
    void aquariumBoardsSitFlushAgainstGlassOrMasonry() {
        checkBoardBacking("Angler_Rivers", MuseumFixtureKinds.TANK_GLASS, true);
        checkBoardBacking("Angler_Reef", MuseumFixtureKinds.TANK_GLASS, false);
    }

    private static void checkBoardBacking(String room, String glassType, boolean allowMasonry) {
        var cells = PREFABS.cells("Museum/Room_" + room + ".prefab.json");
        var byPosition = new HashMap<Long, MuseumPlanGenerator.PrefabCell>();
        for (var cell : cells) {
            byPosition.put(key(cell.x(), cell.y(), cell.z()), cell);
        }
        var boards = cells.stream().filter(c -> c.filler() == 0 && MuseumFixtureKinds.RESIDENT_BOARD.equals(c.block())).toList();
        assertFalse(boards.isEmpty());
        for (var board : boards) {
            int[] front = MuseumPlanGenerator.frontOf(List.of("south", "east", "north", "west").get(board.turn()));
            int touchingEdge = (board.turn() + 2) % 4;
            for (int dy = 0; dy < 2; dy++) {
                var glass = byPosition.get(key(board.x() - front[0], board.y() + dy, board.z() - front[1]));
                assertNotNull(glass, room + " has no backing behind " + board);
                if (allowMasonry && fullCube(glass.block()) && glass.block().startsWith("Rock_")) {
                    continue;
                }
                boolean corner = glass.block().equals(glassType + "_Corner");
                assertTrue(corner || glassType.equals(glass.block()), room + " has no pane behind " + board);
                // A straight pane touches the north face at yaw zero. A corner also touches its east face.
                assertTrue(glass.turn() == touchingEdge || (corner && (glass.turn() + 3) % 4 == touchingEdge),
                    "The pane faces away from " + board);
            }
        }
    }

    @Test
    void doorLedgerPrepDeskAndArrivalAreWhereTheSpineSays() {
        MuseumPlanGenerator.Generated made = shipped();
        Map<Long, String> world = world(made);
        MuseumPlanGenerator.Spine spine = made.spine();
        assertEquals("Aetherhaven_Museum_Door", name(world, at(made, spine.exitDoor())));
        assertEquals("Aetherhaven_Museum_Ledger", name(world, at(made, spine.ledger())));
        // The cell the spine still calls the crate holds the Prep Desk since Museum 2 (m2-room-spine, decision 2).
        assertEquals("Aetherhaven_Museum_Prep_Desk", name(world, at(made, spine.crate())));
        int[] arrival = at(made, spine.arrival());
        assertTrue(name(world, arrival) == null, "the arrival cell must be air, it holds " + name(world, arrival));
        assertTrue(name(world, new int[] {arrival[0], arrival[1] + 1, arrival[2]}) == null, "the arrival head room must be air");
        assertTrue(fullCube(name(world, new int[] {arrival[0], arrival[1] - 1, arrival[2]})), "the arrival cell must have a floor");
        int[] dais = at(made, spine.fossil());
        assertTrue(name(world, dais) == null, "the dais top must be empty, the fossil is written there");
        assertNotNull(name(world, new int[] {dais[0], dais[1] - 1, dais[2]}), "the dais must be under its cell");
    }

    /**
     * The galleries stand in an empty world. Seeing from the arrival cell through everything that is not a full cube
     * must never leave the build: every room is closed to the void and every unused doorway is walled up.
     */
    @Test
    void theGalleriesAreSealedFromTheVoid() {
        MuseumPlanGenerator.Generated made = shipped();
        Map<Long, String> world = world(made);
        int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        // The build's own extent, from its blocks (the end wall's alcove reaches behind its piece's origin).
        for (MuseumInteriorLayout.Module module : made.modules()) {
            for (MuseumPlanGenerator.PrefabCell cell : PREFABS.cells(module.prefab())) {
                if (!cell.block().isEmpty()) {
                    int[] t = MuseumPlanGenerator.turnCell(module.rotation(), cell.x(), cell.z());
                    grow(min, max, new int[] {module.x() + t[0], module.y() + cell.y(), module.z() + t[1], module.x() + t[0], module.y() + cell.y(), module.z() + t[1]});
                }
            }
        }
        int[] start = at(made, made.spine().arrival());
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        queue.add(start);
        seen.add(key(start[0], start[1], start[2]));
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int[] s : steps) {
                int[] n = {c[0] + s[0], c[1] + s[1], c[2] + s[2]};
                if (seen.contains(key(n[0], n[1], n[2])) || closes(world.get(key(n[0], n[1], n[2])))) {
                    continue;
                }
                for (int i = 0; i < 3; i++) {
                    assertTrue(n[i] >= min[i] && n[i] <= max[i], "the galleries leak to the void at " + n[0] + "," + n[1] + "," + n[2] + " (from " + c[0] + "," + c[1] + "," + c[2]
                        + ", in " + roomAt(made, c) + ")");
                }
                seen.add(key(n[0], n[1], n[2]));
                queue.add(n);
            }
        }
    }

    private static void grow(int[] min, int[] max, int[] box) {
        for (int i = 0; i < 3; i++) {
            min[i] = Math.min(min[i], box[i]);
            max[i] = Math.max(max[i], box[i + 3]);
        }
    }

    private static String roomAt(MuseumPlanGenerator.Generated made, int[] c) {
        MuseumPlanGenerator.Room room = made.plan().roomAt(c[0], c[1], c[2]);
        return room == null ? "the spine" : room.id();
    }

    /**
     * Walking from the arrival cell (so through the hub, every arm and every doorway) a visitor reaches a place to
     * stand within reach of every mount, every Keeper's Hatch and Release Gate, the Door, the Ledger and the Prep Desk;
     * and no mount is walled in: the cell in front of it, the way it faces, is not a full cube.
     */
    @Test
    void everyMountHatchAndGateCanBeWalkedUpToAndFacesOpenAir() {
        MuseumPlanGenerator.Generated made = shipped();
        Map<Long, String> world = world(made);
        Set<Long> walked = walked(made, world);
        Map<String, int[]> targets = new java.util.LinkedHashMap<>();
        targets.put("the Door", at(made, made.spine().exitDoor()));
        targets.put("the Ledger", at(made, made.spine().ledger()));
        targets.put("the Prep Desk", at(made, made.spine().crate()));
        Map<String, String> facing = new HashMap<>();
        for (MuseumMount mount : made.plan().mounts()) {
            targets.put("mount " + mount.key() + " (" + mount.kind() + ")", new int[] {mount.x(), mount.y(), mount.z()});
            facing.put("mount " + mount.key() + " (" + mount.kind() + ")", mount.facing());
            String block = world.get(key(mount.x(), mount.y(), mount.z()));
            assertTrue(block != null && block.startsWith("Aetherhaven_Museum_"), mount.key() + " stands on " + block);
        }
        for (MuseumHabitat habitat : made.plan().habitats()) {
            if (habitat.use() != null) {
                targets.put("the " + habitat.use().kind() + " of " + habitat.key(), new int[] {habitat.use().x(), habitat.use().y(), habitat.use().z()});
                facing.put("the " + habitat.use().kind() + " of " + habitat.key(), habitat.use().facing());
            }
        }
        for (MuseumPlanGenerator.Room room : made.plan().rooms()) {
            assertNotNull(room.doorwayInside(), room.id() + " has no travel cell");
            assertTrue(walked.contains(key(room.doorwayInside()[0], room.doorwayInside()[1], room.doorwayInside()[2])), "the doorway of " + room.id() + " cannot be walked through");
        }
        List<String> unreachable = new ArrayList<>();
        List<String> walledIn = new ArrayList<>();
        for (Map.Entry<String, int[]> target : targets.entrySet()) {
            int[] c = target.getValue();
            // Within reach: a standing cell at most three cells away sideways (a rope, a kerb, a pool rim or a stage
            // lip may lie between), feet from three below the fitting (a trophy high on a wall, a winch overhead) to
            // one above it (a square set in the floor of a dig trench).
            boolean near = false;
            for (int dx = -3; dx <= 3 && !near; dx++) {
                for (int dz = -3; dz <= 3 && !near; dz++) {
                    for (int dy = -4; dy <= 1 && !near; dy++) {
                        near = Math.abs(dx) + Math.abs(dz) <= 4 && walked.contains(key(c[0] + dx, c[1] + dy, c[2] + dz));
                    }
                }
            }
            if (!near) {
                unreachable.add(target.getKey() + " at " + c[0] + "," + c[1] + "," + c[2]);
            }
            String way = facing.get(target.getKey());
            if (way != null) {
                String own = world.get(key(c[0], c[1], c[2]));
                boolean inFloor = "Aetherhaven_Museum_Find_Square".equals(own) || "Aetherhaven_Museum_Floor_Roundel".equals(own);
                // A square or a roundel is set into the floor: its exhibit stands in the cell above, which must be open.
                int[] front = MuseumPlanGenerator.frontOf(way);
                String ahead = inFloor ? world.get(key(c[0], c[1] + 1, c[2])) : world.get(key(c[0] + front[0], c[1], c[2] + front[1]));
                if (inFloor ? ahead != null : fullCube(ahead)) {
                    walledIn.add(target.getKey() + " at " + c[0] + "," + c[1] + "," + c[2] + (inFloor ? " has " + ahead + " in the cell above it" : " faces " + way + " into " + ahead));
                }
            }
        }
        assertTrue(unreachable.isEmpty(), unreachable.size() + " fittings nobody can walk up to: " + unreachable);
        assertTrue(walledIn.isEmpty(), walledIn.size() + " fittings face a solid block: " + walledIn);
    }

    /** Every room of a wing carries two furled banners, its Wing Sign and its wing's emblem inside its own box. */
    @Test
    void everyWingRoomCarriesItsBannersItsSignAndItsEmblem() {
        MuseumPlanGenerator.Generated made = shipped();
        Map<Long, String> world = world(made);
        int rooms = 0;
        for (MuseumPlanGenerator.Room room : made.plan().rooms()) {
            if ("*".equals(room.wingId())) {
                continue; // the Receiving Room is back of house: no wing, no banner, no sign
            }
            rooms++;
            int banners = 0;
            int signs = 0;
            Set<String> emblems = new TreeSet<>();
            int[] box = room.box();
            for (int x = box[0]; x <= box[3]; x++) {
                for (int y = box[1]; y <= box[4]; y++) {
                    for (int z = box[2]; z <= box[5]; z++) {
                        String block = world.get(key(x, y, z));
                        if (block == null) {
                            continue;
                        }
                        banners += block.equals("Aetherhaven_Museum_Banner_Furled") ? 1 : 0;
                        signs += block.equals("Aetherhaven_Museum_Wing_Sign") ? 1 : 0;
                        if (block.startsWith("Aetherhaven_Museum_Wing_Emblem_")) {
                            emblems.add(block.substring("Aetherhaven_Museum_Wing_Emblem_".length()).toLowerCase(java.util.Locale.ROOT));
                        }
                    }
                }
            }
            assertEquals(2, banners, room.id() + ": two furled banners inside its box");
            assertTrue(signs >= 1, room.id() + ": a Wing Sign inside its box");
            assertEquals(Set.of(room.wingId()), emblems, room.id() + ": the emblem of its own wing and no other");
        }
        assertTrue(rooms > 0, "no wing has a room");
    }

    /** The owner's palette: nothing teal, cyan or turquoise is built into any room or spine piece. */
    @Test
    void nothingTealIsBuiltIntoTheGalleries() {
        MuseumPlanGenerator.Generated made = shipped();
        Set<String> teal = new TreeSet<>();
        for (String block : world(made).values()) {
            String lower = block.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("teal") || lower.contains("cyan") || lower.contains("turquoise") || lower.contains("aqua")) {
                teal.add(block);
            }
        }
        assertFalse(!teal.isEmpty(), "teal blocks in the galleries: " + teal);
    }

    /**
     * m2-glue2 review: a habitat stays in its room. Every box of every tank and pen of the shipped plan lies inside the
     * box of the room that holds it (turned with the room), no swim or walk box is open beside it outside its room, and
     * under every swim or walk box there is a block. Sides open into the habitat's OWN room are not failed (a pool edge
     * is the room's choice). Leash homes and the tops are open by design.
     */
    @Test
    void everyTankAndPenStaysInsideItsRoomAndStandsOnSomething() {
        MuseumPlanGenerator.Generated made = shipped();
        Map<Long, String> world = world(made);
        Map<String, MuseumPlanGenerator.Room> rooms = new HashMap<>();
        for (MuseumPlanGenerator.Room room : made.plan().rooms()) {
            rooms.put(room.id(), room);
        }
        List<String> wrong = new ArrayList<>();
        Set<String> openInside = new TreeSet<>();
        int checked = 0;
        for (MuseumHabitat habitat : made.plan().habitats()) {
            MuseumPlanGenerator.Room room = rooms.get(habitat.roomId());
            assertNotNull(room, "habitat " + habitat.key() + " names no placed room");
            int[] r = room.box();
            for (int[] b : habitat.boxes()) {
                if (b[0] < r[0] || b[1] < r[1] || b[2] < r[2] || b[3] > r[3] || b[4] > r[4] || b[5] > r[5]) {
                    wrong.add(habitat.key() + " box " + java.util.Arrays.toString(b) + " leaves its room box " + java.util.Arrays.toString(r));
                }
            }
            if (MuseumHabitat.LEASH.equals(habitat.mode())) {
                continue;
            }
            checked++;
            for (int[] b : habitat.boxes()) {
                for (int x = b[0] - 1; x <= b[3] + 1; x++) {
                    for (int z = b[2] - 1; z <= b[5] + 1; z++) {
                        for (int y = b[1] - 1; y <= b[4]; y++) {
                            boolean side = x < b[0] || x > b[3] || z < b[2] || z > b[5];
                            boolean under = y < b[1] && !side;
                            if ((!side && !under) || (side && y < b[1]) || habitat.contains(x, y, z)) {
                                continue;
                            }
                            String name = world.get(key(x, y, z));
                            String base = name == null ? null : name.startsWith("filler:") ? name.substring("filler:".length()) : name;
                            boolean outsideRoom = x < r[0] || x > r[3] || z < r[2] || z > r[5] || y < r[1];
                            if (under ? name == null : outsideRoom && !closes(base)) {
                                // Under the water there must be something; beside it, nothing open may lie outside the room.
                                wrong.add(habitat.key() + " (" + habitat.mode() + ") open at " + x + "," + y + "," + z + " to " + name);
                                break;
                            }
                            if (side && !closes(base) && (base == null || !base.startsWith("Aetherhaven_Museum_"))) {
                                // Inside the room an open side is the room's choice (a pool edge, a rail): listed, not failed.
                                openInside.add(habitat.key() + "@" + x + "," + y + "," + z + "=" + name);
                            }
                        }
                    }
                }
            }
        }
        // openInside (water or a pen side open into its own room, the room's choice) is collected for a debugger, not
        // asserted: on the shipped files it names ten edges in Rivers and Lakes (m2-glue2.md, Review).
        assertTrue(checked > 0, "no tank or pen in the shipped plan");
        assertTrue(wrong.isEmpty(), wrong.size() + " leaks: " + (wrong.size() > 30 ? wrong.subList(0, 30) : wrong));
    }
}
