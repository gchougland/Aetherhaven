package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The Patrons' Box arithmetic and its data file (m2-box6), without a server. */
@Tag("curiosities")
class MuseumPatronsBoxTuningTest {
    private static MuseumPatronsBoxTuning core() {
        var in = MuseumPatronsBoxTuningTest.class.getClassLoader().getResourceAsStream("Server/Aetherhaven/Museum/Patrons/core_patrons_box.json");
        assertNotNull(in, "the core file is shipped");
        JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        return MuseumPatronsBoxTuning.DEFAULT.with(json, "core");
    }

    @Test
    void theCoreFileMatchesTheDefaults() {
        MuseumPatronsBoxTuning t = core();
        assertEquals(MuseumPatronsBoxTuning.DEFAULT.describe(), t.describe());
        assertEquals(MuseumPatronsBoxTuning.DEFAULT.states(), t.states());
    }

    @Test
    void theRateGrowsWithTheCollection() {
        MuseumPatronsBoxTuning t = core();
        assertEquals(0, t.dailyCoins(0, 284, 0));
        assertEquals(1, t.dailyCoins(1, 284, 0));
        // 60 pieces: 1 + 3 + two Count steps (23 and 57) = 6.
        assertEquals(6, t.dailyCoins(60, 284, 0));
        assertEquals(8, t.dailyCoins(60, 284, 2));
        // The whole museum: 1 + 14.2 + 14 wings + 6 steps = 35.
        assertEquals(35, t.dailyCoins(284, 284, 14));
        assertEquals(245, t.cap(35));
        assertEquals(10, t.cap(1), "a small box still holds the minimum");
    }

    @Test
    void theBoxFillsByDayUpToItsCap() {
        assertEquals(6, MuseumPatronsBoxTuning.accrued(0, 10, 11, 6, 42));
        assertEquals(18, MuseumPatronsBoxTuning.accrued(0, 10, 13, 6, 42));
        assertEquals(42, MuseumPatronsBoxTuning.accrued(0, 10, 200, 6, 42));
        assertEquals(5, MuseumPatronsBoxTuning.accrued(5, 10, 9, 6, 42), "a clock that went back pays nothing");
        assertEquals(50, MuseumPatronsBoxTuning.accrued(50, 10, 20, 6, 42), "a box over a lowered cap is never emptied");
        assertEquals(18, MuseumPatronsBoxTuning.accrued(0, -5, -2, 6, 42), "year one has negative days");
    }

    @Test
    void theStateFollowsTheShareOfAFullBox() {
        MuseumPatronsBoxTuning t = core();
        assertEquals(0, t.stateIndex(0, 100));
        assertEquals(1, t.stateIndex(1, 100));
        assertEquals(1, t.stateIndex(33, 100));
        assertEquals(2, t.stateIndex(34, 100));
        assertEquals(2, t.stateIndex(66, 100));
        assertEquals(3, t.stateIndex(67, 100));
        assertEquals(3, t.stateIndex(100, 100));
        assertTrue(t.isBoxBlock("Aetherhaven_Museum_Patrons_Box_Half"));
        assertFalse(t.isBoxBlock("Rock_Marble_Brick"));
    }

    @Test
    void aPackFileReplacesOnlyWhatItNames() {
        MuseumPatronsBoxTuning t = core().with(JsonParser.parseString("{\"priority\": 5, \"perExhibit\": 0.1, \"capDays\": 3}").getAsJsonObject(), "pack");
        assertEquals(0.1, t.perExhibit());
        assertEquals(3, t.capDays());
        assertEquals(1, t.base());
        assertArrayEquals(new int[] {16, 1, 21}, t.cell());
        // Read twice, the same file changes nothing more.
        MuseumPatronsBoxTuning twice = t.with(JsonParser.parseString("{\"priority\": 5, \"perExhibit\": 0.1, \"capDays\": 3}").getAsJsonObject(), "pack");
        assertEquals(t.describe(), twice.describe());
        // A broken file is left out whole.
        MuseumPatronsBoxTuning broken = t.with(JsonParser.parseString("{\"cell\": [1]}").getAsJsonObject(), "broken");
        assertEquals(t.describe(), broken.describe());
    }

    @Test
    void theRecordKeepsTheBoxAndOldSavesHaveNone() {
        Gson gson = new GsonBuilder().create();
        TownMuseum old = gson.fromJson("{\"wings\":{}}", TownMuseum.class);
        assertEquals(0, old.patronsCoins());
        assertNull(old.patronsDay());
        TownMuseum museum = new TownMuseum();
        museum.setPatronsCoins(17);
        museum.setPatronsDay(-40);
        TownMuseum back = gson.fromJson(gson.toJson(museum), TownMuseum.class);
        assertEquals(17, back.patronsCoins());
        assertEquals(-40L, back.patronsDay());
    }
}
