package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Hook H7: town setting rows stored in the town's addon data. */
class TownSettingRowsTest {
    static final TownSettingRows.Row LAW = new TownSettingRows.Row("magpies", "townLaw", "magpies_ui.law",
        List.of(new TownSettingRows.Choice("quiet", "magpies_ui.law.quiet"),
            new TownSettingRows.Choice("light", "magpies_ui.law.light"),
            new TownSettingRows.Choice("open", "magpies_ui.law.open")),
        "quiet");

    @AfterEach
    void reset() {
        TownSettingRows.clearForTests();
    }

    static TownRecord town() {
        return new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "world", 0, 64, 0, 1, 4, 1_700_000_000_000L);
    }

    @Test
    void nothingRegisteredMeansNoRowsAndNoChanges() {
        TownRecord town = town();
        assertTrue(TownSettingRows.rows().isEmpty());
        assertFalse(TownSettingRows.set(town, "magpies:townLaw", "open"));
        assertNull(town.peekAddonData("magpies"));
    }

    @Test
    void aRegisteredRowStoresValidChoicesInAddonData() {
        TownSettingRows.register(LAW);
        TownRecord town = town();
        assertEquals("quiet", TownSettingRows.value(town, LAW));
        assertNull(town.peekAddonData("magpies"), "reading the default stores nothing");

        assertTrue(TownSettingRows.set(town, LAW.id(), "open"));
        assertEquals("open", town.peekAddonData("magpies").get("townLaw").getAsString());
        assertEquals("open", TownSettingRows.value(town, LAW));

        assertFalse(TownSettingRows.set(town, LAW.id(), "anything goes"));
        assertFalse(TownSettingRows.set(town, "magpies:unknown", "open"));
        assertEquals("open", TownSettingRows.value(town, LAW));

        town.getAddonData("magpies").addProperty("townLaw", "hacked");
        assertEquals("quiet", TownSettingRows.value(town, LAW), "an invalid stored value reads as the default");
    }

    @Test
    void rowsMustBeWellFormedAndUnique() {
        assertThrows(IllegalArgumentException.class, () -> new TownSettingRows.Row("magpies", "law", "k",
            List.of(new TownSettingRows.Choice("a", "k.a")), "b"));
        TownSettingRows.register(LAW);
        assertThrows(IllegalStateException.class, () -> TownSettingRows.register(LAW));
    }
}
