package com.hexvane.aetherhaven.landmark.recognise;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkTestAccess;
import com.hexvane.aetherhaven.landmark.LandmarkTypeCatalog;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The fingerprint matcher over the real vanilla prefab files of the installed pre-release game: every ruin at every
 * rotation, damage, other quartzite structures, half loaded worlds and the refusal when there is no clear winner.
 */
@Tag("curiosities")
class RuinMatcherTest {
    /** The outcome of running the whole pipeline over a test world. */
    private record Run(List<RuinMatcher.Hypothesis> hypotheses, List<RuinMatcher.Scored> scored, List<RuinMatcher.Decision> decisions) {
        List<RuinMatcher.Decision> accepted() {
            return decisions.stream().filter(d -> d.verdict() == RuinMatcher.Verdict.ACCEPT).toList();
        }

        double best() {
            return scored.stream().mapToDouble(RuinMatcher.Scored::score).max().orElse(0);
        }
    }

    private static List<RuinMatcher.Bound> bind(RuinTestWorld world) throws Exception {
        List<RuinMatcher.Bound> out = new ArrayList<>();
        for (String v : RuinTestWorld.VARIANTS) {
            out.add(new RuinMatcher.Bound(RuinTestWorld.fingerprint(v), RuinTestWorld.footprint(v), world::id));
        }
        return out;
    }

    private static Run run(RuinTestWorld world, List<RuinMatcher.Bound> ruins) {
        int[] observed = world.observe(ruins);
        // Cast the votes in small slices, as the server does, to prove a sliced vote gives the same answer.
        RuinMatcher.Vote vote = new RuinMatcher.Vote(ruins, observed, observed.length / 4);
        int slices = 0;
        while (!vote.step(5_000)) {
            slices++;
            assertTrue(slices < 1_000_000, "the vote never finished");
        }
        List<RuinMatcher.Hypothesis> hypotheses = vote.hypotheses();
        List<RuinMatcher.Scored> scored = new ArrayList<>();
        for (RuinMatcher.Hypothesis h : hypotheses) {
            scored.add(RuinMatcher.score(h, world));
        }
        return new Run(hypotheses, scored, RuinMatcher.decide(scored));
    }

    private static ZipFile game() throws Exception {
        Assumptions.assumeTrue(RuinTestWorld.installed(), "the pre-release game is not installed");
        return new ZipFile(RuinTestWorld.assets().toFile());
    }

    private static List<RuinMatcher.Bound> bindAll(RuinFingerprintCatalog catalog, LandmarkTypeCatalog types, RuinTestWorld world) {
        return catalog.all().stream().map(f -> new RuinMatcher.Bound(f, types.byId(f.typeId()).footprint(), world::id)).toList();
    }

    @Test
    void allMageTowersMatchTheOriginalWithReachableStandardFootingsAtEveryRotation() throws Exception {
        var types = LandmarkTestAccess.shippedCatalog();
        var towers = types.all().stream().filter(type -> type.hasTag("mage_tower")).toList();
        assertEquals(14, towers.size());
        var catalog = RuinFingerprintCatalog.loadClasspath(getClass().getClassLoader());
        try (ZipFile zip = game()) {
            for (var tower : towers) {
                String path = "Server/Prefabs/" + tower.prefabs().getFirst().replace('.', '/') + ".prefab.json";
                var prefab = RuinTestWorld.prefab(zip, path);
                try (var reader = new java.io.InputStreamReader(zip.getInputStream(zip.getEntry(path)), StandardCharsets.UTF_8)) {
                    var source = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                    var guardians = new ArrayList<>(tower.guardians());
                    for (var entity : source.getAsJsonArray("entities")) {
                        var c = entity.getAsJsonObject().getAsJsonObject("Components");
                        String marker = c.getAsJsonObject("SpawnMarkerComponent").get("SpawnMarker").getAsString();
                        if (Set.of("Kweebec", "Eel_Moray", "Snake_Rattle").contains(marker)) continue;
                        var pos = c.getAsJsonObject("Transform").getAsJsonObject("Position");
                        double x = pos.get("X").getAsDouble() - source.get("anchorX").getAsInt();
                        double y = pos.get("Y").getAsDouble() - source.get("anchorY").getAsInt();
                        double z = pos.get("Z").getAsDouble() - source.get("anchorZ").getAsInt();
                        var slot = guardians.stream().filter(g -> marker.equals(g.marker())
                            && Math.abs(g.x() - x) < .001 && Math.abs(g.y() - y) < .001 && Math.abs(g.z() - z) < .001)
                            .findFirst().orElseThrow(() -> new AssertionError("Missing native guardian " + marker + " in " + path));
                        guardians.remove(slot);
                    }
                    assertTrue(guardians.isEmpty(), path);
                }
                for (int rotation = 0; rotation < 4; rotation++) {
                    var world = new RuinTestWorld();
                    var fixtures = bindAll(catalog, types, world);
                    world.paste(null, prefab, -18, 119, 39, rotation, 0);
                    var accepted = run(world, fixtures).accepted();
                    assertEquals(1, accepted.size(), path + " rotation " + rotation);
                    var h = accepted.getFirst().scored().hypothesis();
                    assertEquals(tower.id(), h.typeId(), path);
                    var placement = new LandmarkRotation.Placement(h.x(), h.y(), h.z(), h.rotation());
                    assertEquals(new LandmarkRotation.Placement(-18, 119, 39, rotation), placement);
                    var flag = SocketPlanner.plan(tower.sockets(), placement, h.ruin().fingerprint()::avoidsColumn,
                        LandmarkSockets.BLOCK_ID, world);
                    var expected = LandmarkRotation.socketInWorld(tower.sockets().getFirst(), placement);
                    assertEquals(SocketPlanner.Kind.PLACE, flag.kind());
                    assertEquals(List.of(expected[0], expected[1], expected[2]), List.of(flag.x(), flag.y(), flag.z()), path);
                }
            }
        }
    }

