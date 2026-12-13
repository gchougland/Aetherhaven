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

    // ------------------------------------------------------------------------------------ set pieces (Museum 2)

    private static final class FakeFacts implements MuseumFixturePolicy.Facts {
        int museumShown;
        int museumTotal = 100;
        final Map<String, int[]> wings = new HashMap<>();
        final java.util.Set<String> complete = new java.util.HashSet<>();
        final java.util.Set<String> sets = new java.util.HashSet<>();
        final java.util.Set<String> mounts = new java.util.HashSet<>();
        final Map<String, Integer> habitats = new HashMap<>();
        final java.util.Set<String> shown = new java.util.HashSet<>();

        public int museumShown() { return museumShown; }
        public int museumTotal() { return museumTotal; }
        public int wingShown(String w) { return wings.getOrDefault(w, new int[] {0, 0})[0]; }
        public int wingTotal(String w) { return wings.getOrDefault(w, new int[] {0, 0})[1]; }
        public boolean wingComplete(String w) { return complete.contains(w); }
        public boolean setComplete(String w, String s) { return sets.contains(w + ":" + s); }
        public boolean mountComplete(String r, String m) { return mounts.contains(r + "/" + m); }
        public int habitatCount(String r, String h) { return habitats.getOrDefault(r + "/" + h, 0); }
        public boolean shown(String w, String i) { return shown.contains(w + ":" + i); }
        final java.util.Set<String> bosses = new java.util.HashSet<>();
        public boolean bossDefeated(String b) { return bosses.contains(b); }
    }

    private static List<MuseumFixturePolicy.ReadPiece> parse(String json, List<String> refusals) {
        return MuseumFixturePolicy.parseSetPieces(new StringReader(json), "test.json", refusals);
    }

    private static MuseumFixturePolicy.ReadPiece one(String json) {
        List<String> refusals = new ArrayList<>();
        List<MuseumFixturePolicy.ReadPiece> read = parse(json, refusals);
        assertEquals(List.of(), refusals);
        assertEquals(1, read.size());
        return read.get(0);
    }

    private static int stageOf(MuseumFixturePolicy.ReadPiece read, String room, String wing, FakeFacts facts) {
        return MuseumFixturePolicy.stage(read.piece().when(), read.stages(), room, wing, facts);
    }

    @Test
    void aBossStatueStandsOnceTheTownHasDefeatedThatBoss() {
        FakeFacts f = new FakeFacts();
        MuseumFixturePolicy.ReadPiece statue = one("{\"id\":\"b\",\"room\":\"r\",\"when\":{\"bossDefeated\":\"Goblin_Gobliterator\"},"
            + "\"specimen\":{\"model\":\"M\",\"x\":7.5,\"y\":2,\"z\":6.5,\"posed\":true}}");
        assertTrue(statue.piece().specimen().posed());
        assertEquals(0, stageOf(statue, "r", "breach", f));
        f.bosses.add("Other_Boss");
        assertEquals(0, stageOf(statue, "r", "breach", f), "another boss does not raise it");
        f.bosses.add("Goblin_Gobliterator");
        assertEquals(1, stageOf(statue, "r", "breach", f));
        List<String> refusals = new ArrayList<>();
        parse("{\"id\":\"x\",\"room\":\"r\",\"when\":{\"bossDefeated\":\" \"},\"cell\":[1,1,1],\"blocks\":[\"X\"]}", refusals);
        assertFalse(refusals.isEmpty(), "a blank boss id is refused");
    }

    @Test
    void aBossStatueMayNameSeveralRolesAndStandsForAnyOfThem() {
        FakeFacts f = new FakeFacts();
        MuseumFixturePolicy.ReadPiece statue = one("{\"id\":\"b\",\"room\":\"r\",\"when\":{\"bossDefeated\":[\"Heart\",\"Heart_Hard\"]},"
            + "\"specimen\":{\"model\":\"M\",\"x\":7.5,\"y\":2,\"z\":6.5}}");
        assertEquals(List.of("Heart", "Heart_Hard"), MuseumSetPiece.bossIds(statue.piece().when().bossDefeated()));
        assertTrue(MuseumBossDefeats.tracked("Heart_Hard", List.of(statue.piece())));
        assertFalse(MuseumBossDefeats.tracked("Heart_Easy", List.of(statue.piece())));
        assertEquals(0, stageOf(statue, "r", "w", f));
        f.bosses.add("Heart_Hard");
        assertEquals(1, stageOf(statue, "r", "w", f), "the hard role alone raises it");
        List<String> refusals = new ArrayList<>();
        parse("{\"id\":\"x\",\"room\":\"r\",\"when\":{\"bossDefeated\":[]},\"cell\":[1,1,1],\"blocks\":[\"X\"]}", refusals);
        assertFalse(refusals.isEmpty(), "an empty list is refused");
    }

    @Test
    void everyConditionKindCountsItsOwnThing() {
        FakeFacts f = new FakeFacts();
        MuseumFixturePolicy.ReadPiece museum = one("{\"id\":\"a\",\"room\":\"rotunda\",\"when\":{\"museumFraction\":[0.0,0.08,0.35,0.65,1.0]},\"cell\":[8,2,8],\"blocks\":[\"B1\",\"B2\",\"B3\",\"B4\",\"B5\"]}");
        assertEquals(1, stageOf(museum, "rotunda", null, f), "0.0 stands from the first visit");
        f.museumShown = 8;
        assertEquals(2, stageOf(museum, "rotunda", null, f));
        f.museumShown = 99;
        assertEquals(4, stageOf(museum, "rotunda", null, f), "1.0 never by rounding");
        f.museumShown = 100;
        assertEquals(5, stageOf(museum, "rotunda", null, f));

        MuseumFixturePolicy.ReadPiece wing = one("{\"id\":\"w\",\"room\":\"r\",\"when\":{\"wingFraction\":[0.5,1.0]},\"writes\":[[[1,1,1,\"S\"]],[[2,1,1,\"S\"]]]}");
        f.wings.put("relics", new int[] {6, 12});
        assertEquals(1, stageOf(wing, "r", "relics", f));
        assertEquals(0, stageOf(wing, "r", null, f), "a wing condition with no wing gives nothing");
        f.wings.put("relics", new int[] {12, 12});
        assertEquals(2, stageOf(wing, "r", "relics", f));

        MuseumFixturePolicy.ReadPiece complete = one("{\"id\":\"c\",\"room\":\"*\",\"sticky\":false,\"when\":{\"wingComplete\":\"*\"},\"base\":\"F\",\"blocks\":[\"U\"]}");
        assertTrue(complete.scans());
        assertEquals(List.of("F", "U"), complete.family());
        assertEquals(0, stageOf(complete, "r", "relics", f));
        f.complete.add("relics");
        assertEquals(1, stageOf(complete, "r", "relics", f), "* means the room's own wing");
        MuseumFixturePolicy.ReadPiece named = one("{\"id\":\"n\",\"room\":\"r\",\"when\":{\"wingComplete\":\"angler\"},\"cell\":[1,1,1],\"blocks\":[\"X\"]}");
        assertEquals(0, stageOf(named, "r", "relics", f), "a named wing is counted, not the room's");

        MuseumFixturePolicy.ReadPiece set = one("{\"id\":\"s\",\"room\":\"r\",\"when\":{\"setComplete\":\"iron\"},\"cell\":[1,1,1],\"blocks\":[\"X\"]}");
        assertEquals(0, stageOf(set, "r", "armoury", f));
        f.sets.add("armoury:iron");
        assertEquals(1, stageOf(set, "r", "armoury", f));

        MuseumFixturePolicy.ReadPiece mount = one("{\"id\":\"m\",\"room\":\"r\",\"when\":{\"mountComplete\":\"iron_figure\"},\"cell\":[1,1,1],\"blocks\":[\"X\"]}");
        assertEquals(0, stageOf(mount, "r", "armoury", f));
        f.mounts.add("r/iron_figure");
        assertEquals(1, stageOf(mount, "r", "armoury", f));
        assertEquals(0, stageOf(mount, "other", "armoury", f), "the mount of the piece's own room");

        MuseumFixturePolicy.ReadPiece habitat = one("{\"id\":\"h\",\"room\":\"r\",\"when\":{\"habitatCount\":{\"river_pool\":[2,4,6]}},\"writes\":[[[1,1,1,\"S\"]],[[2,1,1,\"S\"]],[[3,1,1,\"S\"]]]}");
        f.habitats.put("r/river_pool", 5);
        assertEquals(2, stageOf(habitat, "r", "angler", f));
        f.habitats.put("r/river_pool", 9);
        assertEquals(3, stageOf(habitat, "r", "angler", f), "capped at the stages the piece has");

        MuseumFixturePolicy.ReadPiece all = one("{\"id\":\"l\",\"room\":\"r\",\"when\":{\"allOf\":[\"A\",\"B\"]},\"cell\":[1,1,1],\"blocks\":[\"X\"]}");
        f.shown.add("relics:A");
        assertEquals(0, stageOf(all, "r", "relics", f));
        f.shown.add("relics:B");
        assertEquals(1, stageOf(all, "r", "relics", f));
    }

    @Test
    void filesThatLieAreLeftOutWithOneLineEach() {
        List<String> refusals = new ArrayList<>();
        assertTrue(parse("{\"schema\":2,\"id\":\"x\",\"room\":\"r\",\"when\":{\"allOf\":[\"A\"]},\"cell\":[1,1,1],\"blocks\":[\"X\"]}", refusals).isEmpty());
        assertEquals("Museum: test.json is schema 2, this Aetherhaven reads up to 1; left out", refusals.get(0));
        refusals.clear();
        String twoConditions = "{\"id\":\"two\",\"room\":\"r\",\"when\":{\"allOf\":[\"A\"],\"wingComplete\":\"x\"},\"cell\":[1,1,1],\"blocks\":[\"X\"]}";
        String noCondition = "{\"id\":\"none\",\"room\":\"r\",\"when\":{},\"cell\":[1,1,1],\"blocks\":[\"X\"]}";
        String noEffect = "{\"id\":\"idle\",\"room\":\"r\",\"when\":{\"allOf\":[\"A\"]},\"blocks\":[\"X\"]}";
        String falling = "{\"id\":\"down\",\"room\":\"r\",\"when\":{\"museumFraction\":[0.5,0.2]},\"cell\":[1,1,1],\"blocks\":[\"X\",\"Y\"]}";
        String badWrite = "{\"id\":\"bad\",\"room\":\"r\",\"when\":{\"allOf\":[\"A\"]},\"writes\":[[[1,1,\"S\"]]]}";
        String everyWithCell = "{\"id\":\"every\",\"room\":\"*\",\"when\":{\"wingComplete\":\"*\"},\"cell\":[1,1,1],\"base\":\"F\",\"blocks\":[\"U\"]}";
        for (String json : List.of(twoConditions, noCondition, noEffect, falling, badWrite, everyWithCell)) {
            assertTrue(parse(json, refusals).isEmpty(), json);
        }
        assertEquals(6, refusals.size(), String.valueOf(refusals));
        assertTrue(refusals.get(0).startsWith("Museum: set piece two in test.json left out"), refusals.get(0));
        assertTrue(refusals.get(3).contains("down"), refusals.get(3));
    }

    @Test
    void severalPiecesInOneFileAndTheDefaults() {
        List<String> refusals = new ArrayList<>();
        List<MuseumFixturePolicy.ReadPiece> read = parse("{\"schema\":1,\"setPieces\":["
            + "{\"id\":\"a\",\"room\":\"r\",\"when\":{\"allOf\":[\"A\"]},\"cell\":[1,1,1],\"blocks\":[\"X\"]},"
            + "{\"id\":\"b\",\"room\":\"r\",\"sticky\":false,\"when\":{\"allOf\":[\"A\"]},\"specimen\":{\"model\":\"Bear\",\"x\":1,\"y\":2,\"z\":3}}]}", refusals);
        assertEquals(List.of(), refusals);
        assertEquals(2, read.size());
        assertTrue(read.get(0).piece().sticky(), "sticky unless the file says not");
        assertFalse(read.get(1).piece().sticky());
        assertEquals(1, read.get(1).stages());
        assertEquals("Bear", read.get(1).piece().specimen().model());
    }

    @Test
    void stickyStagesNeverGoDownAndEveryStageCrossedIsOneEvent() {
        assertEquals(3, MuseumFixturePolicy.shownStage(true, 1, 3));
        assertEquals(1, MuseumFixturePolicy.shownStage(false, 1, 3));
        assertEquals(4, MuseumFixturePolicy.shownStage(true, 4, 3));
        assertEquals(List.of(2, 3, 4), MuseumFixturePolicy.crossed(1, 4));
        assertEquals(List.of(), MuseumFixturePolicy.crossed(3, 3));
        assertEquals(List.of(1), MuseumFixturePolicy.crossed(0, 1));
    }

    @Test
    void theShippedCorePiecesReadAndTheFossilKeepsItsThresholds() throws Exception {
        List<String> refusals = new ArrayList<>();
        Map<String, MuseumFixturePolicy.ReadPiece> byId = new HashMap<>();
        for (String name : List.of("core_fossil", "core_banners", "core_signs", "core_count", "core_breach_hall__statue")) {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream("Server/Aetherhaven/Museum/SetPieces/" + name + ".json")) {
                assertNotNull(in, name);
                for (MuseumFixturePolicy.ReadPiece piece : MuseumFixturePolicy.parseSetPieces(new InputStreamReader(in, StandardCharsets.UTF_8), name, refusals)) {
                    byId.put(piece.piece().id(), piece);
                }
            }
        }
        assertEquals(List.of(), refusals);
        assertEquals(5, byId.size());
        MuseumFixturePolicy.ReadPiece fossil = byId.get("core_fossil");
        FakeFacts f = new FakeFacts();
        f.museumTotal = 124;
        // The new piece gives the same stage as the first museum's rule for every count.
        for (int shown = 0; shown <= 124; shown++) {
            f.museumShown = shown;
            assertEquals(MuseumFixturePolicy.stage(shown, 124, T), stageOf(fossil, "rotunda", null, f), "at " + shown);
        }
        assertEquals(MuseumFixturePolicy.fossilBlock(1), fossil.piece().blocks().get(0));
        MuseumFixturePolicy.ReadPiece count = byId.get("core_count");
        f.museumTotal = 284;
        f.museumShown = 100;
        assertEquals(3, stageOf(count, "rotunda", null, f), "0.35 is the Count's third step, as the letters expect");
        assertTrue(byId.get("core_banners").scans() && !byId.get("core_banners").piece().sticky());
        assertTrue(byId.get("core_signs").scans() && byId.get("core_signs").piece().sticky());
        MuseumFixturePolicy.ReadPiece statue = byId.get("core_breach_hall__statue");
        assertTrue(statue.piece().specimen().posed() && statue.piece().sticky());
        assertEquals(0, stageOf(statue, "core_breach_hall", "breach", f));
        f.bosses.add("Goblin_Gobliterator");
        assertEquals(1, stageOf(statue, "core_breach_hall", "breach", f), "the Gobliterator's memory id raises the statue");
    }
}