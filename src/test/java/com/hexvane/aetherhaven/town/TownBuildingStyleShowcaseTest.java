package com.hexvane.aetherhaven.town;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.town.TownBuildingStyleShowcase.PackStyle;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TownBuildingStyleShowcaseTest {
    @AfterEach
    void reset() {
        TownBuildingStyleShowcase.replacePackEntries(List.of());
    }

    @Test
    void packLooksFollowTheCuratedOnesInOrder() {
        int curated = TownBuildingStyleShowcase.entries().size();
        TownBuildingStyleShowcase.replacePackEntries(List.of(
            new PackStyle("Zeta", "UI/Z.png", "z.name", "z.desc", null, 5),
            new PackStyle("Gingerbread", "UI/G.png", "g.name", "g.desc", "Hexvane", 1)
        ));
        List<TownBuildingStyleShowcase.Entry> all = TownBuildingStyleShowcase.entries();
        assertEquals(curated + 2, all.size());
        assertEquals("gingerbread", all.get(curated).styleId());
        assertEquals("Hexvane", all.get(curated).author());
        assertFalse(all.get(curated).marketplace());
        assertEquals("zeta", all.get(curated + 1).styleId());
        assertNotNull(TownBuildingStyleShowcase.findByStyleId("GINGERBREAD"));
    }

    @Test
    void incompleteOrCuratedIdsAreLeftOut() {
        int curated = TownBuildingStyleShowcase.entries().size();
        TownBuildingStyleShowcase.replacePackEntries(List.of(
            new PackStyle("core", "UI/C.png", "c.name", "c.desc", null, null),
            new PackStyle("noimage", " ", "n.name", "n.desc", null, null),
            new PackStyle(null, "UI/X.png", "x.name", "x.desc", null, null),
            new PackStyle("ok", "UI/O.png", "o.name", "o.desc", null, null),
            new PackStyle("OK", "UI/O2.png", "o2.name", "o2.desc", null, null)
        ));
        List<TownBuildingStyleShowcase.Entry> all = TownBuildingStyleShowcase.entries();
        assertEquals(curated + 1, all.size());
        assertEquals("ok", all.get(curated).styleId());
        assertEquals("UI/Custom/Aetherhaven/StyleShowcases/Core.png", TownBuildingStyleShowcase.findByStyleId("core").imageAssetPath());
    }
}
