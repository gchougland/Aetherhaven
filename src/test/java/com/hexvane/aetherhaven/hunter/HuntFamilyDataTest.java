package com.hexvane.aetherhaven.hunter;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HuntFamilyDataTest {
    private static final String SLIMES = """
        {"Id":"pack_slimes","Name":"Slimes","Description":"A slime.","Role":"Pack_Hunt_Slime","Icon":"Gel",
         "UnlockItems":10,"UnlockGold":60,"Drops":{"Gel":3,"Pink_Gel":1}}""";

    @Test void readsAFamily() {
        var f = HuntFamilyData.parse(JsonParser.parseString(SLIMES).getAsJsonObject());
        assertEquals("pack_slimes", f.id());
        assertEquals(3, f.drops().get("Gel"));
        assertNull(f.nativeDropList(), "data families always pay fixed drops");
    }

    @Test void theUnlockSampleMustBeLoot() {
        var json = JsonParser.parseString(SLIMES.replace("\"Icon\":\"Gel\"", "\"Icon\":\"Stone\"")).getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> HuntFamilyData.parse(json));
    }

    @Test void namesWhatIsMissing() {
        var f = HuntFamilyData.parse(JsonParser.parseString(SLIMES).getAsJsonObject());
        assertEquals("role Pack_Hunt_Slime", HuntFamilyData.missing(f, r -> false, i -> true));
        assertEquals("item Pink_Gel", HuntFamilyData.missing(f, r -> true, "Gel"::equals));
        assertNull(HuntFamilyData.missing(f, r -> true, i -> true));
    }
}
