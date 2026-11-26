package com.hexvane.aetherhaven.landmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class LandmarkRegistryTest {
    private LandmarkTypeCatalog catalog;
    private final List<CuriosityEvents.Event> events = new ArrayList<>();

    @BeforeEach
    void setUp() throws IOException {
        LandmarksFeature.forceForTests(true);
        catalog = LandmarkTypeCatalogTest.shipped();
        CuriosityEvents.clear();
        CuriosityEvents.subscribe(CuriosityEvents.ANY, events::add);
    }

    @AfterEach
    void tearDown() {
        LandmarksFeature.forceForTests(null);
        CuriosityEvents.clear();
    }

    private LandmarkRegistry.Result register(LandmarkIndex index, String type, int x, int y, int z, int rot) {
        return LandmarkRegistry.registerIn(index, catalog, type, x, y, z, rot, "test", 1L, box -> false);
    }

    @Test
    void registeringTheSameRuinTwiceGivesOneRecordAndOneEvent() {
        LandmarkIndex index = new LandmarkIndex();
        LandmarkRegistry.Result first = register(index, "aetherhaven:quartzite_outpost_001", 100, 70, -40, 1);
        LandmarkRegistry.Result again = register(index, "aetherhaven:quartzite_outpost_001", 100, 70, -40, 1);
        LandmarkRegistry.Result late = register(index, "AETHERHAVEN:quartzite_outpost_001", 100, 70, -40, 1);
        assertEquals(LandmarkRegistry.Status.CREATED, first.status());
        assertEquals(LandmarkRegistry.Status.EXISTING, again.status());
        assertSame(first.record(), again.record());
        assertSame(first.record(), late.record());
        assertEquals(1, index.size());
        assertEquals(1, events.stream().filter(e -> e.type().equals(CuriosityEvents.LANDMARK_REGISTERED)).count());
        CuriosityEvents.Event e = events.get(0);
        assertEquals(first.record().id().toString(), e.get("landmarkId"));
        assertEquals("aetherhaven:quartzite_outpost_001", e.get("type"));
        assertEquals("100", e.get("x"));
        assertEquals("70", e.get("y"));
        assertEquals("-40", e.get("z"));
        assertEquals(LandmarkState.WILD, first.record().state());
    }

    @Test
    void aRepeatWithAnotherRotationStillReturnsTheFirstRecord() {
        LandmarkIndex index = new LandmarkIndex();
        LandmarkRecord a = register(index, "aetherhaven:quartzite_outpost_002", 0, 64, 0, 0).record();
        LandmarkRecord b = register(index, "aetherhaven:quartzite_outpost_002", 0, 64, 0, 2).record();
        assertSame(a, b);
        assertEquals(0, b.rotation());
    }

    @Test
    void differentTypesOrOriginsAreDifferentRecords() {
        LandmarkIndex index = new LandmarkIndex();
        LandmarkRecord a = register(index, "aetherhaven:quartzite_outpost_001", 0, 64, 0, 0).record();
        LandmarkRecord b = register(index, "aetherhaven:quartzite_outpost_002", 0, 64, 0, 0).record();
        LandmarkRecord c = register(index, "aetherhaven:quartzite_outpost_001", 1, 64, 0, 0).record();
        assertNotEquals(a.id(), b.id());
        assertNotEquals(a.id(), c.id());
        assertEquals(3, index.size());
    }

    @Test
    void unknownTypesRegisterNothing() {
        LandmarkIndex index = new LandmarkIndex();
        LandmarkRegistry.Result r = register(index, "mymod:nothing", 0, 0, 0, 0);
        assertEquals(LandmarkRegistry.Status.UNKNOWN_TYPE, r.status());
        assertNull(r.record());
        assertTrue(index.isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test
    void allFourRotationsDeriveTheSameOriginFromEverySocket() {
        int ox = -482;
        int oy = 114;
        int oz = -79;
        for (LandmarkType type : catalog.all()) {
            for (int rot = 0; rot < 4; rot++) {
                LandmarkRotation.Placement placed = new LandmarkRotation.Placement(ox, oy, oz, rot);
                for (int s = 0; s < type.sockets().size(); s++) {
                    int[] block = LandmarkRotation.socketInWorld(type.sockets().get(s), placed);
                    LandmarkRotation.Placement back =
                        LandmarkRegistry.placementFromSocket(type, s, block[0], block[1], block[2], block[3]);
                    assertEquals(placed, back, type.id() + " rotation " + rot + " socket " + s);
                }
            }
        }
    }

    @Test
    void theRotationRuleMatchesRealSitesFromSpikeS7() {
        // Lines of _notes/v5/landmarks/spikes/worldgen/s7/yaw_origin_check_boot3.txt: socket block, block yaw, site.
        // The sockets are the spike's own (worldgen/sockets.json), authored into copies of the prefabs for that
        // test; the shipped types now carry the cells the recognition places a socket at instead.
        LandmarkType.Socket a3 = new LandmarkType.Socket(0, 7, 0, 0);
        LandmarkType.Socket b3 = new LandmarkType.Socket(5, 10, 2, 1);
        assertEquals(new LandmarkRotation.Placement(-482, 114, -79, 0), LandmarkRotation.originFromSocket(a3, -482, 121, -79, 0));
        assertEquals(new LandmarkRotation.Placement(-482, 114, -79, 0), LandmarkRotation.originFromSocket(b3, -477, 124, -77, 1));
        LandmarkType.Socket a2 = new LandmarkType.Socket(-2, 1, 0, 0);
        LandmarkType.Socket b2 = new LandmarkType.Socket(5, 7, 2, 1);
        assertEquals(new LandmarkRotation.Placement(-486, 120, 33, 3), LandmarkRotation.originFromSocket(a2, -486, 121, 31, 3));
        assertEquals(new LandmarkRotation.Placement(-486, 120, 33, 3), LandmarkRotation.originFromSocket(b2, -488, 127, 38, 0));
        LandmarkType t2 = catalog.byId("aetherhaven:quartzite_outpost_002");
        assertNull(LandmarkRegistry.placementFromSocket(t2, 2, 0, 0, 0, 0), "no third socket");
    }

    @Test
    void twoSocketsOfOneRuinGiveOneRecord() {
        for (int rot = 0; rot < 4; rot++) {
            LandmarkIndex index = new LandmarkIndex();
            events.clear();
            LandmarkType type = catalog.byId("aetherhaven:quartzite_outpost_004");
            LandmarkRotation.Placement placed = new LandmarkRotation.Placement(300, 90, -1200, rot);
            List<LandmarkRecord> got = new ArrayList<>();
            // Socket B is seen first (A was paved over by the path), then A, then B again after a restart.
            for (int s : new int[] {1, 0, 1}) {
                int[] block = LandmarkRotation.socketInWorld(type.sockets().get(s), placed);
                LandmarkRotation.Placement p = LandmarkRegistry.placementFromSocket(type, s, block[0], block[1], block[2], block[3]);
                got.add(register(index, type.id(), p.x(), p.y(), p.z(), p.rotation()).record());
            }
            assertEquals(1, index.size(), "rotation " + rot);
            assertSame(got.get(0), got.get(1));
            assertSame(got.get(0), got.get(2));
            assertEquals(rot, got.get(0).rotation());
            assertEquals(1, events.size());
        }
    }

    @Test
    void boundsTurnWithTheRuinAndTheChunkIndexFindsIt() {
        LandmarkIndex index = new LandmarkIndex();
        LandmarkType type = catalog.byId("aetherhaven:quartzite_outpost_001");
        LandmarkRecord r0 = register(index, type.id(), 0, 64, 0, 0).record();
        LandmarkRecord r1 = register(index, type.id(), 1000, 64, 0, 1).record();
        LandmarkBox local = type.footprint();
        assertEquals(new LandmarkBox(local.minX(), 64 + local.minY(), local.minZ(), local.maxX(), 64 + local.maxY(), local.maxZ()),
            r0.bounds());
        // A quarter turn maps (x, z) to (z, -x): x spans the local z range and z the negated local x range.
        LandmarkBox b1 = r1.bounds();
        assertEquals(1000 + local.minZ(), b1.minX());
        assertEquals(1000 + local.maxZ(), b1.maxX());
        assertEquals(-local.maxX(), b1.minZ());
        assertEquals(-local.minX(), b1.maxZ());
        assertEquals(List.of(r1), index.at(1000, 64, 0));
        assertEquals(List.of(r0), index.at(0, 64, 0));
        assertTrue(index.at(500, 64, 0).isEmpty());
        assertTrue(index.at(0, 64 + local.maxY() + 1, 0).isEmpty());
        assertFalse(index.inChunk(1000 >> 5, 0).isEmpty());
        index.remove(r1.id());
        assertTrue(index.at(1000, 64, 0).isEmpty());
        assertTrue(index.inChunk(1000 >> 5, 0).isEmpty());
        assertEquals(LandmarkRegistry.Status.CREATED, register(index, type.id(), 1000, 64, 0, 1).status(),
            "a forgotten ruin registers again as a new record");
    }

    @Test
    void insideTownIsDecidedAtRegistration() {
        LandmarkIndex index = new LandmarkIndex();
        LandmarkRecord r = LandmarkRegistry.registerIn(index, catalog, "aetherhaven:quartzite_outpost_001", 0, 64, 0, 0,
            "test", 1L, box -> box.contains(0, 64, 0)).record();
        assertTrue(r.insideTown());
        LandmarkRecord thrown = LandmarkRegistry.registerIn(index, catalog, "aetherhaven:quartzite_outpost_002", 0, 64, 0, 0,
            "test", 1L, box -> { throw new IllegalStateException("towns not loaded"); }).record();
        assertFalse(thrown.insideTown(), "a failed check never hides a landmark");
    }

    @Test
    void theSnapshotIsACopyAndFollowsChanges() {
        LandmarkIndex index = new LandmarkIndex();
        LandmarkRecord r = register(index, "aetherhaven:quartzite_outpost_001", 0, 64, 0, 0).record();
        LandmarkIndex.Snapshot before = index.snapshot();
        r.setState(LandmarkState.CLEARED);
        assertEquals(LandmarkState.WILD, before.records().get(0).state(), "a snapshot never changes");
        index.changed(r.id());
        assertEquals(LandmarkState.CLEARED, index.snapshot().records().get(0).state());
        assertTrue(index.snapshot().revision() > before.revision());
    }
}
