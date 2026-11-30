package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarkTestAccess;
import com.hexvane.aetherhaven.landmark.LandmarkTypeCatalog;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The landmark addon API, driven the way an addon uses it: a test addon adds a type and a clearing callback, the
 * base's real catalog load and event path run, and the addon's data goes through {@code landmarks.json}.
 */
@Tag("curiosities")
class AddonLandmarksTest {
    private static final String CRYPT = "cryptmod:crypt";
    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID TOWN = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    private final List<CuriosityEvents.Event> events = new ArrayList<>();
    private final List<AddonRegistration> handles = new ArrayList<>();

    /** A small addon, as an addon mod would write it. */
    private static final class CryptAddon {
        final List<String> cleared = new ArrayList<>();
        final List<UUID> clearedBy = new ArrayList<>();

        void setup(List<AddonRegistration> handles) {
            JsonObject crypt = JsonParser.parseString("""
                {"id": "cryptmod:crypt", "nameKey": "cryptmod.landmark.crypt.name", "tags": ["crypt"],
                 "footprint": {"min": [-3, 0, -3], "max": [3, 4, 3]}, "clearable": true}
                """).getAsJsonObject();
            handles.add(AddonLandmarks.registerType(crypt));
            handles.add(AddonLandmarks.registerOnClear("cryptmod:seal", (world, landmark, playerUuid) -> {
                if (!landmark.type().equals(CRYPT)) {
                    return;
                }
                cleared.add(landmark.type());
                clearedBy.add(playerUuid);
                landmark.getAddonData("cryptmod").addProperty("sealBroken", true);
            }));
        }
    }

    @BeforeEach
    void setUp() {
        AddonLandmarks.clearForTests();
        AddonLandmarks.allowNoWorldForTests(true);
        LandmarkTestAccess.forceFeature(true);
        CuriosityEvents.clear();
        CuriosityEvents.subscribe(CuriosityEvents.ANY, events::add);
    }

    @AfterEach
    void tearDown() {
        for (AddonRegistration h : handles) {
            h.unregister();
        }
        AddonLandmarks.clearForTests();
        LandmarkTestAccess.forceFeature(null);
        LandmarkTestAccess.setCatalog(new LandmarkTypeCatalog(List.of()));
        CuriosityEvents.clear();
    }

    private static void loadCatalog() {
        LandmarkTypeCatalog.reload(AddonLandmarksTest.class.getClassLoader());
    }

    private static void post(String type, LandmarkRecord r, UUID town, UUID player) {
        // The very call LandmarkRegistry.markCleared, LandmarkDiscovery.discover and the claim service make.
        LandmarkRegistry.postEvent(type, r, town, player, Map.of());
    }

    @Test
    void aTestAddonAddsATypeAndItsClearingCallbackFires(@TempDir Path dir) {
        CryptAddon addon = new CryptAddon();
        addon.setup(handles);
        loadCatalog();
        assertNotNull(LandmarkTypeCatalog.get().byId(CRYPT), "the code type is in the catalog the base loads");
        assertNotNull(LandmarkTypeCatalog.get().byId("aetherhaven:quartzite_outpost_001"), "the base types still load");
        assertEquals(CRYPT, AddonLandmarks.types().stream().filter(t -> t.id().equals(CRYPT)).findFirst().orElseThrow().id());

        LandmarkTestAccess.WorldFile world = new LandmarkTestAccess.WorldFile("default", dir.resolve("landmarks.json"));
        LandmarkRecord crypt = world.register(CRYPT, 10, 64, 10, 0);
        LandmarkRecord ruin = world.register("aetherhaven:quartzite_outpost_001", 200, 64, 10, 0);
        assertNotNull(crypt);
        assertEquals(LandmarkState.WILD, crypt.state());

        post(CuriosityEvents.LANDMARK_CLEARED, crypt, null, PLAYER);
        post(CuriosityEvents.LANDMARK_CLEARED, ruin, null, null);
        assertEquals(List.of(CRYPT), addon.cleared, "fired once, for the addon's own type");
        assertEquals(List.of(PLAYER), addon.clearedBy);
        assertTrue(crypt.getAddonData("cryptmod").get("sealBroken").getAsBoolean());
        assertEquals(2, events.stream().filter(e -> e.type().equals(CuriosityEvents.LANDMARK_CLEARED)).count(),
            "the base event still goes out");
    }

