package com.hexvane.aetherhaven.landmark.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class LandmarkVolumeBookTest {
    /** One saved volume: its display name and box. */
    private record Saved(String name, LandmarkBox box) {}

    /**
     * The world's saved volumes, keyed by id. {@link #reload} does what the trigger volume manager does on world load:
     * any id that is not a UUID gets a fresh random UUID, its old id kept as the name.
     */
    private static final class FakeStore implements LandmarkVolumeBook.Store {
        final Map<String, Saved> volumes;
        int creates;

        FakeStore(@Nonnull Map<String, Saved> saved) {
            this.volumes = saved;
        }

        static FakeStore reload(@Nonnull Map<String, Saved> saved) {
            Map<String, Saved> loaded = new LinkedHashMap<>();
            saved.forEach((id, v) -> {
                boolean uuid;
                try {
                    UUID.fromString(id);
                    uuid = true;
                } catch (IllegalArgumentException e) {
                    uuid = false;
                }
                loaded.put(uuid ? id : UUID.randomUUID().toString(), new Saved(v.name() != null ? v.name() : id, v.box()));
            });
            saved.clear();
            saved.putAll(loaded);
            return new FakeStore(saved);
        }

        @Nonnull
        @Override
        public Map<String, LandmarkBox> ours() {
            Map<String, LandmarkBox> out = new TreeMap<>();
            volumes.forEach((k, v) -> {
                if (LandmarkVolumeBook.landmarkOfName(v.name()) != null) {
                    out.put(k, v.box());
                }
            });
            return out;
        }

        @Override
        public void create(@Nonnull UUID landmarkId, @Nonnull LandmarkBox box) {
            String id = LandmarkVolumeBook.volumeId(landmarkId);
            if (volumes.putIfAbsent(id, new Saved(LandmarkVolumeBook.volumeName(landmarkId), box)) != null) {
                throw new AssertionError("duplicate volume " + id);
            }
            creates++;
        }

        @Override
        public void remove(@Nonnull String id) {
            volumes.remove(id);
        }
    }

    private static final LandmarkBox BOX_A = new LandmarkBox(-14, 70, -13, 11, 79, 6);
    private static final LandmarkBox BOX_B = new LandmarkBox(100, 64, 100, 120, 70, 120);

    @Test
    void volumeIdIsAStableUuid() {
        UUID a = UUID.randomUUID();
        String id = LandmarkVolumeBook.volumeId(a);
        assertEquals(id, UUID.fromString(id).toString(), "must be a UUID or the engine re-keys it on load");
        assertEquals(id, LandmarkVolumeBook.volumeId(UUID.fromString(a.toString())));
        assertFalse(id.equals(LandmarkVolumeBook.volumeId(UUID.randomUUID())));
        assertEquals(a, LandmarkVolumeBook.landmarkOfName(LandmarkVolumeBook.volumeName(a)));
        assertEquals(a, LandmarkVolumeBook.landmarkOfVolume(id, List.of(UUID.randomUUID(), a)));
        assertNull(LandmarkVolumeBook.landmarkOfVolume("tv_abc123", List.of(a)));
        assertNull(LandmarkVolumeBook.landmarkOfName("tv_abc123"));
        assertNull(LandmarkVolumeBook.landmarkOfName(LandmarkVolumeBook.PREFIX + "not-a-uuid"));
        assertNull(LandmarkVolumeBook.landmarkOfName(null));
    }

    @Test
    void createsOnceAndKeepsAcrossReconcilesAndRestarts() {
        UUID a = UUID.randomUUID();
        Map<String, Saved> saved = new LinkedHashMap<>();
        FakeStore store = new FakeStore(saved);
        LandmarkVolumeBook.Plan first = LandmarkVolumeBook.reconcile(Map.of(a, BOX_A), store);
        assertEquals(List.of(a), first.create());
        assertEquals(1, store.creates);

        LandmarkVolumeBook.Plan again = LandmarkVolumeBook.reconcile(Map.of(a, BOX_A), store);
        assertTrue(again.isEmpty());
        assertEquals(1, again.kept());

        FakeStore restarted = FakeStore.reload(saved);
        LandmarkVolumeBook.Plan afterRestart = LandmarkVolumeBook.reconcile(Map.of(a, BOX_A), restarted);
        assertTrue(afterRestart.isEmpty(), afterRestart.toString());
        assertEquals(0, restarted.creates);
        assertEquals(1, saved.size());
        assertTrue(saved.containsKey(LandmarkVolumeBook.volumeId(a)));
    }

    @Test
    void aVolumeReKeyedByTheEngineIsReplacedNotDoubled() {
        // What the first build left behind: a non-UUID id, which the engine re-keyed on load.
        UUID a = UUID.randomUUID();
        Map<String, Saved> saved = new LinkedHashMap<>();
        saved.put(LandmarkVolumeBook.PREFIX + a, new Saved(null, BOX_A));
        FakeStore loaded = FakeStore.reload(saved);
        LandmarkVolumeBook.Plan plan = LandmarkVolumeBook.reconcile(Map.of(a, BOX_A), loaded);
        assertEquals(1, plan.remove().size());
        assertEquals(List.of(a), plan.create());
        assertEquals(1, saved.size());
        assertTrue(saved.containsKey(LandmarkVolumeBook.volumeId(a)));
    }

    @Test
    void forgettingALandmarkRemovesItsVolumeOnly() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        Map<String, Saved> saved = new LinkedHashMap<>();
        String foreign = UUID.randomUUID().toString();
        saved.put(foreign, new Saved("tv_door", BOX_B));
        FakeStore store = new FakeStore(saved);
        LandmarkVolumeBook.reconcile(Map.of(a, BOX_A, b, BOX_B), store);
        assertEquals(3, saved.size());

        LandmarkVolumeBook.Plan forget = LandmarkVolumeBook.reconcile(Map.of(b, BOX_B), store);
        assertEquals(List.of(LandmarkVolumeBook.volumeId(a)), forget.remove());
        assertFalse(saved.containsKey(LandmarkVolumeBook.volumeId(a)));
        assertTrue(saved.containsKey(foreign), "volumes without our name are never touched");

        LandmarkVolumeBook.reconcile(Map.of(), store);
        assertEquals(List.of(foreign), List.copyOf(saved.keySet()));
    }

    @Test
    void aChangedEntryBoxIsReplaced() {
        UUID a = UUID.randomUUID();
        Map<String, Saved> saved = new LinkedHashMap<>();
        FakeStore store = new FakeStore(saved);
        LandmarkVolumeBook.reconcile(Map.of(a, BOX_A), store);
        LandmarkVolumeBook.Plan plan = LandmarkVolumeBook.reconcile(Map.of(a, BOX_B), store);
        assertEquals(List.of(a), plan.replace());
        assertEquals(BOX_B, saved.get(LandmarkVolumeBook.volumeId(a)).box());
        assertEquals(1, saved.size());
    }

    @Test
    void anUnreadableSavedVolumeIsReplaced() {
        UUID a = UUID.randomUUID();
        Map<String, Saved> saved = new HashMap<>();
        saved.put(LandmarkVolumeBook.volumeId(a), new Saved(LandmarkVolumeBook.volumeName(a), null));
        LandmarkVolumeBook.Plan plan = LandmarkVolumeBook.reconcile(Map.of(a, BOX_A), new FakeStore(saved));
        assertEquals(List.of(a), plan.replace());
        assertEquals(BOX_A, saved.get(LandmarkVolumeBook.volumeId(a)).box());
    }

    @Test
    void proximityTestUsesBlockCells() {
        assertTrue(LandmarkVolumeBook.inside(BOX_A, -14.0, 70.0, -13.0));
        assertTrue(LandmarkVolumeBook.inside(BOX_A, 11.99, 79.5, 6.5));
        assertFalse(LandmarkVolumeBook.inside(BOX_A, 12.0, 75, 0));
        assertFalse(LandmarkVolumeBook.inside(BOX_A, -14.01, 75, 0));
    }
}
