package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * hkmuseum: the five museum pack hooks an addon asked for. Each one is optional; a file without it reads as before.
 */
class MuseumPackHooksTest {
    private static final BiPredicate<String, String> REAL_TAGS = MuseumSeatAccepts.hasTag;

    @AfterEach
    void restoreTags() {
        MuseumSeatAccepts.hasTag = REAL_TAGS;
    }

    private static MuseumFixtureKind kind(String json) {
        MuseumFixtureKind kind = MuseumFixtureKinds.parse(new StringReader(json), "test");
        assertNotNull(kind);
        return kind;
    }

    // ------------------------------------------------------------------------------------------------ a: habitat name

    @Test
    void habitatNameLangKeyIsReadFromTheRoomFile() {
        String room = """
            { "schema": 1, "id": "pack_room", "wing": "pack_wing", "prefab": "Pack/Room.prefab.json",
              "habitats": [
                { "id": "bower", "tag": "lawn", "mode": "walk", "capacity": 2, "boxes": [[[1,1,1],[4,2,4]]],
                  "nameLangKey": "pack_museum.habitat.bower" },
                { "id": "pond", "tag": "pond", "mode": "walk", "capacity": 2, "boxes": [[[6,1,1],[8,2,4]]] } ] }
            """;
        List<String> refusals = new ArrayList<>();
        MuseumPlanGenerator.RoomFile read = MuseumPlanGenerator.parseRoom(new StringReader(room), "Pack", "test", refusals);
        assertNotNull(read);
        assertEquals("pack_museum.habitat.bower", read.habitats().get(0).nameLangKey());
        assertNull(read.habitats().get(1).nameLangKey(), "absent stays absent");
        MuseumHabitat named = new MuseumHabitat("r", "bower", "w", "lawn", MuseumHabitat.WALK, 2, List.of(new int[] {0, 0, 0, 1, 1, 1}), 0, null, null,
            java.util.Map.of(), List.of(), "pack_museum.habitat.bower");
        assertEquals("pack_museum.habitat.bower", named.titleLangKey());
        MuseumHabitat plain = new MuseumHabitat("r", "bower", "w", "lawn", MuseumHabitat.WALK, 2, List.of(new int[] {0, 0, 0, 1, 1, 1}), 0, null, null,
            java.util.Map.of(), List.of());
        assertEquals("aetherhaven_museum_ui.habitat.name.lawn", plain.titleLangKey(), "today's text when the room names none");
    }

    // ------------------------------------------------------------------------------------------------ b: burst

    @Test
    void burstIsReadFromAFixturesFile() {
        assertEquals("Pack_Petals", kind("{\"schema\":1,\"kind\":\"pack_bower\",\"block\":\"Pack_Bower\",\"show\":\"habitat\",\"burst\":\"Pack_Petals\"}").burst());
        assertNull(kind("{\"schema\":1,\"kind\":\"pack_bower\",\"block\":\"Pack_Bower\",\"show\":\"habitat\"}").burst());
        assertNull(MuseumFixtureKinds.of("release_gate").burst(), "the core kinds name no burst of their own");
    }

    @Test
    void burstFallsBackToTodaysWhenAbsentOrUnknown() {
        assertEquals("Aetherhaven_Museum_Leaves", MuseumDisplayService.burstFor("release_gate", null, id -> true));
        assertEquals("Aetherhaven_Museum_Splash", MuseumDisplayService.burstFor("keepers_hatch", null, id -> true));
        assertEquals("Aetherhaven_Museum_Splash", MuseumDisplayService.burstFor("pack_bower", "  ", id -> true));
        assertEquals("Pack_Petals", MuseumDisplayService.burstFor("pack_bower", "Pack_Petals", "Pack_Petals"::equals));
        assertEquals("Aetherhaven_Museum_Splash", MuseumDisplayService.burstFor("pack_bower", "Pack_Missing", id -> false));
        assertEquals("Aetherhaven_Museum_Leaves", MuseumDisplayService.burstFor("release_gate", "Pack_Missing", id -> false));
    }

    // ------------------------------------------------------------------------------------------------ c: emblem

    @Test
    void wingEmblemBlockIsOptional() {
        Gson gson = new Gson();
        MuseumWing named = gson.fromJson("{\"id\":\"pack_bugs\",\"emblemBlock\":\"Pack_Museum_Emblem\",\"exhibits\":[{\"itemId\":\"Pack_A\"}]}", MuseumWing.class);
        assertEquals("Pack_Museum_Emblem", named.emblemBlockOrDefault());
        MuseumWing plain = gson.fromJson("{\"id\":\"vivarium\",\"exhibits\":[{\"itemId\":\"Pack_A\"}]}", MuseumWing.class);
        assertNull(plain.emblemBlock());
        assertEquals("Aetherhaven_Museum_Wing_Emblem_Vivarium", plain.emblemBlockOrDefault(), "the core's own name, as before");
        assertEquals("Pack_Museum_Emblem", named.withExhibits(named.exhibits()).emblemBlock(), "kept through the catalogue's copies");
        assertEquals("Pack_Museum_Emblem", named.resized(named.exhibits()).emblemBlock());
    }

    @Test
    void everyCoreWingStillFindsItsOwnEmblemName() {
        for (MuseumWing wing : MuseumCatalog.readAll(MuseumPackHooksTest.class.getClassLoader(), new ArrayList<>())) {
            assertNull(wing.emblemBlock(), wing.id());
            assertEquals(MuseumWing.coreEmblemBlock(wing.id()), wing.emblemBlockOrDefault());
        }
    }

