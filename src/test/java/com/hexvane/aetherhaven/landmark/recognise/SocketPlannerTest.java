package com.hexvane.aetherhaven.landmark.recognise;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Where the claim socket goes, over the real vanilla prefab files at all four rotations: the cell chosen, what it
 * replaces, and that a ruin never gets a second socket.
 */
@Tag("curiosities")
class SocketPlannerTest {
    private static final String SOCKET = LandmarkSockets.BLOCK_ID;
    private static final int OX = 211;
    private static final int OY = 117;
    private static final int OZ = -1453;

    /** A ruin pasted on flat natural ground whose surface is at the ruin's own ground level. */
    private record Site(RuinTestWorld world, RuinFingerprint fingerprint, List<LandmarkType.Socket> sockets,
                        LandmarkRotation.Placement placement, LandmarkBox box) {
        SocketPlanner.Plan plan() {
            return SocketPlanner.plan(sockets, placement, fingerprint::avoidsColumn, SOCKET, world);
        }

        int[] world(int lx, int ly, int lz) {
            return LandmarkRotation.toWorld(placement.x(), placement.y(), placement.z(), placement.rotation(), lx, ly, lz);
        }

        /** The prefab-local column of a world cell. */
        int[] local(int x, int z) {
            int[] back = LandmarkRotation.rotate(x - placement.x(), 0, z - placement.z(), 4 - placement.rotation());
            return new int[] {back[0], back[2]};
        }

        void apply(SocketPlanner.Plan plan) {
            assertEquals(SocketPlanner.Kind.PLACE, plan.kind());
            world.set(plan.x(), plan.y(), plan.z(), SOCKET);
            if (plan.clearedAbove() != null) {
                world.set(plan.x(), plan.y() + 1, plan.z(), SocketPlanner.AIR);
            }
        }
    }

    private static ZipFile game() throws Exception {
        Assumptions.assumeTrue(RuinTestWorld.installed(), "the pre-release game is not installed");
        return new ZipFile(RuinTestWorld.assets().toFile());
    }

    private static Site site(ZipFile zip, String variant, int rotation, int groundLift) throws Exception {
        RuinTestWorld world = new RuinTestWorld();
        RuinTestWorld.Prefab prefab = RuinTestWorld.ruin(zip, variant);
        world.paste(zip, prefab, OX, OY, OZ, rotation, groundLift);
        LandmarkBox box = RuinTestWorld.footprint(variant).placed(OX, OY, OZ, rotation);
        world.ground(prefab, OX, OY, OZ, rotation, box, OY + groundLift, 8);
        return new Site(world, RuinTestWorld.fingerprint(variant), RuinTestWorld.sockets(variant),
            new LandmarkRotation.Placement(OX, OY, OZ, rotation), box);
    }

    private static void assertGoodCell(Site site, SocketPlanner.Plan plan, String what) {
        assertEquals(SocketPlanner.Kind.PLACE, plan.kind(), what);
        assertNotNull(plan.replaced(), what);
        assertTrue(SocketPlacer.plainFloorName(plan.replaced()), what + " replaces " + plan.replaced());
        assertEquals(plan.replaced(), site.world().get(plan.x(), plan.y(), plan.z()), what);
        assertFalse(site.world().hasBlockData(plan.x(), plan.y(), plan.z()), what + " replaces a block with data");
        int[] local = site.local(plan.x(), plan.z());
        assertFalse(site.fingerprint().avoidsColumn(local[0], local[1]), what + " stands on a dirt path column");
        assertTrue(site.box().contains(plan.x(), plan.y(), plan.z()), what + " is outside the ruin");
        for (int up = plan.clearedAbove() == null ? 1 : 2; up <= SocketPlanner.CLEAR_ABOVE; up++) {
            assertEquals(SocketPlanner.AIR, site.world().get(plan.x(), plan.y() + up, plan.z()), what + " has no room above");
        }
    }

