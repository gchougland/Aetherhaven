package com.hexvane.aetherhaven.landmark.recognise;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The socket's saved facts on a landmark record: what other features read, and what an undo needs. */
@Tag("curiosities")
class LandmarkSocketsTest {
    private static LandmarkRecord record() {
        return new Gson().fromJson("""
            {"id":"6f1c2f0e-5d0a-4b53-9d5e-0a3d3c0f8a11","type":"aetherhaven:quartzite_outpost_002","origin":[-628,115,-92],
             "rotation":3,"boundsMin":[-637,109,-107],"boundsMax":[-620,123,-83],"state":"WILD","registeredAt":5,"source":"recognised"}
            """, LandmarkRecord.class);
    }

    @Test
    void aRecordWithoutASocketSaysSo() {
        LandmarkRecord r = record();
        assertNull(LandmarkSockets.of(r));
        assertFalse(LandmarkSockets.isSocketCell(r, 0, 0, 0));
        // Asking does not create the addon data, so a record that never got a socket saves no empty entry.
        assertTrue(r.addonDataView().isEmpty());
    }

    @Test
    void thePlacedSocketAndWhatItReplacedSurviveSavingAndLoading() {
        LandmarkRecord r = record();
        LandmarkSockets.Placed placed = new LandmarkSockets.Placed(-627, 116, -98, 3, 0, false,
            "Rock_Quartzite_Cobble", 2, "Plant_Grass_Sharp", 1, 1_795_680_000_000L);
        LandmarkSockets.write(r.getAddonData(LandmarkSockets.ADDON_NAMESPACE), placed);
        assertEquals(placed, LandmarkSockets.of(r));
        assertTrue(LandmarkSockets.isSocketCell(r, -627, 116, -98));
        assertFalse(LandmarkSockets.isSocketCell(r, -627, 117, -98));
        // copy() is the round trip the world file makes: the socket is there after a restart, so none is placed again.
        LandmarkRecord loaded = r.copy();
        assertEquals(placed, LandmarkSockets.of(loaded));
        assertNotNull(loaded.addonDataView().get(LandmarkSockets.ADDON_NAMESPACE));
    }

    @Test
    void anAdoptedSocketCarriesNoReplacedBlock() {
        LandmarkRecord r = record();
        LandmarkSockets.Placed first = new LandmarkSockets.Placed(1, 2, 3, 0, 0, false, "Soil_Grass", 0, null, 0, 9L);
        LandmarkSockets.write(r.getAddonData(LandmarkSockets.ADDON_NAMESPACE), first);
        LandmarkSockets.Placed adopted = new LandmarkSockets.Placed(1, 2, 3, 1, 1, true, null, 0, null, 0, 10L);
        LandmarkSockets.write(r.getAddonData(LandmarkSockets.ADDON_NAMESPACE), adopted);
        LandmarkSockets.Placed read = LandmarkSockets.of(r.copy());
        assertEquals(adopted, read);
        assertNull(read.replacedBlock());
        assertTrue(read.adopted());
    }

    @Test
    void brokenSavedDataReadsAsNoSocket() {
        LandmarkRecord r = record();
        r.getAddonData(LandmarkSockets.ADDON_NAMESPACE).addProperty("cell", "here");
        assertNull(LandmarkSockets.of(r));
        r.getAddonData(LandmarkSockets.ADDON_NAMESPACE).add("cell", new Gson().toJsonTree(new int[] {1, 2}));
        assertNull(LandmarkSockets.of(r));
    }
}
