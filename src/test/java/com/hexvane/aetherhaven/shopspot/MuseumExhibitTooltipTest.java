package com.hexvane.aetherhaven.shopspot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.museum.MuseumPolicy;
import com.hexvane.aetherhaven.museum.MuseumWing;
import com.hexvane.aetherhaven.museum.TownMuseum;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Which items get the "The Museum would take this." tooltip line, and when the line must be refreshed. */
class MuseumExhibitTooltipTest {
    private static MuseumWing.Exhibit exhibit(String id, List<String> aliases) {
        return new MuseumWing.Exhibit(id, null, null, null, null, null, aliases, null, null, 0, null, false, 0);
    }

    private static final MuseumWing RELICS = new MuseumWing(
        "relics", 1, "n", "d", "Relic_A",
        List.of(
            exhibit("Relic_A", List.of()),
            exhibit("Relic_B", List.of("Relic_B_Polished")),
            exhibit("Lore_Note_Old_Road", List.of()),
            exhibit("Relic_Unseated", List.of())
        ),
        List.of()
    );
    private static final MuseumWing CRITTERS = new MuseumWing(
        "critters", 2, "n", "d", "Critter_Frog",
        List.of(exhibit("Critter_Frog", List.of()), exhibit("Block_Geode", List.of())),
        List.of()
    );

    private static Set<String> wanted(TownMuseum museum) {
        return MuseumExhibitTooltip.wantedItemIds(
            List.of(RELICS, CRITTERS),
            id -> id.startsWith("Lore_Note_"),
            (wing, id) -> !"Relic_Unseated".equals(id),
            (wing, id) -> museum.donation(wing, id) != null
        );
    }

    @Test
    void anExhibitNotOnShowIsWantedWithItsAliases() {
        Set<String> wanted = wanted(new TownMuseum());
        assertEquals(Set.of("Relic_A", "Relic_B", "Relic_B_Polished", "Critter_Frog", "Block_Geode"), wanted);
    }

    @Test
    void notesAndPiecesWithNoPlaceToStandAreNeverWanted() {
        Set<String> wanted = wanted(new TownMuseum());
        assertFalse(wanted.contains("Lore_Note_Old_Road"));
        assertFalse(wanted.contains("Relic_Unseated"));
        assertFalse(wanted.contains("Stick"));
    }

    @Test
    void aPieceOnShowLosesTheLineAndItsAliasesToo() {
        TownMuseum museum = new TownMuseum();
        MuseumPolicy.record(museum, RELICS, "Relic_B", "Mira", "u", 1L);
        MuseumPolicy.record(museum, CRITTERS, "Critter_Frog", "Mira", "u", 1L);
        Set<String> wanted = wanted(museum);
        assertFalse(wanted.contains("Relic_B"));
        assertFalse(wanted.contains("Relic_B_Polished"));
        assertFalse(wanted.contains("Critter_Frog"));
        assertTrue(wanted.contains("Relic_A"));
        assertTrue(wanted.contains("Block_Geode"));
    }

    @Test
    void theFingerprintChangesWhenAPieceIsPlacedOrTakenBack() {
        TownMuseum museum = new TownMuseum();
        long empty = MuseumExhibitTooltip.fingerprint(true, museum, 7, 9);
        MuseumPolicy.record(museum, RELICS, "Relic_A", "Mira", "u", 1L);
        long placed = MuseumExhibitTooltip.fingerprint(true, museum, 7, 9);
        assertNotEquals(empty, placed);
        museum.wing("relics").donated().remove("Relic_A");
        assertEquals(empty, MuseumExhibitTooltip.fingerprint(true, museum, 7, 9));
        MuseumPolicy.record(museum, RELICS, "Relic_B", "Mira", "u", 1L);
        assertNotEquals(placed, MuseumExhibitTooltip.fingerprint(true, museum, 7, 9), "a different piece is a different record");
    }

    @Test
    void theFingerprintChangesWhenTheMuseumIsBuiltOrTheCatalogueReloads() {
        assertNotEquals(MuseumExhibitTooltip.fingerprint(false, null, 7, 9), MuseumExhibitTooltip.fingerprint(true, null, 7, 9));
        assertNotEquals(MuseumExhibitTooltip.fingerprint(true, null, 7, 9), MuseumExhibitTooltip.fingerprint(true, null, 8, 9));
    }
}