    @Test
    void everyRuinAtEveryRotationGetsItsFirstChoiceOnAnOpenFloor() throws Exception {
        try (ZipFile zip = game()) {
            StringBuilder table = new StringBuilder();
            for (String v : RuinTestWorld.VARIANTS) {
                String first = null;
                for (int rotation = 0; rotation < 4; rotation++) {
                    Site site = site(zip, v, rotation, 0);
                    SocketPlanner.Plan plan = site.plan();
                    String what = v + " turned " + rotation;
                    assertGoodCell(site, plan, what);
                    assertEquals(0, plan.socketIndex(), what + " should use its first choice");
                    LandmarkType.Socket socket = site.sockets().get(0);
                    // Exactly the cell the type names, which is what LandmarkRotation.socketInWorld gives.
                    int[] expected = LandmarkRotation.socketInWorld(socket, site.placement());
                    assertEquals(expected[0], plan.x(), what);
                    assertEquals(expected[1], plan.y(), what);
                    assertEquals(expected[2], plan.z(), what);
                    assertEquals(expected[3], plan.yaw(), what);
                    assertNull(plan.clearedAbove(), what);
                    if (first == null) {
                        first = plan.replaced();
                    }
                    assertEquals(first, plan.replaced(), v + " replaces the same floor at every rotation");
                }
                table.append(String.format(Locale.ROOT, "%s: socket replaces %s at local %s%n", v, first,
                    java.util.Arrays.toString(new int[] {RuinTestWorld.sockets(v).get(0).localX(),
                        RuinTestWorld.sockets(v).get(0).localY(), RuinTestWorld.sockets(v).get(0).localZ()})));
            }
            System.out.print(table);
        }
    }

    @Test
    void aRuinNeverGetsASecondSocket() throws Exception {
        try (ZipFile zip = game()) {
            for (String v : RuinTestWorld.VARIANTS) {
                for (int rotation = 0; rotation < 4; rotation++) {
                    Site site = site(zip, v, rotation, 0);
                    SocketPlanner.Plan plan = site.plan();
                    site.apply(plan);
                    int before = site.world().blockCount();
                    // The record was lost (a crash before the save, a deleted file): the block that stands is found
                    // again and recorded, wherever in the search area it is, and nothing is placed.
                    for (int again = 0; again < 3; again++) {
                        SocketPlanner.Plan next = site.plan();
                        assertEquals(SocketPlanner.Kind.ADOPT, next.kind(), v);
                        assertEquals(plan.x(), next.x());
                        assertEquals(plan.y(), next.y());
                        assertEquals(plan.z(), next.z());
                        assertEquals(plan.yaw(), next.yaw());
                        assertNull(next.replaced());
                    }
                    assertEquals(before, site.world().blockCount());
                }
            }
        }
    }

    @Test
    void aSocketStandingAtTheFallbackIsFoundToo() throws Exception {
        try (ZipFile zip = game()) {
            for (String v : RuinTestWorld.VARIANTS) {
                Site site = site(zip, v, 3, 0);
                LandmarkType.Socket fallback = site.sockets().get(1);
                int[] at = site.world(fallback.localX(), fallback.localY(), fallback.localZ());
                site.world().set(at[0], at[1], at[2], SOCKET);
                SocketPlanner.Plan plan = site.plan();
                assertEquals(SocketPlanner.Kind.ADOPT, plan.kind(), v);
                // Which socket it is counted as does not matter where the two search areas overlap; the cell does.
                assertEquals(at[0], plan.x());
                assertEquals(at[1], plan.y());
                assertEquals(at[2], plan.z());
            }
        }
    }

