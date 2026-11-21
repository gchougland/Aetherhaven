package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Level 2 loader of the exhibit editor (its DESIGN 4.8): schema, bounds, order, first one wins, no folder. */
@Tag("curiosities")
class MuseumPosesTest {
    private static final Set<String> KINDS = Set.of("sword_hanger", "catch_board", "strand_tray");
    private static final Set<String> ITEMS = Set.of("Weapon_Sword_Mithril", "Fish_Snapjaw_Item", "Deco_Starfish");

    private static MuseumPoses.Reading reading() {
        return new MuseumPoses.Reading(KINDS::contains, (kind, item) -> ITEMS.contains(item));
    }

    @AfterEach
    void clear() {
        MuseumPoses.set(MuseumPoses.Table.EMPTY);
    }

    @Test
    void readsAnEntryWithItsDefaults() {
        MuseumPoses.Reading r = reading();
        r.read(new StringReader("{\"schema\":1,\"poses\":[{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"yaw\":90,\"roll\":12.5,"
            + "\"extra\":true},{\"kind\":\"catch_board\",\"itemId\":\"Fish_Snapjaw_Item\",\"offset\":[0,0.0313,-0.5],\"scale\":0.6}]}"), "core.json", true);
        MuseumPoses.Table t = r.table();
        assertEquals(List.of(), t.refusals());
        MuseumPoses.Entry sword = t.entries().get(MuseumPoses.key("sword_hanger", "Weapon_Sword_Mithril"));
        assertArrayEquals(new double[] {0, 0, 0}, sword.offset());
        assertEquals(0, sword.pitch());
        assertEquals(90, sword.yaw());
        assertEquals(12.5, sword.roll());
        assertEquals(0, sword.scale(), "a missing scale is 0: not set");
        MuseumPoses.Entry fish = t.entries().get(MuseumPoses.key("catch_board", "Fish_Snapjaw_Item"));
        assertArrayEquals(new double[] {0, 0.0313, -0.5}, fish.offset());
        assertEquals(0.6, fish.scale());
    }

    @Test
    void refusesEachBadEntryWithANamedLine() {
        MuseumPoses.Reading r = reading();
        r.read(new StringReader("{\"schema\":1,\"poses\":["
            + "{\"kind\":\"no_such_kind\",\"itemId\":\"Weapon_Sword_Mithril\"},"
            + "{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Iron_Alias\"},"
            + "{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"offset\":[0,4.5,0]},"
            + "{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"yaw\":400},"
            + "{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"scale\":0.01},"
            + "{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"scale\":9},"
            + "{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"pitch\":\"up\"},"
            + "{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"offset\":[0,1]},"
            + "{\"itemId\":\"Weapon_Sword_Mithril\"},"
            + "{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"offset\":[-4,4,0],\"pitch\":-360,\"yaw\":360,\"scale\":8}"
            + "]}"), "core.json", true);
        MuseumPoses.Table t = r.table();
        assertEquals(9, t.refusals().size(), String.join("\n", t.refusals()));
        assertTrue(t.refusals().get(0).contains("kind no_such_kind is not a fixture kind"), t.refusals().get(0));
        assertTrue(t.refusals().get(1).contains("is not an exhibit's item id"), t.refusals().get(1));
        assertTrue(t.refusals().get(2).contains("outside [-4, 4]"), t.refusals().get(2));
        assertTrue(t.refusals().get(3).contains("yaw 400.0 is outside [-360, 360]"), t.refusals().get(3));
        assertTrue(t.refusals().get(4).contains("scale 0.01"), t.refusals().get(4));
        assertTrue(t.refusals().get(5).contains("scale 9.0"), t.refusals().get(5));
        assertTrue(t.refusals().get(6).contains("pitch \"up\" is not a number"), t.refusals().get(6));
        assertTrue(t.refusals().get(7).contains("is not three numbers"), t.refusals().get(7));
        assertTrue(t.refusals().get(8).contains("no kind or no itemId"), t.refusals().get(8));
        assertEquals(1, t.entries().size(), "the entry on the bounds is read");
    }

    @Test
    void refusesAWholeFileWithoutSchemaOne() {
        MuseumPoses.Reading r = reading();
        r.read(new StringReader("{\"schema\":2,\"poses\":[{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\"}]}"), "a.json", true);
        r.read(new StringReader("{\"poses\":[]}"), "b.json", true);
        r.read(new StringReader("{\"schema\":1}"), "c.json", true);
        r.read(new StringReader("not json at all {"), "d.json", true);
        MuseumPoses.Table t = r.table();
        assertEquals(4, t.refusals().size(), String.join("\n", t.refusals()));
        assertTrue(t.entries().isEmpty());
        assertTrue(t.files().isEmpty());
    }