    @Test
    void addonDataIsSavedWithTheRecordAndSurvivesARestart(@TempDir Path dir) throws Exception {
        CryptAddon addon = new CryptAddon();
        addon.setup(handles);
        loadCatalog();
        Path file = dir.resolve("landmarks.json");
        LandmarkTestAccess.WorldFile world = new LandmarkTestAccess.WorldFile("default", file);
        LandmarkRecord crypt = world.register(CRYPT, -40, 70, 5, 2);
        assertNull(crypt.peekAddonData("cryptmod"), "peek never creates");
        assertTrue(crypt.addonDataView().isEmpty());
        post(CuriosityEvents.LANDMARK_CLEARED, crypt, null, PLAYER);
        world.changedAndSave(crypt.id());
        assertTrue(Files.readString(file).contains("sealBroken"));

        // Restart: a fresh load of the same file, with the addon gone entirely.
        for (AddonRegistration h : handles) {
            h.unregister();
        }
        handles.clear();
        LandmarkTestAccess.WorldFile again = new LandmarkTestAccess.WorldFile("default", file);
        LandmarkRecord loaded = again.get(crypt.id());
        assertNotNull(loaded, "the record of a type whose addon is gone is kept");
        JsonObject data = loaded.peekAddonData("cryptmod");
        assertNotNull(data);
        assertTrue(data.get("sealBroken").getAsBoolean());
        assertNull(loaded.peekAddonData("othermod"));
        assertEquals(CRYPT, loaded.type());
    }

    @Test
    void aThrowingCallbackIsSkippedAndTheOthersStillRun(@TempDir Path dir) {
        loadCatalog();
        LandmarkTestAccess.WorldFile world = new LandmarkTestAccess.WorldFile("default", null);
        LandmarkRecord ruin = world.register("aetherhaven:quartzite_outpost_002", 0, 64, 0, 0);
        List<String> seen = new ArrayList<>();
        handles.add(AddonLandmarks.registerOnClear("broken:mod", (w, l, p) -> {
            throw new IllegalStateException("addon bug");
        }));
        handles.add(AddonLandmarks.registerOnClear("good:mod", (w, l, p) -> seen.add("clear")));
        handles.add(AddonLandmarks.registerOnClaim("broken:claim", (w, l, t, p) -> {
            throw new LinkageError("missing class");
        }));
        handles.add(AddonLandmarks.registerOnClaim("good:claim", (w, l, t, p) -> seen.add("claim " + t)));

        post(CuriosityEvents.LANDMARK_CLEARED, ruin, null, PLAYER);
        post(CuriosityEvents.LANDMARK_CLEARED, ruin, null, PLAYER);
        post(CuriosityEvents.LANDMARK_CLAIMED, ruin, TOWN, PLAYER);
        assertEquals(List.of("clear", "clear", "claim " + TOWN), seen);
        assertEquals(3, events.stream().filter(e -> !e.type().equals(CuriosityEvents.LANDMARK_REGISTERED)).count());
        assertEquals(LandmarkState.WILD, ruin.state(), "a callback never changes the base's record");
    }

