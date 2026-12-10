package com.hexvane.aetherhaven.stables.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.stables.mount.MountStat;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class HorseTrackDataTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    /** The ridden top speed the time limits assume (Mount BaseSpeed 8 x sprint 1.65), in blocks a second. */
    private static final double TOP_SPEED = 13.2;

    private static HorseTrack track(MountStat stat, int level) throws Exception {
        Path file = RESOURCES.resolve("Server/Aetherhaven/HorseTracks/" + stat.id() + "_" + level + ".json");
        return HorseTrackCatalog.parse(new StringReader(Files.readString(file)));
    }

    @Test
    void everyStatHasATrackForEveryLevelAndEachCanBeFinishedInItsTime() throws Exception {
        JsonObject horse = JsonParser.parseString(Files.readString(RESOURCES.resolve("Server/Aetherhaven/Mounts/horse.json"))).getAsJsonObject();
        for (MountStat stat : MountStat.values()) {
            int levels = horse.getAsJsonObject("Stats").getAsJsonObject(stat.jsonKey()).getAsJsonArray("TrainingGold").size();
            for (int level = 1; level <= levels; level++) {
                HorseTrack track = track(stat, level);
                assertNotNull(track, stat + " " + level);
                assertTrue(track.isComplete(), stat + " " + level + " is incomplete");
                assertEquals(stat, track.stat());
                assertEquals(level, track.level());
                assertTrue(Files.isRegularFile(RESOURCES.resolve("Server/Prefabs/" + track.prefab())), "prefab of " + stat + " " + level);
                // The route: the length from the start line through every flag must be ridable within the limit at
                // the horse's speed before this lesson, with room to spare.
                double length = 0;
                double[] at = track.startLine();
                for (double[] cp : track.route()) {
                    length += Math.hypot(cp[0] - at[0], cp[2] - at[2]);
                    at = cp;
                }
                double needed = length / TOP_SPEED;
                assertTrue(track.timeLimitSeconds() > needed * 1.3,
                    stat + " " + level + ": " + track.timeLimitSeconds() + " s for a route of " + Math.round(length) + " blocks");
                // Flags are not so close together that two count at once.
                for (int i = 1; i < track.route().size(); i++) {
                    double[] a = track.route().get(i - 1);
                    double[] b = track.route().get(i);
                    assertTrue(Math.hypot(a[0] - b[0], a[2] - b[2]) > track.radius() || track.laps() > 1 && i % track.checkpointsPerLap() == 0,
                        stat + " " + level + ": flags " + (i - 1) + " and " + i + " overlap");
                }
            }
        }
    }

    @Test
    void eachTracksFlagsStandOnItsOwnLane() throws Exception {
        for (MountStat stat : MountStat.values()) {
            for (int level = 1; level <= 5; level++) {
                HorseTrack track = track(stat, level);
                JsonObject prefab = JsonParser.parseString(Files.readString(RESOURCES.resolve("Server/Prefabs/" + track.prefab()))).getAsJsonObject();
                Set<String> lane = new HashSet<>();
                for (JsonElement e : prefab.getAsJsonArray("blocks")) {
                    JsonObject b = e.getAsJsonObject();
                    String name = b.get("name").getAsString();
                    if (name.equals("Soil_Pathway") || name.equals("Soil_Mud")) {
                        lane.add(b.get("x").getAsInt() + "," + b.get("z").getAsInt());
                    }
                }
                for (double[] cp : track.route()) {
                    String cell = (int) Math.floor(cp[0]) + "," + (int) Math.floor(cp[2]);
                    assertTrue(lane.contains(cell), stat + " " + level + ": a flag at " + cell + " is off the lane");
                }
                double[] start = track.start();
                assertTrue(lane.contains((int) Math.floor(start[0]) + "," + (int) Math.floor(start[2])), stat + " " + level + ": the start is off the lane");
            }
        }
    }

    @Test
    void everyJumpCheckpointHasRoomToRecoverBothRiderAndHorse() throws Exception {
        for (int level = 1; level <= 5; level++) {
            HorseTrack track = track(MountStat.JUMP, level);
            var blocks = JsonParser.parseString(Files.readString(RESOURCES.resolve("Server/Prefabs/" + track.prefab())))
                .getAsJsonObject().getAsJsonArray("blocks");
            Set<String> path = new HashSet<>();
            Set<String> occupied = new HashSet<>();
            for (JsonElement e : blocks) {
                JsonObject b = e.getAsJsonObject();
                String cell = b.get("x") + "," + b.get("z");
                int y = b.get("y").getAsInt();
                if (y == -1 && b.get("name").getAsString().equals("Soil_Pathway")) path.add(cell);
                if (y >= 0 && y <= 2) occupied.add(cell);
            }
            path.removeAll(occupied);
            var points = new java.util.ArrayList<>(track.route());
            points.add(track.startLine());
            points.add(track.start());
            for (double[] point : points) {
                assertNotNull(HorseTrackSystem.findLanding((int) Math.floor(point[0]), (int) Math.floor(point[2]),
                    (x, z) -> path.contains(x + "," + z)), "Recovery at " + java.util.Arrays.toString(point) + " on Jump " + level);
            }
        }
    }

    @Test
    void eachKindOfLessonHasItsOwnFairWeatherSky() throws Exception {
        for (MountStat stat : MountStat.values()) {
            String name = HorseTrainingService.INSTANCE + "_" + Character.toUpperCase(stat.id().charAt(0)) + stat.id().substring(1);
            JsonObject config = JsonParser.parseString(Files.readString(RESOURCES.resolve("Server/Instances/" + name + "/instance.bson"))).getAsJsonObject();
            assertTrue(config.get("DeleteOnRemove").getAsBoolean(), name);
            // A void world without a tint draws grass and leaves black.
            String tint = config.getAsJsonObject("WorldGen").has("Tint") ? config.getAsJsonObject("WorldGen").get("Tint").getAsString() : "";
            assertTrue(tint.matches("#[0-9a-fA-F]{6}") && !tint.equals("#000000"), name + " needs a grass tint, has '" + tint + "'");
            String env = config.getAsJsonObject("WorldGen").get("Environment").getAsString();
            Path envFile = RESOURCES.resolve("Server/Environments/Aetherhaven/" + env + ".json");
            assertTrue(Files.isRegularFile(envFile), name + " names a missing environment " + env);
            String forecast = Files.readString(envFile);
            assertTrue(!forecast.contains("Rain") && !forecast.contains("Storm") && !forecast.contains("Fog"), env + " must stay fair");
        }
        for (MountStat stat : MountStat.values()) {
            for (int level = 1; level <= 5; level++) {
                for (HorseTrack.Tree tree : track(stat, level).trees()) {
                    assertTrue(tree.prefab().startsWith("Trees/") && tree.prefab().endsWith(".prefab.json"), tree.prefab());
                }
            }
        }
    }

    @Test
    void theTrackWorldRemovesItselfWhenEmptyAndIsDeleted() throws Exception {
        JsonObject config = JsonParser.parseString(Files.readString(
            RESOURCES.resolve("Server/Instances/" + HorseTrainingService.INSTANCE + "/instance.bson"))).getAsJsonObject();
        assertTrue(config.get("DeleteOnRemove").getAsBoolean());
        assertTrue(config.get("DeleteOnUniverseStart").getAsBoolean(), "a track world left by a crash is gone at the next start");
        assertEquals("Void", config.getAsJsonObject("WorldGen").get("Type").getAsString());
        JsonArray removal = config.getAsJsonObject("Plugin").getAsJsonObject("Instance").getAsJsonArray("RemovalConditions");
        assertTrue(removal.toString().contains("\"WorldEmpty\""));
    }

    @Test
    void wrenOffersEveryLessonWithItsPriceAndEveryLineExists() throws Exception {
        String dialogue = Files.readString(RESOURCES.resolve("Server/Aetherhaven/Dialogue/aetherhaven_stablemaster.json"));
        String villager = Files.readString(RESOURCES.resolve("Server/Languages/en-US/aetherhaven_stablemaster.lang"));
        String sale = Files.readString(RESOURCES.resolve("Server/Languages/en-US/aetherhaven_stables.lang"));
        JsonObject horse = JsonParser.parseString(Files.readString(RESOURCES.resolve("Server/Aetherhaven/Mounts/horse.json"))).getAsJsonObject();
        for (MountStat stat : MountStat.values()) {
            JsonArray gold = horse.getAsJsonObject("Stats").getAsJsonObject(stat.jsonKey()).getAsJsonArray("TrainingGold");
            for (int level = 1; level <= 5; level++) {
                String key = "lesson." + stat.id() + "." + level;
                assertTrue(dialogue.contains("aetherhaven_stablemaster." + key), "Wren does not offer " + key);
                String price = "(" + gold.get(level - 1).getAsLong() + " gold)";
                int l = level;
                assertTrue(villager.lines().anyMatch(line -> line.startsWith(key + "=") && line.endsWith(price)), key + " must show " + price);
                assertTrue(sale.lines().anyMatch(line -> line.startsWith("track." + stat.id() + "." + l + "=")), "track name " + key);
            }
        }
        for (String k : new String[] {"failed", "noHorse", "busy", "resting", "maxed", "noGold", "leaving", "arrived", "putBack",
            "passed", "timeout", "left", "fellOff", "hud.title", "hud.toStart", "hud.progress", "hud.progressLaps", "hud.mount",
            "hud.ride", "hud.passed", "hud.failed", "stat.speed", "stat.jump", "stat.health"}) {
            assertTrue(sale.lines().anyMatch(line -> line.startsWith("train." + k + "=")), "missing train." + k);
        }
        // The HUD document has every element the Java sets.
        String ui = Files.readString(RESOURCES.resolve("Common/UI/Custom/" + HorseTrackHud.UI));
        for (String id : new String[] {"#HorseTrackTitle", "#HorseTrackTimer", "#HorseTrackProgress", "#HorseTrackStatus"}) {
            assertTrue(ui.contains(id + " {"), "HUD lacks " + id);
        }
    }
}
