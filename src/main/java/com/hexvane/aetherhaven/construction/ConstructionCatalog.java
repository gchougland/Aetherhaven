package com.hexvane.aetherhaven.construction;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hexvane.aetherhaven.asset.AetherhavenAssetPaths;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner.PackJsonFile;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hexvane.aetherhaven.community.CommunityBuildingsLoader;
import com.hexvane.aetherhaven.plotcreator.CustomBuildingsLoader;
import com.hexvane.aetherhaven.poi.BuildingPoisDefinition;
import com.hexvane.aetherhaven.poi.PoiDualCellNormalize;
import com.hexvane.aetherhaven.prefab.PrefabBlockCheck;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Construction definitions from {@code Server/Aetherhaven/Buildings/} under each asset pack (plus classpath fallback).
 */
public final class ConstructionCatalog {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private final Map<String, ConstructionDefinition> byId;
    private final Set<String> customConstructionIds;
    /**
     * Buildings left out because their prefab names blocks (or fluids) this server has not loaded, with those names.
     * Their definitions are kept here only so plots already placed still count as what their aliases say.
     */
    private final Map<String, LeftOut> leftOut;

    /** A building left out of the catalog: its definition and the prefab names that are not loaded. */
    public record LeftOut(@Nonnull ConstructionDefinition definition, @Nonnull List<String> missingNames) {}
    // Only known catalog keys are cached, so arbitrary saved/queried IDs cannot grow this map.
    private final Map<String, GameplayResolution> gameplayResolutions = new ConcurrentHashMap<>();

    private record AliasDependency(ConstructionDefinition definition, List<String> aliases) {
        boolean unchanged() { return definition.getCountsAsConstructionIds() == aliases; }
    }

    private record GameplayResolution(List<String> ids, AliasDependency[] dependencies) {
        boolean current() {
            for (AliasDependency dependency : dependencies) if (!dependency.unchanged()) return false;
            return true;
        }
    }

    private ConstructionCatalog(Map<String, ConstructionDefinition> byId, Set<String> customConstructionIds) {
        this(byId, customConstructionIds, Map.of());
    }

    private ConstructionCatalog(
        Map<String, ConstructionDefinition> byId,
        Set<String> customConstructionIds,
        Map<String, LeftOut> leftOut
    ) {
        this.byId = byId;
        this.customConstructionIds = customConstructionIds;
        this.leftOut = leftOut;
    }

    @Nonnull
    public static ConstructionCatalog empty() {
        return new ConstructionCatalog(Collections.emptyMap(), Set.of());
    }

    /** Builds a catalog from explicit definitions (unit tests). */
    @Nonnull
    public static ConstructionCatalog forTests(@Nonnull Map<String, ConstructionDefinition> byId) {
        Map<String, ConstructionDefinition> map = new LinkedHashMap<>(byId);
        validateCountsAsAliases(map);
        return new ConstructionCatalog(Collections.unmodifiableMap(map), Set.of());
    }

    /**
     * Builds a catalog from explicit definitions with the prefab check run through {@code missingNames} (unit tests):
     * a definition whose answer is not empty is left out, as on a server.
     */
    @Nonnull
    public static ConstructionCatalog forTests(
        @Nonnull Map<String, ConstructionDefinition> byId,
        @Nonnull Function<ConstructionDefinition, List<String>> missingNames
    ) {
        Map<String, ConstructionDefinition> map = new LinkedHashMap<>(byId);
        Map<String, LeftOut> left = leaveOutUnloadedPrefabs(map, missingNames);
        validateCountsAsAliases(map);
        return new ConstructionCatalog(Collections.unmodifiableMap(map), Set.of(), Collections.unmodifiableMap(left));
    }

    @Nonnull
    public static ConstructionCatalog loadFromAssetPacksOrClasspath(@Nonnull ClassLoader classLoader) {
        return loadFromAssetPacksOrClasspath(classLoader, null);
    }

