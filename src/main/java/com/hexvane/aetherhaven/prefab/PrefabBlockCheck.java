package com.hexvane.aetherhaven.prefab;

import com.hexvane.aetherhaven.community.CommunityPaths;
import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockMigration;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The block and fluid names a prefab file uses that this server has not loaded.
 *
 * <p>Why this exists: the engine's prefab reader ({@code BsonPrefabBufferDeserializer}) meets an unknown name with
 * {@code BlockType.getBlockIdOrUnknown}, which registers an "Unknown" block through {@code AssetStore.loadAssets} and
 * so asks for the WRITE side of {@code AssetRegistry.ASSET_LOCK}. A world thread runs its queued tasks while holding
 * the READ side ({@code World.tick}), so a prefab read there waits for itself and the world stops for good. This class
 * never calls a prefab deserializer: it streams the prefab JSON ({@link PrefabJsonStream}), applies the same chance
 * prefix and block migrations the engine applies, and looks each name up with {@code getIndex}, which takes only the
 * asset map's own lock.
 *
 * <p>Scans are cached by file, modification time and size; the names are checked against the asset maps as they are
 * at the time of the call, so a block that arrives with a later pack counts at once.
 */
public final class PrefabBlockCheck {
    private static final int LEGACY_BLOCK_ID_VERSION = 8;
    private static final Map<Path, CachedScan> SCANS = new ConcurrentHashMap<>();

    private record CachedScan(long modified, long size, @Nonnull PrefabJsonStream.Scan scan) {}

    private PrefabBlockCheck() {}

    /**
     * Whether a check can mean anything here: a running server whose block types are loaded. Off a server (unit
     * tests) or before assets load the answer is false and nothing is left out.
     */
    public static boolean assetsLoaded() {
        try {
            return PrefabResolveUtil.assetPacksMounted() && !BlockType.getAssetMap().getAssetMap().isEmpty();
        } catch (RuntimeException | LinkageError notOnAServer) {
            return false;
        }
    }

    /**
     * The prefab file a construction's {@code prefabPath} names, found the way placement finds it. A community prefab
     * that the community safety check hides is found here too, so its missing blocks can be named.
     */
    @Nullable
    public static Path prefabFile(@Nullable String prefabKey, @Nullable Path dataDirectory) {
        if (prefabKey == null || prefabKey.isBlank()) {
            return null;
        }
        Path path = PrefabResolveUtil.resolvePrefabPath(prefabKey);
        if (path == null && dataDirectory != null) {
            path = CommunityPaths.resolveInstalledPrefab(dataDirectory, prefabKey);
        }
        return path;
    }

    /**
     * The names in this prefab file that are not loaded on this server, in file order. Empty when every name is loaded,
     * and also when nothing can be told (not on a server, not a JSON prefab, unreadable or malformed JSON): those cases
     * keep today's behaviour.
     */
    @Nonnull
    public static List<String> missing(@Nullable Path prefabFile) {
        if (prefabFile == null || !assetsLoaded()) {
            return List.of();
        }
        PrefabJsonStream.Scan scan = scan(prefabFile);
        if (scan == null) {
            return List.of();
        }
        return missing(scan, PrefabBlockCheck::migrate, PrefabBlockCheck::blockLoaded, PrefabBlockCheck::fluidLoaded);
    }

    /** {@link #missing(Path)} for a construction's prefab key. */
    @Nonnull
    public static List<String> missingForKey(@Nullable String prefabKey, @Nullable Path dataDirectory) {
        if (!assetsLoaded()) {
            return List.of();
        }
        return missing(prefabFile(prefabKey, dataDirectory));
    }

    /**
     * The rule itself, with the lookups passed in (unit tests). A malformed scan names nothing.
     *
     * @param migrate (blockIdVersion, name) to the name the engine would look up
     */
    @Nonnull
    public static List<String> missing(
        @Nonnull PrefabJsonStream.Scan scan,
        @Nonnull BiFunction<Integer, String, String> migrate,
        @Nonnull Predicate<String> blockLoaded,
        @Nonnull Predicate<String> fluidLoaded
    ) {
        if (scan.malformed() != null && scan.blockNames().isEmpty() && scan.fluidNames().isEmpty()) {
            return List.of();
        }
        int blockIdVersion = scan.blockIdVersion() != null ? scan.blockIdVersion() : LEGACY_BLOCK_ID_VERSION;
        Set<String> out = new LinkedHashSet<>();
        for (String raw : scan.blockNames()) {
            String name = chanceStripped(raw);
            if (name.isEmpty()) {
                continue;
            }
            String key;
            try {
                key = migrate.apply(blockIdVersion, name);
            } catch (RuntimeException e) {
                key = name;
            }
            if (key != null && !blockLoaded.test(key)) {
                out.add(key);
            }
        }
        for (String raw : scan.fluidNames()) {
            String name = chanceStripped(raw);
            if (!name.isEmpty() && !fluidLoaded.test(name)) {
                out.add(name);
            }
        }
        return List.copyOf(out);
    }

    /** The engine reads {@code "40%Name"} as the block {@code Name} (BsonPrefabBufferDeserializer.deserializeBlockType). */
    @Nonnull
    static String chanceStripped(@Nonnull String raw) {
        int percent = raw.indexOf('%');
        return (percent >= 0 ? raw.substring(percent + 1) : raw).trim();
    }

    @Nullable
    private static PrefabJsonStream.Scan scan(@Nonnull Path file) {
        String name = file.getFileName() != null ? file.getFileName().toString() : "";
        if (!name.endsWith(".json")) {
            return null; // a binary .lpf prefab cannot be read without the engine's codec
        }
        try {
            long modified = Files.getLastModifiedTime(file).toMillis();
            long size = Files.size(file);
            Path key = file.toAbsolutePath().normalize();
            CachedScan cached = SCANS.get(key);
            if (cached != null && cached.modified() == modified && cached.size() == size) {
                return cached.scan();
            }
            PrefabJsonStream.Scan scan = PrefabJsonStream.scan(file);
            SCANS.put(key, new CachedScan(modified, size, scan));
            return scan;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Nonnull
    private static String migrate(int version, @Nonnull String name) {
        Map<Integer, BlockMigration> migrations = BlockMigration.getAssetMap().getAssetMap();
        String key = name;
        int v = version;
        BlockMigration migration = migrations.get(v);
        while (migration != null) {
            key = migration.getMigration(key);
            migration = migrations.get(++v);
        }
        return key;
    }

    private static boolean blockLoaded(@Nonnull String key) {
        int index = BlockType.getAssetMap().getIndex(key);
        if (index == AssetMapWithIndexes.NOT_FOUND) {
            return false;
        }
        BlockType type = BlockType.getAssetMap().getAsset(index);
        return type != null && !type.isUnknown();
    }

    private static boolean fluidLoaded(@Nonnull String key) {
        int index = Fluid.getAssetMap().getIndex(key);
        if (index == AssetMapWithIndexes.NOT_FOUND) {
            return false;
        }
        Fluid fluid = Fluid.getAssetMap().getAsset(index);
        return fluid != null && !fluid.isUnknown();
    }
}