    @Test
    void aBuiltOverFirstChoiceMovesTheSocketAndNeverOntoABlockWithData() throws Exception {
        try (ZipFile zip = game()) {
            for (String v : RuinTestWorld.VARIANTS) {
                for (int rotation = 0; rotation < 4; rotation++) {
                    Site site = site(zip, v, rotation, 0);
                    SocketPlanner.Plan clean = site.plan();
                    // A player stood a chest on the spot: the floor under it is no longer free.
                    site.world().set(clean.x(), clean.y() + 1, clean.z(), "Furniture_Ancient_Chest");
                    site.world().setData(clean.x(), clean.y() + 1, clean.z(), true);
                    SocketPlanner.Plan moved = site.plan();
                    String what = v + " turned " + rotation + " with the first cell built over";
                    assertGoodCell(site, moved, what);
                    assertTrue(moved.x() != clean.x() || moved.z() != clean.z() || moved.y() != clean.y(), what);
                    assertTrue(Math.abs(moved.x() - clean.x()) <= SocketPlanner.REACH_SIDEWAYS
                        && Math.abs(moved.z() - clean.z()) <= SocketPlanner.REACH_SIDEWAYS || moved.socketIndex() == 1, what);

                    // The floor block itself turned into something with data (a container sunk into the floor).
                    Site sunk = site(zip, v, rotation, 0);
                    sunk.world().setData(clean.x(), clean.y(), clean.z(), true);
                    SocketPlanner.Plan beside = sunk.plan();
                    assertGoodCell(sunk, beside, what);
                    assertFalse(beside.x() == clean.x() && beside.y() == clean.y() && beside.z() == clean.z(), what);
                }
            }
        }
    }

    @Test
    void whenTheFirstSpotIsWalledInTheFallbackIsUsedAndWhenBothAreNothingIsPlaced() throws Exception {
        try (ZipFile zip = game()) {
            for (String v : RuinTestWorld.VARIANTS) {
                Site site = site(zip, v, 1, 0);
                bury(site, site.sockets().get(0));
                SocketPlanner.Plan plan = site.plan();
                assertGoodCell(site, plan, v + " with the first spot buried");
                assertEquals(1, plan.socketIndex(), v);
                bury(site, site.sockets().get(1));
                assertEquals(SocketPlanner.Kind.NONE, site.plan().kind(), v);
            }
        }
    }

    /** Fills everything a socket could reach with glass, as if a player had built a room over it. */
    private static void bury(Site site, LandmarkType.Socket socket) {
        for (int dx = -SocketPlanner.REACH_SIDEWAYS; dx <= SocketPlanner.REACH_SIDEWAYS; dx++) {
            for (int dz = -SocketPlanner.REACH_SIDEWAYS; dz <= SocketPlanner.REACH_SIDEWAYS; dz++) {
                for (int dy = -SocketPlanner.REACH_UP_DOWN; dy <= SocketPlanner.REACH_UP_DOWN + SocketPlanner.CLEAR_ABOVE; dy++) {
                    int[] w = site.world(socket.localX() + dx, socket.localY() + dy, socket.localZ() + dz);
                    if (site.world().get(w[0], w[1], w[2]).equals(SocketPlanner.AIR)) {
                        site.world().set(w[0], w[1], w[2], "Glass_Clear");
                    }
                }
            }
        }
    }

    @Test
    void nothingIsDecidedWhileTheSpotIsNotLoaded() throws Exception {
        try (ZipFile zip = game()) {
            Site site = site(zip, "002", 0, 0);
            LandmarkType.Socket socket = site.sockets().get(0);
            int[] at = site.world(socket.localX(), socket.localY(), socket.localZ());
            site.world().unloadSection(at[0] >> 5, at[1] >> 5, at[2] >> 5);
            assertEquals(SocketPlanner.Kind.NOT_LOADED, site.plan().kind());
            site.world().loadEverything();
            assertEquals(SocketPlanner.Kind.PLACE, site.plan().kind());
        }
    }

