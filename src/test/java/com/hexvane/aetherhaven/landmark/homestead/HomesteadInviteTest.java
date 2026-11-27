package com.hexvane.aetherhaven.landmark.homestead;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.map.LandmarkMarkerRules;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolState;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Found houses (stage 7): the invitation refuses a town that cannot take another resident, a homestead has one
 * resident in its life, and the shipped cottages, type files, dialogue and world generation pattern agree.
 */
@Tag("curiosities")
class HomesteadInviteTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Map<String, String> FILES = Map.of(
        "aetherhaven:homestead_stone_cottage", "Homestead_Stone_Cottage",
        "aetherhaven:homestead_woodcutter_cabin", "Homestead_Woodcutter_Cabin",
        "aetherhaven:homestead_herb_hut", "Homestead_Herb_Hut");

    private static JsonObject waitingWithFavour() {
        JsonObject h = HomesteadRules.fresh("tf_test");
        return HomesteadRules.favourDone(h, UUID.randomUUID());
    }

    // ---- the invitation's checks ----

    @Test
    void aTownWithNoRoomIsRefusedAndTheResidentStays() {
        JsonObject h = waitingWithFavour();
        assertEquals(HomesteadRules.Invite.NO_ROOM,
            HomesteadRules.invite(h, true, true, false, "The town has no room for another resident yet."));
        // Refusing changes nothing: they still wait at home, and the same town is welcome once it has room.
        assertTrue(HomesteadRules.waiting(h));
        assertTrue(HomesteadRules.shouldStand(h));
        assertEquals(HomesteadRules.Invite.OK, HomesteadRules.invite(h, true, true, false, null));
    }

    @Test
    void theChecksComeInOrder() {
        JsonObject fresh = HomesteadRules.fresh("tf_test");
        assertEquals(HomesteadRules.Invite.FAVOUR_FIRST, HomesteadRules.invite(fresh, true, true, false, null));
        JsonObject h = waitingWithFavour();
        assertEquals(HomesteadRules.Invite.NO_TOWN, HomesteadRules.invite(h, false, false, false, "no room"));
        assertEquals(HomesteadRules.Invite.NO_PERMISSION, HomesteadRules.invite(h, true, false, false, "no room"));
        assertEquals(HomesteadRules.Invite.ALREADY_IN_TOWN, HomesteadRules.invite(h, true, true, true, "no room"));
        assertEquals(HomesteadRules.Invite.NO_ROOM, HomesteadRules.invite(h, true, true, false, "no room"));
        assertEquals(HomesteadRules.Invite.NOBODY_HERE, HomesteadRules.invite(null, true, true, false, null));
    }

    // ---- one resident ever ----

    @Test
    void afterTheMoveNobodyLivesThereAgain() {
        UUID town = UUID.randomUUID();
        JsonObject moved = HomesteadRules.moved(waitingWithFavour(), town, 1000L);
        assertEquals(HomesteadRules.STATE_MOVED, HomesteadRules.state(moved));
        assertTrue(HomesteadRules.vacant(moved));
        assertFalse(HomesteadRules.waiting(moved));
        assertFalse(HomesteadRules.shouldStand(moved), "the house must never make its resident again");
        assertNull(HomesteadRules.entity(moved));
        // A second invitation, by anyone, finds nobody, and doing the favour again changes nothing.
        assertEquals(HomesteadRules.Invite.NOBODY_HERE, HomesteadRules.invite(moved, true, true, false, null));
        assertEquals(moved, HomesteadRules.favourDone(moved, UUID.randomUUID()));
        // The character is no longer held for the house, so towns may draw them as usual.
        assertTrue(HomesteadRules.held(List.of(moved)).isEmpty());
    }

    @Test
    void aResidentIsChosenOnlyFromCharactersNoTownAndNoOtherHouseHas() {
        List<String> eligible = List.of("tf_a", "tf_b", "tf_c");
        Set<String> checkedOut = Set.of("tf_a");
        Set<String> held = HomesteadRules.held(List.of(HomesteadRules.fresh("tf_b")));
        for (int seed = 0; seed < 20; seed++) {
            assertEquals("tf_c", HomesteadRules.pickResident(eligible, checkedOut, held, new Random(seed)));
        }
        assertNull(HomesteadRules.pickResident(eligible, Set.of("tf_a", "tf_c"), held, new Random(1)));
        JsonObject empty = HomesteadRules.fresh(null);
        assertTrue(HomesteadRules.vacant(empty));
        assertFalse(HomesteadRules.shouldStand(empty));
        assertEquals(HomesteadRules.Invite.NOBODY_HERE, HomesteadRules.invite(empty, true, true, false, null));
    }

    @Test
    void housesNeverTakeTheLastOfThePoolNorHoldACharacterOnceInATown() {
        List<String> eligible = List.of("tf_a", "tf_b", "tf_c", "tf_d");
        // Two free and two kept for the towns: the house stands empty.
        assertNull(HomesteadRules.pickResident(eligible, Set.of("tf_a", "tf_b"), Set.of(), 2, new Random(3)));
        assertNotNull(HomesteadRules.pickResident(eligible, Set.of("tf_a"), Set.of(), 2, new Random(3)));
        // A waiting house that a town's land took in no longer keeps its character from the towns.
        JsonObject waiting = HomesteadRules.fresh("tf_x");
        assertTrue(HomesteadRules.holds(waiting, false));
        assertFalse(HomesteadRules.holds(waiting, true));
        assertFalse(HomesteadRules.holds(HomesteadRules.moved(waiting, UUID.randomUUID(), 1L), false));
    }

    @Test
    void theTownPoolDoesNotDrawAHeldCharacter() {
        TownsfolkPoolState pool = new TownsfolkPoolState();
        pool.setHeldOutsideTowns(HomesteadRules.held(List.of(HomesteadRules.fresh("Tf_Held"))));
        assertTrue(pool.isHeldOutsideTowns("tf_held"));
        assertFalse(pool.isHeldOutsideTowns("tf_other"));
        pool.setHeldOutsideTowns(Set.of());
        assertFalse(pool.isHeldOutsideTowns("tf_held"));
    }

    // ---- the map ----

    @Test
    void anEmptyHouseShowsItsVacantIconAndNeverCleared() {
        UUID id = UUID.randomUUID();
        var site = new LandmarkMarkerRules.Site(id, "aetherhaven_homestead.type.herb_hut.name", "Aetherhaven_Landmark_Homestead.png",
            "Aetherhaven_Landmark_Homestead_Vacant.png", LandmarkState.WILD, null, false, true, true, 0, 70, 0, true);
        var viewer = new LandmarkMarkerRules.Viewer(Set.of(id), Set.of(), 0, 0);
        var c = LandmarkMarkerRules.choose(site, viewer);
        assertNotNull(c);
        assertEquals("Aetherhaven_Landmark_Homestead_Vacant.png", c.image());
        assertEquals(LandmarkMarkerRules.Title.VACANT, c.title());
        var lived = new LandmarkMarkerRules.Site(id, "n", "Aetherhaven_Landmark_Homestead.png", "Aetherhaven_Landmark_Homestead_Vacant.png",
            LandmarkState.WILD, null, false, true, true, 0, 70, 0);
        assertEquals("Aetherhaven_Landmark_Homestead.png", LandmarkMarkerRules.choose(lived, viewer).image());
    }

    // ---- the shipped files agree ----

    @Test
    void eachCottageCarriesItsMarkerWhereItsTypeSaysAndItsFavourMatchesTheDialogue() throws IOException {
        JsonObject dialogue = read(RES.resolve("Server/Aetherhaven/Dialogue/aetherhaven_homesteader.json"));
        Properties lang = new Properties();
        try (Reader r = Files.newBufferedReader(RES.resolve("Server/Languages/en-US/aetherhaven_homestead.lang"), StandardCharsets.UTF_8)) {
            lang.load(r);
        }
        Set<String> kinds = new HashSet<>();
        for (Map.Entry<String, String> e : FILES.entrySet()) {
            JsonObject type = read(RES.resolve("Server/Aetherhaven/Landmarks/Homesteads/" + e.getValue() + ".json"));
            assertEquals(e.getKey(), type.get("id").getAsString());
            assertFalse(type.get("claimable").getAsBoolean());
            assertNotNull(lang.getProperty(type.get("nameKey").getAsString().substring("aetherhaven_homestead.".length())));
            JsonArray mark = type.getAsJsonArray("sockets").get(0).getAsJsonObject().getAsJsonArray("localPos");
            JsonObject prefab = read(RES.resolve("Server/Prefabs/Aetherhaven/Homesteads/" + e.getValue() + ".prefab.json"));
            JsonObject markBlock = null;
            int marks = 0;
            for (JsonElement b : prefab.getAsJsonArray("blocks")) {
                JsonObject o = b.getAsJsonObject();
                if (HomesteadMarkBlock.BLOCK_ID.equals(o.get("name").getAsString())) {
                    marks++;
                    markBlock = o;
                }
            }
            assertEquals(1, marks, e.getValue() + " has one marker");
            assertEquals(mark.get(0).getAsInt(), markBlock.get("x").getAsInt());
            assertEquals(mark.get(1).getAsInt(), markBlock.get("y").getAsInt());
            assertEquals(mark.get(2).getAsInt(), markBlock.get("z").getAsInt());
            assertEquals(e.getKey(), markBlock.getAsJsonObject("components").getAsJsonObject("Components")
                .getAsJsonObject(HomesteadMarkBlock.COMPONENT_ID).get("Type").getAsString());
            JsonObject home = type.getAsJsonObject("hosts").getAsJsonObject("homestead");
            String kind = home.get("kind").getAsString();
            kinds.add(kind);
            JsonObject favour = home.getAsJsonObject("favour");
            JsonObject give = dialogue.getAsJsonObject("nodes").getAsJsonObject("ask_" + kind).getAsJsonArray("choices").get(0).getAsJsonObject();
            JsonObject req = give.getAsJsonArray("itemRequirements").get(0).getAsJsonObject();
            assertEquals(favour.get("item").getAsString(), req.get("itemId").getAsString(), kind + " favour item");
            assertEquals(favour.get("count").getAsInt(), req.get("count").getAsInt(), kind + " favour count");
            // The resident stands inside the entry box, so walking up to them discovers the house.
            JsonArray stand = home.getAsJsonArray("stand");
            JsonObject entry = type.getAsJsonObject("entry");
            for (int i = 0; i < 3; i++) {
                int v = stand.get(i).getAsInt();
                assertTrue(v >= entry.getAsJsonArray("min").get(i).getAsInt() && v <= entry.getAsJsonArray("max").get(i).getAsInt());
            }
        }
        assertEquals(Set.of("stone", "woodcutter", "herb"), kinds);
    }

    @Test
    void thePatternNamesEachCottageByFileAndCarriesNoPins() throws IOException {
        JsonObject pattern = read(RES.resolve("Server/WorldGen/PrefabPatterns/Aetherhaven/Aetherhaven_Landmark_Homestead.json"));
        assertTrue(pattern.has("BaseChecks"));
        assertEquals("Aetherhaven-Landmark-Homestead", pattern.getAsJsonObject("GridGenerator").get("Seed").getAsString());
        for (JsonElement b : pattern.getAsJsonArray("Biomes")) {
            JsonObject biome = b.getAsJsonObject();
            assertFalse(biome.has("ConvertedPin") || biome.has("Order") || biome.has("SeedIndex"), "no pins copied from vanilla");
            assertEquals(3, biome.getAsJsonArray("Prefabs").size());
            for (JsonElement p : biome.getAsJsonArray("Prefabs")) {
                String name = p.getAsJsonObject().get("Prefab").getAsString();
                assertFalse(name.contains("*"), "with BaseChecks every prefab is named by file: " + name);
                assertTrue(Files.isRegularFile(RES.resolve("Server/Prefabs/" + name.replace('.', '/') + ".prefab.json")), name);
                assertTrue(p.getAsJsonObject().has("Weight"));
            }
        }
    }

    private static JsonObject read(Path p) throws IOException {
        try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(r).getAsJsonObject();
        }
    }
}
