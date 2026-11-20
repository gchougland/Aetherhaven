package com.hexvane.aetherhaven.projects;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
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

/** Every town project, from the mod and from every pack. Read on each catalog reload into a static holder. */
public final class TownProjectCatalog {
    public static final String PATH = "Server/Aetherhaven/Projects";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile TownProjectCatalog current = new TownProjectCatalog(List.of());

    private final List<ProjectDefinition> all;
    private final Map<String, ProjectDefinition> byId;

    public TownProjectCatalog(@Nonnull Collection<ProjectDefinition> entries) {
        Map<String, ProjectDefinition> map = new LinkedHashMap<>();
        for (ProjectDefinition def : entries) {
            if (def != null && def.problem() == null) map.put(def.id, def);
        }
        List<ProjectDefinition> sorted = new ArrayList<>(map.values());
        sorted.sort(Comparator.comparingInt((ProjectDefinition d) -> d.order).thenComparing(d -> d.id));
        all = List.copyOf(sorted);
        byId = Map.copyOf(map);
    }

    @Nonnull
    public static TownProjectCatalog get() {
        return current;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        current = load(loader);
        LOG.atInfo().log("Town projects loaded: %d", current.all.size());
    }

    @Nonnull
    public List<ProjectDefinition> all() {
        return all;
    }

    @Nullable
    public ProjectDefinition byId(@Nullable String id) {
        return id == null ? null : byId.get(id);
    }

    @Nonnull
    public static TownProjectCatalog load(@Nonnull ClassLoader loader) {
        List<ProjectDefinition> entries = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) read(in, entries, path);
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read town project %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                read(in, entries, String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read town project %s", file.absolutePath());
            }
        }
        return new TownProjectCatalog(entries);
    }

    static void read(@Nonnull InputStream in, @Nonnull List<ProjectDefinition> entries, @Nonnull String source) {
        ProjectDefinition def = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), ProjectDefinition.class);
        String problem = def == null ? "empty file" : def.problem();
        if (problem == null) entries.add(def);
        else LOG.atWarning().log("Ignoring town project %s: %s", source, problem);
    }
}
