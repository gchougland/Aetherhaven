package com.hexvane.aetherhaven.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.api.AddonRegistration;
import com.hexvane.aetherhaven.api.TownSettingRows;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Hook H7 on the page: no row, no commands; a row, one container and one bound dropdown. */
class AddonTownSettingRowsViewTest {
    private static TownRecord town() {
        return new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "world", 0, 64, 0, 1, 4, 1_700_000_000_000L);
    }

    @Test
    void withNoRowThePageGetsNothing() {
        UICommandBuilder c = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        assertFalse(AddonTownSettingRowsView.build(c, e, town(), false));
        assertEquals(0, c.getCommands().length);
        assertEquals(0, e.getEvents().length);
    }

    @Test
    void aRowIsDrawnOnceAndBound() {
        AddonRegistration handle = TownSettingRows.register(new TownSettingRows.Row("testaddon", "law", "testaddon.law",
            List.of(new TownSettingRows.Choice("quiet", "testaddon.law.quiet"), new TownSettingRows.Choice("open", "testaddon.law.open")),
            "quiet"));
        try {
            UICommandBuilder first = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            assertTrue(AddonTownSettingRowsView.build(first, events, town(), false));
            // appendInline container, clear, append row, label, entries, value
            assertEquals(6, first.getCommands().length);
            assertEquals(1, events.getEvents().length);
            UICommandBuilder again = new UICommandBuilder();
            assertTrue(AddonTownSettingRowsView.build(again, new UIEventBuilder(), town(), true));
            assertEquals(5, again.getCommands().length, "a rebuild clears and redraws, never adds a second container");
        } finally {
            handle.unregister();
        }
    }
}