    @Nonnull
    public static ConstructionCatalog loadFromAssetPacksOrClasspath(
        @Nonnull ClassLoader classLoader,
        @Nullable Path dataDirectory
    ) {
        Gson gson = new GsonBuilder().create();
        Map<String, ConstructionDefinition> map = new LinkedHashMap<>();
        List<PackJsonFile> packFiles = AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(AetherhavenAssetPaths.BUILDINGS);
        if (!packFiles.isEmpty()) {
            for (PackJsonFile f : packFiles) {
                if (!isConstructionDefinitionFile(f.absolutePath().toString())) {
                    continue;
                }
                try (InputStream in = Files.newInputStream(f.absolutePath())) {
                    loadFromStream(gson, in, f.packName() + ":" + f.absolutePath(), map);
                } catch (Exception e) {
                    LOGGER.atSevere().withCause(e).log("Failed to load construction file %s", f.absolutePath());
                }
            }
            LOGGER.atInfo().log("Loaded %s construction(s) from asset packs under %s", map.size(), AetherhavenAssetPaths.BUILDINGS);
        } else {
            List<String> paths = ClasspathResourceScanner.listJsonFiles(classLoader, AetherhavenAssetPaths.buildingsPrefix());
            for (String path : paths) {
                if (!isConstructionDefinitionFile(path)) {
                    continue;
                }
                loadFromClasspath(classLoader, gson, path, map);
            }
            LOGGER.atInfo().log("Loaded %s construction(s) from classpath %s", map.size(), AetherhavenAssetPaths.buildingsPrefix());
        }
        Set<String> customIds = Set.of();
        if (dataDirectory != null) {
            customIds = CustomBuildingsLoader.overlayBuildingsFromDataDirectory(gson, dataDirectory, map);
            CommunityBuildingsLoader.overlayBuildingsFromCommunityDirectory(gson, dataDirectory, map);
        }
        Map<String, LeftOut> left = Map.of();
        if (PrefabBlockCheck.assetsLoaded()) {
            // Every building of every pack, plot creator and community folder alike. Read from the prefab files,
            // never through the engine's prefab reader (see PrefabBlockCheck): a building whose prefab names a
            // block that is not loaded would stop the world thread that first reads it.
            left = leaveOutUnloadedPrefabs(
                map,
                def -> def.isLegacyPlotSupport() ? List.of() : PrefabBlockCheck.missingForKey(def.getPrefabPath(), dataDirectory)
            );
        }
        validateCountsAsAliases(map);
        return new ConstructionCatalog(Collections.unmodifiableMap(map), customIds, Collections.unmodifiableMap(left));
    }

    /**
     * Takes every definition whose prefab names something not loaded out of {@code map}, with one log line each, and
     * returns them by id.
     */
    @Nonnull
    static Map<String, LeftOut> leaveOutUnloadedPrefabs(
        @Nonnull Map<String, ConstructionDefinition> map,
        @Nonnull Function<ConstructionDefinition, List<String>> missingNames
    ) {
        Map<String, LeftOut> left = new LinkedHashMap<>();
        for (var it = map.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            List<String> missing;
            try {
                missing = missingNames.apply(e.getValue());
            } catch (RuntimeException ex) {
                missing = List.of();
            }
            if (missing == null || missing.isEmpty()) {
                continue;
            }
            LOGGER.atWarning().log("Building %s left out: its prefab names blocks that do not exist: %s", e.getKey(), missing);
            left.put(e.getKey(), new LeftOut(e.getValue(), List.copyOf(missing)));
            it.remove();
        }
        return left;
    }

    /**
     * Why a building is not in this catalog because of its prefab: the block and fluid names it uses that are not
     * loaded. Empty when the building is in the catalog, or unknown.
     */
    @Nonnull
    public List<String> leftOutMissingNames(@Nullable String id) {
        if (id == null) {
            return List.of();
        }
        LeftOut l = leftOut.get(id.trim());
        return l != null ? l.missingNames() : List.of();
    }

    /** Every building left out because of its prefab, by id. */
    @Nonnull
    public Map<String, LeftOut> leftOut() {
        return leftOut;
    }

    public boolean isCustomConstruction(@Nullable String id) {
        return id != null && customConstructionIds.contains(id);
    }

    @Nonnull
    public Set<String> customConstructionIds() {
        return customConstructionIds;
    }

