package com.hexvane.aetherhaven.landmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.post.CustodyFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("curiosities")
class LandmarkPersistenceTest {
    private LandmarkTypeCatalog catalog;

    @BeforeEach
    void setUp() throws IOException {
        LandmarksFeature.forceForTests(true);
        catalog = LandmarkTypeCatalogTest.shipped();
    }

    @AfterEach
    void tearDown() {
        LandmarksFeature.forceForTests(null);
    }

    private LandmarkRecord add(LandmarkRegistry.WorldLandmarks h, String type, int x, int rot) {
        return LandmarkRegistry.registerIn(h.index, catalog, type, x, 64, 0, rot, "test", 5L, box -> false).record();
    }

    @Test
    void theFileSitsBesideTownsJsonAndIsInTheBackupArchive(@TempDir Path dir) throws IOException {
        Path data = dir.resolve("data");
        assertEquals(data.resolve("worlds").resolve("my_world").resolve("landmarks.json"),
            LandmarkRegistry.fileFor(data, "my world"));
        LandmarkRegistry.WorldLandmarks h = LandmarkRegistry.loadForTests("default", LandmarkRegistry.fileFor(data, "default"));
        add(h, "aetherhaven:quartzite_outpost_001", 0, 0);
        h.writeIfNewer(h.index.snapshot());
        add(h, "aetherhaven:quartzite_outpost_002", 0, 0);
        h.writeIfNewer(h.index.snapshot());
        Path zip = dir.resolve("out").resolve("backup.zip");
        Files.createDirectories(zip.getParent());
        com.hexvane.aetherhaven.backup.AetherhavenBackupArchive.writeSnapshot(data, zip);
        java.util.Set<String> names = new java.util.HashSet<>();
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(Files.newInputStream(zip))) {
            for (java.util.zip.ZipEntry e; (e = in.getNextEntry()) != null; ) {
                names.add(e.getName());
            }
        }
        assertTrue(names.contains("data/worlds/default/landmarks.json"), names.toString());
        assertTrue(names.contains("data/worlds/default/landmarks.json.bak"), names.toString());
    }

    @Test
    void saveThenLoadKeepsEveryField(@TempDir Path data) {
        Path file = LandmarkRegistry.fileFor(data, "default");
        LandmarkRegistry.WorldLandmarks h = LandmarkRegistry.loadForTests("default", file);
        LandmarkRecord a = add(h, "aetherhaven:quartzite_outpost_001", 10, 1);
        LandmarkRecord b = add(h, "aetherhaven:quartzite_outpost_003", 500, 3);
        a.setState(LandmarkState.CLEARED);
        a.setClearedAt(12345L);
        UUID town = UUID.randomUUID();
        b.setClaimedBy(town);
        b.setInsideTown(true);
        b.getAddonData("mymod").addProperty("sealBroken", true);
        h.index.changed();
        h.writeIfNewer(h.index.snapshot());

        LandmarkRegistry.WorldLandmarks back = LandmarkRegistry.loadForTests("default", file);
        assertEquals(2, back.index.size());
        LandmarkRecord a2 = back.index.get(a.id());
        LandmarkRecord b2 = back.index.get(b.id());
        assertEquals(LandmarkState.CLEARED, a2.state());
        assertEquals(12345L, a2.clearedAt());
        assertEquals(1, a2.rotation());
        assertEquals(a.bounds(), a2.bounds());
        assertEquals(10, a2.originX());
        assertEquals(town, b2.claimedBy());
        assertTrue(b2.insideTown());
        assertTrue(b2.getAddonData("mymod").get("sealBroken").getAsBoolean());
        assertEquals(3, b2.rotation());
        assertEquals("test", b2.source());
        // The origin index is rebuilt: the same ruin registers as the existing record after a restart.
        assertEquals(LandmarkRegistry.Status.EXISTING,
            LandmarkRegistry.registerIn(back.index, catalog, "aetherhaven:quartzite_outpost_001", 10, 64, 0, 1, "socket", 9L,
                box -> false).status());
    }

    @Test
    void anUnchangedWorldIsNeverWritten(@TempDir Path data) {
        Path file = LandmarkRegistry.fileFor(data, "default");
        LandmarkRegistry.WorldLandmarks h = LandmarkRegistry.loadForTests("default", file);
        h.writeIfNewer(h.index.snapshot());
        assertFalse(Files.exists(file), "a save from before landmarks gains no file");
        add(h, "aetherhaven:quartzite_outpost_001", 0, 0);
        h.writeIfNewer(h.index.snapshot());
        assertTrue(Files.exists(file));
    }

    @Test
    void aSaveWithNoLandmarksFileLoadsClean(@TempDir Path data) throws IOException {
        Path file = LandmarkRegistry.fileFor(data, "default");
        Files.createDirectories(file.getParent());
        Files.writeString(file.resolveSibling("towns.json"), "{\"towns\":[]}");
        LandmarkWorldFile.Loaded loaded = LandmarkWorldFile.load(file);
        assertTrue(loaded.records().isEmpty());
        assertFalse(loaded.fromDisk());
        assertEquals(0, loaded.skipped());
        try (Stream<Path> files = Files.list(file.getParent())) {
            assertEquals(List.of("towns.json"), files.map(p -> p.getFileName().toString()).toList(), "nothing new was written");
        }
    }

    @Test
    void aDamagedFileFallsBackToItsBak(@TempDir Path data) throws IOException {
        Path file = LandmarkRegistry.fileFor(data, "default");
        LandmarkRegistry.WorldLandmarks h = LandmarkRegistry.loadForTests("default", file);
        LandmarkRecord first = add(h, "aetherhaven:quartzite_outpost_001", 0, 0);
        h.writeIfNewer(h.index.snapshot());
        add(h, "aetherhaven:quartzite_outpost_002", 100, 0);
        h.writeIfNewer(h.index.snapshot());
        assertTrue(Files.exists(CustodyFile.backupOf(file)), "the second save kept the first as .bak");
        Files.writeString(file, "{\"schema\":1,\"landmarks\":[{\"id\":", StandardCharsets.UTF_8);

        LandmarkRegistry.WorldLandmarks back = LandmarkRegistry.loadForTests("default", file);
        assertEquals(1, back.index.size(), "the .bak holds the first save");
        assertEquals(first.id(), back.index.all().iterator().next().id());
        assertTrue(JsonParser.parseString(Files.readString(file)).isJsonObject(), "the good copy was put back");
    }

    @Test
    void badRowsAreSkippedAndUnknownTypesAreKept(@TempDir Path data) throws IOException {
        Path file = LandmarkRegistry.fileFor(data, "default");
        Files.createDirectories(file.getParent());
        UUID kept = UUID.randomUUID();
        String json = "{\"schema\":1,\"landmarks\":["
            + "{\"id\":\"" + kept + "\",\"type\":\"gonemod:crypt\",\"origin\":[1,2,3],\"rotation\":6,\"state\":\"weird\"},"
            + "{\"id\":\"not a uuid\",\"type\":\"aetherhaven:quartzite_outpost_001\",\"origin\":[0,0,0]},"
            + "{\"type\":\"aetherhaven:quartzite_outpost_001\",\"origin\":[0,0,0]},"
            + "{\"id\":\"" + UUID.randomUUID() + "\",\"type\":\"aetherhaven:quartzite_outpost_001\",\"origin\":[0,0]},"
            + "{\"id\":\"" + UUID.randomUUID() + "\",\"type\":\"aetherhaven:quartzite_outpost_001\",\"origin\":\"here\"},"
            + "7"
            + "]}";
        Files.writeString(file, json, StandardCharsets.UTF_8);
        LandmarkWorldFile.Loaded loaded = LandmarkWorldFile.load(file);
        assertEquals(1, loaded.records().size());
        assertEquals(5, loaded.skipped());
        LandmarkRecord r = loaded.records().get(0);
        assertEquals(kept, r.id());
        assertEquals("gonemod:crypt", r.type());
        assertEquals(2, r.rotation(), "rotation is normalised");
        assertEquals(LandmarkState.WILD, r.state());

        // The kept record of a missing type survives the next save, but no query returns it.
        LandmarkRegistry.WorldLandmarks h = LandmarkRegistry.loadForTests("default", file);
        add(h, "aetherhaven:quartzite_outpost_001", 50, 0);
        h.writeIfNewer(h.index.snapshot());
        LandmarkRegistry.WorldLandmarks back = LandmarkRegistry.loadForTests("default", file);
        assertEquals(2, back.index.size());
        assertEquals(1, new LandmarkQuery(back.index.all(), catalog::byId, p -> java.util.Set.of()).count());
    }

    @Test
    void anUnreadableFileAndBakAreMovedAsideNotOverwritten(@TempDir Path data) throws IOException {
        Path file = LandmarkRegistry.fileFor(data, "default");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "garbage", StandardCharsets.UTF_8);
        Files.writeString(CustodyFile.backupOf(file), "more garbage", StandardCharsets.UTF_8);
        LandmarkWorldFile.Loaded loaded = LandmarkWorldFile.load(file);
        assertTrue(loaded.records().isEmpty());
        assertFalse(Files.exists(file));
        try (Stream<Path> files = Files.list(file.getParent())) {
            assertEquals(2, files.filter(p -> p.getFileName().toString().contains(".broken-")).count());
        }
    }

    @Test
    void anOlderSnapshotNeverOverwritesANewerSave(@TempDir Path data) {
        Path file = LandmarkRegistry.fileFor(data, "default");
        LandmarkRegistry.WorldLandmarks h = LandmarkRegistry.loadForTests("default", file);
        add(h, "aetherhaven:quartzite_outpost_001", 0, 0);
        LandmarkIndex.Snapshot older = h.index.snapshot();
        add(h, "aetherhaven:quartzite_outpost_002", 100, 0);
        h.writeIfNewer(h.index.snapshot());
        h.writeIfNewer(older);
        assertEquals(2, LandmarkRegistry.loadForTests("default", file).index.size());
    }
}
