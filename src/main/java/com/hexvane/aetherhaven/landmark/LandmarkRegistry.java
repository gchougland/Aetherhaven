package com.hexvane.aetherhaven.landmark;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.world.PersistentWorldSupport;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The one way a landmark comes to exist, and the only writer of landmark records.
 *
 * <p><b>Registration is neutral about its route.</b> A socket block in a ruin, a system that recognises a vanilla ruin
 * at runtime, a quest placing one, or {@code /ah landmark register} all call {@link #register} with the prefab's
 * origin and rotation, or {@link #registerFromSocket} with a socket block's position and yaw. The call is idempotent
 * per ruin: the same type at the same origin returns the existing record, whichever socket or route asks and however
 * late or often (registration only happens once a player has been near, spike S7). Only a call that creates a record
 * posts {@link CuriosityEvents#LANDMARK_REGISTERED}.
 *
 * <p><b>Threads.</b> Every method that reads or writes records must run on the world's own thread; it throws
 * otherwise. {@link #snapshot} is the exception: an immutable copy for any thread (a map provider).
 *
 * <p><b>Saving.</b> {@code worlds/<world>/landmarks.json}, loaded lazily the first time a world's landmarks are
 * asked for, saved 3 seconds after a change (serialised on the world thread, written on the mod's scheduler lane),
 * and on world unload and server save. A world whose landmarks never changed is never written, so a save from
 * before landmarks gains no file. Temporary instances keep landmarks in memory only. With the feature off nothing
 * loads or saves and every call answers "nothing".
 */
public final class LandmarkRegistry {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final long SAVE_DEBOUNCE_MS = 3_000L;

    private static final ConcurrentHashMap<String, WorldLandmarks> WORLDS = new ConcurrentHashMap<>();
    private static final java.util.concurrent.CopyOnWriteArrayList<ForgetListener> FORGET_LISTENERS =
        new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Told when a record is deleted, while its data can still be read (the event that follows carries none). */
    @FunctionalInterface
    public interface ForgetListener {
        /** World thread. The record is already out of the registry; {@code record} is its last state. */
        void forgotten(@Nonnull World world, @Nonnull LandmarkRecord record);
    }

    /** Adds a listener for {@link #forget}: the way a feature undoes what it put into the world for a landmark. */
    public static void addForgetListener(@Nonnull ForgetListener listener) {
        FORGET_LISTENERS.addIfAbsent(listener);
    }

    private LandmarkRegistry() {}

    /** Why a registration did or did not give a record. */
    public enum Status {
        /** A new record was made. */
        CREATED,
        /** This ruin was already registered; the existing record is returned. */
        EXISTING,
        /** The Landmarks feature is switched off. */
        FEATURE_OFF,
        /** No landmark type has that id. */
        UNKNOWN_TYPE,
        /** The type has no socket with that index. */
        UNKNOWN_SOCKET,
        WRONG_WORLD
    }

    /** A registration's answer; {@code record} is null unless the status is CREATED or EXISTING. */
    public record Result(@Nonnull Status status, @Nullable LandmarkRecord record) {
        public boolean ok() {
            return record != null;
        }
    }

    /** One world's records and save state. */
    static final class WorldLandmarks {
        final String worldName;
        /** Null for a world that is never saved. */
        @Nullable
        final Path file;
        final LandmarkIndex index = new LandmarkIndex();
        final Object writeLock = new Object();
        /** The index revision last on disk (or loaded from it). Guarded by {@link #writeLock}. */
        long writtenRevision;
        /** World thread only. */
        boolean savePending;

        WorldLandmarks(@Nonnull String worldName, @Nullable Path file) {
            this.worldName = worldName;
            this.file = file;
        }

        /** Writes the snapshot unless the disk already has it or something newer. Any thread. */
        void writeIfNewer(@Nonnull LandmarkIndex.Snapshot snap) {
            if (file == null) {
                return;
            }
            synchronized (writeLock) {
                if (snap.revision() <= writtenRevision) {
                    return;
                }
                try {
                    LandmarkWorldFile.write(file, LandmarkWorldFile.toBytes(snap.records()));
                    writtenRevision = snap.revision();
                } catch (IOException e) {
                    LOG.atSevere().withCause(e).log("Failed to save landmarks for world %s", worldName);
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Registration

    /**
     * Registers the ruin of {@code typeId} whose prefab origin (where its anchor landed) is {@code (x, y, z)} with
     * {@code rotation} quarter turns, or returns the record already there. World thread only.
     *
     * @param source a short word for the log and the record: {@code socket}, {@code recognised}, {@code command}
     * @return the record, or null when the feature is off or the type is unknown
     */
    @Nullable
    public static LandmarkRecord register(
        @Nonnull World world, @Nonnull String typeId, int x, int y, int z, int rotation, @Nonnull String source
    ) {
        return registerDetailed(world, typeId, x, y, z, rotation, source).record();
    }

    /** {@link #register} with the reason when nothing is returned, and whether the record is new. */
    @Nonnull
    public static Result registerDetailed(
        @Nonnull World world, @Nonnull String typeId, int x, int y, int z, int rotation, @Nonnull String source
    ) {
        requireWorldThread(world);
        if (!LandmarksFeature.enabled()) {
            return new Result(Status.FEATURE_OFF, null);
        }
        LandmarkTypeCatalog catalog = LandmarkTypeCatalog.get();
        LandmarkType type = catalog.byId(typeId);
        if (type != null && !type.availableIn(world)) return new Result(Status.WRONG_WORLD, null);
        WorldLandmarks h = holder(world);
        Result result = registerIn(h.index, catalog, typeId, x, y, z, rotation, source,
            System.currentTimeMillis(), box -> insideAnyTown(world, box));
        if (result.status() == Status.CREATED) {
            requestSave(world, h);
        }
        return result;
    }

    /**
     * Registers from a socket block: {@code socketIndex} is the socket's place in the type's {@code sockets} list,
     * {@code (x, y, z)} the block's position and {@code blockQuarterTurns} its yaw. Every socket of one ruin gives
     * the same record. World thread only.
     */
    @Nonnull
    public static Result registerFromSocket(
        @Nonnull World world,
        @Nonnull String typeId,
        int socketIndex,
        int x, int y, int z,
        int blockQuarterTurns,
        @Nonnull String source
    ) {
        requireWorldThread(world);
        if (!LandmarksFeature.enabled()) {
            return new Result(Status.FEATURE_OFF, null);
        }
        LandmarkType type = LandmarkTypeCatalog.get().byId(typeId);
        if (type == null) {
            return new Result(Status.UNKNOWN_TYPE, null);
        }
        LandmarkRotation.Placement p = placementFromSocket(type, socketIndex, x, y, z, blockQuarterTurns);
        if (p == null) {
            return new Result(Status.UNKNOWN_SOCKET, null);
        }
        return registerDetailed(world, type.id(), p.x(), p.y(), p.z(), p.rotation(), source);
    }

    /** The placement a socket implies, or null when the type has no such socket. */
    @Nullable
    public static LandmarkRotation.Placement placementFromSocket(
        @Nonnull LandmarkType type, int socketIndex, int x, int y, int z, int blockQuarterTurns
    ) {
        if (socketIndex < 0 || socketIndex >= type.sockets().size()) {
            return null;
        }
        return LandmarkRotation.originFromSocket(type.sockets().get(socketIndex), x, y, z, blockQuarterTurns);
    }

    /** The engine-free heart of registration, shared with the tests. */
    @Nonnull
    static Result registerIn(
        @Nonnull LandmarkIndex index,
        @Nonnull LandmarkTypeCatalog catalog,
        @Nonnull String typeId,
        int x, int y, int z,
        int rotation,
        @Nonnull String source,
        long nowMs,
        @Nonnull Predicate<LandmarkBox> insideTown
    ) {
        if (!LandmarksFeature.enabled()) {
            return new Result(Status.FEATURE_OFF, null);
        }
        LandmarkType type = catalog.byId(typeId);
        if (type == null) {
            return new Result(Status.UNKNOWN_TYPE, null);
        }
        LandmarkRecord existing = index.byOrigin(type.id(), x, y, z);
        if (existing != null) {
            if (existing.rotation() != LandmarkRotation.normalize(rotation)) {
                LOG.atWarning().log("Landmark %s registered again with rotation %s (kept %s)", existing,
                    LandmarkRotation.toDegrees(rotation), LandmarkRotation.toDegrees(existing.rotation()));
            }
            return new Result(Status.EXISTING, existing);
        }
        LandmarkBox bounds = type.footprint().placed(x, y, z, rotation);
        boolean inside;
        try {
            inside = insideTown.test(bounds);
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Town land check failed for a new landmark of %s", type.id());
            inside = false;
        }
        LandmarkIndex.Registration reg = index.register(type, x, y, z, rotation, source, nowMs, inside);
        LandmarkRecord record = reg.record();
        LOG.atInfo().log("Registered landmark %s (%s, rotation %s, inside town %s)", record, source,
            LandmarkRotation.toDegrees(record.rotation()), record.insideTown());
        post(CuriosityEvents.LANDMARK_REGISTERED, record, null, null);
        return new Result(Status.CREATED, record);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Reads (world thread)

    /** The record with this id, or null. Includes records inside towns and of unknown types. */
    @Nullable
    public static LandmarkRecord get(@Nonnull World world, @Nonnull UUID id) {
        requireWorldThread(world);
        WorldLandmarks h = holderOrNull(world);
        return h == null ? null : h.index.get(id);
    }

    /** Every record of the world, live, including those inside towns and of unknown types. Do not change them. */
    @Nonnull
    public static List<LandmarkRecord> all(@Nonnull World world) {
        requireWorldThread(world);
        WorldLandmarks h = holderOrNull(world);
        return h == null ? List.of() : List.copyOf(h.index.all());
    }

    /** Records whose footprint holds the block. */
    @Nonnull
    public static List<LandmarkRecord> at(@Nonnull World world, int x, int y, int z) {
        requireWorldThread(world);
        WorldLandmarks h = holderOrNull(world);
        return h == null ? List.of() : h.index.at(x, y, z);
    }

    /** Records whose footprint touches the 32-block chunk column. */
    @Nonnull
    public static List<LandmarkRecord> inChunk(@Nonnull World world, int chunkX, int chunkZ) {
        requireWorldThread(world);
        WorldLandmarks h = holderOrNull(world);
        return h == null ? List.of() : h.index.inChunk(chunkX, chunkZ);
    }

    /**
     * An immutable copy of every record, safe from any thread (for map providers). Empty until the world's
     * landmarks have been loaded on its thread, and when the feature is off.
     */
    @Nonnull
    public static List<LandmarkRecord> snapshot(@Nonnull World world) {
        return snapshot(world.getName());
    }

    /** {@link #snapshot(World)} by world name, for callers that hold only a town's world name. Any thread. */
    @Nonnull
    public static List<LandmarkRecord> snapshot(@Nonnull String worldName) {
        if (!LandmarksFeature.enabled()) {
            return List.of();
        }
        WorldLandmarks h = WORLDS.get(worldName);
        return h == null ? List.of() : h.index.snapshot().records();
    }

    // ------------------------------------------------------------------------------------------------------------
    // Changes (world thread)

    /**
     * Marks a landmark cleared (admin, or the clearing stage). Posts {@link CuriosityEvents#LANDMARK_CLEARED}.
     *
     * @return false when there is no such record or it is already past wild
     */
    public static boolean markCleared(@Nonnull World world, @Nonnull UUID id, @Nullable UUID playerUuid) {
        requireWorldThread(world);
        WorldLandmarks h = holderOrNull(world);
        LandmarkRecord r = h == null ? null : h.index.get(id);
        if (r == null || r.state() != LandmarkState.WILD) {
            return false;
        }
        r.setState(LandmarkState.CLEARED);
        r.setClearedAt(gameTimeSeconds(world));
        h.index.changed(id);
        requestSave(world, h);
        post(CuriosityEvents.LANDMARK_CLEARED, r, null, playerUuid);
        return true;
    }

    /**
     * Deletes a record (admin). Players who had discovered it keep a stale id that nothing shows. A later
     * registration of the same ruin makes a new record. Posts {@link CuriosityEvents#LANDMARK_FORGOTTEN}.
     *
     * @return the removed record, or null
     */
    @Nullable
    public static LandmarkRecord forget(@Nonnull World world, @Nonnull UUID id) {
        requireWorldThread(world);
        WorldLandmarks h = holderOrNull(world);
        LandmarkRecord r = h == null ? null : h.index.remove(id);
        if (r == null) {
            return null;
        }
        requestSave(world, h);
        LOG.atInfo().log("Forgot landmark %s", r);
        for (ForgetListener listener : FORGET_LISTENERS) {
            try {
                listener.forgotten(world, r);
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("A forget listener failed for landmark %s", r);
            }
        }
        post(CuriosityEvents.LANDMARK_FORGOTTEN, r, null, null);
        return r;
    }

    /**
     * Changes one record and saves it: the way later stages write state, claims, rosters, hosts and found house data.
     * The edit runs at once on this thread. Post any event yourself with {@link #postEvent}. World thread only.
     *
     * @return false when there is no such record (or the feature is off)
     */
    public static boolean edit(@Nonnull World world, @Nonnull UUID id, @Nonnull java.util.function.Consumer<LandmarkEdit> edit) {
        requireWorldThread(world);
        WorldLandmarks h = holderOrNull(world);
        LandmarkRecord r = h == null ? null : h.index.get(id);
        if (r == null) {
            return false;
        }
        try {
            edit.accept(new LandmarkEdit(r));
        } finally {
            h.index.changed(id);
            requestSave(world, h);
        }
        return true;
    }

    /** Call after changing a record's addon data, so it is saved. */
    public static void changed(@Nonnull World world, @Nonnull UUID id) {
        requireWorldThread(world);
        WorldLandmarks h = holderOrNull(world);
        if (h != null && h.index.get(id) != null) {
            h.index.changed(id);
            requestSave(world, h);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Lifecycle

    /** Saves the world's landmarks if they changed and forgets them. Called from world unload. */
    public static void unloadWorld(@Nonnull World world) {
        WorldLandmarks h = WORLDS.remove(world.getName());
        if (h != null) {
            h.writeIfNewer(h.index.snapshot());
        }
    }

    /** Saves every changed world now (server save or shutdown). Any thread. */
    public static void saveAll() {
        for (WorldLandmarks h : WORLDS.values()) {
            h.writeIfNewer(h.index.snapshot());
        }
    }

    /** Forgets every loaded world without saving (plugin shutdown after {@link #saveAll}). */
    public static void clearAll() {
        WORLDS.clear();
    }

    // ------------------------------------------------------------------------------------------------------------

    /** The world's landmarks, loading them on first use; null while the feature is off. World thread. */
    @Nullable
    static WorldLandmarks holderOrNull(@Nonnull World world) {
        if (!LandmarksFeature.enabled()) {
            return null;
        }
        return holder(world);
    }

    @Nonnull
    private static WorldLandmarks holder(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world.getName(), name -> load(world, name));
    }

    @Nonnull
    private static WorldLandmarks load(@Nonnull World world, @Nonnull String name) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Path file = plugin != null && PersistentWorldSupport.shouldPersistWorldData(world)
            ? fileFor(TownManager.pluginData(plugin), name) : null;
        WorldLandmarks h = new WorldLandmarks(name, file);
        if (file != null) {
            LandmarkWorldFile.Loaded loaded = LandmarkWorldFile.load(file);
            h.index.loadAll(loaded.records());
            if (loaded.fromDisk()) {
                LOG.atInfo().log("Loaded %d landmarks for world %s (%d unreadable rows skipped)", h.index.size(), name,
                    loaded.skipped());
            }
        }
        h.writtenRevision = h.index.revision();
        return h;
    }

    /** {@code <data>/worlds/<sanitised world>/landmarks.json}, beside {@code towns.json}. */
    @Nonnull
    static Path fileFor(@Nonnull Path pluginData, @Nonnull String worldName) {
        return pluginData.resolve("worlds").resolve(sanitizeWorldDirName(worldName)).resolve(LandmarkWorldFile.FILE_NAME);
    }

    @Nonnull
    private static String sanitizeWorldDirName(@Nonnull String worldName) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < worldName.length(); i++) {
            char c = worldName.charAt(i);
            sb.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' ? c : '_');
        }
        return sb.isEmpty() ? "world" : sb.toString();
    }

    private static void requestSave(@Nonnull World world, @Nonnull WorldLandmarks h) {
        if (h.file == null || h.savePending) {
            return;
        }
        h.savePending = true;
        var scheduled = ModScheduler.schedule(() -> world.execute(() -> {
            h.savePending = false;
            if (WORLDS.get(h.worldName) != h) {
                return; // unloaded meanwhile; the unload saved it
            }
            LandmarkIndex.Snapshot snap = h.index.snapshot();
            ModScheduler.execute(() -> h.writeIfNewer(snap));
        }), SAVE_DEBOUNCE_MS, TimeUnit.MILLISECONDS);
        if (scheduled == null) {
            // The plugin is stopping: the shutdown save writes it. Do not stay stuck as pending.
            h.savePending = false;
        }
    }

    /**
     * Whether the box lies in a town's land right now: the test a new record's {@code insideTown} is set from. A
     * record keeps the answer it was registered with, so anything that writes blocks later asks again. World thread.
     */
    public static boolean liesInTownLand(@Nonnull World world, @Nonnull LandmarkBox box) {
        requireWorldThread(world);
        return insideAnyTown(world, box);
    }

    private static boolean insideAnyTown(@Nonnull World world, @Nonnull LandmarkBox box) {
        TownManager towns = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (towns == null) {
            return false;
        }
        int midX = (box.minX() + box.maxX()) >> 1;
        int midZ = (box.minZ() + box.maxZ()) >> 1;
        int[][] points = {
            {box.minX(), box.minZ()}, {box.minX(), box.maxZ()}, {box.maxX(), box.minZ()}, {box.maxX(), box.maxZ()}, {midX, midZ}
        };
        for (TownRecord town : towns.allTowns()) {
            for (int[] p : points) {
                if (TownTerritoryClaims.containsBlock(town, p[0], p[1])) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static Long gameTimeSeconds(@Nonnull World world) {
        WorldTimeResource time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        return time == null ? null : time.getGameTime().getEpochSecond();
    }

    static void requireWorldThread(@Nonnull World world) {
        if (!world.isInThread()) {
            throw new IllegalStateException("Landmarks must be used on the thread of world " + world.getName());
        }
    }

    /**
     * Posts a landmark event ({@code CuriosityEvents.LANDMARK_*}, {@code OUTPOST_*}) with the standard data keys
     * landmarkId, type, x, y, z. World thread.
     */
    public static void postEvent(
        @Nonnull String type, @Nonnull LandmarkRecord r, @Nullable UUID townId, @Nullable UUID playerUuid,
        @Nonnull Map<String, String> extra
    ) {
        java.util.HashMap<String, String> data = new java.util.HashMap<>(extra);
        data.put("landmarkId", r.id().toString());
        data.put("type", r.type());
        data.put("x", Integer.toString(r.originX()));
        data.put("y", Integer.toString(r.originY()));
        data.put("z", Integer.toString(r.originZ()));
        CuriosityEvents.post(type, townId, playerUuid, data);
        com.hexvane.aetherhaven.api.AddonLandmarks.afterLandmarkEvent(type, r, townId, playerUuid);
    }

    static void post(@Nonnull String type, @Nonnull LandmarkRecord r, @Nullable UUID townId, @Nullable UUID playerUuid) {
        postEvent(type, r, townId, playerUuid, Map.of());
    }

    // ---- test seams ----

    /** Tests: a holder for a world name with a file, as a world load would make it. */
    @Nonnull
    static WorldLandmarks loadForTests(@Nonnull String worldName, @Nullable Path file) {
        WorldLandmarks h = new WorldLandmarks(worldName, file);
        if (file != null) {
            h.index.loadAll(LandmarkWorldFile.load(file).records());
        }
        h.writtenRevision = h.index.revision();
        return h;
    }
}