    private static void validateCountsAsAliases(@Nonnull Map<String, ConstructionDefinition> map) {
        for (ConstructionDefinition def : map.values()) {
            for (String target : def.getCountsAsConstructionIds()) {
                if (target.equals(def.getId())) {
                    LOGGER.atWarning().log("Construction %s countsAsConstructionId points to itself", def.getId());
                    continue;
                }
                if (!map.containsKey(target)) {
                    LOGGER.atWarning().log(
                        "Construction %s countsAsConstructionId '%s' missing from catalog",
                        def.getId(),
                        target
                    );
                    continue;
                }
                Set<String> chain = new HashSet<>();
                String walk = def.getId();
                int guard = 0;
                while (walk != null && guard++ < 64) {
                    if (!chain.add(walk)) {
                        LOGGER.atWarning().log("Construction countsAsConstructionId cycle involving %s", def.getId());
                        break;
                    }
                    ConstructionDefinition step = map.get(walk);
                    if (step == null) {
                        break;
                    }
                    List<String> nextAliases = step.getCountsAsConstructionIds();
                    if (nextAliases.isEmpty()) {
                        break;
                    }
                    // Follow primary alias for cycle detection.
                    walk = nextAliases.get(0);
                }
            }
        }
    }

    private static boolean isConstructionDefinitionFile(@Nonnull String path) {
        return !path.replace('\\', '/').contains("/PrefabMaterials/");
    }

