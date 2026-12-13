package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The Museum 2 plan as generated from the files that ship: the straight hall and the hub with three arms, read back
 * against the prefabs cell by cell, walked from the arrival cell, and the things a plan must refuse.
 */
class MuseumPlanGeneratorTest {
    private static final ClassLoader LOADER = MuseumPlanGeneratorTest.class.getClassLoader();
    private static final Map<String, List<MuseumPlanGenerator.PrefabCell>> READ = new HashMap<>();

    /** The prefab JSON as shipped: blocks with their turn and filler, fluids as cells with no block. */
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

    private static List<MuseumWing> wings(List<String> lines) {
        return MuseumCatalog.readAll(LOADER, lines);
    }

    private static MuseumPlanGenerator.Generated shipped(String shape, int necks) {
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.Spine spine = MuseumPlanGenerator.readSpine(LOADER, lines).withShape(shape);
        if (necks >= 0) {
            spine = spine.withNecks(necks);
        }
        return MuseumPlanGenerator.generate(spine, MuseumPlanGenerator.readRooms(LOADER, lines), wings(new ArrayList<>()), List.of(), PREFABS, 30, true, lines);
    }

    /** Every block of every module where the plan pastes it. */
    private static Set<Long> world(MuseumPlanGenerator.Generated made) {
        Set<Long> solid = new HashSet<>();
        for (MuseumInteriorLayout.Module module : made.modules()) {
            List<MuseumPlanGenerator.PrefabCell> cells = PREFABS.cells(module.prefab());
            assertNotNull(cells, module.prefab());
            for (MuseumPlanGenerator.PrefabCell cell : cells) {
                if (!cell.block().isEmpty()) {
                    int[] t = MuseumPlanGenerator.turnCell(module.rotation(), cell.x(), cell.z());
                    solid.add(key(module.x() + t[0], module.y() + cell.y(), module.z() + t[1]));
                }
            }
        }
        return solid;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 4096) << 20) | (z + 4096);
    }

    private static void assertWalkable(MuseumPlanGenerator.Generated made) {
        Set<Long> solid = world(made);
        int[] o = made.spine().origin();
        int[] a = made.spine().arrival();
        List<int[]> targets = new ArrayList<>();
        for (MuseumPlanGenerator.Room room : made.plan().rooms()) {
            assertNotNull(room.doorwayInside(), room.id() + " has no travel cell");
            targets.add(room.doorwayInside());
        }
        List<int[]> missed = MuseumPlanGenerator.unreachable(c -> solid.contains(key(c[0], c[1], c[2])),
            new int[] {o[0] + a[0], o[1] + a[1], o[2] + a[2]}, targets, 400000);
        assertTrue(missed.isEmpty(), missed.size() + " travel cells cannot be walked to from the arrival cell, first "
            + (missed.isEmpty() ? "" : missed.get(0)[0] + "," + missed.get(0)[1] + "," + missed.get(0)[2]));
        // Every mount stands where the plan says: its own block, turned with its room.
        for (MuseumMount mount : made.plan().mounts()) {
            assertTrue(solid.contains(key(mount.x(), mount.y(), mount.z())), mount.key() + " has no block at its anchor");
        }
    }

    private static void assertNoOverlap(MuseumPlanGenerator.Plan plan) {
        List<MuseumPlanGenerator.Room> rooms = plan.rooms();
        for (int a = 0; a < rooms.size(); a++) {
            for (int b = a + 1; b < rooms.size(); b++) {
                assertFalse(MuseumPlanGenerator.overlap(rooms.get(a).box(), rooms.get(b).box()), rooms.get(a).id() + " overlaps " + rooms.get(b).id());
            }
        }
    }

    /** The room files that ship, read the way the server reads them. Nothing here pins how many there are. */
    private static List<MuseumPlanGenerator.RoomFile> roomFiles() {
        List<MuseumPlanGenerator.RoomFile> files = MuseumPlanGenerator.readRooms(LOADER, new ArrayList<>());
        assertFalse(files.isEmpty(), "no room file ships");
        return files;
    }

    /**
     * p3-rooms: the room files a plan must hold. The Receiving Room (the repeatable overflow room) is built only while
     * an exhibit has no place of its own; with the Atelier switched off nothing is homeless, so it is not built.
     */
    private static List<MuseumPlanGenerator.RoomFile> wantedRoomFiles(MuseumPlanGenerator.Plan plan) {
        List<MuseumPlanGenerator.RoomFile> wanted = new ArrayList<>();
        for (MuseumPlanGenerator.RoomFile file : roomFiles()) {
            if (!file.repeatable() || placed(plan, file)) {
                wanted.add(file);
            }
        }
        return wanted;
    }

    /** A room file is in the plan under its own id, or (the overflow room) as numbered copies. */
    private static boolean placed(MuseumPlanGenerator.Plan plan, MuseumPlanGenerator.RoomFile file) {
        for (MuseumPlanGenerator.Room room : plan.rooms()) {
            if (room.id().equals(file.id()) || room.id().startsWith(file.id() + "#")) {
                return true;
            }
        }
        return false;
    }

    private static int catalogueSize() {
        int catalogue = 0;
        for (MuseumWing wing : wings(new ArrayList<>())) {
            catalogue += wing.exhibits().size();
        }
        return catalogue;
    }

    private static int seated(MuseumPlanGenerator.Plan plan) {
        int seated = 0;
        for (MuseumSeat seat : plan.seats()) {
            seated += seat.spare() ? 0 : 1;
        }
        return seated;
    }

    /** A room is built as a WEST room; on the east side of its hall it stands half a turn round (plus its arm's turn). */
    private static void assertRoomsTurnedForTheirSide(MuseumPlanGenerator.Generated made) {
        Map<String, Integer> armTurn = new HashMap<>();
        for (MuseumPlanGenerator.Arm arm : made.spine().arms()) {
            armTurn.put(arm.id(), arm.turn());
        }
        for (MuseumPlanGenerator.Room room : made.plan().rooms()) {
            int arm = made.spine().isHub() ? armTurn.getOrDefault(room.arm(), 0) : 0;
            assertEquals(Math.floorMod(arm + (room.west() ? 0 : 2), 4), room.rotation(), room.id() + " should stand as built on the west side and half a turn round on the east");
        }
    }

    @Test
    void theMuseumThatShipsPlacesEveryRoomFileAndSeatsEveryExhibit() {
        // The spine exactly as Interior/spine.json ships it.
        MuseumPlanGenerator.Generated made = shipped(MuseumPlanGenerator.readSpine(LOADER, new ArrayList<>()).shape(), -1);
        assertTrue(made.checked());
        MuseumPlanGenerator.Plan plan = made.plan();
        List<MuseumPlanGenerator.RoomFile> files = wantedRoomFiles(plan);
        for (MuseumPlanGenerator.RoomFile file : files) {
            assertTrue(placed(plan, file), "room file " + file.id() + " is not in the plan: " + plan.refusals());
        }
        assertEquals(roomFiles().size(), made.roomFiles(), "the generator read the same room files");
        for (String line : plan.refusals()) {
            assertFalse(line.contains("refused") || line.contains("left out, the museum holds at most") || line.contains("is not in the catalogue"), line);
        }
        // Every exhibit of the catalogue has a seat in the rooms that ship; none waits in storage.
        assertEquals(catalogueSize(), seated(plan) + plan.inStorage().size(), "what has no seat is in storage, never lost");
        assertTrue(plan.inStorage().isEmpty(), "exhibits with no place in the shipped rooms: " + plan.inStorage());
        assertTrue(made.legacySlots().isEmpty(), "no shipped room stands on the first museum's furniture: " + made.legacySlots().size() + " old slots");
        Set<String> keys = new HashSet<>();
        for (MuseumSeat seat : plan.seats()) {
            assertTrue(seat.spare() || keys.add(seat.key()), seat.key() + " has two seats");
        }
        assertRoomsTurnedForTheirSide(made);
        assertNoOverlap(plan);
        assertWalkable(made);
        assertEquals(16, plan.signature().length());
        assertEquals(plan.signature(), shipped(made.spine().shape(), -1).plan().signature(), "the same files give the same signature");
    }

    @Test
    void theStraightHallTakesWhatFitsUnturnedOrHalfTurnedAndCanBeWalked() {
        MuseumPlanGenerator.Generated made = shipped("straight", -1);
        assertTrue(made.checked());
        MuseumPlanGenerator.Plan plan = made.plan();
        // One hall grows by a bay for every two rooms, so it takes every room file too.
        assertEquals(wantedRoomFiles(plan).size(), plan.rooms().size(), String.valueOf(plan.refusals()));
        for (MuseumPlanGenerator.Room room : plan.rooms()) {
            assertEquals(room.west() ? 0 : 2, room.rotation(), room.id() + " should stand as it was built, or half a turn round on the east side");
        }
        assertEquals(catalogueSize(), seated(plan) + plan.inStorage().size(), "what has no seat is in storage, never lost");
        assertNoOverlap(plan);
        assertWalkable(made);
        assertEquals(16, plan.signature().length());
        assertEquals(plan.signature(), shipped("straight", -1).plan().signature(), "the same files give the same signature");
    }

    @Test
    void theHubHasThreeArmsWithBaysAtAQuarterTurnAndCanBeWalked() {
        MuseumPlanGenerator.Generated made = shipped("hub", -1);
        MuseumPlanGenerator.Plan plan = made.plan();
        List<MuseumPlanGenerator.RoomFile> files = wantedRoomFiles(plan);
        assertEquals(files.size(), plan.rooms().size(), String.valueOf(plan.refusals()));
        // Each room stands in the arm its file (or its wing) names.
        Map<String, MuseumWing> wingById = new HashMap<>();
        for (MuseumWing wing : wings(new ArrayList<>())) {
            wingById.put(wing.id(), wing);
        }
        Map<String, Integer> wantedPerArm = new HashMap<>();
        for (MuseumPlanGenerator.RoomFile file : files) {
            MuseumWing wing = wingById.get(file.wing());
            wantedPerArm.merge(file.arm() != null ? file.arm() : wing != null ? wing.armOrDefault() : MuseumWing.DEFAULT_ARM, 1, Integer::sum);
        }
        Map<String, Integer> perArm = new HashMap<>();
        for (MuseumPlanGenerator.Room room : plan.rooms()) {
            perArm.merge(room.arm(), 1, Integer::sum);
        }
        assertEquals(wantedPerArm, perArm);
        assertEquals(Set.of("life", "arms", "town"), perArm.keySet());
        Set<Integer> bayTurns = new HashSet<>();
        for (MuseumInteriorLayout.Module module : made.modules()) {
            if (module.id().contains("bay_")) {
                bayTurns.add(module.rotation());
            }
            if (module.id().equals("hall_life_bay_1")) {
                // The north arm's first bay (anchor 7, -13) a quarter turn about the central hall's pivot (25): (z, 25 - x).
                assertEquals(List.of(-13, 18, 1), List.of(module.x(), module.z(), module.rotation()));
            }
            if (module.id().equals("hall_town_bay_1")) {
                assertEquals(List.of(38, 7, 3), List.of(module.x(), module.z(), module.rotation()));
            }
        }
        assertEquals(Set.of(0, 1, 3), bayTurns);
        assertRoomsTurnedForTheirSide(made);
        assertNoOverlap(plan);
        for (String line : plan.refusals()) {
            assertFalse(line.contains("overlap") && !line.contains("it goes to the next doorway"), line);
        }
        assertWalkable(made);
        assertNotEquals(shipped("straight", -1).plan().signature(), plan.signature());
    }

    @Test
    void cornerRoomsThatWouldCollideAreMovedToTheNextDoorwayWithALine() {
        MuseumPlanGenerator.Generated tight = shipped("hub", 0);
        List<String> moved = new ArrayList<>();
        for (String line : tight.plan().refusals()) {
            if (line.contains("it would overlap")) {
                moved.add(line);
            }
        }
        assertFalse(moved.isEmpty(), "without a neck bay the corner rooms of two arms share cells");
        assertTrue(moved.get(0).startsWith("Museum: room core_"), moved.get(0));
        assertNoOverlap(tight.plan());
        assertWalkable(tight);
    }

    private static final String RELICS = "Museum/Gallery_Wing_Relics.prefab.json";

    private static MuseumPlanGenerator.RoomFile room(String json, List<String> lines) {
        return MuseumPlanGenerator.parseRoom(new StringReader(json), "TestPack", "test.json", lines);
    }

    private static List<String> refusalsFor(String json) {
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.RoomFile room = room(json, lines);
        List<MuseumPlanGenerator.RoomFile> rooms = new ArrayList<>();
        if (room != null) {
            rooms.add(room);
        }
        return MuseumPlanGenerator.generate(MuseumPlanGenerator.Spine.STRAIGHT, rooms, wings(new ArrayList<>()), List.of(), PREFABS, 30, true, lines).plan().refusals();
    }

    @Test
    void aRoomThatLiesAboutItsPrefabIsRefusedWholeAndTheLineSaysWhy() {
        // The Relics room is 15 x 8 x 13, doorway in its east wall centred on 6, a plinth at 3,1,2 facing south.
        String honest = "{\"schema\":1,\"id\":\"t_room\",\"wing\":\"relics\",\"prefab\":\"" + RELICS + "\",\"size\":[15,8,13],"
            + "\"doorway\":{\"side\":\"east\",\"offset\":6},\"slots\":[{\"mount\":\"a\",\"itemId\":\"X\",\"cell\":[3,1,2],\"kind\":\"plinth\",\"facing\":\"south\"}]}";
        for (String line : refusalsFor(honest)) {
            assertFalse(line.contains("refused"), line);
        }
        String size = refusalsFor(honest.replace("[15,8,13]", "[14,8,13]")).toString();
        assertTrue(size.contains("Museum: room t_room refused: size says 14,8,13 but its prefab covers 0,0,0 to 14,7,12"), size);
        String door = refusalsFor(honest.replace("\"side\":\"east\"", "\"side\":\"west\"")).toString();
        assertTrue(door.contains("Museum: room t_room refused: doorway cell 0,1,5 holds "), door);
        String block = refusalsFor(honest.replace("[3,1,2]", "[3,0,2]")).toString();
        assertTrue(block.contains("Museum: room t_room refused: slot a at 3,0,2 holds ") && block.contains(", wanted Aetherhaven_Museum_Plinth"), block);
        String turn = refusalsFor(honest.replace("\"facing\":\"south\"", "\"facing\":\"east\"")).toString();
        assertTrue(turn.contains("Museum: room t_room refused: slot a at 3,1,2 holds Aetherhaven_Museum_Plinth turned south, wanted Aetherhaven_Museum_Plinth facing east"), turn);
        String kind = refusalsFor(honest.replace("\"plinth\"", "\"no_such_stand\"")).toString();
        assertTrue(kind.contains("names kind no_such_stand, which no pack here has"), kind);
        String prefab = refusalsFor(honest.replace(RELICS, "Museum/No_Such_Room.prefab.json")).toString();
        assertTrue(prefab.contains("Museum: room t_room refused: its prefab Museum/No_Such_Room.prefab.json is in no pack here"), prefab);
        String wing = refusalsFor(honest.replace("\"wing\":\"relics\"", "\"wing\":\"no_such_wing\"")).toString();
        assertTrue(wing.contains("Museum: room t_room is left out, its wing no_such_wing is not in the catalogue here"), wing);
        // Review: a room bigger than contract 4.2 allows is refused before its prefab is read (rooms are checked for
        // overlap with rooms only, never with hall bays).
        String deep = refusalsFor(honest.replace("[15,8,13]", "[30,8,13]")).toString();
        assertTrue(deep.contains("Museum: room t_room refused: size 30,8,13 is 13 along the hall, 30 away from it and 8 tall"), deep);
        String tall = refusalsFor(honest.replace("[15,8,13]", "[15,12,13]")).toString();
        assertTrue(tall.contains("refused: size 15,12,13 is 13 along the hall, 15 away from it and 12 tall"), tall);
        String sideways = refusalsFor(honest.replace("\"side\":\"east\"", "\"side\":\"north\"")).toString();
        assertTrue(sideways.contains("refused: size 15,8,13 is 15 along the hall, 13 away from it"), sideways);
        String offWall = refusalsFor(honest.replace("\"offset\":6", "\"offset\":40")).toString();
        assertTrue(offWall.contains("refused: doorway offset 40 is not inside its east wall (2 to 10 for a wall 13 long)"), offWall);
    }

    @Test
    void aNewerSchemaASecondRoomIdAndRoomsPastTheCapAreLeftOutWithOneLineEach() {
        List<String> lines = new ArrayList<>();
        assertNull(room("{\"schema\":2,\"id\":\"t\",\"wing\":\"relics\",\"prefab\":\"" + RELICS + "\"}", lines));
        assertEquals(List.of("Museum: test.json is schema 2, this Aetherhaven reads up to 1; left out"), lines);
        assertNotNull(room("{\"id\":\"t\",\"wing\":\"relics\",\"prefab\":\"" + RELICS + "\"}", new ArrayList<>()), "a file with no schema is schema 1");

        List<String> capped = new ArrayList<>();
        MuseumPlanGenerator.Generated small = MuseumPlanGenerator.generate(MuseumPlanGenerator.Spine.STRAIGHT, MuseumPlanGenerator.readRooms(LOADER, capped),
            wings(new ArrayList<>()), List.of(), PREFABS, 4, true, capped);
        assertEquals(4, small.plan().rooms().size());
        int left = 0;
        for (String line : small.plan().refusals()) {
            left += line.contains("the museum holds at most 4 rooms (museum.maxRooms)") ? 1 : 0;
        }
        // Every wing's room past the fourth is left out with its own line (the overflow room is not a wing's room).
        long wingRooms = roomFiles().stream().filter(file -> !"*".equals(file.wing())).count();
        assertEquals(wingRooms - 4, left, String.valueOf(small.plan().refusals()));
        assertTrue(small.plan().inStorage().size() > 100, "their exhibits are in storage");
    }

    @Test
    void aSeatIsGivenOnceSparesGoToTheWingAndTurnsFoldIntoTheSeat() {
        List<String> lines = new ArrayList<>();
        List<MuseumWing> wings = wings(new ArrayList<>());
        String first = wings.stream().filter(w -> w.id().equals("relics")).findFirst().orElseThrow().exhibits().get(0).itemId();
        String second = wings.stream().filter(w -> w.id().equals("relics")).findFirst().orElseThrow().exhibits().get(1).itemId();
        // West-built Relics room used twice: bound seat, a second claim on the same exhibit, a spare.
        String json = "{\"id\":\"t_a\",\"wing\":\"relics\",\"order\":1,\"prefab\":\"" + RELICS + "\",\"size\":[15,8,13],\"doorway\":{\"side\":\"east\",\"offset\":6},"
            + "\"slots\":[{\"mount\":\"a\",\"itemId\":\"" + first + "\",\"cell\":[3,1,2],\"kind\":\"plinth\",\"facing\":\"south\",\"turn\":30,\"lift\":0.25,\"scale\":0.5},"
            + "{\"mount\":\"b\",\"cell\":[6,1,2],\"kind\":\"plinth\",\"facing\":\"south\",\"seats\":1}]}";
        String twin = json.replace("t_a", "t_b").replace("\"order\":1", "\"order\":2");
        List<MuseumPlanGenerator.RoomFile> rooms = List.of(room(json, lines), room(twin, lines));
        MuseumPlanGenerator.Generated made = MuseumPlanGenerator.generate(MuseumPlanGenerator.Spine.STRAIGHT, rooms, wings, List.of(), PREFABS, 30, true, lines);
        MuseumPlanGenerator.Plan plan = made.plan();
        MuseumSeat seat = plan.seatFor("relics", first);
        assertNotNull(seat);
        assertEquals("t_a", seat.roomId());
        assertTrue(plan.refusals().toString().contains("Museum: room t_b slot a names relics:" + first + ", which already has a place"), String.valueOf(plan.refusals()));
        // t_a is the west room of bay 1 (anchor -10, -13): cell 3,1,2 is world -7,129,-11; south keeps looking south.
        MuseumMount mount = plan.mount("t_a", "a");
        assertEquals(List.of(-7, 129, -11), List.of(mount.x(), mount.y(), mount.z()));
        assertEquals("south", mount.facing());
        assertEquals(210f, seat.yawDegrees(), "south is 180, plus the slot's own 30");
        assertEquals(0.5, seat.scale());
        assertEquals(mount.y() + MuseumFixtureKinds.of("plinth").seats().get(0).point()[1] + 0.25, seat.y(), 1e-9);
        // t_b is the east room of bay 1: the same prefab half a turn round, so its plinth looks north.
        MuseumMount turned = plan.mount("t_b", "a");
        assertEquals("north", turned.facing());
        assertEquals(2, plan.room("t_b").rotation());
        assertEquals(List.of(27 - 3, 129, -1 - 2), List.of(turned.x(), turned.y(), turned.z()));
        // The spare of t_a goes to the second relic; a Use on that cell finds its seat.
        MuseumSeat spare = plan.seatFor("relics", second);
        assertNotNull(spare);
        assertEquals("b", spare.mountId());
        assertEquals(1, plan.seatsAt(-4, 129, -11).size());
        assertNotNull(plan.travelCell("t_a"));
        assertEquals(plan.room("t_a"), plan.roomAt(-7, 129, -11));
    }

    @Test
    void theCatalogueReadsExhibitsFilesSkipsPendingLinesAndLogsEveryClaimMadeTwice() {
        List<String> lines = new ArrayList<>();
        MuseumCatalog.FileRef wingA = new MuseumCatalog.FileRef("a.json", null, () -> new StringReader(
            "{\"schema\":1,\"id\":\"a\",\"order\":1,\"nameLangKey\":\"n\",\"exhibits\":[{\"itemId\":\"One\"},{\"itemId\":\"Two\",\"alsoAccepts\":[\"Two_Old\"]},"
                + "{\"itemId\":\"Later\",\"pending\":true}],\"rewards\":[{\"atCount\":1,\"goldCoins\":5},{\"atCount\":2,\"goldCoins\":10},{\"atFraction\":0.5,\"goldCoins\":5}]}"));
        MuseumCatalog.FileRef shell = new MuseumCatalog.FileRef("shell.json", null, () -> new StringReader("{\"id\":\"shell\",\"order\":2,\"exhibits\":[]}"));
        MuseumCatalog.FileRef wingB = new MuseumCatalog.FileRef("b.json", "Pack", () -> new StringReader(
            "{\"id\":\"b\",\"order\":3,\"exhibits\":[{\"itemId\":\"Two_Old\"},{\"itemId\":\"Three\"}]}"));
        MuseumCatalog.FileRef again = new MuseumCatalog.FileRef("a2.json", "Pack", () -> new StringReader("{\"id\":\"a\",\"exhibits\":[{\"itemId\":\"Nine\"}]}"));
        MuseumCatalog.FileRef newer = new MuseumCatalog.FileRef("new.json", "Pack", () -> new StringReader("{\"schema\":2,\"id\":\"c\",\"exhibits\":[{\"itemId\":\"Ten\"}]}"));
        MuseumCatalog.FileRef more = new MuseumCatalog.FileRef("more.json", null, () -> new StringReader(
            "{\"schema\":1,\"wingId\":\"a\",\"exhibits\":[{\"itemId\":\"Four\"},{\"itemId\":\"Three\"},{\"itemId\":\"Soon\",\"pending\":true}]}"));
        MuseumCatalog.FileRef byWing = new MuseumCatalog.FileRef("bywing.json", "Pack", () -> new StringReader("{\"wing\":\"b\",\"exhibits\":[{\"itemId\":\"Five\"}]}"));
        MuseumCatalog.FileRef pendingOnly = new MuseumCatalog.FileRef("pending.json", null, () -> new StringReader(
            "{\"wingId\":\"shell\",\"exhibits\":[{\"itemId\":\"Six\",\"pending\":true}]}"));
        MuseumCatalog.FileRef orphan = new MuseumCatalog.FileRef("orphan.json", "Pack", () -> new StringReader("{\"wingId\":\"nowhere\",\"exhibits\":[{\"itemId\":\"Seven\"}]}"));
        List<MuseumWing> wings = MuseumCatalog.assemble(List.of(wingA, shell, wingB, again, newer), List.of(more, byWing, pendingOnly, orphan), lines);
        String all = String.join("\n", lines);
        assertEquals(2, wings.size(), all);
        MuseumWing a = wings.get(0);
        // m2-fix-packs (hunt2_saves 5) CHANGED what this test pinned: the core's Exhibits files now claim before any
        // pack's wing file, so the core's more.json keeps "Three" for wing a and the pack's wing b loses it (before,
        // the pack wing took it from the core).
        assertEquals(List.of("One", "Two", "Four", "Three"), a.exhibits().stream().map(MuseumWing.Exhibit::itemId).toList());
        assertEquals(List.of("Five"), wings.get(1).exhibits().stream().map(MuseumWing.Exhibit::itemId).toList());
        assertTrue(all.contains("Museum: 1 pending exhibits of wing a in a.json are not loaded"), all);
        assertTrue(all.contains("Museum: exhibit b:Two_Old of b.json of pack Pack is left out, wing a already shows or takes that item"), all);
        assertTrue(all.contains("Museum: wing a of a2.json of pack Pack is left out, a wing with that id was already read"), all);
        assertTrue(all.contains("Museum: new.json of pack Pack is schema 2, this Aetherhaven reads up to 1; left out"), all);
        assertTrue(all.contains("Museum: exhibit b:Three of b.json of pack Pack is left out, wing a already shows or takes that item"), all);
        assertFalse(all.contains("of more.json is left out"), all);
        assertTrue(all.contains("Museum: Exhibits file orphan.json of pack Pack is left out, its wing nowhere is not here"), all);
        assertTrue(all.contains("Museum: wing shell has no exhibit that can be shown yet and is left out (its room is not built)"), all);
        // The finish step was written for two exhibits; the wing resolved to four, so finishing pays at four and
        // the step keeps its number. The fraction step is kept and stored as minus its per-mille.
        assertEquals(List.of(1, 2, -500), a.rewards().stream().map(MuseumWing.Reward::paidStep).toList());
        MuseumWing.Reward finish = a.rewards().get(1);
        assertEquals(4, finish.dueCount());
        assertFalse(finish.due(3, 4));
        assertTrue(finish.due(4, 4));
        assertTrue(a.rewards().get(0).due(1, 4), "an earlier step keeps its count");
        assertTrue(a.rewards().get(2).due(2, 4) && !a.rewards().get(2).due(1, 4));
        // An item that does not exist here: the wing shrinks and the finish follows it.
        MuseumCatalog resolved = new MuseumCatalog(wings, id -> !id.equals("Four"));
        assertEquals(3, resolved.wing("a").rewards().get(1).dueCount());
        assertEquals(2, resolved.wing("a").rewards().get(1).paidStep());
    }

    /** The Relics room's shell with other blocks at two of its plinth cells: a stub room for kinds no real room has yet. */
    private static MuseumPlanGenerator.Prefabs stubRooms(Map<String, Map<String, String>> swaps) {
        return prefab -> {
            Map<String, String> swap = swaps.get(prefab);
            if (swap == null) {
                return PREFABS.cells(prefab);
            }
            List<MuseumPlanGenerator.PrefabCell> cells = new ArrayList<>();
            for (MuseumPlanGenerator.PrefabCell cell : PREFABS.cells(RELICS)) {
                String block = swap.get(cell.x() + "," + cell.y() + "," + cell.z());
                cells.add(block == null ? cell : new MuseumPlanGenerator.PrefabCell(cell.x(), cell.y(), cell.z(), block, cell.turn(), cell.filler(), false));
            }
            return cells;
        };
    }

    @Test
    void aFigureMountHasFourSeatsAndAHabitatTurnsWithItsRoom() {
        List<String> lines = new ArrayList<>();
        List<MuseumWing> wings = wings(new ArrayList<>());
        MuseumWing angler = wings.stream().filter(w -> w.id().equals("angler")).findFirst().orElseThrow();
        List<String> river = angler.exhibits().stream().filter(e -> "river".equals(e.habitat())).map(MuseumWing.Exhibit::itemId).toList();
        assertTrue(river.size() >= 3 && river.get(0).equals("Fish_Pike_Item"), String.valueOf(river));
        String figure = "{\"schema\":1,\"id\":\"t_fig\",\"wing\":\"armoury\",\"order\":1,\"prefab\":\"Test/Figure_Room\",\"size\":[15,8,13],"
            + "\"doorway\":{\"side\":\"east\",\"offset\":6},\"slots\":["
            + "{\"mount\":\"iron_figure\",\"seat\":0,\"itemId\":\"Armor_Iron_Head\",\"cell\":[3,1,2],\"kind\":\"figure_dais\",\"facing\":\"south\","
            + "\"use\":[[6,1,2]],\"pose\":\"Rest\",\"poseComplete\":\"Proud\"},"
            + "{\"mount\":\"iron_figure\",\"seat\":1,\"itemId\":\"Armor_Iron_Chest\"},{\"mount\":\"iron_figure\",\"seat\":2,\"itemId\":\"Armor_Iron_Hands\"},"
            + "{\"mount\":\"iron_figure\",\"seat\":3,\"itemId\":\"Armor_Iron_Legs\"}],\"patrons\":[[7,1,6]]}";
        String tank = "{\"schema\":1,\"id\":\"t_tank\",\"wing\":\"angler\",\"order\":2,\"prefab\":\"Test/Tank_Room\",\"size\":[15,8,13],"
            + "\"doorway\":{\"side\":\"east\",\"offset\":6},\"habitats\":[{\"id\":\"river_pool\",\"tag\":\"river\",\"mode\":\"swim\",\"capacity\":2,"
            + "\"boxes\":[[[8,1,8],[10,2,10]]],\"fillAt\":1,\"use\":{\"cell\":[3,1,2],\"kind\":\"keepers_hatch\",\"facing\":\"south\"},"
            + "\"board\":{\"cell\":[6,1,2],\"facing\":\"south\"},\"homes\":{\"Fish_Pike_Item\":[9.5,1.5,9.0]}}]}";
        MuseumPlanGenerator.Prefabs prefabs = stubRooms(Map.of(
            "Test/Figure_Room", Map.of("3,1,2", MuseumFixtureKinds.FIGURE_DAIS, "6,1,2", MuseumFixtureKinds.SET_PLAQUE),
            "Test/Tank_Room", Map.of("3,1,2", MuseumFixtureKinds.KEEPERS_HATCH, "6,1,2", MuseumFixtureKinds.RESIDENT_BOARD)));
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.generate(MuseumPlanGenerator.Spine.STRAIGHT, List.of(room(figure, lines), room(tank, lines)),
            wings, List.of(), prefabs, 30, true, lines).plan();
        for (String line : plan.refusals()) {
            assertFalse(line.contains("refused"), line);
        }
        // The figure: one mount, four seats in order, one Use target more (the set's plaque), its two poses.
        MuseumMount mount = plan.mount("t_fig", "iron_figure");
        assertNotNull(mount);
        assertEquals(List.of("Armor_Iron_Head", "Armor_Iron_Chest", "Armor_Iron_Hands", "Armor_Iron_Legs"), mount.seats().stream().map(MuseumSeat::itemId).toList());
        assertEquals(List.of(0, 1, 2, 3), mount.seats().stream().map(MuseumSeat::seat).toList());
        assertTrue(mount.seats().stream().allMatch(seat -> MuseumShows.FIGURE.equals(seat.show()) && "armoury".equals(seat.wingId())));
        assertEquals(0, mount.spareSeats());
        assertEquals("Rest", mount.pose());
        assertEquals("Proud", mount.poseComplete());
        assertEquals(mount, plan.mountAt(-7, 129, -11), "the dais itself");
        assertEquals(mount, plan.mountAt(-4, 129, -11), "its extra Use cell, the set's plaque");
        assertEquals(4, plan.seatsAt(-4, 129, -11).size());
        assertEquals(1, mount.seatFor("Armor_Iron_Chest").seat());
        assertEquals(wings.stream().filter(w -> w.id().equals("armoury")).findFirst().orElseThrow().exhibit("Armor_Iron_Legs").set(), mount.seats().get(3).setId());
        assertEquals(List.of(-3, 129, -7), List.of(plan.room("t_fig").patrons().get(0)[0], plan.room("t_fig").patrons().get(0)[1], plan.room("t_fig").patrons().get(0)[2]));
        // The tank room is the east room of bay 1, half a turn round its anchor 27, -1: cell (x, z) is (27 - x, -1 - z).
        assertEquals(2, plan.room("t_tank").rotation());
        MuseumHabitat habitat = plan.habitat("t_tank", "river_pool");
        assertNotNull(habitat);
        assertEquals(1, habitat.boxes().size());
        assertEquals(List.of(17, 129, -11, 19, 130, -9), java.util.Arrays.stream(habitat.boxes().get(0)).boxed().toList());
        assertEquals(new MuseumHabitat.Use(24, 129, -3, "keepers_hatch", "north"), habitat.use());
        assertEquals(new MuseumHabitat.Board(21, 129, -3, "north"), habitat.board());
        assertEquals(habitat, plan.habitatAt(24, 130, -3));
        assertEquals(river.subList(0, 2), habitat.residents().stream().map(MuseumSeat::itemId).toList(), "the first two river fish, up to the capacity");
        assertTrue(habitat.residents().stream().allMatch(seat -> MuseumShows.HABITAT.equals(seat.show()) && "river_pool".equals(seat.habitatId()) && seat.mountId() == null));
        MuseumSeat pike = plan.seatFor("angler", "Fish_Pike_Item");
        assertEquals(List.of(18.5, 129.5, -9.0), List.of(pike.x(), pike.y(), pike.z()), "its written home, turned with the room");
        assertTrue(habitat.contains((int) Math.floor(pike.x()), (int) Math.floor(pike.y()), (int) Math.floor(pike.z())));
        MuseumSeat second = habitat.residents().get(1);
        assertEquals(List.of(18.5, 130.0, -9.5), List.of(second.x(), second.y(), second.z()), "no written home: the middle of the first box");
        assertEquals(2, plan.seatsAt(24, 129, -3).size());
        assertTrue(plan.inStorage().contains("angler:" + river.get(2)), "a third river fish has no place while the pool holds two");
    }

    @Test
    void theShippedCatalogueHasTheTrophiesOfTheExhibitsFileAndNoShellWing() {
        List<String> lines = new ArrayList<>();
        List<MuseumWing> wings = wings(lines);
        String all = String.join("\n", lines);
        MuseumWing trophies = wings.stream().filter(w -> w.id().equals("trophies")).findFirst().orElseThrow();
        assertEquals(10, trophies.exhibits().size(), all);
        MuseumWing.Reward finish = trophies.rewards().get(trophies.rewards().size() - 1);
        assertEquals(8, finish.paidStep(), "the step a town may already have been paid keeps its number");
        assertEquals(10, finish.dueCount(), "finishing the wing is ten trophies now");
        assertTrue(wings.stream().noneMatch(w -> w.id().equals("gallery")), "a wing whose pieces are all pending is not in the catalogue");
        assertTrue(all.contains("Museum: wing gallery has no exhibit that can be shown yet and is left out"), all);
        int total = 0;
        for (MuseumWing wing : wings) {
            total += wing.exhibits().size();
        }
        // p3-rooms: the Atelier (wardrobe) is switched off by "disabled": true in its wing file; the Stillroom (alchemy)
        // brings 30 and the Reading Room six more notes
        assertTrue(wings.stream().noneMatch(w -> w.id().equals("wardrobe")), "the switched-off Atelier is not in the catalogue");
        assertTrue(all.contains("Museum: wing wardrobe of wardrobe.json is switched off"), all);
        assertEquals(31, wings.stream().filter(w -> w.id().equals("alchemy")).findFirst().orElseThrow().exhibits().size(), all);
        assertEquals(12, wings.stream().filter(w -> w.id().equals("library")).findFirst().orElseThrow().exhibits().size(), all);
        // Chapter 1: the Breach Hall brings 20; the Geode, the Shard of Gaia and the Verdant Catalyst three more
        assertEquals(20, wings.stream().filter(w -> w.id().equals("breach")).findFirst().orElseThrow().exhibits().size(), all);
        assertEquals(338, total, all);
        assertEquals(15, wings.size());
    }

    // ------------------------------------------------------------------ m2-fix-packs: what a stranger's pack may do

    /** Review (hunt2_saves 5 with two packs): the same pack wins a shared item whatever order the packs are listed in. */
    @Test
    void twoPacksClaimingOneItemGiveItToTheFirstPackByNameInEitherListingOrder() {
        java.util.function.Function<Boolean, List<String>> run = zedFirst -> {
            List<String> lines = new ArrayList<>();
            MuseumCatalog.FileRef core = new MuseumCatalog.FileRef("core.json", null, () -> new StringReader(
                "{\"schema\":1,\"id\":\"core\",\"order\":1,\"exhibits\":[{\"itemId\":\"Mine\"}]}"));
            MuseumCatalog.FileRef zed = new MuseumCatalog.FileRef("a_zed.json", "Zed:Pack", () -> new StringReader(
                "{\"schema\":1,\"id\":\"zed\",\"order\":5,\"exhibits\":[{\"itemId\":\"Shared\"},{\"itemId\":\"Mine\"}]}"));
            MuseumCatalog.FileRef alpha = new MuseumCatalog.FileRef("z_alpha.json", "Alpha:Pack", () -> new StringReader(
                "{\"schema\":1,\"id\":\"alpha\",\"order\":6,\"exhibits\":[{\"itemId\":\"Shared\"},{\"itemId\":\"Own\"}]}"));
            MuseumCatalog.FileRef zedMore = new MuseumCatalog.FileRef("aa.json", "Zed:Pack", () -> new StringReader(
                "{\"schema\":1,\"wingId\":\"zed\",\"exhibits\":[{\"itemId\":\"Own\"}]}"));
            List<MuseumWing> wings = MuseumCatalog.assemble(zedFirst ? List.of(core, zed, alpha) : List.of(core, alpha, zed), List.of(zedMore), lines);
            List<String> out = new ArrayList<>();
            for (MuseumWing wing : wings) {
                out.add(wing.id() + "=" + wing.exhibits().stream().map(MuseumWing.Exhibit::itemId).toList());
            }
            out.add(String.join("\n", lines));
            return out;
        };
        List<String> one = run.apply(true);
        List<String> two = run.apply(false);
        assertEquals(one, two, "the listing order of the packs changes nothing");
        String all = one.get(one.size() - 1);
        assertTrue(one.contains("core=[Mine]"), one.toString());
        assertTrue(one.contains("alpha=[Shared, Own]"), one.toString());
        assertTrue(one.contains("zed=[]") || one.stream().noneMatch(s -> s.startsWith("zed=")), one.toString());
        assertTrue(all.contains("exhibit zed:Shared of a_zed.json of pack Zed:Pack is left out, wing alpha already shows or takes that item"), all);
        assertTrue(all.contains("exhibit zed:Mine of a_zed.json of pack Zed:Pack is left out, wing core already shows or takes that item"), all);
        assertTrue(all.contains("exhibit zed:Own of aa.json of pack Zed:Pack is left out, wing alpha already shows or takes that item"), all);
    }

    /** The shipped hub plan, whole: the stricter loader refuses none of the core's rooms and drops none of its writes. */
    @Test
    void theShippedMuseumGivesNoRefusalLineUnderTheStricterRules() {
        MuseumPlanGenerator.Generated made = shipped("hub", -1);
        MuseumPlanGenerator.Plan plan = made.plan();
        for (String line : plan.refusals()) {
            assertFalse(line.contains("refused") || line.contains("dropped") || line.contains("left out"), line);
        }
        // p3-rooms: the Stillroom joins and the Receiving Room is not built (nothing is homeless with the Atelier off):
        // 192 mounts - 19 crates + 9 beds + 5 racks + 2 Reading Room shelves
        // Chapter 1: the Breach Hall (12 mounts) joins, and the Seam gains two bell jars
        assertEquals(17, plan.rooms().size(), String.valueOf(plan.refusals()));
        assertTrue(plan.rooms().stream().noneMatch(room -> room.id().startsWith("core_receiving_room")), String.valueOf(plan.rooms()));
        assertNotNull(plan.room("core_stillroom"));
        assertNotNull(plan.room("core_breach_hall"));
        assertEquals(203, plan.mounts().size());
        long seated = plan.seats().stream().filter(seat -> seat.itemId() != null).count();
        assertEquals(338, seated);
        assertEquals(List.of(), plan.inStorage());
    }

    private static final String HONEST = "{\"schema\":1,\"id\":\"t_room\",\"wing\":\"relics\",\"prefab\":\"" + RELICS + "\",\"size\":[15,8,13],"
        + "\"doorway\":{\"side\":\"east\",\"offset\":6},\"slots\":[{\"mount\":\"a\",\"itemId\":\"X\",\"cell\":[3,1,2],\"kind\":\"plinth\",\"facing\":\"south\"}]}";

    @Test
    void aSeatNumberUsedTwiceOrAGapRefusesTheRoomWithTheCheckersLine() {
        List<String> lines = new ArrayList<>();
        String twice = HONEST.replace("\"facing\":\"south\"}]", "\"facing\":\"south\",\"seat\":0},{\"mount\":\"a\",\"itemId\":\"Y\",\"seat\":0}]");
        assertNull(room(twice, lines));
        assertEquals(List.of("Museum: room t_room refused: mount a uses seat 0 twice"), lines);
        lines.clear();
        String gap = HONEST.replace("\"facing\":\"south\"}]", "\"facing\":\"south\",\"seat\":0},{\"mount\":\"a\",\"itemId\":\"Y\",\"seat\":2}]");
        assertNull(room(gap, lines));
        assertEquals(List.of("Museum: room t_room refused: mount a has seats [0, 2]; seat numbers go 0, 1, 2 with no gap"), lines);
        assertNotNull(room(HONEST, new ArrayList<>()), "seat 0 alone is sound");
    }

    @Test
    void theLoaderRefusesWhatThePackCheckerRefusesInItsWords() {
        String seats = refusalsFor(HONEST.replace("\"facing\":\"south\"}]", "\"facing\":\"south\",\"seats\":2}]")).toString();
        assertTrue(seats.contains("Museum: room t_room refused: mount a has 3 seats, kind plinth holds 1"), seats);
        String use = refusalsFor(HONEST.replace("\"facing\":\"south\"}]", "\"facing\":\"south\",\"use\":[[5,3,5]]}]")).toString();
        assertTrue(use.contains("Museum: room t_room refused: mount a: use cell [5, 3, 5] holds no block"), use);
        String habitat = refusalsFor(HONEST.replace("]}", "],\"habitats\":[{\"id\":\"pool\",\"tag\":\"pond\",\"mode\":\"swim\",\"capacity\":1,"
            + "\"boxes\":[[[0,1,3],[2,2,4]]]}]}")).toString();
        assertTrue(habitat.contains("Museum: room t_room refused: habitat pool box [0, 1, 3] to [2, 2, 4] is not inside the room's walls"), habitat);
        String shared = refusalsFor(HONEST.replace("\"facing\":\"south\"}]", "\"facing\":\"south\"},{\"mount\":\"b\",\"cell\":[3,1,2],\"kind\":\"plinth\",\"facing\":\"south\",\"seats\":1}]")).toString();
        assertTrue(shared.contains("Museum: room t_room refused: mount b and mount a share the cell 3,1,2"), shared);
        for (String line : refusalsFor(HONEST)) {
            assertFalse(line.contains("refused"), line);
        }
    }

    @Test
    void aPacksSetPieceStandsOnlyInItsOwnRoomsOrTheSpineAndWritesOnlyInsideTheBox() {
        MuseumSetPiece onCore = piece("p_on_dig", "core_dig", List.of(new MuseumSetPiece.Write(2, 1, 2, "Rock_Stone")));
        MuseumSetPiece everywhere = piece("p_everywhere", "*", List.of(new MuseumSetPiece.Write(2, 1, 2, "Rock_Stone")));
        MuseumSetPiece onHall = piece("p_on_hall", "hall", List.of(new MuseumSetPiece.Write(2, 1, 2, "Rock_Stone"), new MuseumSetPiece.Write(2, 1, 40, "Rock_Stone")));
        MuseumSetPiece coreOwn = piece("core_x", "core_dig", List.of(new MuseumSetPiece.Write(2, 1, 40, "Rock_Stone")));
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.Spine spine = MuseumPlanGenerator.readSpine(LOADER, lines).withShape("hub");
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.generate(spine, MuseumPlanGenerator.readRooms(LOADER, lines), wings(new ArrayList<>()),
            List.of(onCore, everywhere, onHall, coreOwn), Map.of("p_on_dig", "Hexvane:Bad", "p_everywhere", "Hexvane:Bad", "p_on_hall", "Hexvane:Bad"),
            PREFABS, 30, true, lines).plan();
        String all = String.join("\n", plan.refusals());
        assertTrue(all.contains("Museum: set piece p_on_dig of pack Hexvane:Bad is left out: room core_dig is not a room of that pack"), all);
        assertTrue(all.contains("Museum: set piece p_everywhere of pack Hexvane:Bad is left out: a pack's set piece stands in that pack's own rooms or the spine"), all);
        assertTrue(all.contains("Museum: set piece p_on_hall of pack Hexvane:Bad: the write of Rock_Stone at 2,1,40 lies outside room hall and is dropped"), all);
        assertFalse(all.contains("2,1,2 lies outside"), all);
        assertFalse(all.contains("core_x"), "the core's own pieces are not judged: " + all);
        assertTrue(plan.setPieces().stream().anyMatch(p -> p.id().equals("p_on_hall")));
        assertTrue(plan.setPieces().stream().noneMatch(p -> p.id().equals("p_on_dig")));
    }

    @Test
    void aPacksSetPieceInItsOwnTurnedRoomKeepsItsInsideWritesAndDropsTheOneOutside() {
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.Spine spine = MuseumPlanGenerator.readSpine(LOADER, lines).withShape("hub");
        List<MuseumPlanGenerator.RoomFile> rooms = new ArrayList<>(MuseumPlanGenerator.readRooms(LOADER, lines));
        // on the life arm every socket is turned (the arms arm's free sockets stand as built since the Breach Hall)
        rooms.add(MuseumPlanGenerator.parseRoom(new StringReader(HONEST.replace("t_room", "own_room").replace("\"wing\":\"relics\",", "\"wing\":\"relics\",\"arm\":\"life\",")),
            "Hexvane:Own", "own_room.json", new ArrayList<>()));
        MuseumSetPiece own = piece("own_piece", "own_room", List.of(new MuseumSetPiece.Write(2, 1, 2, "Rock_Stone"), new MuseumSetPiece.Write(2, 1, 13, "Rock_Stone")));
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.generate(spine, rooms, wings(new ArrayList<>()), List.of(own), Map.of("own_piece", "Hexvane:Own"),
            PREFABS, 30, true, lines).plan();
        MuseumPlanGenerator.Room room = plan.room("own_room");
        assertNotNull(room, String.valueOf(plan.refusals()));
        assertNotEquals(0, room.rotation(), "the pack's room is turned, so the box test runs on turned cells");
        String all = String.join("\n", plan.refusals());
        assertTrue(all.contains("Museum: set piece own_piece of pack Hexvane:Own: the write of Rock_Stone at 2,1,13 lies outside room own_room and is dropped"), all);
        assertFalse(all.contains("2,1,2 lies outside"), all);
        assertFalse(all.contains("own_piece of pack Hexvane:Own is left out"), all);
        assertTrue(plan.setPieces().stream().anyMatch(p -> p.id().equals("own_piece")));
    }

    private static MuseumSetPiece piece(String id, String room, List<MuseumSetPiece.Write> writes) {
        return new MuseumSetPiece(1, id, room, null, true, new MuseumSetPiece.When(new double[] {0.1}, null, null, null, null, null, null),
            null, null, List.of(), List.of(writes), null);
    }

    /** Where every core seat stands: room, mount or habitat, seat number, exhibit and point. */
    private static List<String> coreSeats(MuseumPlanGenerator.Plan plan) {
        List<String> out = new ArrayList<>();
        for (MuseumSeat seat : plan.seats()) {
            if (seat.roomId().startsWith("core_")) {
                out.add(seat.roomId() + "/" + seat.mountId() + "/" + seat.habitatId() + "#" + seat.seat() + "=" + seat.wingId() + ":" + seat.itemId()
                    + "@" + seat.x() + "," + seat.y() + "," + seat.z());
            }
        }
        return out;
    }

    @Test
    void aRefusedPackRoomLeavesNoHoleAndMovesNoCoreSeat() {
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.Spine spine = MuseumPlanGenerator.readSpine(LOADER, lines).withShape("hub");
        List<MuseumPlanGenerator.RoomFile> core = MuseumPlanGenerator.readRooms(LOADER, lines);
        List<MuseumWing> wings = wings(new ArrayList<>());
        MuseumPlanGenerator.Plan alone = MuseumPlanGenerator.generate(spine, core, wings, List.of(), PREFABS, 30, true, new ArrayList<>()).plan();
        // A pack room on the relics wing (the arms arm) whose habitat pokes through its wall.
        String bad = HONEST.replace("t_room", "bad_room").replace("]}", "],\"habitats\":[{\"id\":\"pool\",\"tag\":\"pond\",\"mode\":\"swim\",\"capacity\":1,"
            + "\"boxes\":[[[0,1,3],[2,2,4]]]}]}");
        List<MuseumPlanGenerator.RoomFile> with = new ArrayList<>(core);
        with.add(MuseumPlanGenerator.parseRoom(new StringReader(bad), "Hexvane:Bad", "bad_room.json", new ArrayList<>()));
        MuseumPlanGenerator.Plan refused = MuseumPlanGenerator.generate(spine, with, wings, List.of(), PREFABS, 30, true, new ArrayList<>()).plan();
        assertTrue(refused.refusals().toString().contains("Museum: room bad_room refused: habitat pool box"), String.valueOf(refused.refusals()));
        assertEquals(alone.signature(), refused.signature(), "the same modules in the same places: no hole, no plug moved");
        assertEquals(coreSeats(alone), coreSeats(refused));
    }
    // ---------------------------------------------------------------------------------------------- end rooms

    private static final String END_PREFAB = "Test/End_Room.prefab.json";

    /**
     * A plain shell for an end room: {@code deep} x {@code tall} x {@code along}, built as a west room (doorway in its
     * east wall, centred on {@code along / 2}), with an arch 5 wide and 4 high where the doorway is.
     */
    private static MuseumPlanGenerator.Prefabs withEndRoom(int deep, int tall, int along) {
        List<MuseumPlanGenerator.PrefabCell> shell = new ArrayList<>();
        int door = along / 2;
        for (int x = 0; x < deep; x++) {
            for (int y = 0; y < tall; y++) {
                for (int z = 0; z < along; z++) {
                    boolean wall = x == 0 || x == deep - 1 || y == 0 || y == tall - 1 || z == 0 || z == along - 1;
                    boolean arch = x == deep - 1 && y >= 1 && y <= 4 && Math.abs(z - door) <= 2;
                    if (wall && !arch) {
                        shell.add(new MuseumPlanGenerator.PrefabCell(x, y, z, "Rock_Stone_Brick", 0, 0, false));
                    }
                }
            }
        }
        return prefab -> END_PREFAB.equals(prefab) ? shell : PREFABS.cells(prefab);
    }

    private static String endRoomJson(String id, int deep, int tall, int along) {
        return "{\"schema\":1,\"id\":\"" + id + "\",\"wing\":\"relics\",\"arm\":\"arms\",\"order\":9000,\"placement\":\"end\",\"prefab\":\""
            + END_PREFAB + "\",\"size\":[" + deep + "," + tall + "," + along + "],\"doorway\":{\"side\":\"east\",\"offset\":" + (along / 2) + "}}";
    }

    private static MuseumPlanGenerator.Generated hubWith(MuseumPlanGenerator.Prefabs prefabs, String... rooms) {
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.Spine spine = MuseumPlanGenerator.readSpine(LOADER, lines).withShape("hub");
        List<MuseumPlanGenerator.RoomFile> files = new ArrayList<>(MuseumPlanGenerator.readRooms(LOADER, lines));
        for (String json : rooms) {
            files.add(MuseumPlanGenerator.parseRoom(new StringReader(json), "Hexvane:Test", "end.json", new ArrayList<>()));
        }
        return MuseumPlanGenerator.generate(spine, files, wings(new ArrayList<>()), List.of(), prefabs, 30, true, lines);
    }

    @Test
    void anEndRoomTakesThePlaceOfItsArmsEndWallFacingBackDownTheHall() {
        MuseumPlanGenerator.Prefabs prefabs = withEndRoom(25, 16, 24);
        MuseumPlanGenerator.Generated made = hubWith(prefabs, endRoomJson("t_end", 25, 16, 24));
        MuseumPlanGenerator.Plan plan = made.plan();
        MuseumPlanGenerator.Room end = plan.room("t_end");
        assertNotNull(end, String.valueOf(plan.refusals()));
        assertTrue(made.placed().stream().anyMatch(line -> line.startsWith("t_end=arms_end")), String.valueOf(made.placed()));
        Set<String> moduleIds = new HashSet<>();
        int lastBay = 0;
        for (MuseumInteriorLayout.Module module : made.modules()) {
            moduleIds.add(module.id());
            if (module.id().startsWith("hall_arms_bay_")) {
                lastBay = Math.max(lastBay, Integer.parseInt(module.id().substring("hall_arms_bay_".length())));
            }
        }
        assertFalse(moduleIds.contains("hall_arms_end"), "the arms arm keeps no end wall");
        assertTrue(moduleIds.contains("hall_life_end") && moduleIds.contains("hall_town_end"), String.valueOf(moduleIds));
        // The doorway wall stands where the end wall would (z = -13 * bays - 1 on the unturned north arm), the doorway
        // on the hall's centre line (hall x 7 + 6), looking south; the door entry is two cells in from its outer layer.
        int[] door = made.doors().get("t_end");
        assertEquals(List.of(7 + 6, 128, -13 * lastBay - 1 - 2, 0, 1), List.of(door[0], door[1], door[2], door[3], door[4]));
        // "end" set pieces go to an arm that still has its end wall.
        assertNotEquals("arms", plan.spine(MuseumPlanGenerator.END).arm());
        assertNoOverlap(plan);
        for (MuseumPlanGenerator.RoomFile file : roomFiles()) {
            assertTrue(placed(plan, file) || !wantedRoomFiles(plan).contains(file), file.id() + " moved out by the end room");
        }
        Set<Long> solid = new HashSet<>();
        for (MuseumInteriorLayout.Module module : made.modules()) {
            for (MuseumPlanGenerator.PrefabCell cell : prefabs.cells(module.prefab())) {
                if (!cell.block().isEmpty()) {
                    int[] t = MuseumPlanGenerator.turnCell(module.rotation(), cell.x(), cell.z());
                    solid.add(key(module.x() + t[0], module.y() + cell.y(), module.z() + t[1]));
                }
            }
        }
        int[] o = made.spine().origin();
        int[] a = made.spine().arrival();
        List<int[]> missed = MuseumPlanGenerator.unreachable(c -> solid.contains(key(c[0], c[1], c[2])),
            new int[] {o[0] + a[0], o[1] + a[1], o[2] + a[2]}, List.of(end.doorwayInside()), 400000);
        assertTrue(missed.isEmpty(), "the end room cannot be walked to");
        // The hall's mouth is closed: every cell just past the last bay is the room's wall, but for its arch.
        for (int x = 7; x <= 18; x++) {
            for (int y = 0; y <= 12; y++) {
                long cell = key(x, 128 + y, -13 * lastBay - 1);
                boolean arch = y >= 1 && y <= 4 && Math.abs(x - 13) <= 2;
                assertTrue(solid.contains(cell) || arch, "the hall opens on the void at " + x + "," + y);
            }
        }
    }

    @Test
    void anEndRoomOutOfItsSizeOrSecondOnItsArmIsLeftOutWithALine() {
        MuseumPlanGenerator.Plan big = hubWith(withEndRoom(25, 16, 35), endRoomJson("t_big", 25, 16, 35)).plan();
        assertTrue(big.refusals().toString().contains("Museum: room t_big refused: size 25,16,35 is 35 along its doorway wall"), String.valueOf(big.refusals()));
        MuseumPlanGenerator.Plan low = hubWith(withEndRoom(25, 8, 24), endRoomJson("t_low", 25, 8, 24)).plan();
        assertTrue(low.refusals().toString().contains("an end room is 10 to 33 along, 5 to 33 away and 13 to 24 tall"), String.valueOf(low.refusals()));
        MuseumPlanGenerator.Prefabs prefabs = withEndRoom(25, 16, 24);
        MuseumPlanGenerator.Plan two = hubWith(prefabs, endRoomJson("t_one", 25, 16, 24), endRoomJson("t_two", 25, 16, 24).replace("9000", "9001")).plan();
        assertNotNull(two.room("t_one"));
        assertNull(two.room("t_two"));
        assertTrue(two.refusals().toString().contains("Museum: room t_two is left out, the arms arm already ends in room t_one; its exhibits are in storage"),
            String.valueOf(two.refusals()));
        // A side room is held to the old size: an end room's size on a bay room is still refused.
        String side = endRoomJson("t_side", 25, 16, 24).replace(",\"placement\":\"end\"", "");
        assertTrue(hubWith(prefabs, side).plan().refusals().toString().contains("Museum: room t_side refused: size 25,16,24 is 24 along the hall"));
    }

    @Test
    void anEndRoomThatWouldOverlapARoomIsLeftOutAndTheEndWallStays() {
        // With no neck bays the town arm's first rooms stand right beside the rotunda; a wide end room on the life arm,
        // whose hall then holds only its rooms' bays, is checked against them like any room.
        MuseumPlanGenerator.Prefabs prefabs = withEndRoom(33, 16, 33);
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.Spine spine = MuseumPlanGenerator.readSpine(LOADER, lines).withShape("hub").withNecks(0);
        List<MuseumPlanGenerator.RoomFile> files = new ArrayList<>();
        for (MuseumPlanGenerator.RoomFile file : MuseumPlanGenerator.readRooms(LOADER, lines)) {
            if (!"life".equals(file.arm())) {
                files.add(file);
            }
        }
        files.add(MuseumPlanGenerator.parseRoom(new StringReader(endRoomJson("t_wide", 33, 16, 33).replace("\"arms\"", "\"life\"")), "Hexvane:Test",
            "end.json", new ArrayList<>()));
        MuseumPlanGenerator.Generated made = MuseumPlanGenerator.generate(spine, files, wings(new ArrayList<>()), List.of(), prefabs, 30, true, lines);
        String all = String.valueOf(made.plan().refusals());
        assertTrue(all.contains("Museum: room t_wide is left out, it does not fit the end of the life arm, it would overlap"), all);
        assertNull(made.plan().room("t_wide"));
        assertTrue(made.modules().stream().anyMatch(m -> m.id().equals("hall_life_end")), "the life arm keeps its end wall");
        assertNoOverlap(made.plan());
    }
}