    @Test
    void discoveryEntryAndClaimCallbacksFireForTheirEventsOnly() {
        loadCatalog();
        LandmarkTestAccess.WorldFile world = new LandmarkTestAccess.WorldFile("default", null);
        LandmarkRecord ruin = world.register("aetherhaven:quartzite_outpost_003", 0, 64, 0, 0);
        List<String> seen = new ArrayList<>();
        handles.add(AddonLandmarks.registerOnDiscover("t:d", (w, l, p) -> seen.add("discover " + p)));
        handles.add(AddonLandmarks.registerOnEnter("t:e", (w, l, p) -> seen.add("enter " + p)));
        handles.add(AddonLandmarks.registerOnClaim("t:c", (w, l, t, p) -> seen.add("claim " + t + " " + p)));

        post(CuriosityEvents.LANDMARK_REGISTERED, ruin, null, null);
        post(CuriosityEvents.LANDMARK_DISCOVERED, ruin, null, PLAYER);
        post(CuriosityEvents.LANDMARK_ABANDONED, ruin, TOWN, PLAYER);
        post(CuriosityEvents.LANDMARK_CLAIMED, ruin, TOWN, null);
        assertEquals(List.of("discover " + PLAYER, "claim " + TOWN + " null"), seen);

        // Entry: a trigger volume's ENTER always counts; the twice-a-second check counts once per visit.
        seen.clear();
        AddonLandmarks.playerInsideForTests(ruin, PLAYER, true, 0L);
        AddonLandmarks.playerInsideForTests(ruin, PLAYER, true, 500L);
        AddonLandmarks.playerInsideForTests(ruin, PLAYER, true, 1_000L);
        AddonLandmarks.playerInsideForTests(ruin, PLAYER, true, 1_500L);
        assertEquals(1, seen.size(), "standing inside is one entry");
        AddonLandmarks.playerInsideForTests(ruin, PLAYER, true, 1_500L + AddonLandmarks.STAY_MS + 1);
        assertEquals(2, seen.size(), "walking out and back in is a second entry");
        AddonLandmarks.playerInsideForTests(ruin, PLAYER, false, 3_100L);
        assertEquals(3, seen.size());
    }

    /** How many types the base ships on its own (its ruins, its found houses), counted from its own files. */
    private static int baseTypeCount() {
        return (int) LandmarkTypeCatalog.get().all().stream().filter(t -> t.id().startsWith("aetherhaven:")).count();
    }

    @Test
    void typesFromAFileInTheAddonsJarLoadAndABadRowIsSkipped() {
        handles.add(AddonLandmarks.registerTypes(AddonLandmarksTest.class.getClassLoader(), "cryptmod/landmarks/barrows.json"));
        loadCatalog();
        assertNotNull(LandmarkTypeCatalog.get().byId("cryptmod:barrow"));
        assertTrue(LandmarkTypeCatalog.get().byId("cryptmod:barrow").hasTag("crypt"));
        assertNull(LandmarkTypeCatalog.get().byId("cryptmod:no_footprint"), "a row the catalog cannot read is skipped");
        assertEquals(baseTypeCount() + 1, LandmarkTypeCatalog.get().all().size(), "the base types and the barrow");
        assertThrows(IllegalArgumentException.class,
            () -> AddonLandmarks.registerTypes(AddonLandmarksTest.class.getClassLoader(), "cryptmod/landmarks/missing.json"));
    }

    @Test
    void typesRegisteredAfterTheLoadRebuildTheCatalogAndUnregisteringRemovesThem() {
        loadCatalog();
        assertNull(LandmarkTypeCatalog.get().byId(CRYPT));
        CryptAddon addon = new CryptAddon();
        addon.setup(handles);
        assertNotNull(LandmarkTypeCatalog.get().byId(CRYPT), "added without waiting for the next asset reload");
        handles.get(0).unregister();
        assertNull(LandmarkTypeCatalog.get().byId(CRYPT));
        assertEquals(baseTypeCount(), LandmarkTypeCatalog.get().all().size());
    }

