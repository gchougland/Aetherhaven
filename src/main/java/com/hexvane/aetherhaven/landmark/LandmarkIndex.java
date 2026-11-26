package com.hexvane.aetherhaven.landmark;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One world's landmark records, free of the game engine. Owned by the world thread: every method except
 * {@link #snapshot()} and {@link #revision()} must be called there ({@link LandmarkRegistry} enforces it).
 *
 * <p>Indexed by id, by 32-block chunk column of the footprint, and by type plus origin. The last makes
 * {@link #register} idempotent per ruin: every socket of one ruin derives the same origin, so a second socket, a
 * regenerated chunk or a repeated late call returns the record that already exists. Rotation is not part of the key:
 * two ruins of one type cannot share an origin.
 */
final class LandmarkIndex {
    private static final int CHUNK_BITS = 5;

    private final Map<UUID, LandmarkRecord> byId = new LinkedHashMap<>();
    private final Map<String, UUID> byOrigin = new HashMap<>();
    private final Map<Long, List<UUID>> byChunk = new HashMap<>();
    /** One detached copy per record, kept for the snapshot; only a changed record is copied again. */
    private final Map<UUID, LandmarkRecord> copies = new LinkedHashMap<>();
    private long revision;
    private volatile Snapshot snapshot = new Snapshot(0L, List.of());

    /** An immutable copy of every record at one revision; safe to read from any thread. */
    record Snapshot(long revision, @Nonnull List<LandmarkRecord> records) {}

    /** The answer of {@link #register}: the record, and whether this call made it. */
    record Registration(@Nonnull LandmarkRecord record, boolean created) {}

    @Nonnull
    static String originKey(@Nonnull String typeId, int x, int y, int z) {
        return typeId + "|" + x + "|" + y + "|" + z;
    }

    /** Replaces everything with records read from disk (does not count as a change). */
    void loadAll(@Nonnull Collection<LandmarkRecord> records) {
        byId.clear();
        byOrigin.clear();
        byChunk.clear();
        copies.clear();
        for (LandmarkRecord r : records) {
            UUID id = r.id();
            String key = originKey(r.type(), r.originX(), r.originY(), r.originZ());
            if (byId.containsKey(id) || byOrigin.containsKey(key)) {
                continue;
            }
            put(r);
        }
        publish();
    }

    @Nonnull
    Registration register(
        @Nonnull LandmarkType type,
        int x, int y, int z,
        int rotation,
        @Nonnull String source,
        long nowMs,
        boolean insideTown
    ) {
        UUID existing = byOrigin.get(originKey(type.id(), x, y, z));
        if (existing != null) {
            return new Registration(byId.get(existing), false);
        }
        int rot = LandmarkRotation.normalize(rotation);
        LandmarkRecord record = new LandmarkRecord(UUID.randomUUID(), type.id(), x, y, z, rot,
            type.footprint().placed(x, y, z, rot), insideTown, nowMs, source);
        put(record);
        revision++;
        publish();
        return new Registration(record, true);
    }

    @Nullable
    LandmarkRecord get(@Nonnull UUID id) {
        return byId.get(id);
    }

    @Nullable
    LandmarkRecord byOrigin(@Nonnull String typeId, int x, int y, int z) {
        UUID id = byOrigin.get(originKey(typeId, x, y, z));
        return id == null ? null : byId.get(id);
    }

    /** Live records, in registration order. */
    @Nonnull
    Collection<LandmarkRecord> all() {
        return byId.values();
    }

    boolean isEmpty() {
        return byId.isEmpty();
    }

    int size() {
        return byId.size();
    }

    /** Every record whose footprint holds the block. */
    @Nonnull
    List<LandmarkRecord> at(int x, int y, int z) {
        List<UUID> ids = byChunk.get(chunkKey(x >> CHUNK_BITS, z >> CHUNK_BITS));
        if (ids == null) {
            return List.of();
        }
        List<LandmarkRecord> out = new ArrayList<>();
        for (UUID id : ids) {
            LandmarkRecord r = byId.get(id);
            if (r != null && r.bounds().contains(x, y, z)) {
                out.add(r);
            }
        }
        return out;
    }

    /** Every record whose footprint touches the chunk column. */
    @Nonnull
    List<LandmarkRecord> inChunk(int chunkX, int chunkZ) {
        List<UUID> ids = byChunk.get(chunkKey(chunkX, chunkZ));
        if (ids == null) {
            return List.of();
        }
        List<LandmarkRecord> out = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            LandmarkRecord r = byId.get(id);
            if (r != null) {
                out.add(r);
            }
        }
        return out;
    }

    @Nullable
    LandmarkRecord remove(@Nonnull UUID id) {
        LandmarkRecord r = byId.remove(id);
        if (r == null) {
            return null;
        }
        copies.remove(id);
        byOrigin.remove(originKey(r.type(), r.originX(), r.originY(), r.originZ()));
        forEachChunk(r.bounds(), key -> {
            List<UUID> list = byChunk.get(key);
            if (list != null) {
                list.remove(id);
                if (list.isEmpty()) {
                    byChunk.remove(key);
                }
            }
        });
        revision++;
        publish();
        return r;
    }

    /** Call after changing one record in place, so it is saved and the snapshot follows. */
    void changed(@Nonnull UUID id) {
        LandmarkRecord r = byId.get(id);
        if (r != null) {
            copies.put(id, r.copy());
        }
        revision++;
        publish();
    }

    /** Copies every record again: for changes made to several at once. */
    void changed() {
        for (LandmarkRecord r : byId.values()) {
            copies.put(r.id(), r.copy());
        }
        revision++;
        publish();
    }

    long revision() {
        return revision;
    }

    @Nonnull
    Snapshot snapshot() {
        return snapshot;
    }

    private void put(@Nonnull LandmarkRecord r) {
        UUID id = r.id();
        byId.put(id, r);
        copies.put(id, r.copy());
        byOrigin.put(originKey(r.type(), r.originX(), r.originY(), r.originZ()), id);
        forEachChunk(r.bounds(), key -> byChunk.computeIfAbsent(key, ignored -> new ArrayList<>(1)).add(id));
    }

    private void publish() {
        snapshot = new Snapshot(revision, List.copyOf(copies.values()));
    }

    private static void forEachChunk(@Nonnull LandmarkBox box, @Nonnull java.util.function.LongConsumer action) {
        for (int cx = box.minX() >> CHUNK_BITS; cx <= box.maxX() >> CHUNK_BITS; cx++) {
            for (int cz = box.minZ() >> CHUNK_BITS; cz <= box.maxZ() >> CHUNK_BITS; cz++) {
                action.accept(chunkKey(cx, cz));
            }
        }
    }

    static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }
}
