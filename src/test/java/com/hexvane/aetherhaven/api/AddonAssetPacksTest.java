package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** An addon's second asset pack: its name and the folder it may point at. Finding the folder is EmbeddedPackFolderTest. */
class AddonAssetPacksTest {
    @Test
    void thePackIsNamedAfterTheAddon() {
        assertEquals("Hexvane:CozyTalesBugCatchingAetherhaven", AddonAssetPacks.packId("Hexvane", "CozyTalesBugCatching"));
    }

    @Test
    void theFolderNameIsTidiedAndCannotLeaveTheJar() {
        assertEquals("aetherhaven-pack", AddonAssetPacks.checkFolder("/aetherhaven-pack/"));
        assertEquals("packs/aetherhaven", AddonAssetPacks.checkFolder("packs\\aetherhaven"));
        assertThrows(IllegalArgumentException.class, () -> AddonAssetPacks.checkFolder(" "));
        assertThrows(IllegalArgumentException.class, () -> AddonAssetPacks.checkFolder("/"));
        assertThrows(IllegalArgumentException.class, () -> AddonAssetPacks.checkFolder("../other"));
        assertThrows(IllegalArgumentException.class, () -> AddonAssetPacks.checkFolder("a//b"));
    }
}