    @Test
    void everyKweebecVillageHasOnePurchasableStandardAtEveryRotation() throws Exception {
        var types = LandmarkTestAccess.shippedCatalog();
        var villages = types.all().stream().filter(type -> type.hasTag("kweebec")).toList();
        assertEquals(14, villages.size());
        var catalog = RuinFingerprintCatalog.loadClasspath(getClass().getClassLoader());
        try (ZipFile zip = game()) {
            for (var type : villages) {
                String path = "Server/Prefabs/" + type.prefabs().getFirst().replace('.', '/') + ".prefab.json";
                var prefab = RuinTestWorld.prefab(zip, path);
                for (int rotation = 0; rotation < 4; rotation++) {
                    var world = new RuinTestWorld();
                    var ruins = bindAll(catalog, types, world);
                    world.paste(null, prefab, -18, 119, 39, rotation, 0);
                    var accepted = run(world, ruins).accepted();
                    assertEquals(1, accepted.size(), path);
                    var found = accepted.getFirst().scored().hypothesis();
                    assertEquals(type.id(), found.typeId(), path);
                    var at = new LandmarkRotation.Placement(found.x(), found.y(), found.z(), found.rotation());
                    assertEquals(new LandmarkRotation.Placement(-18, 119, 39, rotation), at, path);
                    var socket = SocketPlanner.plan(type.sockets(), at, found.ruin().fingerprint()::avoidsColumn,
                        LandmarkSockets.BLOCK_ID, world);
                    assertEquals(SocketPlanner.Kind.PLACE, socket.kind(), path);
                    assertEquals(0, socket.socketIndex(), path);
                }
            }
            for (String folder : List.of("Npc/Kweebec/Oak/Houses_Small/", "Npc/Kweebec/Redwood/Small_Plot/House/",
                "Orbis/NPC/Kweebec/Building_Medium/")) {
                String entry = zip.stream().map(ZipEntry::getName)
                    .filter(name -> name.startsWith("Server/Prefabs/" + folder) && name.endsWith(".prefab.json"))
                    .findFirst().orElseThrow();
                var world = new RuinTestWorld();
                var ruins = bindAll(catalog, types, world);
                world.paste(null, RuinTestWorld.prefab(zip, entry), 0, 100, 0, 0, 0);
                assertTrue(run(world, ruins).accepted().isEmpty(), "An isolated dwelling cannot be purchased as a village: " + entry);
            }
        }
    }