    private static void loadFromStream(
        @Nonnull Gson gson,
        @Nonnull InputStream in,
        @Nonnull String label,
        @Nonnull Map<String, ConstructionDefinition> map
    ) {
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            ConstructionDefinition def = gson.fromJson(reader, ConstructionDefinition.class);
            putDef(def, label, map);
        } catch (Exception e) {
            LOGGER.atSevere().withCause(e).log("Failed to parse construction %s", label);
        }
    }

    private static void loadFromClasspath(
        @Nonnull ClassLoader classLoader,
        @Nonnull Gson gson,
        @Nonnull String path,
        @Nonnull Map<String, ConstructionDefinition> map
    ) {
        try (InputStream in = classLoader.getResourceAsStream(path)) {
            if (in == null) {
                LOGGER.atWarning().log("Construction file not found: %s", path);
                return;
            }
            loadFromStream(gson, in, path, map);
        } catch (Exception e) {
            LOGGER.atSevere().withCause(e).log("Failed to load construction file %s", path);
        }
    }

    private static void putDef(
        @Nullable ConstructionDefinition def,
        @Nonnull String label,
        @Nonnull Map<String, ConstructionDefinition> map
    ) {
        if (def == null || def.getId() == null || def.getId().isBlank()) {
            LOGGER.atWarning().log("Skipping construction file with missing id: %s", label);
            return;
        }
        if (!def.isLegacyPlotSupport() && !def.isGeneratedPrefab() && (def.getPrefabPath() == null || def.getPrefabPath().isBlank())) {
            LOGGER.atWarning().log("Skipping construction %s: missing prefabPath (%s)", def.getId(), label);
            return;
        }
        String id = def.getId();
        if (!def.isLegacyPlotSupport() && !def.isGeneratedPrefab()) {
            Path prefabResolved = PrefabResolveUtil.resolvePrefabPath(def.getPrefabPath());
            if (prefabResolved == null && PrefabResolveUtil.assetPacksMounted()) {
                LOGGER.atWarning().log(
                    "Construction %s prefabPath '%s' not found in asset packs (may load later) (%s)",
                    id,
                    def.getPrefabPath(),
                    label
                );
            }
        }
        if (map.containsKey(id)) {
            LOGGER.atInfo().log("Construction id %s overridden by later asset (%s)", id, label);
        }
        for (BuildingPoisDefinition.PoiRow row : def.getPois()) {
            PoiDualCellNormalize.normalize(row);
        }
        map.put(id, def);
    }

    @Nullable
    public ConstructionDefinition get(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        return byId.get(id);
    }

    @Nonnull
    public List<ConstructionDefinition> list() {
        return new ArrayList<>(byId.values());
    }

    @Nonnull
    public List<String> ids() {
        return new ArrayList<>(byId.keySet());
    }

    /**
     * Resolves {@code plotStoredConstructionId} (variant or canonical) to the primary gameplay construction id used for
     * production catalogs and single-key callers. Prefer {@link #resolveGameplayConstructionIds} /
     * {@link #matchesGameplayConstruction} when a building may count as multiple types.
     */
    @Nonnull
    public String resolveGameplayConstructionId(@Nullable String plotStoredConstructionId) {
        List<String> ids = resolveGameplayConstructionIds(plotStoredConstructionId);
        return ids.isEmpty() ? "" : ids.get(0);
    }

    /**
     * All gameplay construction ids this stored plot id counts as. When the definition has no aliases, returns the
     * definition id (or the input id when unknown). Each alias is followed through its own primary chain.
     */
    @Nonnull
    public List<String> resolveGameplayConstructionIds(@Nullable String plotStoredConstructionId) {
        if (plotStoredConstructionId == null || plotStoredConstructionId.isBlank()) {
            return List.of();
        }
        String start = plotStoredConstructionId.trim();
        ConstructionDefinition def = definitionForAliases(start);
        if (def == null) {
            return List.of(start);
        }
        GameplayResolution cached = gameplayResolutions.get(start);
        if (cached != null && cached.current()) return cached.ids();
        Map<ConstructionDefinition, AliasDependency> dependencies = new LinkedHashMap<>();
        List<String> aliases = def.getCountsAsConstructionIds();
        dependencies.put(def, new AliasDependency(def, aliases));
        List<String> result;
        if (aliases.isEmpty()) {
            String id = def.getId() != null ? def.getId() : start;
            result = List.of(id);
        } else {
            List<String> out = new ArrayList<>();
            for (String alias : aliases) {
                String resolved = resolveAliasChain(alias, dependencies);
                if (!resolved.isEmpty() && !out.contains(resolved)) {
                    out.add(resolved);
                }
            }
            result = List.copyOf(out);
        }
        gameplayResolutions.put(start, new GameplayResolution(result, dependencies.values().toArray(AliasDependency[]::new)));
        return result;
    }

    /** True when {@code plotStoredConstructionId} resolves to {@code wantedGameplayConstructionId} (any alias). */
    public boolean matchesGameplayConstruction(
        @Nullable String plotStoredConstructionId,
        @Nullable String wantedGameplayConstructionId
    ) {
        if (wantedGameplayConstructionId == null || wantedGameplayConstructionId.isBlank()) {
            return false;
        }
        if (plotStoredConstructionId == null || plotStoredConstructionId.isBlank()) {
            return false;
        }
        String stored = plotStoredConstructionId.trim();
        String wanted = wantedGameplayConstructionId.trim();
        if (stored.equals(wanted)) {
            return true;
        }
        for (String id : resolveGameplayConstructionIds(stored)) {
            if (wanted.equals(id)) {
                return true;
            }
        }
        return false;
    }

    @Nonnull
    private String resolveAliasChain(@Nonnull String startId, Map<ConstructionDefinition, AliasDependency> dependencies) {
        Set<String> visited = new HashSet<>();
        String current = startId.trim();
        for (int i = 0; i < 64; i++) {
            if (!visited.add(current)) {
                return current;
            }
            ConstructionDefinition def = definitionForAliases(current);
            if (def == null) {
                return current;
            }
            List<String> aliases = def.getCountsAsConstructionIds();
            dependencies.put(def, new AliasDependency(def, aliases));
            if (aliases.isEmpty()) {
                return def.getId() != null ? def.getId() : current;
            }
            current = aliases.get(0);
        }
        return startId.trim();
    }

    /**
     * The definition whose aliases a stored plot id follows. A building left out for its prefab still says what it
     * counts as, so a plot of it placed before keeps counting as a house or workplace.
     */
    @Nullable
    private ConstructionDefinition definitionForAliases(@Nonnull String id) {
        ConstructionDefinition def = byId.get(id);
        if (def != null) {
            return def;
        }
        LeftOut l = leftOut.get(id);
        return l != null ? l.definition() : null;
    }

    /** True when the canonical definition for {@code gameplayConstructionId} opts into random multi-plot schedule picks. */
    public boolean isScheduleSharedUtilityGameplay(@Nonnull String gameplayConstructionId) {
        String g = gameplayConstructionId.trim();
        if (g.isEmpty()) {
            return false;
        }
        ConstructionDefinition canon = byId.get(g);
        return canon != null && canon.isScheduleSharedUtilityPick();
    }
}
