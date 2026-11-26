package com.hexvane.aetherhaven.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Hook 4: the names a prefab file uses that are not loaded, read without the engine's prefab reader. */
class PrefabBlockCheckTest {
    private static final Set<String> LOADED = Set.of("Rock_Stone_Cobble", "Wood_Softwood_Planks", "Empty");

    private static PrefabJsonStream.Scan testPrefab() throws Exception {
        Path file = Path.of(PrefabBlockCheckTest.class.getResource("/prefab-block-check/Missing_Block_Hut.prefab.json").toURI());
        return PrefabJsonStream.scan(file);
    }

    @Test
    void aPrefabThatNamesAMissingBlockIsNamedOncePerName() throws Exception {
        List<String> missing = PrefabBlockCheck.missing(testPrefab(), (v, n) -> n, LOADED::contains, f -> false);
        // In file order, the chance prefix stripped as the engine strips it, each name once, fluids after blocks.
        assertEquals(List.of("Test_Missing_Moth_Lamp", "Test_Missing_Light_Sheet", "Test_Missing_Honey"), missing);
    }

    @Test
    void namesAreLookedUpAfterTheBlockMigration() throws Exception {
        Map<String, String> renamed = Map.of("Test_Missing_Moth_Lamp", "Rock_Stone_Cobble", "Test_Missing_Light_Sheet", "Empty");
        List<String> missing = PrefabBlockCheck.missing(testPrefab(), (v, n) -> {
            assertEquals(11, v, "the prefab's own blockIdVersion");
            return renamed.getOrDefault(n, n);
        }, LOADED::contains, "Test_Missing_Honey"::equals);
        assertTrue(missing.isEmpty(), missing.toString());
    }

    @Test
    void aPrefabWithEveryBlockLoadedNamesNothing() {
        var scan = PrefabJsonStream.scan("""
            {"version":8,"blocks":[{"x":0,"y":0,"z":0,"name":"Rock_Stone_Cobble"},{"x":0,"y":1,"z":0,"name":"Empty"}]}
            """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(PrefabBlockCheck.missing(scan, (v, n) -> n, LOADED::contains, f -> true).isEmpty());
    }

    @Test
    void unreadableJsonNamesNothingSoTodaysBehaviourStays() {
        var scan = PrefabJsonStream.scan("not json".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(PrefabBlockCheck.missing(scan, (v, n) -> n, b -> false, f -> false).isEmpty());
    }

    @Test
    void offAServerNothingIsCheckedAndNothingIsLeftOut() throws Exception {
        assertFalse(PrefabBlockCheck.assetsLoaded());
        Path file = Path.of(PrefabBlockCheckTest.class.getResource("/prefab-block-check/Missing_Block_Hut.prefab.json").toURI());
        assertTrue(PrefabBlockCheck.missing(file).isEmpty());
    }

    @Test
    void chancePrefixIsStrippedLikeTheEngine() {
        assertEquals("Plant_Grass", PrefabBlockCheck.chanceStripped("25%Plant_Grass"));
        assertEquals("Plant_Grass", PrefabBlockCheck.chanceStripped("Plant_Grass"));
    }
}