    @Test
    void occupiedDesertSettlementsAndWorkingTempleEntrancesAreRecoveredFromSavedBlocks() throws Exception {
        String templeDir = "Monuments/Unique/Temple/Portal/";
        String feranDir = "Npc/Feran/Tier";
        var sources = new java.util.LinkedHashMap<String, String>();
        for (String biome : List.of("Grasslands", "Grasslands_Spawn", "Drylands", "Snowlands", "Firelands")) {
            sources.put(templeDir + biome + "/", "forgotten_temple_" + biome.replace("_Spawn", "").toLowerCase(Locale.ROOT));
        }
        for (int tier = 1; tier <= 3; tier++) {
            sources.put(feranDir + tier + "/Chieftain/", "feran_settlement_tier" + tier);
        }
        try (ZipFile zip = game()) {
            var catalog = RuinFingerprintCatalog.loadClasspath(getClass().getClassLoader());
            var types = LandmarkTestAccess.shippedCatalog();
            for (var source : sources.entrySet()) {
                String name = zip.stream().map(ZipEntry::getName)
                    .filter(p -> p.startsWith("Server/Prefabs/" + source.getKey()) && p.endsWith(".prefab.json"))
                    .findFirst().orElseThrow();
                var prefab = RuinTestWorld.prefab(zip, name);
                for (int rotation = 0; rotation < 4; rotation++) {
                    var world = new RuinTestWorld();
                    var fixtures = bindAll(catalog, types, world);
                    world.paste(null, prefab, -17, 111, 38, rotation, 0);
                    var accepted = run(world, fixtures).accepted();
                    assertEquals(1, accepted.size(), name + " rotation " + rotation);
                    var h = accepted.getFirst().scored().hypothesis();
                    assertEquals("aetherhaven:" + source.getValue(), h.typeId());
                    assertEquals(List.of(-17, 111, 38, rotation), List.of(h.x(), h.y(), h.z(), h.rotation()), name);
                    var placement = new LandmarkRotation.Placement(h.x(), h.y(), h.z(), h.rotation());
                    var flag = SocketPlanner.plan(types.byId(h.typeId()).sockets(), placement,
                        h.ruin().fingerprint()::avoidsColumn, LandmarkSockets.BLOCK_ID, world);
                    assertEquals(SocketPlanner.Kind.PLACE, flag.kind(), name);
                    assertEquals(0, flag.socketIndex(), "first-choice flag footing at " + name);
                }
            }
            for (String prefix : List.of("Monuments/Story/Forgotten_temple/Grasslands/", "Npc/Feran/Tier2/Hut/")) {
                String name = zip.stream().map(ZipEntry::getName)
                    .filter(p -> p.startsWith("Server/Prefabs/" + prefix) && p.endsWith(".prefab.json")).findFirst().orElseThrow();
                var world = new RuinTestWorld();
                var fixtures = bindAll(catalog, types, world);
                world.paste(null, RuinTestWorld.prefab(zip, name), 0, 100, 0, 0, 0);
                assertTrue(run(world, fixtures).accepted().isEmpty(), name);
            }
        }
    }

    @Test
    void theShippedFingerprintsLoadAndAreSound() throws Exception {
        RuinFingerprintCatalog catalog = RuinFingerprintCatalog.loadClasspath(getClass().getClassLoader());
        assertEquals(4, catalog.all().stream().filter(f -> f.typeId().startsWith("aetherhaven:quartzite_outpost_")).count());
        for (String v : RuinTestWorld.VARIANTS) {
            RuinFingerprint f = catalog.byType("aetherhaven:quartzite_outpost_" + v);
            assertNotNull(f, v);
            assertEquals("aetherhaven:quartzite_outpost_" + v, RuinTestWorld.typeFile(v).get("id").getAsString());
            assertTrue(f.size() >= 400, v + " has " + f.size() + " cells");
            assertEquals(32, f.keyCount(), v + " votes with 32 cells");
            assertEquals(Math.max(8, (int) Math.ceil(0.4 * f.keyCount())), f.minVotes());
            assertEquals(List.of("Rock_Quartzite"), f.mass());
            assertTrue(f.avoidColumnCount() >= 90, v + " lists " + f.avoidColumnCount() + " dirt path columns");
            assertEquals(0.75, f.minScore(), 1e-9);
            assertEquals(0.25, f.margin(), 1e-9);
            LandmarkBox box = RuinTestWorld.footprint(v);
            for (int i = 0; i < f.size(); i++) {
                assertTrue(box.contains(f.localX(i), f.localY(i), f.localZ(i)), v + " cell outside the footprint");
                // Fingerprint cells stay off the columns the dirt path child can pave, and hold worked blocks only.
                assertFalse(f.avoidsColumn(f.localX(i), f.localZ(i)), v + " fingerprint cell on a dirt path column");
                String name = f.paletteName(f.paletteOf(i));
                assertTrue(name.startsWith("Rock_") || name.startsWith("Wood_Softwood_Planks"), name);
                assertFalse(name.equals("Rock_Quartzite") || name.startsWith("*"), name);
                // A block the generator may leave out never votes; only worked quartzite does.
                assertFalse(f.isKey(f.paletteOf(i)) && f.isSoft(f.paletteOf(i)), name);
                assertEquals(name.equals("Rock_Quartzite_Brick"), f.isKey(f.paletteOf(i)), name);
            }
            for (var socket : RuinTestWorld.sockets(v)) {
                assertFalse(f.avoidsColumn(socket.localX(), socket.localZ()), v + " socket on a dirt path column");
                assertTrue(box.contains(socket.localX(), socket.localY(), socket.localZ()), v + " socket outside the footprint");
            }
            assertEquals(2, RuinTestWorld.sockets(v).size(), v + " needs a first choice and a fallback");
        }
    }