    @Test
    void aSecondRegistrationOfAnIdReplacesTheFirst() {
        loadCatalog();
        LandmarkRecord ruin = new LandmarkTestAccess.WorldFile("default", null).register("aetherhaven:quartzite_outpost_004", 0, 64, 0, 0);
        List<String> seen = new ArrayList<>();
        AddonRegistration first = AddonLandmarks.registerOnClear("mymod:x", (w, l, p) -> seen.add("old"));
        handles.add(AddonLandmarks.registerOnClear("mymod:x", (w, l, p) -> seen.add("new")));
        post(CuriosityEvents.LANDMARK_CLEARED, ruin, null, null);
        first.unregister(); // the stale handle must not remove the new one
        post(CuriosityEvents.LANDMARK_CLEARED, ruin, null, null);
        assertEquals(List.of("new", "new"), seen);
    }

    @Test
    void idsAndNamespacesAreChecked() {
        assertThrows(IllegalArgumentException.class, () -> AddonLandmarks.registerOnClear("nonamespace", (w, l, p) -> {}));
        assertThrows(IllegalArgumentException.class,
            () -> AddonLandmarks.registerType(JsonParser.parseString("{\"id\":\"crypt\",\"nameKey\":\"k\"}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> AddonLandmarks.registerType(JsonParser.parseString("{\"nameKey\":\"k\"}").getAsJsonObject()));
        assertTrue(AddonLandmarks.typeDefinitions().isEmpty());
    }

    @Test
    void withNothingRegisteredTheBaseIsUnchanged(@TempDir Path dir) throws Exception {
        loadCatalog();
        assertEquals(baseTypeCount(), LandmarkTypeCatalog.get().all().size());
        assertTrue(AddonLandmarks.typeDefinitions().isEmpty());
        assertTrue(LandmarkTypeCatalog.get().all().stream().allMatch(t -> t.id().startsWith("aetherhaven:")), "only the base's own types");
        Path file = dir.resolve("landmarks.json");
        LandmarkTestAccess.WorldFile world = new LandmarkTestAccess.WorldFile("default", file);
        LandmarkRecord ruin = world.register("aetherhaven:quartzite_outpost_001", 0, 64, 0, 1);
        for (String type : new String[] {
            CuriosityEvents.LANDMARK_DISCOVERED, CuriosityEvents.LANDMARK_CLEARED, CuriosityEvents.LANDMARK_CLAIMED
        }) {
            post(type, ruin, TOWN, PLAYER);
        }
        AddonLandmarks.playerInsideForTests(ruin, PLAYER, true, 0L);
        assertTrue(ruin.addonDataView().isEmpty());
        world.changedAndSave(ruin.id());
        assertFalse(Files.readString(file).contains("addonData"), "no addon data is written when no addon wrote any");
    }

    @Test
    void withTheFeatureOffNothingLoadsAndNothingFires() {
        loadCatalog();
        LandmarkRecord ruin = new LandmarkTestAccess.WorldFile("default", null).register("aetherhaven:quartzite_outpost_001", 0, 64, 0, 0);
        LandmarkTestAccess.setCatalog(new LandmarkTypeCatalog(List.of()));
        LandmarkTestAccess.forceFeature(false);
        List<String> seen = new ArrayList<>();
        handles.add(AddonLandmarks.registerOnClear("t:off", (w, l, p) -> seen.add("clear")));
        new CryptAddon().setup(handles);
        assertNull(LandmarkTypeCatalog.get().byId(CRYPT), "a code type does not load while the feature is off");
        assertTrue(LandmarkTypeCatalog.get().all().isEmpty());
        post(CuriosityEvents.LANDMARK_CLEARED, ruin, null, PLAYER);
        assertTrue(seen.isEmpty());
        assertEquals(1, AddonLandmarks.typeDefinitions().size(), "kept for when the feature is switched on again");
        LandmarkTestAccess.forceFeature(true);
        LandmarkTypeCatalog.reloadIfLoaded();
        assertNotNull(LandmarkTypeCatalog.get().byId(CRYPT), "and then it loads");
    }
}
