package com.hexvane.aetherhaven.landmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The quest selector picks the nearest matching landmark, or nothing (design 14.2). */
@Tag("curiosities")
class LandmarkSelectorTest {
    private LandmarkTypeCatalog catalog;
    private LandmarkIndex index;
    private LandmarkRecord nearRuin;
    private LandmarkRecord farRuin;
    private LandmarkRecord clearedRuin;
    private LandmarkRecord crypt;
    private final UUID alice = UUID.randomUUID();
    private final UUID town = UUID.randomUUID();
    private Map<UUID, Set<UUID>> known;

    private static String type(String id, String tags) {
        return LandmarkTypeCatalogTest.minimal(id, "k").replace("{\"id\"", "{\"tags\":[" + tags + "],\"id\"");
    }

    @BeforeEach
    void setUp() {
        LandmarksFeature.forceForTests(true);
        catalog = LandmarkTypeCatalog.fromSources(List.of(LandmarkTypeCatalogTest.source("t.json",
            "{\"types\":[" + type("aetherhaven:ruin_a", "\"ruin\"") + "," + type("aetherhaven:ruin_b", "\"ruin\"") + ","
                + type("mymod:crypt", "\"crypt\"") + "]}")));
        index = new LandmarkIndex();
        nearRuin = reg("aetherhaven:ruin_a", 200, 0);
        farRuin = reg("aetherhaven:ruin_b", 900, 0);
        clearedRuin = reg("aetherhaven:ruin_a", 100, 0);
        clearedRuin.setState(LandmarkState.CLEARED);
        crypt = reg("mymod:crypt", 50, 0);
        known = Map.of(alice, Set.of(nearRuin.id()));
    }

    @AfterEach
    void tearDown() {
        LandmarksFeature.forceForTests(null);
    }

    private LandmarkRecord reg(String type, int x, int z) {
        return LandmarkRegistry.registerIn(index, catalog, type, x, 64, z, 0, "test", 1L, box -> false).record();
    }

    private LandmarkQuery query() {
        return new LandmarkQuery(index.all(), catalog::byId, p -> known.getOrDefault(p, Set.of()));
    }

    private static LandmarkSelector sel(String json) {
        return LandmarkSelector.parse(JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void picksTheNearestWildRuinWithinRange() {
        LandmarkSelector s = sel("{\"tag\":\"ruin\",\"state\":[\"WILD\"],\"maxDistance\":600,\"bind\":\"fort\"}");
        assertEquals("fort", s.bind());
        assertTrue(s.hasCriteria());
        assertEquals(nearRuin, s.pick(query(), 0, 0, alice, town).orElseThrow());
        assertEquals(farRuin, s.pick(query(), 1000, 0, alice, town).orElseThrow(), "nearest to where it is measured");
    }

    @Test
    void nothingInRangeIsAnEmptyAnswer() {
        LandmarkSelector s = sel("{\"tag\":\"ruin\",\"state\":[\"WILD\"],\"maxDistance\":150}");
        assertTrue(s.pick(query(), 0, 0, alice, town).isEmpty(), "the only ruin within 150 is cleared");
        assertTrue(sel("{\"tag\":\"tower\"}").pick(query(), 0, 0, alice, town).isEmpty(), "no type carries the tag");
    }

    @Test
    void knownAndUnknownFollowThePlayer() {
        assertEquals(farRuin, sel("{\"tag\":\"ruin\",\"state\":\"WILD\",\"known\":\"unknown\"}")
            .pick(query(), 0, 0, alice, town).orElseThrow());
        assertEquals(nearRuin, sel("{\"tag\":\"ruin\",\"known\":\"known\"}").pick(query(), 0, 0, alice, town).orElseThrow());
        assertTrue(sel("{\"known\":\"known\"}").pick(query(), 0, 0, null, town).isEmpty(), "nobody asking knows nothing");
    }

    @Test
    void aBindOnlyReferenceHasNoCriteria() {
        LandmarkSelector s = sel("{\"bind\":\"fort\"}");
        assertFalse(s.hasCriteria());
        assertEquals("fort", s.bind());
        assertEquals(LandmarkSelector.DEFAULT_BIND, LandmarkSelector.parse((JsonObject) null).bind());
        assertEquals(crypt, s.pick(query(), 0, 0, alice, town).orElseThrow(), "with no criteria the nearest of any kind");
    }

    @Test
    void unreadableFieldsAreReportedNotThrown() {
        LandmarkSelector s = sel("{\"state\":[\"HAUNTED\"],\"near\":\"moon\",\"maxDistance\":\"far\"}");
        assertEquals(3, s.problems().size(), s.problems().toString());
        assertEquals(LandmarkSelector.Near.TOWN, s.near());
    }

    @Test
    void featureOffFindsNothing() {
        LandmarksFeature.forceForTests(false);
        assertTrue(Landmarks.snapshotOf("world", nearRuin.id()).isEmpty());
    }
}
