package com.hexvane.aetherhaven.communitycenter;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.TownPerks;
import com.hexvane.aetherhaven.projects.TownProjectRules;
import com.hexvane.aetherhaven.projects.TownProjects;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class CommunityCenterTest {
    private static final Path CC = Path.of("src/main/resources/Server/Aetherhaven/CommunityCenter");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_community.lang");

    static CommunityCenterCatalog shipped() throws Exception {
        List<CommunityRoom> rooms = new ArrayList<>();
        Map<ProjectDefinition, String> bundles = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(CC.resolve("Rooms"))) {
            for (Path p : s.sorted().toList()) {
                try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                    CommunityRoom room = new Gson().fromJson(r, CommunityRoom.class);
                    assertNull(room.problem(), p + ": " + room.problem());
                    rooms.add(room);
                }
            }
        }
        try (Stream<Path> s = Files.list(CC.resolve("Bundles"))) {
            for (Path p : s.sorted().toList()) {
                int before = bundles.size();
                try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                    CommunityCenterCatalog.readBundle(r, bundles, p.toString());
                }
                assertEquals(before + 1, bundles.size(), p + " was refused");
            }
        }
        return new CommunityCenterCatalog(rooms, bundles, null);
    }

    @Test
    void everyRoomLoadsWithItsBundlesAndEveryLineExists() throws Exception {
        CommunityCenterCatalog cat = shipped();
        assertEquals(7, cat.rooms().size());
        String lang = '\n' + Files.readString(LANG);
        for (CommunityRoom room : cat.rooms()) {
            assertEquals(room.bundles().size(), cat.bundlesOf(room).size(), room.id);
            for (String k : new String[] {room.nameLangKey, room.descriptionLangKey, room.perkLangKey}) {
                assertTrue(lang.contains("\n" + k.substring("aetherhaven_community.".length()) + "="), "missing " + k);
            }
            assertTrue(lang.contains("log.room." + room.id + "="), "room log " + room.id);
            assertTrue(lang.contains("log.bundle." + room.id + "="), "bundle log " + room.id);
            for (ProjectDefinition b : cat.bundlesOf(room)) {
                for (String k : new String[] {b.nameLangKey, b.descriptionLangKey, b.perkLangKey}) {
                    assertTrue(lang.contains(k.substring("aetherhaven_community.".length()) + "="), "missing " + k);
                }
                for (ProjectDefinition.Requirement r : b.requirements()) {
                    if (r.labelLangKey != null) assertTrue(lang.contains(r.labelLangKey.substring("aetherhaven_community.".length()) + "="), r.labelLangKey);
                }
                assertEquals(room.minimumTownLevel, b.minimumTownLevel, b.id + " opens with its room");
            }
        }
    }

    /**
     * The owner's rule: bundles are big projects of materials, or straight gold, not a collection of one of each.
     * Sized (2026-12-03, 5x the first amounts) so a town wants villagers and townsfolk producing for it.
     */
    @Test
    void bundlesAskForMediumToLargeAmountsOrStraightGold() throws Exception {
        CommunityCenterCatalog cat = shipped();
        for (CommunityRoom room : cat.rooms()) {
            int gold = 0, material = 0;
            for (ProjectDefinition b : cat.bundlesOf(room)) {
                if (b.requirements().isEmpty()) {
                    assertTrue(b.goldCoins >= 750, b.id + " gold bundle is too small: " + b.goldCoins);
                    gold++;
                } else {
                    assertEquals(0, b.goldCoins, b.id + " mixes gold into a material bundle");
                    int total = 0;
                    for (ProjectDefinition.Requirement r : b.requirements()) {
                        assertTrue(r.count >= 100, b.id + " asks for only " + r.count + " of " + r.key());
                        total += r.count;
                    }
                    assertTrue(total >= 300, b.id + " totals only " + total);
                    material++;
                }
            }
            assertEquals(1, gold, room.id + " needs exactly one gold bundle");
            assertTrue(material >= 2, room.id + " needs at least two material bundles");
        }
    }

    private static CommunityRoom room(String id, String perkType, int amount, String... legacy) {
        CommunityRoom r = new CommunityRoom();
        r.id = id;
        r.nameLangKey = "x";
        r.bundles = List.of("cc_" + id + "_a", "cc_" + id + "_b");
        r.legacyProjects = List.of(legacy);
        if (perkType != null) r.perk = new ProjectDefinition.Perk(perkType, amount);
        return r;
    }

    private static void finishOld(TownProjects state, String id, String type, int amount) {
        state.progress(id).completeWith(type, amount);
    }

    @Test
    void aRoomIsRepairedOnceItsLastBundleIsDoneAndOnlyOnce() {
        TownProjects state = new TownProjects();
        CommunityRoom kitchen = room("kitchen", "food", 10, "great_hearth");
        assertFalse(CommunityCenterRules.repairIfReady(state, kitchen));
        state.progress("cc_kitchen_a").completeWith(null, 0);
        assertFalse(CommunityCenterRules.repairIfReady(state, kitchen), "one bundle left");
        state.progress("cc_kitchen_b").completeWith(null, 0);
        assertTrue(CommunityCenterRules.repairIfReady(state, kitchen));
        assertFalse(CommunityCenterRules.repairIfReady(state, kitchen), "repairs once");
        assertEquals(10, TownPerks.foodBonus(state));
        assertTrue(CommunityCenterRules.needsSwap(state, kitchen));
        state.appliedRooms().add("kitchen");
        assertFalse(CommunityCenterRules.needsSwap(state, kitchen));
    }

    @Test
    void aTownThatFinishedTheOldProjectsIsNeverPaidTwice() {
        TownProjects state = new TownProjects();
        finishOld(state, "old_well", "FOOD", 5);
        finishOld(state, "town_granary", "FOOD", 10);
        CommunityRoom pantry = room("pantry", "food", 15, "old_well", "town_granary");
        state.progress("cc_pantry_a").completeWith(null, 0);
        state.progress("cc_pantry_b").completeWith(null, 0);
        assertTrue(CommunityCenterRules.repairIfReady(state, pantry));
        assertEquals(15, TownPerks.foodBonus(state), "the old 15 food, nothing added");

        TownProjects half = new TownProjects();
        finishOld(half, "old_well", "FOOD", 5);
        assertEquals(10, CommunityCenterRules.perkToAdd(half, pantry), "only what is missing");

        CommunityRoom hall = room("great_hall", "tithe", 10, "founders_bell", "lantern_row");
        hall.reputationOnce = 5;
        assertEquals(5, CommunityCenterRules.reputationToGive(new TownProjects(), hall));
        TownProjects lantern = new TownProjects();
        finishOld(lantern, "lantern_row", "REPUTATION", 5);
        assertEquals(0, CommunityCenterRules.reputationToGive(lantern, hall));
    }

    @Test
    void theBasementTurnsOnTheGeodeChoice() {
        TownProjects state = new TownProjects();
        CommunityRoom basement = room("basement", null, 0);
        basement.unlock = CommunityRoom.UNLOCK_GEODE_CHOICE;
        assertFalse(CommunityCenterRules.geodeChoiceUnlocked(state, List.of(basement)));
        state.progress("cc_basement_a").completeWith(null, 0);
        state.progress("cc_basement_b").completeWith(null, 0);
        assertTrue(CommunityCenterRules.repairIfReady(state, basement));
        assertTrue(CommunityCenterRules.geodeChoiceUnlocked(state, List.of(basement)));
    }

    @Test
    void roomsOpenWithTownLevel() throws Exception {
        CommunityCenterCatalog cat = shipped();
        assertNotNull(CommunityCenterRules.lockedReason(cat.room("basement"), 4));
        assertNull(CommunityCenterRules.lockedReason(cat.room("basement"), 5));
        assertNull(CommunityCenterRules.lockedReason(cat.room("great_hall"), 2));
    }

    @Test
    void theOldBoardsUnfinishedGiftsComeBackAndFinishedProjectsKeepTheirPerks() {
        TownProjects state = new TownProjects();
        state.progress("clocktower").delivered().put("item:Ingredient_Bar_Iron", 12);
        state.progress("clocktower").delivered().put("type:Wood_All", 30);
        finishOld(state, "founders_bell", "TITHE", 10);
        state.progress("founders_bell").delivered().put("gold", 50);
        state.progress("cc_kitchen_a").delivered().put("gold", 40);
        List<String> pending = LegacyProjectsRefund.pending(state);
        assertEquals(List.of("clocktower|item:Ingredient_Bar_Iron", "clocktower|type:Wood_All"), pending);
        assertEquals("Ingredient_Bar_Iron", LegacyProjectsRefund.itemFor(null, "item:Ingredient_Bar_Iron"));
        assertEquals("Wood_Oak_Trunk", LegacyProjectsRefund.itemFor(null, "type:Wood_All"));
        assertEquals(10, TownPerks.tithePercent(state));
    }

    @Test
    void stationsShowTheirFill() {
        TownProjects state = new TownProjects();
        ProjectDefinition def = new ProjectDefinition();
        def.id = "cc_x";
        def.goldCoins = 100;
        assertEquals(RoomRepairService.COFFER_BLOCK, RoomRepairService.stationBlock(def));
        def.requirements = new ArrayList<>(List.of(new ProjectDefinition.Requirement("Rock_Stone_Brick", null, null, 50)));
        def.goldCoins = 0;
        assertEquals(RoomRepairService.CRATE_BLOCK, RoomRepairService.stationBlock(def));
        assertNotEquals("Part", RoomRepairService.fillState(state, def));
        TownProjectRules.record(state, def, "item:Rock_Stone_Brick", "p", 10);
        assertEquals("Part", RoomRepairService.fillState(state, def));
        TownProjectRules.record(state, def, "item:Rock_Stone_Brick", "p", 40);
        assertTrue(TownProjectRules.completeIfReady(state, def));
        assertEquals("Full", RoomRepairService.fillState(state, def));
        assertTrue(RoomRepairService.isAnyStation("*Aetherhaven_Community_Crate_State_Definitions_Full"));
        assertFalse(RoomRepairService.isAnyStation("Aetherhaven_Project_Board"));
    }

    private static final Path PREFABS = Path.of("src/main/resources/Server/Prefabs");

    private static Map<String, String> cells(String prefab) throws Exception {
        return cells(PREFABS.resolve(prefab));
    }

    private static Map<String, String> cells(Path file) throws Exception {
        Map<String, String> out = new java.util.HashMap<>();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            com.google.gson.JsonObject o = new Gson().fromJson(r, com.google.gson.JsonObject.class);
            for (com.google.gson.JsonElement e : o.getAsJsonArray("blocks")) {
                com.google.gson.JsonObject b = e.getAsJsonObject();
                out.put(b.get("x").getAsInt() + "," + b.get("y").getAsInt() + "," + b.get("z").getAsInt(), b.get("name").getAsString());
            }
        }
        return out;
    }

    private static boolean isAir(@javax.annotation.Nullable String id) {
        return id == null || id.equals("Empty");
    }

    /** The shipped layout agrees with the shipped prefabs: one station per bundle, on a floor, in free air in both states. */
    @Test
    void theShippedLayoutFitsTheShippedPrefabs() throws Exception {
        CommunityCenterLayout layout;
        try (Reader r = Files.newBufferedReader(CC.resolve("layout.json"), StandardCharsets.UTF_8)) {
            layout = CommunityCenterLayout.parse(r);
        }
        assertNull(layout.problem(), layout.problem());
        CommunityCenterCatalog cat = shipped();
        Map<String, String> ruined = cells("Community_Center/Community_Center_Ruined.prefab.json");
        for (CommunityRoom room : cat.rooms()) {
            CommunityCenterLayout.Room spot = layout.room(room.id);
            assertNotNull(spot, "no layout for " + room.id);
            assertEquals(room.bundles().size(), spot.stations().size(), room.id + " needs one station per bundle");
            assertTrue(Files.exists(PREFABS.resolve(spot.ruined)), spot.ruined);
            Map<String, String> repaired = cells(spot.repaired);
            for (CommunityCenterLayout.Station s : spot.stations()) {
                String at = s.at[0] + "," + s.at[1] + "," + s.at[2];
                String below = s.at[0] + "," + (s.at[1] - 1) + "," + s.at[2];
                assertTrue(isAir(ruined.get(at)), room.id + " station " + at + " is inside " + ruined.get(at));
                assertTrue(isAir(repaired.get(at)), room.id + " repaired station " + at + " is inside " + repaired.get(at));
                assertFalse(isAir(ruined.get(below)), room.id + " station " + at + " has no floor");
                assertFalse(isAir(repaired.get(below)), room.id + " repaired station " + at + " has no floor");
                // The front of both station models is +Z at zero yaw.
                int[][] fronts = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};
                int[] front = fronts[s.quarterTurns()];
                assertEquals(List.of("south", "east", "north", "west").get(s.quarterTurns()), s.facing);
                int x = s.at[0] + front[0];
                int z = s.at[2] + front[1];
                for (var cells : List.of(ruined, repaired)) {
                    assertFalse(isAir(cells.get(x + "," + (s.at[1] - 1) + "," + z)), room.id + " approach lacks a floor");
                    for (int y = s.at[1]; y <= s.at[1] + 1; y++) {
                        assertTrue(isAir(cells.get(x + "," + y + "," + z)), room.id + " blocked approach to " + at);
                    }
                }
            }
        }
    }

    @Test
    void roomOverlaysAreLookedUpBesideTheBuildingsOwnPrefab() {
        assertEquals("Community_Center/Kitchen_Repaired.prefab.json",
            RoomRepairService.overlayFor("Community_Center/Community_Center_Ruined.prefab.json", "Community_Center/Kitchen_Repaired.prefab.json"));
        assertEquals("Aetherhaven_Gingerbread/Community_Center/Kitchen_Repaired.prefab.json",
            RoomRepairService.overlayFor("Aetherhaven_Gingerbread/Community_Center/Community_Center_Ruined.prefab.json",
                "Community_Center/Kitchen_Repaired.prefab.json"));
        assertEquals("Community_Center/Kitchen_Repaired.prefab.json",
            RoomRepairService.overlayFor("Loose.prefab.json", "Community_Center/Kitchen_Repaired.prefab.json"));
        assertEquals("Community_Center/Kitchen_Repaired.prefab.json",
            RoomRepairService.overlayFor(null, "Community_Center/Kitchen_Repaired.prefab.json"));
    }

    /**
     * The Gingerbread pack's Community Center stands on the core frame: its building counts as the core one, and its
     * shell and every repaired room keep each station in free air on a floor with a clear approach, as core's do.
     */
    @Test
    void theGingerbreadCommunityCenterFitsTheCoreLayout() throws Exception {
        Path pack = Path.of("addons/Gingerbread/Server");
        com.google.gson.JsonObject building;
        try (Reader r = Files.newBufferedReader(
            pack.resolve("Aetherhaven/Buildings/Gingerbread/plot_gingerbread_civic_center.json"), StandardCharsets.UTF_8)) {
            building = new Gson().fromJson(r, com.google.gson.JsonObject.class);
        }
        assertEquals(RoomRepairService.CONSTRUCTION, building.get("countsAsConstructionId").getAsString());
        String shell = building.get("prefabPath").getAsString();
        CommunityCenterLayout layout;
        try (Reader r = Files.newBufferedReader(CC.resolve("layout.json"), StandardCharsets.UTF_8)) {
            layout = CommunityCenterLayout.parse(r);
        }
        Path prefabs = pack.resolve("Prefabs");
        Map<String, String> ruined = cells(prefabs.resolve(shell));
        for (CommunityRoom room : shipped().rooms()) {
            CommunityCenterLayout.Room spot = layout.room(room.id);
            Path overlay = prefabs.resolve(RoomRepairService.overlayFor(shell, spot.repaired));
            assertTrue(Files.exists(overlay), "no gingerbread overlay for " + room.id);
            Map<String, String> repaired = cells(overlay);
            for (CommunityCenterLayout.Station s : spot.stations()) {
                int[][] fronts = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};
                int[] f = fronts[s.quarterTurns()];
                for (var c : List.of(ruined, repaired)) {
                    assertTrue(isAir(c.get(s.at[0] + "," + s.at[1] + "," + s.at[2])), room.id + " station blocked");
                    assertFalse(isAir(c.get(s.at[0] + "," + (s.at[1] - 1) + "," + s.at[2])), room.id + " station has no floor");
                    int x = s.at[0] + f[0], z = s.at[2] + f[1];
                    assertFalse(isAir(c.get(x + "," + (s.at[1] - 1) + "," + z)), room.id + " approach lacks a floor");
                    for (int y = s.at[1]; y <= s.at[1] + 1; y++) {
                        assertTrue(isAir(c.get(x + "," + y + "," + z)), room.id + " approach blocked");
                    }
                }
            }
        }
    }

    /** Owner rule (2026-12-02): no vanilla test glass in buildings. */
    @Test
    void noTestGlassInTheBuilding() throws Exception {
        try (Stream<Path> s = Files.list(PREFABS.resolve("Community_Center"))) {
            for (Path p : s.toList()) {
                assertFalse(Files.readString(p).contains("Glass_Test"), p + " uses test glass");
            }
        }
    }

    @Test
    void theLayoutRefusesOverlappingRoomsAndStrayStations() {
        String json = "{\"rooms\":[{\"id\":\"a\",\"box\":{\"min\":[0,0,0],\"max\":[4,4,4]},\"ruined\":\"r\",\"repaired\":\"p\","
            + "\"stations\":[{\"at\":[1,1,1],\"facing\":\"west\"}]},"
            + "{\"id\":\"b\",\"box\":{\"min\":[5,0,0],\"max\":[9,4,4]},\"ruined\":\"r\",\"repaired\":\"p\"}]}";
        CommunityCenterLayout ok = CommunityCenterLayout.parse(new StringReader(json));
        assertNull(ok.problem());
        assertEquals(3, ok.room("a").stations().get(0).quarterTurns());
        CommunityCenterLayout overlap = CommunityCenterLayout.parse(new StringReader(json.replace("[5,0,0]", "[4,0,0]")));
        assertNotNull(overlap.problem());
        CommunityCenterLayout stray = CommunityCenterLayout.parse(new StringReader(json.replace("[1,1,1]", "[7,1,1]")));
        assertNotNull(stray.problem());
    }
}
