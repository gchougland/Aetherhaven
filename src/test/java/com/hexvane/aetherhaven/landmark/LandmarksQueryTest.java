package com.hexvane.aetherhaven.landmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class LandmarksQueryTest {
    private LandmarkTypeCatalog catalog;
    private LandmarkIndex index;
    private LandmarkRecord wild001;
    private LandmarkRecord cleared002;
    private LandmarkRecord claimed003;
    private LandmarkRecord insideTown004;
    private LandmarkRecord crypt;
    private LandmarkRecord orphan;
    private final UUID town = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private Map<UUID, Set<UUID>> known;

    @Nonnull
    private static String type(@Nonnull String id, @Nonnull String tags) {
        return LandmarkTypeCatalogTest.minimal(id, "k").replace("{\"id\"", "{\"tags\":[" + tags + "],\"id\"");
    }

    @Nonnull
    private static LandmarkTypeCatalog catalogOf(@Nonnull String... rows) {
        return LandmarkTypeCatalog.fromSources(List.of(
            LandmarkTypeCatalogTest.source("types.json", "{\"types\":[" + String.join(",", rows) + "]}")));
    }

    @BeforeEach
    void setUp() {
        LandmarksFeature.forceForTests(true);
        String[] rows = {
            type("aetherhaven:quartzite_outpost_001", "\"ruin\",\"zone1\""),
            type("aetherhaven:quartzite_outpost_002", "\"ruin\",\"zone1\""),
            type("aetherhaven:quartzite_outpost_003", "\"ruin\""),
            type("aetherhaven:quartzite_outpost_004", "\"ruin\""),
            type("mymod:crypt", "\"crypt\""),
        };
        LandmarkTypeCatalog atRegistration = catalogOf(rows[0], rows[1], rows[2], rows[3], rows[4],
            type("gonemod:tower", "\"ruin\""));
        index = new LandmarkIndex();
        wild001 = reg(atRegistration, "aetherhaven:quartzite_outpost_001", 100, 0, false);
        cleared002 = reg(atRegistration, "aetherhaven:quartzite_outpost_002", 300, 0, false);
        claimed003 = reg(atRegistration, "aetherhaven:quartzite_outpost_003", 0, 900, false);
        insideTown004 = reg(atRegistration, "aetherhaven:quartzite_outpost_004", 10, 10, true);
        crypt = reg(atRegistration, "mymod:crypt", -50, 0, false);
        orphan = reg(atRegistration, "gonemod:tower", 20, 0, false);
        cleared002.setState(LandmarkState.CLEARED);
        claimed003.setState(LandmarkState.CLAIMED);
        claimed003.setClaimedBy(town);
        // Later the pack that defined gonemod:tower is removed.
        catalog = catalogOf(rows);
        known = Map.of(alice, Set.of(wild001.id(), crypt.id(), insideTown004.id()));
    }

    @AfterEach
    void tearDown() {
        LandmarksFeature.forceForTests(null);
    }

    private LandmarkRecord reg(LandmarkTypeCatalog c, String type, int x, int z, boolean inside) {
        return LandmarkRegistry.registerIn(index, c, type, x, 64, z, 0, "test", 1L, box -> inside).record();
    }

    private LandmarkQuery query() {
        return new LandmarkQuery(index.all(), catalog::byId, p -> known.getOrDefault(p, Set.of()));
    }

    @Test
    void byDefaultEveryLandmarkOfAKnownTypeOutsideTowns() {
        assertEquals(List.of(wild001, cleared002, claimed003, crypt), query().list());
        assertEquals(4, query().count());
    }

    @Test
    void typeTagAndStateFilters() {
        assertEquals(List.of(cleared002), query().type("aetherhaven:quartzite_outpost_002").list());
        assertEquals(List.of(wild001, cleared002), query().type("aetherhaven:quartzite_outpost_001", "AETHERHAVEN:quartzite_outpost_002").list());
        assertEquals(List.of(wild001, cleared002, claimed003), query().tag("ruin").list());
        assertEquals(List.of(wild001, cleared002), query().tag("ruin").tag("zone1").list());
        assertEquals(List.of(crypt), query().tag("crypt").list());
        assertEquals(List.of(wild001, cleared002, crypt), query().state(LandmarkState.WILD, LandmarkState.CLEARED).list());
        assertEquals(List.of(claimed003), query().state(LandmarkState.CLAIMED).list());
    }

    @Test
    void distanceNearestAndClaims() {
        assertEquals(List.of(wild001, crypt), query().within(0, 0, 150).list());
        assertEquals(List.of(wild001, crypt), query().within(new Vector3d(0, 500, 0), 150).list(), "distance ignores height");
        assertEquals(crypt, query().nearest(0, 0).orElseThrow());
        assertEquals(cleared002, query().nearest(new Vector3d(290, 0, 0)).orElseThrow());
        assertEquals(List.of(claimed003), query().claimedBy(town).list());
        assertEquals(List.of(wild001, cleared002, crypt), query().unclaimed().list());
        assertEquals(wild001, query().tag("ruin").first().orElseThrow());
    }

    @Test
    void knownToFollowsThePlayersOwnDiscoveries() {
        assertEquals(List.of(wild001, crypt), query().knownTo(alice).list());
        assertTrue(query().knownTo(bob).list().isEmpty(), "bob has discovered nothing");
        assertEquals(List.of(cleared002, claimed003), query().unknownTo(alice).list());
        assertEquals(2, query().knownTo(alice).count(), "a known landmark inside a town is still left out");
        assertEquals(List.of(wild001, insideTown004, crypt), query().knownTo(alice).includeInsideTowns().list());
    }

    @Test
    void insideTownsAndUnknownTypesOnlyOnRequestOrNever() {
        assertEquals(List.of(wild001, cleared002, claimed003, insideTown004, crypt), query().includeInsideTowns().list());
        assertTrue(query().includeInsideTowns().list().stream().noneMatch(r -> r == orphan), "a record of a missing type never answers");
        assertEquals(6, index.size(), "but it is kept");
    }

    @Test
    void noneKnownYetIsAnEmptyAnswerNotAnError() {
        LandmarkQuery empty = new LandmarkQuery(new LandmarkIndex().all(), catalog::byId, p -> Set.of());
        assertTrue(empty.list().isEmpty());
        assertEquals(0, empty.count());
        assertTrue(empty.nearest(0, 0).isEmpty());
        assertTrue(empty.first().isEmpty());
        assertTrue(query().type("mymod:nothing").nearest(0, 0).isEmpty());
        assertTrue(query().within(5000, 5000, 10).list().isEmpty());
        assertTrue(LandmarkQuery.empty().tag("ruin").knownTo(alice).list().isEmpty());
    }

    @Test
    void discoveryEntriesAreReadPerWorld() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        List<String> entries = List.of(
            LandmarkDiscovery.entry("default", a),
            LandmarkDiscovery.entry("other|world", b),
            LandmarkDiscovery.entry("defaultish", b),
            "default|not-a-uuid",
            "garbage");
        assertEquals(Set.of(a), LandmarkDiscovery.idsIn(entries, "default"));
        assertEquals(Set.of(b), LandmarkDiscovery.idsIn(entries, "other|world"));
        assertTrue(LandmarkDiscovery.idsIn(entries, "nowhere").isEmpty());
    }
}