    /** The two ruins with a yard of natural ground: the socket follows the ground when it lies higher or lower. */
    @Test
    void aYardSocketFollowsTheGround() throws Exception {
        try (ZipFile zip = game()) {
            for (int lift : new int[] {-3, -1, 1, 2, 3}) {
                for (int rotation = 0; rotation < 4; rotation++) {
                    Site site = site(zip, "004", rotation, lift);
                    SocketPlanner.Plan plan = site.plan();
                    String what = "004 turned " + rotation + " with the ground " + lift + " higher";
                    assertGoodCell(site, plan, what);
                    assertEquals(OY + lift, plan.y(), what);
                    assertTrue(plan.replaced().startsWith("Soil_"), what + " replaces " + plan.replaced());
                }
            }
            // Ground more than the reach away from where the type expects it: nothing is placed rather than
            // something odd (a wall top, say).
            Site deep = site(zip, "004", 0, -9);
            SocketPlanner.Plan plan = deep.plan();
            if (plan.kind() == SocketPlanner.Kind.PLACE) {
                assertGoodCell(deep, plan, "004 with the ground far below");
            }
        }
    }

    @Test
    void aTuftOfGrassOnTheSpotIsClearedAndRemembered() throws Exception {
        try (ZipFile zip = game()) {
            Site site = site(zip, "004", 2, 0);
            // Grass on every yard column the first socket could use.
            LandmarkType.Socket socket = site.sockets().get(0);
            for (int dx = -SocketPlanner.REACH_SIDEWAYS; dx <= SocketPlanner.REACH_SIDEWAYS; dx++) {
                for (int dz = -SocketPlanner.REACH_SIDEWAYS; dz <= SocketPlanner.REACH_SIDEWAYS; dz++) {
                    int[] w = site.world(socket.localX() + dx, 1, socket.localZ() + dz);
                    if (site.world().get(w[0], w[1], w[2]).equals(SocketPlanner.AIR)
                        && site.world().get(w[0], w[1] - 1, w[2]).startsWith("Soil_")) {
                        site.world().set(w[0], w[1], w[2], "Plant_Grass_Sharp");
                        site.world().setRotation(w[0], w[1], w[2], 3);
                    }
                }
            }
            SocketPlanner.Plan plan = site.plan();
            assertEquals(SocketPlanner.Kind.PLACE, plan.kind());
            assertEquals(0, plan.socketIndex());
            assertEquals("Plant_Grass_Sharp", plan.clearedAbove());
            assertEquals(3, plan.clearedAboveRotation());
            assertGoodCell(site, plan, "004 under grass");
            site.apply(plan);
            assertEquals(SocketPlanner.Kind.ADOPT, site.plan().kind());
        }
    }

    @Test
    void theFloorRuleTakesPlainFloorsOnly() {
        for (String ok : new String[] {"Rock_Quartzite", "Rock_Quartzite_Brick", "Rock_Quartzite_Cobble", "Wood_Softwood_Planks",
            "Soil_Grass", "Soil_Grass_Full", "Soil_Dirt", "Rock_Stone"}) {
            assertTrue(SocketPlacer.plainFloorName(ok), ok);
        }
        for (String no : new String[] {"Rock_Quartzite_Brick_Half", "Rock_Quartzite_Cobble_Stairs", "Rock_Quartzite_Cobble_Beam",
            "Soil_Pathway", "Furniture_Ancient_Chest", "Block_Spawner_Block", "Prefab_Spawner_Block", "Plant_Grass_Sharp",
            "Wood_Softwood_Planks_Half", "Aetherhaven_Landmark_Socket", "Aetherhaven_Town_Standard_Raised", "Empty", "?"}) {
            assertFalse(SocketPlacer.plainFloorName(no), no);
        }
        assertTrue(SocketPlacer.smallPlantName("Plant_Grass_Lush_Short"));
        assertFalse(SocketPlacer.smallPlantName("Plant_Crop_Mushroom_Cap_Red"));
        assertNotEquals(SocketPlanner.AIR, LandmarkSockets.BLOCK_ID);
    }
}
