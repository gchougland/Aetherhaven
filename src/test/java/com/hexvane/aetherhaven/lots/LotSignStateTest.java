package com.hexvane.aetherhaven.lots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The sign shows a held lot with its own block state, and every lots check still knows it for a Lot Sign. */
@Tag("curiosities")
class LotSignStateTest {
    @Test
    void bothStatesOfTheSignAreALotSign() {
        assertTrue(LotsConstants.isLotSignId("Aetherhaven_Lot_Sign"));
        assertTrue(LotsConstants.isLotSignId("*Aetherhaven_Lot_Sign_State_Definitions_Held"));
        assertFalse(LotsConstants.isLotSignId("Aetherhaven_Plot_Sign"));
        assertFalse(LotsConstants.isLotSignId("*Aetherhaven_Plot_Sign_State_Definitions_Held"));
        assertFalse(LotsConstants.isLotSignId("Aetherhaven_Lot_Sign_Extra"));
        assertFalse(LotsConstants.isLotSignId(null));
        assertFalse(LotsConstants.isLotSign(null));
    }

    @Test
    void heldAndFreeNameTheRightStates() {
        assertEquals("Held", LotSignState.stateFor(true));
        assertEquals("default", LotSignState.stateFor(false));
    }

    @Test
    void theHeldStateShipsWithItsModel() throws IOException {
        JsonObject item;
        try (InputStream in = resource("Server/Item/Items/Aetherhaven/" + LotsConstants.LOT_SIGN_ITEM_ID + ".json")) {
            item = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        JsonObject held = item.getAsJsonObject("BlockType").getAsJsonObject("State").getAsJsonObject("Definitions")
            .getAsJsonObject(LotsConstants.LOT_SIGN_HELD_STATE);
        assertNotNull(held, "the Held state is missing");
        String model = held.get("CustomModel").getAsString();
        assertEquals("Blocks/Aetherhaven/Boards/Lot_Sign_Held.blockymodel", model);
        try (InputStream in = resource("Common/" + model)) {
            assertNotNull(in);
        }
    }

    private static InputStream resource(String path) {
        InputStream in = LotSignStateTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(in, path);
        return in;
    }
}
