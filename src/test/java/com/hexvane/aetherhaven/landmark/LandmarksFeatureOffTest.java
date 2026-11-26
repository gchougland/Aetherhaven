package com.hexvane.aetherhaven.landmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("curiosities")
class LandmarksFeatureOffTest {
    @AfterEach
    void tearDown() {
        LandmarksFeature.forceForTests(null);
        CuriosityEvents.clear();
    }

    @Test
    void offMeansNothingRegistersAndNoEventIsPosted() throws IOException {
        LandmarkTypeCatalog catalog = LandmarkTypeCatalogTest.shipped();
        List<CuriosityEvents.Event> events = new ArrayList<>();
        CuriosityEvents.clear();
        CuriosityEvents.subscribe(CuriosityEvents.ANY, events::add);
        LandmarksFeature.forceForTests(false);
        LandmarkIndex index = new LandmarkIndex();
        LandmarkRegistry.Result r = LandmarkRegistry.registerIn(index, catalog, "aetherhaven:quartzite_outpost_001",
            0, 64, 0, 0, "test", 1L, box -> false);
        assertEquals(LandmarkRegistry.Status.FEATURE_OFF, r.status());
        assertNull(r.record());
        assertTrue(index.isEmpty());
        assertTrue(events.isEmpty());
        assertTrue(LandmarkQuery.empty().list().isEmpty());

        LandmarksFeature.forceForTests(true);
        assertEquals(LandmarkRegistry.Status.CREATED, LandmarkRegistry.registerIn(index, catalog,
            "aetherhaven:quartzite_outpost_001", 0, 64, 0, 0, "test", 1L, box -> false).status());
    }

    @Test
    void theSwitchIsTheLandmarksModConfigEntry() {
        assertEquals(com.hexvane.aetherhaven.plugin.AetherhavenPluginIds.id("Landmarks"),
            com.hexvane.aetherhaven.plugin.AetherhavenPluginIds.LANDMARKS);
    }

    @Test
    void anExistingFileIsNotTouchedWhileOff(@TempDir Path data) throws IOException {
        // Off, nothing loads a holder, so neither load (which may heal or move files) nor save can run.
        LandmarksFeature.forceForTests(false);
        Path file = LandmarkRegistry.fileFor(data, "default");
        Files.createDirectories(file.getParent());
        String before = "{\"schema\":1,\"landmarks\":[]}";
        Files.writeString(file, before, StandardCharsets.UTF_8);
        LandmarkRegistry.saveAll();
        assertEquals(before, Files.readString(file, StandardCharsets.UTF_8));
    }
}
