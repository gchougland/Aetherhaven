package com.hexvane.aetherhaven.landmark;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Test seams of the landmark package, for tests in other packages (the addon API, quests). */
public final class LandmarkTestAccess {
    private LandmarkTestAccess() {}

    public static LandmarkTypeCatalog shippedCatalog() throws java.io.IOException {
        return LandmarkTypeCatalogTest.shipped();
    }

    /** Forces the Landmarks switch; null follows the server config again. */
    public static void forceFeature(@Nullable Boolean on) {
        LandmarksFeature.forceForTests(on);
    }

    public static void setCatalog(@Nonnull LandmarkTypeCatalog catalog) {
        LandmarkTypeCatalog.set(catalog);
    }

    /** Changes a record's state directly, as the registry would. */
    public static void setState(LandmarkRecord r, LandmarkState state) {
        r.setState(state);
    }

    /** A record of a type at an origin, as registration would make it, with a state. */
    public static LandmarkRecord record(String type, int x, int z, LandmarkState state) {
        LandmarkRecord r = new LandmarkRecord(UUID.randomUUID(), type, x, 64, z, 0,
            new LandmarkBox(x - 2, 64, z - 2, x + 2, 68, z + 2), false, 1L, "test");
        r.setState(state);
        return r;
    }

    /** One world's landmarks with a save file (null for none), as a world load makes them. */
    public static final class WorldFile {
        private final LandmarkRegistry.WorldLandmarks h;

        public WorldFile(@Nonnull String worldName, @Nullable Path file) {
            h = LandmarkRegistry.loadForTests(worldName, file);
        }

        /** Registers through the real engine-free path (posts landmark.registered). */
        @Nullable
        public LandmarkRecord register(@Nonnull String type, int x, int y, int z, int rotation) {
            return LandmarkRegistry.registerIn(h.index, LandmarkTypeCatalog.get(), type, x, y, z, rotation, "test", 1L, box -> false)
                .record();
        }

        /** As {@code LandmarkRegistry.changed}, then the write a debounced save makes. */
        public void changedAndSave(@Nonnull UUID id) {
            h.index.changed(id);
            h.writeIfNewer(h.index.snapshot());
        }

        @Nullable
        public LandmarkRecord get(@Nonnull UUID id) {
            return h.index.get(id);
        }

        @Nonnull
        public List<LandmarkRecord> all() {
            return List.copyOf(h.index.all());
        }
    }
}
