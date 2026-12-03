package com.hexvane.aetherhaven.communitycenter;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The Community Center's rooms, their bundles and the building layout, from the mod and every pack. A bundle uses the
 * Town Projects row format ({@link ProjectDefinition}) plus the {@code room} it belongs to; its town progress is kept
 * beside the old projects' under its own {@code cc_} id.
 */
public final class CommunityCenterCatalog {
    public static final String ROOMS = "Server/Aetherhaven/CommunityCenter/Rooms";
    public static final String BUNDLES = "Server/Aetherhaven/CommunityCenter/Bundles";
    public static final String LAYOUT = "Server/Aetherhaven/CommunityCenter/layout.json";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Gson GSON = new Gson();
    private static volatile CommunityCenterCatalog current = new CommunityCenterCatalog(List.of(), Map.of(), null);

    private final List<CommunityRoom> rooms;
    private final Map<String, CommunityRoom> roomById;
    private final Map<String, ProjectDefinition> bundleById;
    private final Map<String, String> roomOfBundle;
    @Nullable
    private final CommunityCenterLayout layout;

    /** @param bundles every bundle with the room id it names */
    public CommunityCenterCatalog(
        @Nonnull Collection<CommunityRoom> roomEntries, @Nonnull Map<ProjectDefinition, String> bundles, @Nullable CommunityCenterLayout layout
    ) {
        Map<String, ProjectDefinition> defs = new LinkedHashMap<>();
        Map<String, String> owner = new LinkedHashMap<>();
        bundles.forEach((def, room) -> {
            if (def != null && def.rowsProblem() == null && room != null) {
                defs.put(def.id, def);
                owner.put(def.id, room);
            }
        });
        Map<String, CommunityRoom> byId = new LinkedHashMap<>();
        for (CommunityRoom r : roomEntries) {
            if (r == null || r.problem() != null) continue;
            String missing = null;
            for (String b : r.bundles()) {
                if (!defs.containsKey(b) || !r.id.equals(owner.get(b))) missing = b;
            }
            if (missing != null) {
                LOG.atWarning().log("Ignoring Community Center room %s: bundle %s is missing or belongs to another room", r.id, missing);
                continue;
            }
            byId.put(r.id, r);
        }
        List<CommunityRoom> sorted = new ArrayList<>(byId.values());
        sorted.sort(Comparator.comparingInt((CommunityRoom r) -> r.order).thenComparing(r -> r.id));
        rooms = List.copyOf(sorted);
        roomById = Map.copyOf(byId);
        bundleById = Map.copyOf(defs);
        roomOfBundle = Map.copyOf(owner);
        this.layout = layout;
    }

    @Nonnull
    public static CommunityCenterCatalog get() {
        return current;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        current = load(loader);
        LOG.atInfo().log("Community Center loaded: %d rooms, %d bundles, layout %s",
            current.rooms.size(), current.bundleById.size(), current.layout == null ? "missing" : "ok");
    }

    @Nonnull
    public List<CommunityRoom> rooms() {
        return rooms;
    }

    @Nullable
    public CommunityRoom room(@Nullable String id) {
        return id == null ? null : roomById.get(id);
    }

    @Nullable
    public ProjectDefinition bundle(@Nullable String id) {
        return id == null ? null : bundleById.get(id);
    }

    @Nullable
    public CommunityRoom roomOfBundle(@Nullable String bundleId) {
        return bundleId == null ? null : room(roomOfBundle.get(bundleId));
    }

    /** The room's bundles in station order. */
    @Nonnull
    public List<ProjectDefinition> bundlesOf(@Nonnull CommunityRoom room) {
        List<ProjectDefinition> out = new ArrayList<>();
        for (String id : room.bundles()) {
            ProjectDefinition def = bundleById.get(id);
            if (def != null) out.add(def);
        }
        return out;
    }

    @Nullable
    public CommunityCenterLayout layout() {
        return layout;
    }

    @Nonnull
    public static CommunityCenterCatalog load(@Nonnull ClassLoader loader) {
        List<CommunityRoom> rooms = new ArrayList<>();
        Map<ProjectDefinition, String> bundles = new LinkedHashMap<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, ROOMS + "/")) {
            readClasspath(loader, path, in -> rooms.add(GSON.fromJson(in, CommunityRoom.class)));
        }
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, BUNDLES + "/")) {
            readClasspath(loader, path, in -> readBundle(in, bundles, path));
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(ROOMS)) {
            readFile(file.absolutePath(), in -> rooms.add(GSON.fromJson(in, CommunityRoom.class)));
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(BUNDLES)) {
            readFile(file.absolutePath(), in -> readBundle(in, bundles, String.valueOf(file.absolutePath())));
        }
        CommunityCenterLayout[] layout = {null};
        readClasspath(loader, LAYOUT, in -> layout[0] = CommunityCenterLayout.parse(in));
        if (layout[0] != null && layout[0].problem() != null) {
            LOG.atWarning().log("Ignoring Community Center layout: %s", layout[0].problem());
            layout[0] = null;
        }
        return new CommunityCenterCatalog(rooms, bundles, layout[0]);
    }

    static void readBundle(@Nonnull Reader in, @Nonnull Map<ProjectDefinition, String> out, @Nonnull String source) {
        JsonObject json = JsonParser.parseReader(in).getAsJsonObject();
        ProjectDefinition def = GSON.fromJson(json, ProjectDefinition.class);
        String room = json.has("room") ? json.get("room").getAsString() : null;
        String problem = def == null ? "empty file" : room == null ? "no room" : def.rowsProblem();
        if (problem == null) out.put(def, room);
        else LOG.atWarning().log("Ignoring Community Center bundle %s: %s", source, problem);
    }

    private interface ReaderTask {
        void run(Reader in) throws Exception;
    }

    private static void readClasspath(ClassLoader loader, String path, ReaderTask task) {
        try (InputStream in = loader.getResourceAsStream(path)) {
            if (in != null) task.run(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            LOG.atWarning().withCause(ex).log("Unable to read %s", path);
        }
    }

    private static void readFile(java.nio.file.Path path, ReaderTask task) {
        try (InputStream in = Files.newInputStream(path)) {
            task.run(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            LOG.atWarning().withCause(ex).log("Unable to read %s", path);
        }
    }
}
