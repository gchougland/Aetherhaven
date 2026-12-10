package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MuseumGalleryRetentionTest {
    @Test
    void cleanAndLegacyGalleryFoldersAreDisposableUntilAnEditIsRecorded(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("config.bson"), "{\"DeleteOnRemove\": false}");
        assertTrue(MuseumGalleryRetention.disposable(folder));
        MuseumGalleryRetention.markEdited(folder);
        MuseumGalleryRetention.markEdited(folder);
        assertFalse(MuseumGalleryRetention.disposable(folder));
        assertTrue(Files.exists(folder.resolve("config.bson")));
    }

    @Test
    void templateSavesPlayerInventoryAndReturnsDisconnectedVisitorsToTheirDoor() throws Exception {
        var config = JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Instances/Aetherhaven_Museum/instance.bson"))).getAsJsonObject();
        assertTrue(config.get("DeleteOnRemove").getAsBoolean());
        assertTrue(config.get("IsSavingPlayers").getAsBoolean());
        var instance = config.getAsJsonObject("Plugin").getAsJsonObject("Instance");
        assertTrue(instance.get("PreventReconnection").getAsBoolean());
        assertTrue(instance.getAsJsonArray("RemovalConditions").isEmpty(), "The lifecycle lock owns removal while an entry is in flight");
    }
}
