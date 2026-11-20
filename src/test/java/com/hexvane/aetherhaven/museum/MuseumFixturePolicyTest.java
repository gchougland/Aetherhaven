package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class MuseumFixturePolicyTest {
    private static final List<Double> T = List.of(0.08, 0.35, 0.65);

    private static MuseumWing wing(String id, int size) {
        List<MuseumWing.Exhibit> exhibits = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            exhibits.add(new MuseumWing.Exhibit(id + "_" + i, null));
        }
        return new MuseumWing(id, 1, "name", "description", id + "_0", exhibits, List.of());
    }

    @Test
    void theEmptyMountStandsFromTheFirstVisitAndTheWholeCreatureOnlyWhenEverythingIsShown() {
        assertEquals(1, MuseumFixturePolicy.stage(0, 124, T));
        assertEquals(1, MuseumFixturePolicy.stage(9, 124, T));
        assertEquals(2, MuseumFixturePolicy.stage(10, 124, T));
        assertEquals(2, MuseumFixturePolicy.stage(43, 124, T));
        assertEquals(3, MuseumFixturePolicy.stage(44, 124, T));
        assertEquals(4, MuseumFixturePolicy.stage(81, 124, T));
        assertEquals(4, MuseumFixturePolicy.stage(123, 124, T));
        assertEquals(5, MuseumFixturePolicy.stage(124, 124, T));
        assertEquals(1, MuseumFixturePolicy.stage(0, 0, T));
        // A threshold of 1.0 in a broken file could never give stage 5 by rounding: stage 5 is "all", nothing else.
        assertEquals(4, MuseumFixturePolicy.stage(999, 1000, List.of(0.1, 0.2, 0.3)));
    }

    @Test
    void stagesNeverGoBackwardsAsTheCollectionGrowsAndAPackThatAddsAWingKeepsThemInStep() {
        for (int total : new int[] {12, 124, 160, 500}) {
            int last = 1;
            for (int shown = 0; shown <= total; shown++) {
                int stage = MuseumFixturePolicy.stage(shown, total, T);
                assertTrue(stage >= last && stage - last <= 1 || total < 20, "total " + total + " shown " + shown);
                assertTrue(stage >= last);
                last = stage;
            }
            assertEquals(5, last);
        }
        // Twelve relics by hand reach stage 2 in the shipped catalog of 124.
        assertTrue(MuseumFixturePolicy.neededFor(2, 124, T) <= 12);
    }

    @Test
    void theThresholdsFileIsReadAndABrokenOneFallsBackToTheDefaults() throws Exception {
        assertEquals(List.of(0.1, 0.4, 0.7), MuseumFixturePolicy.parseThresholds(new StringReader("{\"fossil\":{\"stageThresholds\":[0.1,0.4,0.7]}}")));
        assertEquals(MuseumFixturePolicy.DEFAULT_THRESHOLDS, MuseumFixturePolicy.parseThresholds(new StringReader("{\"fossil\":{\"stageThresholds\":[0.4,0.1,0.7]}}")));
        assertEquals(MuseumFixturePolicy.DEFAULT_THRESHOLDS, MuseumFixturePolicy.parseThresholds(new StringReader("{\"fossil\":{\"stageThresholds\":[0.1,0.4,1.0]}}")));
        assertEquals(MuseumFixturePolicy.DEFAULT_THRESHOLDS, MuseumFixturePolicy.parseThresholds(new StringReader("{\"fossil\":{\"stageThresholds\":[0.1]}}")));
        assertEquals(MuseumFixturePolicy.DEFAULT_THRESHOLDS, MuseumFixturePolicy.parseThresholds(new StringReader("not json")));
        assertEquals(MuseumFixturePolicy.DEFAULT_THRESHOLDS, MuseumFixturePolicy.parseThresholds(null));
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MuseumFixtures.CONFIG)) {
            assertNotNull(in, "the shipped fixtures.json");
            assertEquals(T, MuseumFixturePolicy.parseThresholds(new InputStreamReader(in, StandardCharsets.UTF_8)));
        }
    }

    @Test
    void fossilBlockNamesRoundTripAndEachRaisedStageHasItsWords() throws Exception {
        for (int stage = 1; stage <= 5; stage++) {
            assertEquals(stage, MuseumFixturePolicy.stageOf(MuseumFixturePolicy.fossilBlock(stage)));
        }
        assertEquals(0, MuseumFixturePolicy.stageOf("Aetherhaven_Museum_Plinth"));
        assertEquals(0, MuseumFixturePolicy.stageOf("Aetherhaven_Museum_Fossil_Stage_9"));
        assertEquals(0, MuseumFixturePolicy.stageOf(null));
        String lang;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("Server/Languages/en-US/aetherhaven_museum_fixtures.lang")) {
            assertNotNull(in);
            lang = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (int stage = 2; stage <= 5; stage++) {
            String log = MuseumFixturePolicy.logKey(stage).substring(MuseumFixturePolicy.LANG.length());
            String chat = MuseumFixturePolicy.chatKey(stage).substring(MuseumFixturePolicy.LANG.length());
            assertTrue(lang.contains("\n" + log + "=") || lang.startsWith(log + "="), log);
            assertTrue(lang.contains("\n" + chat + "=") || lang.startsWith(chat + "="), chat);
        }
        for (int stage = 2; stage <= 5; stage++) {
            assertTrue(new java.io.File("src/main/resources/Server/Item/Items/Aetherhaven/" + MuseumFixturePolicy.fossilBlock(stage) + ".json").isFile());
        }
    }

    @Test
    void wantCountsAgainstTheCatalogSoAWingThatGainedAnExhibitFurlsAgain() {
        MuseumWing relics = wing("relics", 3);
        MuseumWing shells = wing("shells", 2);
        MuseumCatalog catalog = new MuseumCatalog(List.of(relics, shells), id -> true);
        TownMuseum museum = new TownMuseum();
        assertEquals(1, MuseumFixtures.want(museum, catalog).stage());
        assertEquals(1, MuseumFixtures.want(null, catalog).stage());
        for (MuseumWing.Exhibit exhibit : relics.exhibits()) {
            MuseumPolicy.record(museum, relics, exhibit.itemId(), "Mira", "u", 1L);
        }
        museum.wing("relics").markCompleted();
        MuseumFixtures.Want want = MuseumFixtures.want(museum, catalog);
        assertEquals(3, want.shown());
        assertEquals(5, want.total());
        assertEquals(java.util.Set.of("relics"), want.completeWings());
        // The pack adds an exhibit to the relics file: the stored completed flag stays, the banners must furl.
        MuseumWing grown = wing("relics", 4);
        MuseumFixtures.Want after = MuseumFixtures.want(museum, new MuseumCatalog(List.of(grown, shells), id -> true));
        assertTrue(after.completeWings().isEmpty());
        for (MuseumWing.Exhibit exhibit : shells.exhibits()) {
            MuseumPolicy.record(museum, shells, exhibit.itemId(), "Mira", "u", 1L);
        }
        assertEquals(5, MuseumFixtures.want(museum, catalog).stage());
    }

    @Test
    void standsRightNeedsEveryCellAndNoStrayFixture() {
        Map<String, MuseumFixturePolicy.Seen> world = new HashMap<>();
        List<MuseumFixturePolicy.Cell> cells = List.of(new MuseumFixturePolicy.Cell(0, 0, 0, 0), new MuseumFixturePolicy.Cell(0, 1, 0, 1024));
        List<MuseumFixturePolicy.Cell> scan = new ArrayList<>(cells);
        scan.add(new MuseumFixturePolicy.Cell(0, 2, 0, 2048));
        MuseumFixturePolicy.Reader3 reader = (x, y, z) -> world.getOrDefault(x + "," + y + "," + z, new MuseumFixturePolicy.Seen(null, 0, 0));
        java.util.function.Predicate<String> family = id -> id.startsWith("B_");
        assertFalse(MuseumFixturePolicy.standsRight("B_Up", 3, cells, scan, family, reader));
        world.put("0,0,0", new MuseumFixturePolicy.Seen("B_Up", 3, 0));
        assertFalse(MuseumFixturePolicy.standsRight("B_Up", 3, cells, scan, family, reader));
        world.put("0,1,0", new MuseumFixturePolicy.Seen("B_Up", 3, 1024));
        assertTrue(MuseumFixturePolicy.standsRight("B_Up", 3, cells, scan, family, reader));
        world.put("0,2,0", new MuseumFixturePolicy.Seen("B_Down", 3, 2048));
        assertFalse(MuseumFixturePolicy.standsRight("B_Up", 3, cells, scan, family, reader), "a stray cell of the old block");
        world.put("0,2,0", new MuseumFixturePolicy.Seen("Lantern", 0, 0));
        assertTrue(MuseumFixturePolicy.standsRight("B_Up", 3, cells, scan, family, reader), "other blocks are not ours");
        world.put("0,1,0", new MuseumFixturePolicy.Seen("B_Up", 0, 1024));
        assertFalse(MuseumFixturePolicy.standsRight("B_Up", 3, cells, scan, family, reader), "a wrong turn");
        assertFalse(MuseumFixturePolicy.standsRight("B_Up", 3, cells, scan, family, (x, y, z) -> null), "unloaded is not right");
    }

    @Test
    void aStalePassThatReadTheRecordBeforeANewerOneWritesNothingAndTownsDoNotMeet() {
        MuseumFixturePolicy.PassOrder order = new MuseumFixturePolicy.PassOrder();
        java.util.UUID town = java.util.UUID.randomUUID();
        java.util.UUID other = java.util.UUID.randomUUID();
        long refreshRead = order.ticket();
        long donationRead = order.ticket();
        assertTrue(donationRead > refreshRead, "tickets follow the order of the record reads");
        assertTrue(order.admit(town, donationRead), "the newer read applies first");
        assertFalse(order.admit(town, refreshRead), "the older read, arriving after it, must not undo it");
        assertTrue(order.admit(town, donationRead), "the same read again is harmless");
        assertTrue(order.admit(other, refreshRead), "another town's room is not held back");
        long later = order.ticket();
        assertTrue(order.admit(town, later), "a newer read still applies");
        assertFalse(order.admit(town, donationRead), "and older ones stay out");
    }
}
