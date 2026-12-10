package com.hexvane.aetherhaven.landmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class LandmarkTypeCatalogTest {
    static final Path DIR = Path.of("src/main/resources/Server/Aetherhaven/Landmarks");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_landmarks.lang");

    static LandmarkTypeCatalog.Source source(@Nonnull String name, @Nonnull String json) {
        return new LandmarkTypeCatalog.Source() {
            @Nonnull
            @Override
            public String name() {
                return name;
            }

            @Nonnull
            @Override
            public Reader open() {
                return new StringReader(json);
            }
        };
    }

    static LandmarkTypeCatalog.Source file(@Nonnull Path path) {
        return new LandmarkTypeCatalog.Source() {
            @Nonnull
            @Override
            public String name() {
                return path.toString();
            }

            @Nonnull
            @Override
            public Reader open() throws IOException {
                return Files.newBufferedReader(path, StandardCharsets.UTF_8);
            }
        };
    }

    /** The catalog the mod ships. */
    static LandmarkTypeCatalog shipped() throws IOException {
        List<LandmarkTypeCatalog.Source> sources = new ArrayList<>();
        try (Stream<Path> files = Files.list(DIR)) {
            files.filter(p -> p.toString().endsWith(".json")).sorted().forEach(p -> sources.add(file(p)));
        }
        return LandmarkTypeCatalog.fromSources(sources);
    }

    static String minimal(@Nonnull String id, @Nonnull String nameKey) {
        return "{\"id\":\"" + id + "\",\"nameKey\":\"" + nameKey + "\",\"footprint\":{\"min\":[-2,0,-2],\"max\":[2,4,2]},"
            + "\"sockets\":[{\"localPos\":[0,1,0],\"yaw\":0},{\"localPos\":[1,2,-1],\"yaw\":90}]}";
    }

    @Test
    void nativeSettlementsHaveSizeBasedPurchasePricesAndNoRepairStages() throws IOException {
        var settlements = shipped().all().stream().filter(type -> type.hasTag("settlement")).toList();
        assertEquals(17, settlements.size());
        for (var type : settlements) {
            assertTrue(type.claimable() && type.hasTag("overworld"), type.id());
            var plan = type.outpost();
            assertNotNull(plan);
            int price = type.hasTag("tier1") ? 1000 : type.hasTag("tier2") ? 1500 : 2000;
            assertEquals(price, plan.purchaseGold(), type.id());
            assertEquals(List.of("camp"), plan.stages().stream().map(OutpostPlan.Stage::id).toList());
            assertNull(plan.repairedPrefab());
            assertTrue(plan.materials().isEmpty());
            // Residents of a bought settlement work too: Kweebecs only at farming and mining.
            assertEquals(type.hasTag("kweebec") ? List.of("farming", "mining") : List.of("mining", "woodcutting", "farming"),
                plan.specialties(), type.id());
        }
    }

    @Test
    void templesMustBeClearedOfTheirGolemBeforeAClaim() throws IOException {
        var temples = shipped().all().stream().filter(type -> type.hasTag("temple")).toList();
        assertEquals(4, temples.size());
        for (var type : temples) {
            // Clearable means the claim waits for the roster to see every guardian in the footprint dead.
            assertTrue(type.clearable() && type.claimable(), type.id());
            assertNotNull(type.roster(), type.id());
            assertEquals("prefab_markers", type.roster().get("rule").getAsString(), type.id());
            var wild = new com.hexvane.aetherhaven.outpost.OutpostClaimRules.Request(true, LandmarkState.WILD, true, false, null,
                null, java.util.UUID.randomUUID(), 2, 0, 0, 32, true, List.of(), 16);
            assertEquals(com.hexvane.aetherhaven.outpost.OutpostClaimRules.Refusal.NOT_CLEARED,
                com.hexvane.aetherhaven.outpost.OutpostClaimRules.decide(wild, type.clearable()).refusal(), type.id());
        }
    }

    @Test
    void shipsTheFourZoneOneOutpostRuinsWithPlansAndNames() throws IOException {
        LandmarkTypeCatalog catalog = shipped();
        assertEquals(4, catalog.all().stream().filter(t -> t.hasTag("quartzite")).count());
        Properties lang = new Properties();
        try (Reader r = Files.newBufferedReader(LANG, StandardCharsets.UTF_8)) {
            lang.load(r);
        }
        int[] beds = {4, 2, 3, 4};
        for (int i = 1; i <= 4; i++) {
            String n = "00" + i;
            LandmarkType t = catalog.byId("aetherhaven:quartzite_outpost_" + n);
            assertNotNull(t, n);
            assertTrue(t.hasTag("ruin") && t.hasTag("zone1") && t.hasTag("outpost"), n);
            assertEquals(List.of("Monuments.Encounter.Zone1.Tier1.Outpost.Encounter_Zone1_Tier1_" + n), t.prefabs());
            assertEquals(2, t.sockets().size(), "two candidate sockets per ruin (spike S7)");
            assertTrue(t.claimable());
            assertNotNull(t.outpost());
            assertEquals(beds[i - 1], t.outpost().beds());
            assertEquals(List.of("camp", "hold", "stronghold"), t.outpost().stages().stream().map(OutpostPlan.Stage::id).toList());
            // The socket cells are where the recognition swaps a floor block for the socket: a first choice and a
            // fallback, both inside the ruin (SocketPlannerTest checks them against the real prefab files).
            for (LandmarkType.Socket socket : t.sockets()) {
                assertTrue(t.footprint().contains(socket.localX(), socket.localY(), socket.localZ()), n + " socket outside the footprint");
            }
            String nameKey = t.nameKey().substring(LandmarkCommand.LANG.length());
            String name = lang.getProperty(nameKey);
            assertNotNull(name, nameKey);
            assertFalse(name.toLowerCase().contains("lantern"));
            assertNotNull(lang.getProperty(t.descriptionKey().substring(LandmarkCommand.LANG.length())));
        }
    }

    @Test
    void measuredFootprintsMatchThePrefabSizes() throws IOException {
        // Measured from the pre.6 prefab files. Design 17.1 gives 28 for the third ruin's depth; the file holds 25.
        int[][] sizes = {{30, 18, 24}, {25, 15, 18}, {18, 16, 25}, {26, 19, 24}};
        LandmarkTypeCatalog catalog = shipped();
        for (int i = 1; i <= 4; i++) {
            LandmarkBox b = catalog.byId("aetherhaven:quartzite_outpost_00" + i).footprint();
            int[] size = {b.maxX() - b.minX() + 1, b.maxY() - b.minY() + 1, b.maxZ() - b.minZ() + 1};
            assertEquals(sizes[i - 1][0], size[0], "x of " + i);
            assertEquals(sizes[i - 1][1], size[1], "y of " + i);
            assertEquals(sizes[i - 1][2], size[2], "z of " + i);
        }
    }

    @Test
    void aPackOverridesABaseTypeByIdAndAddsItsOwn() throws IOException {
        List<LandmarkTypeCatalog.Source> sources = new ArrayList<>();
        try (Stream<Path> files = Files.list(DIR)) {
            files.filter(p -> p.toString().endsWith(".json")).sorted().forEach(p -> sources.add(file(p)));
        }
        sources.add(source("mypack:retune.json", minimal("aetherhaven:quartzite_outpost_002", "mypack.retuned")));
        sources.add(source("mypack:crypt.json", minimal("mymod:crypt", "mymod.crypt")));
        LandmarkTypeCatalog catalog = LandmarkTypeCatalog.fromSources(sources);
        assertEquals(shipped().all().size() + 1, catalog.all().size());
        LandmarkType retuned = catalog.byId("aetherhaven:quartzite_outpost_002");
        assertEquals("mypack.retuned", retuned.nameKey());
        assertEquals("mypack:retune.json", retuned.source());
        assertNull(retuned.outpost(), "the override replaces the whole row");
        assertFalse(retuned.claimable());
        assertNotNull(catalog.byId("MYMOD:CRYPT"), "ids are matched without case");
        assertEquals("aetherhaven:quartzite_outpost_001", catalog.byId("aetherhaven:quartzite_outpost_001").id());
    }

    @Test
    void badRowsAreSkippedAndTheRestLoad() {
        String file = "{\"schema\":1,\"types\":["
            + minimal("mymod:good", "k.good") + ","
            + minimal("noNamespace", "k") + ","
            + "{\"id\":\"mymod:nofootprint\",\"nameKey\":\"k\"},"
            + "{\"id\":\"mymod:noname\",\"footprint\":{\"min\":[0,0,0],\"max\":[1,1,1]}},"
            + "{\"id\":\"mymod:upside\",\"nameKey\":\"k\",\"footprint\":{\"min\":[3,0,0],\"max\":[1,1,1]}},"
            + "{\"id\":\"mymod:badyaw\",\"nameKey\":\"k\",\"footprint\":{\"min\":[0,0,0],\"max\":[1,1,1]},"
            + "\"sockets\":[{\"localPos\":[0,0,0],\"yaw\":45}]},"
            + "{\"id\":\"mymod:badplan\",\"nameKey\":\"k\",\"footprint\":{\"min\":[0,0,0],\"max\":[1,1,1]},"
            + "\"outpost\":{\"beds\":2,\"stages\":[]}},"
            + "{\"id\":\"mymod:future\",\"schema\":9,\"nameKey\":\"k\",\"footprint\":{\"min\":[0,0,0],\"max\":[1,1,1]}},"
            + "\"not an object\","
            + minimal("mymod:alsogood", "k.alsogood")
            + "]}";
        LandmarkTypeCatalog catalog = LandmarkTypeCatalog.fromSources(List.of(
            source("broken.json", "{ this is not json"),
            source("mixed.json", file)));
        assertEquals(List.of("mymod:good", "mymod:alsogood"), catalog.all().stream().map(LandmarkType::id).toList());
    }

    @Test
    void theSingularSocketFormOfTheDesignIsReadAsAOneSocketList() {
        LandmarkTypeCatalog catalog = LandmarkTypeCatalog.fromSources(List.of(source("one.json",
            "{\"id\":\"mymod:one\",\"nameKey\":\"k\",\"socket\":{\"localPos\":[3,6,2]},"
                + "\"footprint\":{\"min\":[-15,0,-12],\"max\":[14,17,11]}}")));
        LandmarkType t = catalog.byId("mymod:one");
        assertEquals(List.of(new LandmarkType.Socket(3, 6, 2, 0)), t.sockets());
        assertEquals(t.footprint(), t.entry(), "entry defaults to the footprint");
    }

    @Test
    void anEmptyCatalogAnswersNothing() {
        LandmarkTypeCatalog empty = LandmarkTypeCatalog.fromSources(List.of());
        assertTrue(empty.all().isEmpty());
        assertNull(empty.byId("aetherhaven:quartzite_outpost_001"));
        assertNull(empty.byId(null));
    }
}