    @Test
    void theFirstEntryWinsAndTheModsSecondSightIsSilent() {
        MuseumPoses.Reading r = reading();
        String a = "{\"schema\":1,\"poses\":[{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"yaw\":10}]}";
        String b = "{\"schema\":1,\"poses\":[{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"yaw\":20}]}";
        r.read(new StringReader(a), "Server/Aetherhaven/Museum/Poses/a.json", true);
        r.read(new StringReader(b), "Server/Aetherhaven/Museum/Poses/b.json", true);
        r.read(new StringReader(a), "Hexvane:Aetherhaven:a.json", false);
        r.read(new StringReader(b), "Some:Pack:z.json", false);
        MuseumPoses.Table t = r.table();
        assertEquals(10, t.entries().get(MuseumPoses.key("sword_hanger", "Weapon_Sword_Mithril")).yaw());
        assertEquals("Server/Aetherhaven/Museum/Poses/a.json", t.entries().get(MuseumPoses.key("sword_hanger", "Weapon_Sword_Mithril")).source());
        assertEquals(List.of(), t.refusals(), "a losing entry is skipped, not refused");
    }

    /** A folder on the class path, as the dev server's build/resources/main: a missing folder, a file, a changed file. */
    @Test
    void aReloadReadsAChangedFileUnderAFolderClassPath(@TempDir Path dir) throws Exception {
        Path anchor = dir.resolve("Server/Aetherhaven/ClasspathAnchor.json");
        Files.createDirectories(anchor.getParent());
        Files.writeString(anchor, "{}");
        try (URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, null)) {
            MuseumPoses.reload(loader, KINDS::contains, (k, i) -> ITEMS.contains(i));
            assertTrue(MuseumPoses.entries().isEmpty(), "no Poses folder: nothing, and no refusal");
            assertTrue(MuseumPoses.refusals().isEmpty());
            Path file = dir.resolve("Server/Aetherhaven/Museum/Poses/core.json");
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"schema\":1,\"poses\":[{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"yaw\":90}]}",
                StandardCharsets.UTF_8);
            MuseumPoses.reload(loader, KINDS::contains, (k, i) -> ITEMS.contains(i));
            assertEquals(90, MuseumPoses.entry("sword_hanger", "Weapon_Sword_Mithril").yaw());
            Files.writeString(file, "{\"schema\":1,\"poses\":[{\"kind\":\"sword_hanger\",\"itemId\":\"Weapon_Sword_Mithril\",\"yaw\":105}]}",
                StandardCharsets.UTF_8);
            MuseumPoses.reload(loader, KINDS::contains, (k, i) -> ITEMS.contains(i));
            assertEquals(105, MuseumPoses.entry("sword_hanger", "Weapon_Sword_Mithril").yaw(), "the reload reads the file as it is now");
            assertNull(MuseumPoses.entry("sword_hanger", "Weapon_Sword_Iron"));
        }
    }

    @Test
    void onlyTheFourWaysWithAPlaceHandleAreMoved() {
        assertTrue(MuseumPoses.movesSeat(MuseumShows.ITEM));
        assertTrue(MuseumPoses.movesSeat(MuseumShows.POSED));
        assertTrue(MuseumPoses.movesSeat(MuseumShows.SPECIMEN));
        assertTrue(MuseumPoses.movesSeat(MuseumShows.FIGURE));
        assertFalse(MuseumPoses.movesSeat(MuseumShows.BLOCK));
        assertFalse(MuseumPoses.movesSeat(MuseumShows.STAGE));
        assertFalse(MuseumPoses.movesSeat(MuseumShows.HABITAT));
        assertFalse(MuseumPoses.movesSeat(MuseumShows.CREATURE));
    }

    @Test
    void theShippedPosesFileReadsWithNoRefusal() throws Exception {
        // the editor wrote core.json (its "This item" saves); every line must read under the loader's own rules
        URL url = getClass().getClassLoader().getResource("Server/Aetherhaven/Museum/Poses/core.json");
        assertNotNull(url, "the mod ships the editor's Poses file");
        MuseumPoses.Reading r = new MuseumPoses.Reading(kind -> true, (kind, item) -> true);
        try (var in = new java.io.InputStreamReader(url.openStream(), StandardCharsets.UTF_8)) {
            r.read(in, "core.json", true);
        }
        MuseumPoses.Table t = r.table();
        assertEquals(List.of(), t.refusals());
        // the hoist animals are sized and seated in their slings here, where the editor can change them
        MuseumPoses.Entry whale = t.entries().get(MuseumPoses.key("hoist_winch", "Fish_Whale_Humpback_Item"));
        assertNotNull(whale);
        assertEquals(0.67, whale.scale(), 1e-9);
        assertEquals(15, whale.pitch(), 1e-9);
        assertEquals(90, whale.yaw(), 1e-9);
        assertEquals(-90, whale.roll(), 1e-9);
        assertNotNull(t.entries().get(MuseumPoses.key("hoist_winch", "Fish_Shark_Hammerhead_Item")));
    }
}
