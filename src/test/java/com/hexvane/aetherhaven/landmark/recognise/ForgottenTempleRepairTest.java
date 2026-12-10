package com.hexvane.aetherhaven.landmark.recognise;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.plot.GaiaStatueAppearance;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ForgottenTempleRepairTest {
    private record Cell(int x, int y, int z) {
        Cell(RuinTestWorld.Block block) { this(block.x(), block.y(), block.z()); }
    }

    @Test void everyEntranceKeepsItsPortalAndGetsAReachableRevivalStatueAndInteriorRepairs() throws Exception {
        assumeTrue(RuinTestWorld.installed());
        try (var zip = new ZipFile(RuinTestWorld.assets().toFile())) {
            int sources = 0;
            for (String biome : List.of("Grasslands", "Drylands", "Snowlands", "Firelands")) {
                var root = RuinTestWorld.RESOURCES.resolve("Server");
                JsonObject type = JsonParser.parseString(Files.readString(root.resolve(
                    "Aetherhaven/Landmarks/Forgotten_Temple_" + biome + ".json"))).getAsJsonObject();
                assertTrue(type.getAsJsonArray("tags").contains(new com.google.gson.JsonPrimitive("default_world")));
                var plan = type.getAsJsonObject("outpost");
                assertEquals(1, plan.getAsJsonArray("stages").size());
                String constructionId = plan.get("constructionId").getAsString();
                var construction = JsonParser.parseString(Files.readString(root.resolve(
                    "Aetherhaven/Buildings/Outposts/" + constructionId + ".json"))).getAsJsonObject();
                String prefab = construction.get("prefabPath").getAsString();
                var overlay = RuinTestWorld.parse(prefab, Files.readString(root.resolve("Prefabs/" + prefab)));
                var sleepPoints = construction.getAsJsonArray("pois").asList().stream()
                    .map(element -> element.getAsJsonObject())
                    .filter(point -> "SLEEP".equals(point.get("interactionKind").getAsString())).toList();
                assertTrue(sleepPoints.size() >= 2, biome);
                assertEquals(sleepPoints.size(), construction.get("maxHomeResidents").getAsInt(), biome);
                assertEquals(sleepPoints.size(), plan.get("beds").getAsInt(), biome);
                var bedRoots = new java.util.HashSet<Cell>();
                for (var point : sleepPoints) {
                    var bed = new Cell(point.get("localX").getAsInt(), point.get("localY").getAsInt(),
                        point.get("localZ").getAsInt());
                    assertTrue(bedRoots.add(bed), biome);
                    assertTrue(overlay.blocks().stream().anyMatch(block -> bed.equals(new Cell(block))
                        && point.get("blockTypeId").getAsString().equals(block.name())), biome);
                }
                Set<Cell> edited = overlay.blocks().stream().map(Cell::new).collect(Collectors.toSet());
                var shrine = construction.getAsJsonArray("pois").get(0).getAsJsonObject();
                var at = new Cell(shrine.get("localX").getAsInt(), shrine.get("localY").getAsInt(), shrine.get("localZ").getAsInt());
                assertTrue(GaiaStatueAppearance.isGaiaStatue(shrine.get("blockTypeId").getAsString()));
                assertTrue(overlay.blocks().stream().anyMatch(b -> at.equals(new Cell(b))
                    && shrine.get("blockTypeId").getAsString().equals(b.name())));
                for (var path : type.getAsJsonArray("prefabs")) {
                    var vanilla = RuinTestWorld.prefab(zip, "Server/Prefabs/" + path.getAsString());
                    if ("Grasslands".equals(biome)) assertStairwellOpen(vanilla, overlay);
                    if (!"Grasslands".equals(biome)) {
                        assertPortalDescent(biome, vanilla, overlay);
                    }
                    var portal = vanilla.blocks().stream().filter(b -> "Forgotten_Temple_Portal_Enter".equals(b.name())).toList();
                    assertEquals(9, portal.size(), path.toString());
                    for (var part : portal) assertFalse(edited.contains(new Cell(part)), path.toString());
                    int portalY = portal.getFirst().y();
                    assertTrue(overlay.blocks().stream().anyMatch(b -> b.y() <= portalY + 2 && b.name().contains("Brick")));
                    assertTrue(overlay.blocks().stream().anyMatch(b -> b.y() >= 0 && b.name().contains("Brick")));
                    sources++;
                }
            }
            assertEquals(5, sources);
            var instances = RuinTestWorld.RESOURCES.resolve("Server/Instances");
            assertFalse(Files.exists(instances.resolve("Forgotten_Temple")));
            assertFalse(Files.exists(instances.resolve("Forgotten_Temple_Goblins")));
        }
    }

    private static void assertStairwellOpen(RuinTestWorld.Prefab entrance, RuinTestWorld.Prefab repairs) {
        var blocks = new java.util.HashMap<Cell, String>();
        entrance.blocks().forEach(b -> blocks.put(new Cell(b), b.name()));
        repairs.blocks().forEach(b -> blocks.put(new Cell(b), b.name()));
        // Anchor-relative heights of the original flight down to the first underground landing.
        int[] treadHeights = {3, 2, 1, 1, 0, 0, 0};
        for (int step = 0; step < treadHeights.length; step++) {
            int z = -9 - step;
            for (int x = -5; x <= -4; x++) {
                var tread = new Cell(x, treadHeights[step], z);
                assertNotEquals("Empty", blocks.getOrDefault(tread, "Empty"), tread.toString());
                for (int dy = 1; dy <= 3; dy++) {
                    var headroom = new Cell(x, tread.y() + dy, z);
                    assertEquals("Empty", blocks.getOrDefault(headroom, "Empty"), headroom.toString());
                }
            }
        }
        // At the bend a player's body spans adjacent treads. Check the whole
        // landing width using the height of the higher tread entering each turn.
        assertClearAbove(blocks, -3, -3, -15, -14, 0);
        assertClearAbove(blocks, -3, -2, -16, -15, -1);
        assertClearAbove(blocks, -2, 1, -17, -16, -2);
        for (int x = -1; x <= 1; x++) {
            assertEquals("Rock_Marble_Brick_Smooth", blocks.get(new Cell(x, 3, -16)),
                "The gallery landing above the turn should be full paving");
        }
    }

    private static void assertPortalDescent(String biome, RuinTestWorld.Prefab entrance, RuinTestWorld.Prefab repairs) {
        var blocks = new java.util.HashMap<Cell, String>();
        entrance.blocks().forEach(b -> blocks.put(new Cell(b), b.name()));
        repairs.blocks().forEach(b -> blocks.put(new Cell(b), b.name()));
        if ("Snowlands".equals(biome)) {
            // Native northern entrance and east-turning flight, relative to the vanilla anchor.
            for (int z = -1; z <= 1; z++) checkWalkwayRow(blocks, -1, 1, z, z + 3);
            for (int z = -4; z <= -2; z++) {
                checkWalkwayRow(blocks, -1, 1, z, 1);
                for (int x = 2; x <= 8; x++) checkWalkwayRow(blocks, x, x, z, 3 - x);
                checkWalkwayRow(blocks, 9, 11, z, -6);
            }
            for (int z = -1; z <= 1; z++) checkWalkwayRow(blocks, 9, 11, z, -7 - z);
            // Both lower wings reach the nave on either side of the central statue.
            for (int firstZ : List.of(0, 8)) {
                for (int z = firstZ; z < firstZ + 3; z++) {
                    checkWalkwayRow(blocks, 1, 3, z, -9);
                    for (int x = -4; x <= 0; x++) checkWalkwayRow(blocks, x, x, z, x - 9);
                    checkWalkwayRow(blocks, -7, -5, z, -14);
                }
            }
            for (int x : List.of(-4, 4)) {
                assertEquals("Rock_Shale_Brick_Ornate", blocks.get(new Cell(x, 5, 5)),
                    "The flanking Gaia statues must stand on a full pedestal");
            }
            return;
        }
        if ("Drylands".equals(biome)) {
            assertDrylandsCurvedStair(blocks);
            for (int x : List.of(-3, 3)) {
                assertEquals("Rock_Sandstone_White_Brick", blocks.get(new Cell(x, 2, 12)));
                assertEquals("Rock_Sandstone_Brick_Pillar_Base", blocks.get(new Cell(x, 3, 12)));
            }
            for (int z = 6; z <= 11; z++) {
                int floor = Math.min(4, 13 - z);
                checkWalkwayRow(blocks, -2, 2, z, floor);
                if (z == 9 || z == 10) {
                    for (int x = -2; x <= 2; x++) {
                        assertEquals("Rock_Sandstone_Brick_Stairs", blocks.get(new Cell(x, floor, z)));
                    }
                }
            }
            return;
        }
        // Both rows at the entrance must be steps across the full width of the doorway.
        for (int x = -2; x <= 2; x++) {
            assertEquals("Rock_Basalt_Brick_Stairs", blocks.get(new Cell(x, 2, 9)));
            assertEquals("Rock_Basalt_Brick_Stairs", blocks.get(new Cell(x, 3, 8)));
        }
        // The central top flight connects to two side flights at the first landing.
        for (int z = 2; z >= -3; z--) checkWalkwayRow(blocks, -2, 2, z, z + 1);
        for (int z = -6; z <= -4; z++) checkWalkwayRow(blocks, -6, 6, z, -3);
        for (int z = -3; z <= 6; z++) {
            checkWalkwayRow(blocks, -6, -4, z, -z - 6);
            checkWalkwayRow(blocks, 4, 6, z, -z - 6);
        }
        // Both return landings feed a final continuous run down to the volcanic nave.
        for (int x : List.of(-6, -5, -4, 4, 5, 6)) {
            assertEquals("Rock_Basalt_Brick_Smooth", blocks.get(new Cell(x, -12, 6)));
        }
        for (int x = -1; x <= 1; x++) {
            assertEquals("Rock_Basalt_Brick_Stairs", blocks.get(new Cell(x, -12, 7)));
        }
        for (int z = 7; z <= 8; z++) checkWalkwayRow(blocks, -6, 6, z, -12);
        for (int z = 6; z >= -6; z--) checkWalkwayRow(blocks, -1, 1, z, z - 19);
    }

    private static void assertDrylandsCurvedStair(java.util.Map<Cell, String> blocks) {
        // The entrance floor above the lower hall should be solid. The original
        // white-brick flight turns east, then doubles back beneath this floor.
        for (int z = 2; z <= 7; z++) {
            for (int x = -1; x <= 1; x++) {
                assertEquals("Rock_Sandstone_White_Brick", blocks.get(new Cell(x, 4, z)));
            }
        }
        var start = new Cell(0, 4, 2);
        var visited = new java.util.HashSet<Cell>();
        var queue = new java.util.ArrayDeque<Cell>();
        visited.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            Cell tread = queue.remove();
            for (int[] dir : List.of(new int[]{1, 0}, new int[]{-1, 0}, new int[]{0, 1}, new int[]{0, -1})) {
                for (int dy = -1; dy <= 1; dy++) {
                    var next = new Cell(tread.x() + dir[0], tread.y() + dy, tread.z() + dir[1]);
                    if (next.x() < -1 || next.x() > 11 || next.z() < -5 || next.z() > 11
                        || next.y() < -9 || next.y() > 4 || visited.contains(next)) continue;
                    if (sandstoneTreadHeight(blocks, next) == Integer.MIN_VALUE
                        || Math.abs(sandstoneTreadHeight(blocks, next) - sandstoneTreadHeight(blocks, tread)) > 1) continue;
                    if (java.util.stream.IntStream.rangeClosed(1, 3).allMatch(h ->
                        "Empty".equals(blocks.getOrDefault(new Cell(next.x(), next.y() + h, next.z()), "Empty")))) {
                        visited.add(next);
                        queue.add(next);
                    }
                }
            }
        }
        for (var tread : List.of(new Cell(1, 3, -1), new Cell(5, 1, -3), new Cell(9, -1, -2),
                                 new Cell(10, -2, 1), new Cell(10, -3, 3), new Cell(8, -5, 6),
                                 new Cell(4, -7, 9), new Cell(0, -9, 10))) {
            assertTrue(visited.contains(tread), "Curved sandstone descent must reach " + tread);
        }
    }

    private static int sandstoneTreadHeight(java.util.Map<Cell, String> blocks, Cell tread) {
        return switch (blocks.getOrDefault(tread, "Empty")) {
            case "Rock_Sandstone_White_Brick" -> 2 * tread.y() + 2;
            case "Rock_Sandstone_White_Brick_Half" -> 2 * tread.y() + 1;
            default -> Integer.MIN_VALUE;
        };
    }

    private static void checkWalkwayRow(java.util.Map<Cell, String> blocks, int minX, int maxX, int z, int y) {
        for (int x = minX; x <= maxX; x++) {
            var tread = new Cell(x, y, z);
            assertTrue(blocks.getOrDefault(tread, "Empty").contains("_Brick"), tread.toString());
        }
        assertClearAbove(blocks, minX, maxX, z, z, y);
    }

    private static void assertClearAbove(java.util.Map<Cell, String> blocks, int minX, int maxX,
                                         int minZ, int maxZ, int higherTreadY) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = higherTreadY + 1; y <= higherTreadY + 3; y++) {
                    var headroom = new Cell(x, y, z);
                    assertEquals("Empty", blocks.getOrDefault(headroom, "Empty"), headroom.toString());
                }
            }
        }
    }
}
