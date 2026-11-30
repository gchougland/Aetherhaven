package com.hexvane.aetherhaven.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.landmark.LandmarkQuery;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.LandmarkTypeCatalog;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hook: landmarks for addons. An addon adds its own kinds of place, keeps its own data on each landmark, reacts when
 * a landmark is discovered, entered, cleared or claimed, and asks which landmarks a world knows.
 *
 * <pre>
 * AddonLandmarks.registerType(cryptJson);                                    // or a JSON file in your asset pack
 * AddonLandmarks.registerOnClear("cryptmod:seal", (world, landmark, playerUuid) -&gt; {
 *     if (!landmark.type().equals("cryptmod:crypt")) return;
 *     landmark.getAddonData("cryptmod").addProperty("sealBroken", true);  // saved for you after the call
 *     world.execute(() -&gt; CryptLoot.openSealedDoor(world, landmark.originX(), landmark.originY(), landmark.originZ()));
 * });
 * </pre>
 *
 * <p><b>Types.</b> A type is the same JSON as a file under {@code Server/Aetherhaven/Landmarks/} (one type, or
 * {@code {"types": [...]}}). An addon whose jar is an asset pack needs no call: every pack's files there load with
 * the base's. Use {@link #registerType} to build a type in code and {@link #registerTypes(ClassLoader, String)} for
 * a file kept in your jar outside any pack. Code types load after the base's own files and before the packs, so a
 * pack can still retune them by id. Ids are namespaced ({@code mymod:crypt}); a row the catalog cannot read is
 * skipped with a log line, as for a pack file. With the Landmarks feature off no type loads.
 *
 * <p><b>Callbacks.</b> Each runs on the world thread right after the base has finished its own work and posted its
 * event ({@code landmark.discovered}, {@code landmark.cleared}, {@code landmark.claimed}):
 * <ul>
 *   <li>{@link #registerOnDiscover}: a player enters a landmark for the first time.</li>
 *   <li>{@link #registerOnEnter}: a player walks into a landmark's entry box, every time (the first time too, after
 *       the discovery callback). Standing inside does not call it again.</li>
 *   <li>{@link #registerOnClear}: a wild landmark is cleared (its guardians are dead, or an admin cleared it). The
 *       player is the one who made the last kill, or null.</li>
 *   <li>{@link #registerOnClaim}: a town raised its standard in the landmark and it is now an outpost.</li>
 * </ul>
 * A callback is handed the live record. It may change its own namespace's data with
 * {@link LandmarkRecord#getAddonData}, which the base saves once all callbacks have run; anything else on the record
 * is read only. A callback that throws is logged once and skipped; the others still run and the base's own result
 * never changes. Ids are namespaced ({@code mymod:what}); registering the same id again replaces the first.
 *
 * <p><b>Data.</b> {@link #data}, {@link #editData} and {@link LandmarkRecord#peekAddonData}: one JSON object per
 * namespace on each landmark, saved in {@code landmarks.json} with the record, kept through restarts and backups.
 * It is dropped only when the landmark itself is forgotten.
 *
 * <p><b>Lookups.</b> {@link #query}, {@link #get}, {@link #at}, {@link #typeOf}, {@link #types} and {@link #snapshot}
 * are the base's own query surface ({@code Landmarks.in(world)}). "No landmark known yet" is a normal answer: a ruin
 * exists to the code only once its chunk has loaded. Records are read only, except your own data.
 *
 * <p><b>Rules.</b> Never write the entity store from a callback; defer with {@code world.execute}. Change a
 * landmark's state only through {@code Landmarks.markCleared} and the claim service, never another namespace's data,
 * never remove a socket. With nothing registered, or with the Landmarks feature off, nothing here runs.
 */
public final class AddonLandmarks {
    private static final Pattern CALLBACK_ID = Pattern.compile("[a-z0-9_-]+[:.][a-z0-9_./:-]+");
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    /** How long a player may go unseen in an entry box and still count as the same visit (the check runs at 2 Hz). */
    static final long STAY_MS = 1_500L;

    private static final Hook<Listener> DISCOVER = new Hook<>("landmark discovery callback");
    private static final Hook<Listener> ENTER = new Hook<>("landmark entry callback");
    private static final Hook<Listener> CLEAR = new Hook<>("landmark clearing callback");
    private static final Hook<ClaimListener> CLAIM = new Hook<>("landmark claim callback");

    private static final CopyOnWriteArrayList<TypeDefinition> TYPES = new CopyOnWriteArrayList<>();
    /** world + player + landmark, to last time seen inside. Only kept while an entry callback is registered. */
    private static final Map<String, Long> INSIDE = new ConcurrentHashMap<>();
    /** Tests: run callbacks with a null world when no world thread is found. */
    private static volatile boolean noWorldForTests;

    private AddonLandmarks() {}

    /** A discovery, an entry or a clearing. */
    @FunctionalInterface
    public interface Listener {
        /**
         * @param world the landmark's world; you are on its thread
         * @param landmark the live record (read only, but for your own {@code getAddonData})
         * @param playerUuid the player who discovered, entered or cleared it; null for a clearing by no player
         */
        void on(@Nonnull World world, @Nonnull LandmarkRecord landmark, @Nullable UUID playerUuid);
    }

    /** A claim. */
    @FunctionalInterface
    public interface ClaimListener {
        /**
         * @param townId the town that now holds it as an outpost
         * @param playerUuid the player who raised the standard, or null
         */
        void claimed(@Nonnull World world, @Nonnull LandmarkRecord landmark, @Nonnull UUID townId, @Nullable UUID playerUuid);
    }

    /** A type definition given from code, in load order. Base use. */
    public record TypeDefinition(@Nonnull String origin, @Nonnull JsonObject json) {
        public TypeDefinition {
            json = json.deepCopy();
        }

        @Override
        @Nonnull
        public JsonObject json() {
            return json.deepCopy();
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Types

    /**
     * Adds landmark types from a JSON object: one type ({@code "id"}, {@code "nameKey"}, {@code "footprint"}, ...)
     * or {@code {"types": [...]}}, exactly as a file in {@code Server/Aetherhaven/Landmarks/}.
     *
     * @throws IllegalArgumentException when a type has no id or its id has no namespace
     */
    @Nonnull
    public static AddonRegistration registerType(@Nonnull JsonObject definition) {
        Objects.requireNonNull(definition, "definition");
        return addType(new TypeDefinition("code:" + firstId(definition), definition));
    }

    /**
     * Adds the landmark types in one JSON file inside your jar, for a jar that is not an asset pack.
     *
     * @param loader your plugin's class loader ({@code getClass().getClassLoader()})
     * @param resource the file's path in the jar, for example {@code landmarks/crypt.json}
     * @throws IllegalArgumentException when the file is missing, is not a JSON object, or names a type without a namespace
     */
    @Nonnull
    public static AddonRegistration registerTypes(@Nonnull ClassLoader loader, @Nonnull String resource) {
        Objects.requireNonNull(loader, "loader");
        String path = Objects.requireNonNull(resource, "resource").startsWith("/") ? resource.substring(1) : resource;
        JsonElement root;
        try (InputStream in = loader.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("No file " + path + " in the addon's jar");
            }
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                root = JsonParser.parseReader(reader);
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException iae && iae.getCause() == null) {
                throw iae;
            }
            throw new IllegalArgumentException("Could not read landmark types from " + path, e);
        }
        if (root == null || !root.isJsonObject()) {
            throw new IllegalArgumentException(path + " is not a JSON object");
        }
        JsonObject definition = root.getAsJsonObject();
        firstId(definition);
        return addType(new TypeDefinition("jar:" + path, definition));
    }

    /** Every type definition given from code, in registration order. Base use (the type catalog). */
    @Nonnull
    public static List<TypeDefinition> typeDefinitions() {
        return List.copyOf(TYPES);
    }

    @Nonnull
    private static AddonRegistration addType(@Nonnull TypeDefinition definition) {
        TYPES.add(definition);
        LandmarkTypeCatalog.reloadIfLoaded();
        return () -> {
            if (TYPES.remove(definition)) {
                LandmarkTypeCatalog.reloadIfLoaded();
            }
        };
    }

    /** Checks every type in a definition has a namespaced id and returns the first. */
    @Nonnull
    private static String firstId(@Nonnull JsonObject definition) {
        List<JsonObject> rows = new ArrayList<>();
        if (definition.has("types")) {
            JsonElement list = definition.get("types");
            if (!list.isJsonArray()) {
                throw new IllegalArgumentException("\"types\" must be a list");
            }
            for (JsonElement e : list.getAsJsonArray()) {
                if (e == null || !e.isJsonObject()) {
                    throw new IllegalArgumentException("Every entry of \"types\" must be an object");
                }
                rows.add(e.getAsJsonObject());
            }
            if (rows.isEmpty()) {
                throw new IllegalArgumentException("\"types\" is empty");
            }
        } else {
            rows.add(definition);
        }
        String first = null;
        for (JsonObject row : rows) {
            JsonElement id = row.get("id");
            if (id == null || !id.isJsonPrimitive() || id.getAsString().isBlank()) {
                throw new IllegalArgumentException("A landmark type needs an \"id\"");
            }
            String value = id.getAsString().trim().toLowerCase(Locale.ROOT);
            int colon = value.indexOf(':');
            if (colon <= 0 || colon == value.length() - 1) {
                throw new IllegalArgumentException("Landmark type id " + value + " must be namespaced, like mymod:crypt");
            }
            if (first == null) {
                first = value;
            }
        }
        return first;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Callbacks

    /** Called when a player enters a landmark for the first time. */
    @Nonnull
    public static AddonRegistration registerOnDiscover(@Nonnull String id, @Nonnull Listener listener) {
        return DISCOVER.add(id, listener);
    }

    /** Called every time a player walks into a landmark's entry box. */
    @Nonnull
    public static AddonRegistration registerOnEnter(@Nonnull String id, @Nonnull Listener listener) {
        return ENTER.add(id, listener);
    }

    /** Called when a wild landmark is cleared. */
    @Nonnull
    public static AddonRegistration registerOnClear(@Nonnull String id, @Nonnull Listener listener) {
        return CLEAR.add(id, listener);
    }

    /** Called when a town claims a landmark as its outpost. */
    @Nonnull
    public static AddonRegistration registerOnClaim(@Nonnull String id, @Nonnull ClaimListener listener) {
        return CLAIM.add(id, listener);
    }

    /**
     * Base use: runs the callbacks for a landmark event just posted ({@code LandmarkRegistry.postEvent}). Events other
     * than discovered, cleared and claimed are ignored. World thread. Never throws.
     */
    public static void afterLandmarkEvent(
        @Nonnull String type, @Nonnull LandmarkRecord landmark, @Nullable UUID townId, @Nullable UUID playerUuid
    ) {
        switch (type) {
            case CuriosityEvents.LANDMARK_DISCOVERED -> {
                if (!DISCOVER.isEmpty() && playerUuid != null) {
                    fire(DISCOVER, landmark, (l, world, r) -> l.on(world, r, playerUuid));
                }
            }
            case CuriosityEvents.LANDMARK_CLEARED -> {
                if (!CLEAR.isEmpty()) {
                    fire(CLEAR, landmark, (l, world, r) -> l.on(world, r, playerUuid));
                }
            }
            case CuriosityEvents.LANDMARK_CLAIMED -> {
                if (!CLAIM.isEmpty() && townId != null) {
                    fire(CLAIM, landmark, (l, world, r) -> l.claimed(world, r, townId, playerUuid));
                }
            }
            default -> {
            }
        }
    }

    /**
     * Base use: a player is inside a landmark's entry box. {@code continuous} is true for the twice-a-second check
     * that reports a player for as long as they stand there; then only the first report of a visit counts. A trigger
     * volume's ENTER passes false. World thread. Never throws.
     */
    public static void playerInside(
        @Nonnull World world, @Nonnull LandmarkRecord landmark, @Nonnull UUID playerUuid, boolean continuous
    ) {
        if (ENTER.isEmpty()) {
            INSIDE.clear();
            return;
        }
        if (continuous && !newVisit(world.getName(), landmark.id(), playerUuid, System.currentTimeMillis())) {
            return;
        }
        fire(ENTER, world, landmark, (l, w, r) -> l.on(w, r, playerUuid));
    }

    /** Whether this report starts a visit: the player was not seen inside within {@link #STAY_MS}. */
    static boolean newVisit(@Nonnull String worldName, @Nonnull UUID landmarkId, @Nonnull UUID playerUuid, long nowMs) {
        String key = worldName + '|' + playerUuid + '|' + landmarkId;
        Long before = INSIDE.put(key, nowMs);
        if (INSIDE.size() > 512) {
            INSIDE.values().removeIf(t -> nowMs - t > STAY_MS);
        }
        return before == null || nowMs - before > STAY_MS;
    }

    @FunctionalInterface
    private interface Call<T> {
        void run(@Nonnull T listener, World world, @Nonnull LandmarkRecord record);
    }

    private static <T> void fire(@Nonnull Hook<T> hook, @Nonnull LandmarkRecord landmark, @Nonnull Call<T> call) {
        World world = worldOnThisThread();
        if (world == null && !noWorldForTests) {
            return;
        }
        fire(hook, world, landmark, call);
    }

    private static <T> void fire(@Nonnull Hook<T> hook, @Nullable World world, @Nonnull LandmarkRecord landmark, @Nonnull Call<T> call) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        LandmarkRecord live = landmark;
        if (world != null) {
            LandmarkRecord stored = LandmarkRegistry.get(world, landmark.id());
            if (stored != null) {
                live = stored;
            }
        }
        boolean ran = false;
        for (Named<T> entry : hook.providers.snapshot()) {
            try {
                call.run(entry.provider(), world, live);
                ran = true;
            } catch (RuntimeException | LinkageError e) {
                AddonSafety.failed(hook.name + " " + entry.id(), entry.provider(), e);
            }
        }
        if (ran && world != null) {
            // A callback may have changed its own data on the live record: save it.
            LandmarkRegistry.changed(world, live.id());
        }
    }

    /** The world whose thread this is, or null. Every landmark event is posted on its world's thread. */
    @Nullable
    private static World worldOnThisThread() {
        Universe universe = Universe.get();
        if (universe == null) {
            return null;
        }
        for (World world : universe.getWorlds().values()) {
            if (world.isInThread()) {
                return world;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Data

    /**
     * A copy of one namespace's data on a landmark, or null when the landmark is unknown or holds none for it.
     * World thread.
     */
    @Nullable
    public static JsonObject data(@Nonnull World world, @Nonnull UUID landmarkId, @Nonnull String namespace) {
        String ns = checkNamespace(namespace);
        LandmarkRecord r = Landmarks.get(world, landmarkId).orElse(null);
        JsonObject data = r == null ? null : r.peekAddonData(ns);
        return data == null ? null : data.deepCopy();
    }

    /**
     * Changes one namespace's data on a landmark (created empty on first use) and saves it. World thread.
     *
     * @return false when no such landmark is known (or the feature is off); the edit then does not run
     */
    public static boolean editData(
        @Nonnull World world, @Nonnull UUID landmarkId, @Nonnull String namespace, @Nonnull Consumer<JsonObject> edit
    ) {
        String ns = checkNamespace(namespace);
        Objects.requireNonNull(edit, "edit");
        return LandmarkRegistry.edit(world, landmarkId, e -> edit.accept(e.addonData(ns)));
    }

    @Nonnull
    private static String checkNamespace(@Nonnull String namespace) {
        String ns = Objects.requireNonNull(namespace, "namespace").trim().toLowerCase(Locale.ROOT);
        if (!NAMESPACE.matcher(ns).matches()) {
            throw new IllegalArgumentException("Give your addon's namespace (lower case letters, digits, _ . -), not " + namespace);
        }
        return ns;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Lookups (the base's query surface)

    /** {@code Landmarks.in(world)}: filter by type, tag, state, distance, who knows it and who holds it. World thread. */
    @Nonnull
    public static LandmarkQuery query(@Nonnull World world) {
        return Landmarks.in(world);
    }

    /** The stored landmark with this id, whatever its state. World thread. */
    @Nonnull
    public static Optional<LandmarkRecord> get(@Nonnull World world, @Nonnull UUID landmarkId) {
        return Landmarks.get(world, landmarkId);
    }

    /** The landmark whose footprint holds this block. World thread. */
    @Nonnull
    public static Optional<LandmarkRecord> at(@Nonnull World world, int x, int y, int z) {
        return Landmarks.at(world, x, y, z);
    }

    /** A landmark's type, or null when its pack is gone. */
    @Nullable
    public static LandmarkType typeOf(@Nonnull LandmarkRecord landmark) {
        return Landmarks.typeOf(landmark);
    }

    /** Every loaded landmark type (empty with the feature off). Any thread. */
    @Nonnull
    public static List<LandmarkType> types() {
        return LandmarkTypeCatalog.get().all();
    }

    /** Copies of every landmark of a world, for another thread. Empty until the world has loaded them. */
    @Nonnull
    public static List<LandmarkRecord> snapshot(@Nonnull World world) {
        return LandmarkRegistry.snapshot(world);
    }

    // ------------------------------------------------------------------------------------------------------------

    private record Named<T>(@Nonnull String id, @Nonnull T provider) {}

    /** One callback list, with ids so a second registration of an id replaces the first. */
    private static final class Hook<T> {
        final String name;
        final ProviderList<Named<T>> providers = new ProviderList<>();
        final Map<String, AddonRegistration> byId = new ConcurrentHashMap<>();

        Hook(@Nonnull String name) {
            this.name = name;
        }

        boolean isEmpty() {
            return providers.isEmpty();
        }

        @Nonnull
        AddonRegistration add(@Nonnull String id, @Nonnull T provider) {
            String key = Objects.requireNonNull(id, "id").trim().toLowerCase(Locale.ROOT);
            if (!CALLBACK_ID.matcher(key).matches()) {
                throw new IllegalArgumentException("Give the callback a namespaced id, like mymod:loot (not " + id + ")");
            }
            Objects.requireNonNull(provider, "provider");
            AddonRegistration inner = providers.add(new Named<>(key, provider));
            AddonRegistration[] self = new AddonRegistration[1];
            AddonRegistration handle = () -> {
                inner.unregister();
                byId.remove(key, self[0]);
            };
            self[0] = handle;
            AddonRegistration previous = byId.put(key, handle);
            if (previous != null) {
                previous.unregister();
            }
            return handle;
        }

        void clear() {
            providers.clear();
            byId.clear();
        }
    }

    static void allowNoWorldForTests(boolean allow) {
        noWorldForTests = allow;
    }

    static void clearForTests() {
        DISCOVER.clear();
        ENTER.clear();
        CLEAR.clear();
        CLAIM.clear();
        TYPES.clear();
        INSIDE.clear();
        noWorldForTests = false;
    }

    /** Tests: run the entry callbacks without a world. */
    static void playerInsideForTests(@Nonnull LandmarkRecord landmark, @Nonnull UUID playerUuid, boolean continuous, long nowMs) {
        if (ENTER.isEmpty()) {
            return;
        }
        if (continuous && !newVisit("test", landmark.id(), playerUuid, nowMs)) {
            return;
        }
        fire(ENTER, null, landmark, (l, w, r) -> l.on(w, r, playerUuid));
    }
}
