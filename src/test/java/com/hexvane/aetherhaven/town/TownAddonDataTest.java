package com.hexvane.aetherhaven.town;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Hook H6: per-town addon data inside towns.json. */
class TownAddonDataTest {
    @TempDir
    Path dir;

    private static TownRecord town() {
        TownRecord town = new TownRecord(UUID.fromString("00000000-0000-0000-0000-00000000000a"),
            UUID.fromString("00000000-0000-0000-0000-00000000000b"), "world", 10, 64, -20, 1, 4, 1_700_000_000_000L);
        town.setDisplayName("Testville");
        town.completeQuest("q_intro");
        return town;
    }

    private TownWorldFile reload(byte[] bytes) throws Exception {
        Path file = dir.resolve("towns.json");
        TownWorldFile.writeBytesAtomic(file, bytes);
        return TownWorldFile.readOrEmpty(file);
    }

    @Test
    void aTownWithoutAddonDataSavesAndReloadsByteForByte() throws Exception {
        byte[] saved = TownWorldFile.toJsonBytes(List.of(town()));
        assertFalse(new String(saved, StandardCharsets.UTF_8).contains("addonData"));
        TownWorldFile loaded = reload(saved);
        assertNull(loaded.getTowns().getFirst().peekAddonData("magpies"));
        assertArrayEquals(saved, TownWorldFile.toJsonBytes(loaded.getTowns()));
    }

    @Test
    void readingWithoutWritingLeavesTheSaveUnchanged() throws Exception {
        byte[] before = TownWorldFile.toJsonBytes(List.of(town()));
        TownRecord touched = reload(before).getTowns().getFirst();
        touched.getAddonData("magpies");
        assertArrayEquals(before, TownWorldFile.toJsonBytes(List.of(touched)));
    }

    @Test
    void addonDataIsSavedKeptForUnknownAddonsAndDroppedOnClear() throws Exception {
        TownRecord town = town();
        town.getAddonData("magpies").addProperty("townLaw", "open");
        town.getAddonData("someremovedaddon").addProperty("posters", 3);
        assertSame(town.getAddonData("magpies"), town.peekAddonData("magpies"));
        byte[] saved = TownWorldFile.toJsonBytes(List.of(town));
        assertTrue(new String(saved, StandardCharsets.UTF_8).contains("\"addonData\":{\"magpies\":{\"townLaw\":\"open\"},\"someremovedaddon\":{\"posters\":3}}"));

        TownRecord loaded = reload(saved).getTowns().getFirst();
        assertEquals("open", loaded.peekAddonData("magpies").get("townLaw").getAsString());
        assertEquals(3, loaded.peekAddonData("someremovedaddon").get("posters").getAsInt());
        assertArrayEquals(saved, TownWorldFile.toJsonBytes(List.of(loaded)), "data no addon reads is kept as it was");

        loaded.clearAddonData();
        assertNull(loaded.peekAddonData("magpies"));
        assertArrayEquals(TownWorldFile.toJsonBytes(List.of(town())), TownWorldFile.toJsonBytes(List.of(loaded)));
    }

    @Test
    void anOlderSaveWithoutTheFieldLoads() throws Exception {
        // A hand-written save from before addon data existed.
        String older = "{\"towns\":[{\"townId\":\"00000000-0000-0000-0000-00000000000a\","
            + "\"ownerUuid\":\"00000000-0000-0000-0000-00000000000b\",\"worldName\":\"world\",\"charterX\":10,"
            + "\"charterY\":64,\"charterZ\":-20,\"tier\":1,\"completedQuestIds\":[\"q_intro\"],\"displayName\":\"Old Town\"}]}";
        Files.writeString(dir.resolve("towns.json"), older, StandardCharsets.UTF_8);
        TownRecord loaded = TownWorldFile.readOrEmpty(dir.resolve("towns.json")).getTowns().getFirst();
        assertEquals("Old Town", loaded.getDisplayName());
        assertTrue(loaded.hasQuestCompleted("q_intro"));
        assertNull(loaded.peekAddonData("magpies"));
        byte[] resaved = TownWorldFile.toJsonBytes(List.of(loaded));
        assertFalse(new String(resaved, StandardCharsets.UTF_8).contains("addonData"));
        assertArrayEquals(resaved, TownWorldFile.toJsonBytes(reload(resaved).getTowns()));
    }
}