    /** The soft blocks of each fingerprint are exactly the ones the game's own block mask writes only into air. */
    @Test
    void softBlocksAreTheOnesTheGeneratorsMaskHoldsBack() throws Exception {
        try (ZipFile zip = game()) {
            Set<String> masked = RuinTestWorld.mask(zip).get(0);
            for (String v : RuinTestWorld.VARIANTS) {
                RuinFingerprint f = RuinTestWorld.fingerprint(v);
                for (int p = 0; p < f.paletteSize(); p++) {
                    assertEquals(masked.contains(f.paletteName(p)), f.isSoft(p), v + " " + f.paletteName(p));
                }
            }
        }
    }

    /**
     * A ruin dug into a hillside: the ground is solid rock up to some height on one side before the paste, and the
     * paste holds the masked blocks back wherever rock already is, as the generator does. Still an exact match.
     */
    @Test
    void aRuinDugIntoAHillsideIsRecognisedExactly() throws Exception {
        try (ZipFile zip = game()) {
            List<Set<String>> mask = RuinTestWorld.mask(zip);
            StringBuilder table = new StringBuilder();
            for (String v : RuinTestWorld.VARIANTS) {
                for (int rotation = 0; rotation < 4; rotation++) {
                    for (int hill : new int[] {4, 9, 30}) {
                        RuinTestWorld world = new RuinTestWorld();
                        List<RuinMatcher.Bound> ruins = bind(world);
                        int ox = 77;
                        int oy = 120;
                        int oz = -3000;
                        LandmarkBox box = RuinTestWorld.footprint(v).placed(ox, oy, oz, rotation);
                        // A slope rising to the east: rock up to `hill` blocks above the ruin's ground at the east edge.
                        for (int x = box.minX(); x <= box.maxX(); x++) {
                            int top = oy - 2 + (hill * (x - box.minX())) / Math.max(1, box.maxX() - box.minX());
                            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                                for (int y = box.minY(); y <= Math.min(top, box.maxY()); y++) {
                                    world.set(x, y, z, y == top ? "Soil_Grass" : "Rock_Stone");
                                }
                            }
                        }
                        world.paste(zip, RuinTestWorld.ruin(zip, v), ox, oy, oz, rotation, 0, mask);
                        Run run = run(world, ruins);
                        assertEquals(1, run.accepted().size(), v + " at " + rotation + " hill " + hill + ": " + run.decisions());
                        RuinMatcher.Decision d = run.accepted().get(0);
                        RuinMatcher.Hypothesis h = d.scored().hypothesis();
                        assertEquals("aetherhaven:quartzite_outpost_" + v, h.typeId());
                        assertEquals(rotation, h.rotation());
                        assertEquals(ox, h.x());
                        assertEquals(oy, h.y());
                        assertEquals(oz, h.z());
                        assertEquals(d.scored().total(), d.scored().matched(), v + ": every cell that counts matches");
                        if (rotation == 0) {
                            table.append(String.format(Locale.ROOT, "%s under a hill of %d: %d cells buried and left out, %d of %d match%n",
                                v, hill, d.scored().buried(), d.scored().matched(), d.scored().total()));
                        }
                        if (hill == 30) {
                            assertTrue(d.scored().buried() > 20, v + " should have buried cells under a tall hill");
                        }
                    }
                }
            }
            System.out.print(table);
        }
    }

    @Test
    void everyRuinAtEveryRotationIsRecognisedExactly() throws Exception {
        try (ZipFile zip = game()) {
            StringBuilder table = new StringBuilder();
            for (String v : RuinTestWorld.VARIANTS) {
                for (int rotation = 0; rotation < 4; rotation++) {
                    for (int lift : new int[] {0, 2}) {
                        RuinTestWorld world = new RuinTestWorld();
                        List<RuinMatcher.Bound> ruins = bind(world);
                        int ox = -317 + 1000 * rotation;
                        int oy = 118;
                        int oz = 2048 - 37 * rotation;
                        world.paste(zip, RuinTestWorld.ruin(zip, v), ox, oy, oz, rotation, lift);
                        Run run = run(world, ruins);
                        List<RuinMatcher.Decision> accepted = run.accepted();
                        assertEquals(1, accepted.size(), v + " at " + rotation + ": " + run.decisions());
                        RuinMatcher.Decision d = accepted.get(0);
                        RuinMatcher.Hypothesis h = d.scored().hypothesis();
                        assertEquals("aetherhaven:quartzite_outpost_" + v, h.typeId());
                        assertEquals(rotation, h.rotation(), v);
                        assertEquals(ox, h.x());
                        assertEquals(oy, h.y());
                        assertEquals(oz, h.z());
                        // Every fingerprint cell is exactly the block the real file holds, with the dirt path pasted
                        // over the ruin at its own height or two blocks higher: no path column is in a fingerprint.
                        assertEquals(d.scored().total(), d.scored().matched(), v + " at " + rotation + " with the path lifted " + lift);
                        assertEquals(0, d.scored().buried(), v);
                        assertEquals(h.ruin().fingerprint().keyCount(), h.votes(), v + ": every key cell votes for the true origin");
                        assertTrue(d.rival() < 0.45, v + " next best " + d.rival());
                        if (lift == 0) {
                            table.append(String.format(Locale.ROOT, "%s rot %d: %d/%d cells, %d votes of %d key cells, next best %.3f%n",
                                v, rotation * 90, d.scored().matched(), d.scored().total(), h.votes(),
                                h.ruin().fingerprint().keyCount(), d.rival()));
                        }
                    }
                }
            }
            System.out.print(table);
        }
    }

    /**
     * Damage: a share of the ruin's blocks removed at random. Recognition holds while at least 75% of the worked
     * cells are intact and then simply stops; it never turns into a wrong answer.
     */
    @Test
    void aDamagedRuinIsRecognisedUntilAboutAQuarterIsGoneAndIsNeverMisread() throws Exception {
        try (ZipFile zip = game()) {
            StringBuilder table = new StringBuilder();
            for (String v : RuinTestWorld.VARIANTS) {
                for (int percent : new int[] {5, 10, 20, 25, 30, 35, 40, 50, 60, 80}) {
                    int recognised = 0;
                    double low = 1;
                    double high = 0;
                    for (int trial = 0; trial < 6; trial++) {
                        int rotation = trial % 4;
                        RuinTestWorld world = new RuinTestWorld();
                        List<RuinMatcher.Bound> ruins = bind(world);
                        world.paste(zip, RuinTestWorld.ruin(zip, v), 40, 100, -900, rotation, 0);
                        LandmarkBox box = RuinTestWorld.footprint(v).placed(40, 100, -900, rotation);
                        Random random = new Random(1000L * percent + 31L * trial + v.hashCode());
                        for (int[] c : world.cellsIn(box)) {
                            if (random.nextInt(100) < percent) {
                                // Half broken away, half swapped for another block: both count as damage.
                                world.set(c[0], c[1], c[2], random.nextBoolean() ? SocketPlanner.AIR : "Rock_Quartzite");
                            }
                        }
                        Run run = run(world, ruins);
                        for (RuinMatcher.Decision d : run.accepted()) {
                            RuinMatcher.Hypothesis h = d.scored().hypothesis();
                            assertEquals("aetherhaven:quartzite_outpost_" + v, h.typeId(), "misread at " + percent + "%");
                            assertEquals(rotation, h.rotation(), "misread at " + percent + "%");
                            assertEquals(40, h.x());
                            assertEquals(100, h.y());
                            assertEquals(-900, h.z());
                            recognised++;
                        }
                        assertTrue(run.accepted().size() <= 1);
                        low = Math.min(low, run.best());
                        high = Math.max(high, run.best());
                    }
                    table.append(String.format(Locale.ROOT, "%s with %d%% of blocks gone: recognised %d of 6, best score %.2f to %.2f%n",
                        v, percent, recognised, low, high));
                    if (percent <= 10) {
                        assertEquals(6, recognised, v + " at " + percent + "% damage");
                    }
                    if (percent >= 40) {
                        assertEquals(0, recognised, v + " at " + percent + "% damage");
                    }
                }
            }
            System.out.print(table);
        }
    }

    /** A ruin somebody dismantled to its plain rock core: nothing registers, and nothing wrong registers. */
    @Test
    void aRuinStrippedOfItsWorkedStoneIsNotRecognised() throws Exception {
        try (ZipFile zip = game()) {
            for (String v : RuinTestWorld.VARIANTS) {
                RuinTestWorld world = new RuinTestWorld();
                List<RuinMatcher.Bound> ruins = bind(world);
                world.paste(zip, RuinTestWorld.ruin(zip, v), 0, 90, 0, 1, 0);
                for (int[] c : world.cellsIn(RuinTestWorld.footprint(v).placed(0, 90, 0, 1))) {
                    if (!world.get(c[0], c[1], c[2]).equals("Rock_Quartzite")) {
                        world.set(c[0], c[1], c[2], SocketPlanner.AIR);
                    }
                }
                assertTrue(run(world, ruins).accepted().isEmpty(), v);
            }
        }
    }

    /**
     * Zero false positives: every other vanilla prefab that holds worked quartzite (the larger outposts, the mage
     * towers, world gates, goblin and Enkindled sites, dungeon rooms) is pasted on its own and nothing may be accepted.
     */
    @Test
    void noOtherVanillaStructureIsTakenForARuin() throws Exception {
        try (ZipFile zip = game()) {
            List<String> entries = new ArrayList<>();
            var all = zip.entries();
            while (all.hasMoreElements()) {
                ZipEntry e = all.nextElement();
                String name = e.getName();
                if (name.startsWith("Server/Prefabs/") && name.endsWith(".prefab.json") && !name.startsWith(RuinTestWorld.OUTPOSTS)) {
                    entries.add(name);
                }
            }
            int withKeys = 0;
            double best = 0;
            String bestName = "";
            double bestBuried = 0;
            String bestBuriedName = "";
            int mostReadings = 0;
            List<String> nearest = new ArrayList<>();
            for (String name : entries) {
                String json = new String(zip.getInputStream(zip.getEntry(name)).readAllBytes(), StandardCharsets.UTF_8);
                if (!json.contains("\"Rock_Quartzite_Brick\"")) {
                    continue; // holds no key block of any fingerprint, so it cannot cast a vote
                }
                withKeys++;
                RuinTestWorld world = new RuinTestWorld();
                List<RuinMatcher.Bound> ruins = bind(world);
                world.paste(null, RuinTestWorld.parse(name, json), 500, 120, 500, 0, 0);
                Run run = run(world, ruins);
                assertTrue(run.accepted().isEmpty(), name + " was taken for " + run.accepted());
                mostReadings = Math.max(mostReadings, run.hypotheses().size());
                // The same structure buried in rock: every empty cell reads as stone, which excuses as many soft
                // cells as can be excused. This is the most any other structure can be made to score.
                world.emptyReadsAs("Rock_Stone");
                Run buried = run(world, ruins);
                assertTrue(buried.accepted().isEmpty(), name + " buried in rock was taken for " + buried.accepted());
                if (buried.best() > bestBuried) {
                    bestBuried = buried.best();
                    bestBuriedName = name;
                }
                if (run.best() >= 0.3) {
                    RuinMatcher.Scored top = run.scored().stream().max(java.util.Comparator.comparingDouble(RuinMatcher.Scored::score)).orElseThrow();
                    nearest.add(String.format(Locale.ROOT, "%.3f (buried in rock %.3f) %s read as %s turned %d", run.best(), buried.best(),
                        name.substring("Server/Prefabs/".length()), top.hypothesis().typeId(), top.hypothesis().rotation() * 90));
                }
                if (run.best() > best) {
                    best = run.best();
                    bestName = name;
                }
            }
            System.out.printf(Locale.ROOT,
                "%d vanilla prefabs, %d hold key blocks, none accepted; best score %.3f (%s), most readings scored for one %d%n",
                entries.size(), withKeys, best, bestName, mostReadings);
            nearest.sort(java.util.Comparator.reverseOrder());
            nearest.forEach(line -> System.out.println("  nearest miss " + line));
            assertTrue(withKeys > 100, "only " + withKeys + " prefabs with key blocks were found");
            // The closest any other structure comes must stay well short of the 0.75 a ruin needs.
            System.out.printf(Locale.ROOT, "best score of another structure buried in rock %.3f (%s)%n", bestBuried, bestBuriedName);
            assertTrue(best < 0.6, bestName + " scores " + best);
            assertTrue(bestBuried < 0.6, bestBuriedName + " buried in rock scores " + bestBuried);
        }
    }

    /** Two ruins side by side are told apart, each at its own origin. */
    @Test
    void twoRuinsNearEachOtherAreBothRecognised() throws Exception {
        try (ZipFile zip = game()) {
            RuinTestWorld world = new RuinTestWorld();
            List<RuinMatcher.Bound> ruins = bind(world);
            world.paste(zip, RuinTestWorld.ruin(zip, "001"), 0, 100, 0, 0, 0);
            world.paste(zip, RuinTestWorld.ruin(zip, "003"), 60, 104, 10, 3, 0);
            List<RuinMatcher.Decision> accepted = run(world, ruins).accepted();
            assertEquals(2, accepted.size());
            assertEquals(Set.of("aetherhaven:quartzite_outpost_001", "aetherhaven:quartzite_outpost_003"),
                Set.of(accepted.get(0).scored().hypothesis().typeId(), accepted.get(1).scored().hypothesis().typeId()));
        }
    }

    /** A section that is not in memory is not damage: the reading waits, and is accepted once everything is loaded. */
    @Test
    void aHalfLoadedRuinWaitsInsteadOfBeingJudged() throws Exception {
        try (ZipFile zip = game()) {
            for (String v : RuinTestWorld.VARIANTS) {
                RuinTestWorld world = new RuinTestWorld();
                List<RuinMatcher.Bound> ruins = bind(world);
                // The origin sits on a section corner, so the ruin spans eight sections.
                world.paste(zip, RuinTestWorld.ruin(zip, v), 64, 96, 64, 2, 0);
                world.unloadSection(1, 2, 1);
                world.unloadSection(1, 3, 1);
                Run half = run(world, ruins);
                assertTrue(half.accepted().isEmpty(), v + " accepted while half loaded");
                assertTrue(half.decisions().stream().anyMatch(d -> d.verdict() == RuinMatcher.Verdict.WAIT
                    && d.scored().hypothesis().x() == 64 && d.scored().hypothesis().z() == 64), v + ": " + half.decisions());
                // An air section above the ruin that is not loaded also holds the reading back: the whole footprint counts.
                world.loadEverything();
                LandmarkBox box = RuinTestWorld.footprint(v).placed(64, 96, 64, 2);
                world.unloadSection(box.maxX() >> 5, box.maxY() >> 5, box.maxZ() >> 5);
                Run capped = run(world, ruins);
                assertTrue(capped.accepted().isEmpty(), v + " accepted with a section of its footprint not loaded");
                assertTrue(capped.decisions().stream().anyMatch(d -> d.verdict() == RuinMatcher.Verdict.WAIT), v);
                world.loadEverything();
                assertEquals(1, run(world, ruins).accepted().size(), v);
            }
        }
    }

    // ---- the refusal when there is no clear winner (no game files needed) ----

    private static RuinFingerprint rowOfHalves() throws Exception {
        // A fingerprint that looks nearly the same one block along: forty halves in a row.
        int[] cells = new int[40 * 4];
        for (int i = 0; i < 40; i++) {
            cells[i * 4] = i;
        }
        return new RuinFingerprint("test:row", "test", new String[] {"Half"}, Set.of("Half"), Set.of(), List.of(), cells, new int[0], 0.7, 0.25, 0.2, 0);
    }

    @Test
    void aPlaceThatFitsTwoReadingsAlmostEquallyIsRefused() throws Exception {
        RuinTestWorld world = new RuinTestWorld();
        RuinMatcher.Bound row = new RuinMatcher.Bound(rowOfHalves(), new LandmarkBox(0, 0, 0, 39, 0, 0), world::id);
        for (int i = 0; i < 40; i++) {
            world.set(100 + i, 64, 7, "Half");
        }
        Run run = run(world, List.of(row));
        assertFalse(run.hypotheses().isEmpty());
        assertTrue(run.accepted().isEmpty(), "a shifted reading scores 39 of 40, so nothing may be accepted");
        assertTrue(run.decisions().stream().anyMatch(d -> d.verdict() == RuinMatcher.Verdict.AMBIGUOUS));
        assertEquals(1.0, run.best(), 1e-9);
    }

    private static RuinMatcher.Scored scored(RuinMatcher.Bound ruin, int rotation, int x, int matched, int unloaded) {
        return new RuinMatcher.Scored(new RuinMatcher.Hypothesis(ruin, rotation, x, 64, 0, 40), matched, unloaded, 0, unloaded == 0);
    }

    @Test
    void decideNeedsTheScoreAndTheMarginAndEverythingLoaded() throws Exception {
        RuinTestWorld world = new RuinTestWorld();
        RuinMatcher.Bound row = new RuinMatcher.Bound(rowOfHalves(), new LandmarkBox(0, 0, 0, 39, 0, 0), world::id);

        // A clear winner over an overlapping reading: accepted, and the loser gets no decision of its own.
        List<RuinMatcher.Decision> clear = RuinMatcher.decide(List.of(scored(row, 0, 0, 36, 0), scored(row, 2, 5, 20, 0)));
        assertEquals(1, clear.size());
        assertEquals(RuinMatcher.Verdict.ACCEPT, clear.get(0).verdict());
        assertEquals(0.5, clear.get(0).rival(), 1e-9);

        // 0.90 against 0.70 at the same place: inside the margin of 0.25, so refused.
        List<RuinMatcher.Decision> close = RuinMatcher.decide(List.of(scored(row, 0, 0, 36, 0), scored(row, 0, 1, 28, 0)));
        assertEquals(1, close.size());
        assertEquals(RuinMatcher.Verdict.AMBIGUOUS, close.get(0).verdict());

        // The same two scores far apart do not compete: both stand.
        List<RuinMatcher.Decision> apart = RuinMatcher.decide(List.of(scored(row, 0, 0, 36, 0), scored(row, 0, 500, 28, 0)));
        assertEquals(2, apart.stream().filter(d -> d.verdict() == RuinMatcher.Verdict.ACCEPT).count());

        // Below the score: not this ruin.
        assertEquals(RuinMatcher.Verdict.WEAK, RuinMatcher.decide(List.of(scored(row, 0, 0, 27, 0))).get(0).verdict());

        // Cells that are not loaded: neither accepted nor written off while it could still reach the score.
        assertEquals(RuinMatcher.Verdict.WAIT, RuinMatcher.decide(List.of(scored(row, 0, 0, 30, 10))).get(0).verdict());
        assertEquals(RuinMatcher.Verdict.WAIT, RuinMatcher.decide(List.of(scored(row, 0, 0, 20, 10))).get(0).verdict());
        assertEquals(RuinMatcher.Verdict.WEAK, RuinMatcher.decide(List.of(scored(row, 0, 0, 10, 10))).get(0).verdict());

        // A rival that is not fully loaded could still close the gap: wait rather than accept.
        List<RuinMatcher.Decision> rivalUnknown = RuinMatcher.decide(List.of(scored(row, 0, 0, 36, 0), scored(row, 0, 1, 10, 25)));
        assertEquals(RuinMatcher.Verdict.WAIT, rivalUnknown.get(0).verdict());

        // Loaded cells, but a section of the footprint is not: wait.
        RuinMatcher.Scored capped = new RuinMatcher.Scored(new RuinMatcher.Hypothesis(row, 0, 0, 64, 0, 40), 40, 0, 0, false);
        assertEquals(RuinMatcher.Verdict.WAIT, RuinMatcher.decide(List.of(capped)).get(0).verdict());
    }

    /** How a soft cell is read: its block is for, air or another piece of a ruin is against, anything else is left out. */
    @Test
    void softCellsCountOnlyWhenTheyCanTellSomething() throws Exception {
        int[] cells = new int[30 * 4];
        for (int i = 0; i < 30; i++) {
            cells[i * 4] = i;
            cells[i * 4 + 3] = i < 20 ? 0 : 1;
        }
        RuinFingerprint f = new RuinFingerprint("test:soft", "test", new String[] {"Brick", "Step"}, Set.of("Brick"), Set.of("Step"),
            List.of("Mass"), cells, new int[0], 0.7, 0.25, 0.4, 0);
        RuinTestWorld world = new RuinTestWorld();
        RuinMatcher.Bound bound = new RuinMatcher.Bound(f, new LandmarkBox(0, 0, 0, 29, 0, 0), world::id);
        world.id("Mass");
        for (int i = 0; i < 20; i++) {
            world.set(i, 64, 0, "Brick");
        }
        world.set(20, 64, 0, "Step");
        world.set(21, 64, 0, "Step");
        world.set(22, 64, 0, "Dirt");   // the hillside: left out
        world.set(23, 64, 0, "Dirt");
        world.set(24, 64, 0, "Dirt");
        world.set(25, 64, 0, "Mass");   // a piece of a ruin that should not be there: against
        world.set(26, 64, 0, "Brick");  // likewise
        // 27, 28, 29 are air: broken away, against
        RuinMatcher.Scored s = RuinMatcher.score(new RuinMatcher.Hypothesis(bound, 0, 0, 64, 0, 20), world);
        assertEquals(3, s.buried());
        assertEquals(27, s.total());
        assertEquals(22, s.matched());
        // A key cell is never excused, whatever fills it.
        world.set(0, 64, 0, "Dirt");
        RuinMatcher.Scored t = RuinMatcher.score(new RuinMatcher.Hypothesis(bound, 0, 0, 64, 0, 20), world);
        assertEquals(3, t.buried());
        assertEquals(21, t.matched());
        try {
            new RuinFingerprint("test:bad", "test", new String[] {"Brick"}, Set.of("Brick"), Set.of("Brick"), List.of(), new int[80], new int[0], 0.7, 0.25, 0.4, 0);
            assertTrue(false, "a block cannot be both a key and soft");
        } catch (RuinFingerprint.BadFingerprint expected) {
            assertTrue(expected.getMessage().contains("Brick"));
        }
    }

    @Test
    void aBlockMissingFromTheServerMakesTheFingerprintUnusableNotWrong() throws Exception {
        RuinFingerprint f = rowOfHalves();
        try {
            new RuinMatcher.Bound(f, new LandmarkBox(0, 0, 0, 39, 0, 0), name -> Integer.MIN_VALUE);
            assertTrue(false, "a missing block must be refused");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Half"));
        }
    }
}