    // ------------------------------------------------------------------------------------------------ e: accepts per seat

    private static final String DRAWER = """
        { "schema": 1, "kind": "pack_drawer", "block": "Pack_Drawer", "show": "item",
          "seats": [ { "point": [0, 0.5, 0] },
                     { "point": [0.5, 0.5, 0], "accepts": ["Pack_Jar_Queen_*"], "acceptsTag": "Rarity=Legendary" },
                     [1, 0.5, 0] ] }
        """;

    @Test
    void seatAcceptsIsReadPerSeat() {
        MuseumFixtureKind drawer = kind(DRAWER);
        assertEquals(3, drawer.seats().size());
        assertFalse(drawer.seat(0).reserved());
        assertTrue(drawer.seat(1).reserved());
        assertEquals(List.of("Pack_Jar_Queen_*"), drawer.seat(1).accepts());
        assertEquals(List.of("Rarity=Legendary"), drawer.seat(1).acceptsTags());
        assertFalse(drawer.seat(2).reserved(), "the bare triple form still reads");
        assertNull(drawer.seat(3));
        for (MuseumFixtureKind core : MuseumFixtureKinds.all()) {
            assertFalse(MuseumSeatAccepts.anyReserved(core), "no core kind reserves a seat: " + core.kind());
        }
    }

    @Test
    void aReservedSeatTakesOnlyWhatItAccepts() {
        MuseumSeatAccepts.hasTag = (item, tag) -> item.equals("Pack_Jar_Golden_Moth") && tag.equals("Rarity=Legendary");
        MuseumFixtureKind drawer = kind(DRAWER);
        assertTrue(MuseumSeatAccepts.takes(drawer, 0, "Pack_Jar_Ladybird"), "an open seat takes anything");
        assertTrue(MuseumSeatAccepts.takes(drawer, 1, "Pack_Jar_Queen_Meadowwing"), "by pattern");
        assertTrue(MuseumSeatAccepts.takes(drawer, 1, "Pack_Jar_Golden_Moth"), "by tag");
        assertFalse(MuseumSeatAccepts.takes(drawer, 1, "Pack_Jar_Ladybird"));
        assertTrue(MuseumSeatAccepts.takes(drawer, 7, "Pack_Jar_Ladybird"), "a seat past the list is open");
        assertTrue(MuseumSeatAccepts.takes((MuseumFixtureKind) null, 1, "Pack_Jar_Ladybird"), "an unknown kind is open");
        assertTrue(MuseumSeatAccepts.matches("Pack_Jar_*", "Pack_Jar_"));
        assertFalse(MuseumSeatAccepts.matches("Pack_Jar_*", "Other_Jar_A"));
        assertTrue(MuseumSeatAccepts.matches("*Queen*", "Pack_Jar_Queen_Meadowwing"));
        assertFalse(MuseumSeatAccepts.matches("Pack.Jar", "PackXJar"), "a dot is a dot");
    }

    @Test
    void sparesPassOverAReservedSeat() {
        MuseumFixtureKind drawer = kind(DRAWER);
        Set<Integer> used = new HashSet<>();
        // Today's rule (no reserved seat): spare seats from the first after the bound ones, in order.
        assertEquals(0, MuseumSeatAccepts.firstFree(0, 3, used, n -> true));
        used.add(0);
        assertEquals(1, MuseumSeatAccepts.firstFree(0, 3, used, n -> true));
        // Seat 1 is kept for queens: a ladybird goes to seat 2, a queen to seat 1.
        assertEquals(2, MuseumSeatAccepts.firstFree(0, 3, used, n -> MuseumSeatAccepts.takes(drawer, n, "Pack_Jar_Ladybird")));
        assertEquals(1, MuseumSeatAccepts.firstFree(0, 3, used, n -> MuseumSeatAccepts.takes(drawer, n, "Pack_Jar_Queen_A")));
        used.add(2);
        assertEquals(-1, MuseumSeatAccepts.firstFree(0, 3, used, n -> MuseumSeatAccepts.takes(drawer, n, "Pack_Jar_Ladybird")), "no seat left for it");
    }

    @Test
    void thePressRefusesOnlyWhatAReservedSeatKeepsOut() {
        MuseumFixtureKind drawer = kind(DRAWER);
        MuseumSeat ladybird = new MuseumSeat("r", "d", null, 0, "w", "Pack_Jar_Ladybird", List.of(), null, "item", 0, 0, 0, 0f, 0);
        MuseumSeat kept = new MuseumSeat("r", "d", null, 1, "w", null, List.of(), null, "item", 0, 0, 0, 0f, 0);
        MuseumMount mount = new MuseumMount("r", "d", "w", 0, 0, 0, "pack_drawer", "south", List.of(new int[] {0, 0, 0}), List.of(), 1, null, null,
            List.of(ladybird, kept));
        assertFalse(MuseumDonations.keptFrom(drawer, mount, "Pack_Jar_Ladybird"), "its own seat is here");
        assertTrue(MuseumDonations.keptFrom(drawer, mount, "Pack_Jar_Beetle"), "the kept seat refuses it");
        assertFalse(MuseumDonations.keptFrom(drawer, mount, "Pack_Jar_Queen_A"), "the kept seat would take it");
        MuseumFixtureKind open = kind("{\"schema\":1,\"kind\":\"pack_drawer\",\"block\":\"Pack_Drawer\",\"show\":\"item\",\"seats\":[[0,0.5,0],[1,0.5,0]]}");
        assertFalse(MuseumDonations.keptFrom(open, mount, "Pack_Jar_Beetle"), "no reserved seat: today's wrong mount line");
    }
}
