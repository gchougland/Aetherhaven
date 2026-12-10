package com.hexvane.aetherhaven.museum.show;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.museum.MuseumHabitat;
import com.hexvane.aetherhaven.museum.MuseumSeat;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/** hkmuseum: the flyer template for walk habitats, and where a flyer is kept (the middle of its box, in the air). */
class HabitatFlyerTest {
    private static MuseumSeat seat(double x, double y, double z) {
        return new MuseumSeat("room", null, "bower", 0, "pack_wing", "Pack_Jar_Skipper", List.of(), null, "habitat", x, y, z, 0f, 0);
    }

    private static JsonObject template(String name) throws Exception {
        try (InputStream in = HabitatFlyerTest.class.getClassLoader().getResourceAsStream("Server/NPC/Roles/Aetherhaven/Templates/" + name + ".json")) {
            assertNotNull(in, name);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void aFlyersHomeIsInTheAirInsideItsBox() {
        // The Bower of the bug wing: 6 x 2 x 4 cells over a floor at y 129.
        MuseumHabitat bower = new MuseumHabitat("room", "bower", "pack_wing", "lawn", MuseumHabitat.WALK, 5, List.of(new int[] {-51, 129, -2, -46, 130, 1}), 0,
            null, null, Map.of(), List.of());
        Vector3d home = ShowHabitat.flyHome(bower, seat(-48.5, 129, -0.5));
        assertEquals(-48.0, home.x, 1e-9);
        assertEquals(129.9, home.y, 1e-9);
        assertEquals(0.0, home.z, 1e-9);
        assertTrue(ShowHabitat.inside(bower, home.x, home.y, home.z), "a flyer at home counts as inside, so it is never respawned");
        // Top of the flight band the template allows (1.2 over the floor) is inside too.
        assertTrue(ShowHabitat.inside(bower, home.x, 129 + 1.2, home.z));
        // A box one cell high: half way up.
        MuseumHabitat low = new MuseumHabitat("room", "low", "pack_wing", "lawn", MuseumHabitat.WALK, 5, List.of(new int[] {0, 10, 0, 3, 10, 3}), 0,
            null, null, Map.of(), List.of());
        assertEquals(10.5, ShowHabitat.flyHome(low, seat(1, 10, 1)).y, 1e-9);
    }

    @Test
    void walkersAreNotFlyers() {
        assertFalse(ShowHabitat.flies(null));
    }

    @Test
    void theFlyerTemplateFliesAndKeepsTheHabitatNaming() throws Exception {
        JsonObject fly = template("Template_Aetherhaven_Museum_Habitat_Fly");
        assertEquals("Abstract", fly.get("Type").getAsString());
        JsonObject controller = fly.getAsJsonArray("MotionControllerList").get(0).getAsJsonObject();
        assertEquals(ShowHabitat.FLY_CONTROLLER, controller.get("Type").getAsString());
        String heightParameter = controller.getAsJsonObject("MaxHeightOverGround").get("Compute").getAsString();
        double max = fly.getAsJsonObject("Parameters").getAsJsonObject(heightParameter).get("Value").getAsDouble();
        assertTrue(max <= 1.5, "flies low enough for a box two cells high: " + max);
        // Its leash and its wander circle the leash point, as the base game's passive birds do.
        String body = fly.toString();
        assertTrue(body.contains("\"Leash\"") && body.contains("WanderInCircle"));
        // A pack role keeps the Habitat naming: the museum knows it and its model.
        assertTrue(ShowHabitat.isHabitatRole("CozyBugs_Museum_Habitat_CozyBugs_Meadow_Skipper"));
        assertEquals("CozyBugs_Meadow_Skipper", ShowHabitat.modelOfRole("CozyBugs_Museum_Habitat_CozyBugs_Meadow_Skipper"));
        // The walk template is as it was: Walk, no Leash sensor.
        JsonObject walk = template("Template_Aetherhaven_Museum_Habitat");
        assertEquals("Walk", walk.getAsJsonArray("MotionControllerList").get(0).getAsJsonObject().get("Type").getAsString());
        boolean leash = false;
        for (JsonElement e : walk.getAsJsonArray("Instructions")) {
            leash |= e.toString().contains("\"Leash\"");
        }
        assertFalse(leash);
    }
}
