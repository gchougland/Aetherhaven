package com.hexvane.aetherhaven.plugin;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.common.plugin.PluginManifest;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.assetstore.AssetPack;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Optional subplugin assets ship inside the parent JAR under {@code subplugin-packs/<Sub>/} (not under root
 * {@code Server/}), so the core classpath pack does not load them. During parent {@code setup()}, enabled subs
 * register as separate asset packs before {@code LoadAssetEvent}.
 *
 * <p>Packs are registered in-place (exploded dir, classpath {@code file:} URL, or a directory path inside the
 * parent mod archive). Nothing is copied or deleted on disk — avoids self-extract patterns that trip mod-store
 * scanners.
 */
public final class AetherhavenEmbeddedSubpluginPacks {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String PACKS_ROOT = "subplugin-packs";
    /**
     * Real pack metadata. Pack roots also ship a stub {@code manifest.json} (not a mod manifest) so Hytale's
     * {@code AssetModule.validatePackExistsOnDisk} does not unregister packs during {@code /prefabedit load}.
     */
    private static final String PACK_MANIFEST_FILE = "asset-pack.json";

    private static final List<EmbeddedPack> PACKS =
        List.of(
            new EmbeddedPack(AetherhavenPluginIds.REPUTATION_UNLOCKS, "ReputationUnlocks"),
            new EmbeddedPack(AetherhavenPluginIds.JEWELRY, "Jewelry"),
            new EmbeddedPack(AetherhavenPluginIds.FLOATING_GIFTS, "FloatingGifts"),
            new EmbeddedPack(AetherhavenPluginIds.PATH_DESIGNER, "PathDesigner"),
            new EmbeddedPack(AetherhavenPluginIds.BARD, "Bard"),
            new EmbeddedPack(AetherhavenPluginIds.ADMIN_TOOLS, "AdminTools"),
            new EmbeddedPack(AetherhavenPluginIds.RTS, "Rts"),
            new EmbeddedPack(AetherhavenPluginIds.PATROL_ROUTES, "PatrolRoutes"),
            new EmbeddedPack(AetherhavenPluginIds.PLOT_CREATOR, "PlotCreator"),
            new EmbeddedPack(AetherhavenPluginIds.QUESTS, "Quests"),
            new EmbeddedPack(AetherhavenPluginIds.ECONOMY, "Economy"),
            new EmbeddedPack(AetherhavenPluginIds.COMMERCE, "Commerce"),
            new EmbeddedPack(AetherhavenPluginIds.GUILD, "Guild"),
            new EmbeddedPack(AetherhavenPluginIds.WORLD_NPCS, "WorldNpcs")
        );

    /** Kept open for the process lifetime so in-archive pack paths remain readable. One per mod archive. */
    private static final java.util.Map<Path, FileSystem> MOD_ARCHIVE_FILE_SYSTEMS = new java.util.HashMap<>();

    private AetherhavenEmbeddedSubpluginPacks() {}

    public static void registerEnabled(@Nonnull AetherhavenPlugin plugin) {
        AssetModule assetModule = AssetModule.get();
        if (assetModule == null) {
            return;
        }
        Path modFile = plugin.getFile();
        if (modFile == null) {
            LOGGER.atWarning().log("Cannot register embedded subplugin packs: parent mod path is null");
            return;
        }
        for (EmbeddedPack pack : PACKS) {
            if (!AetherhavenFeatures.isEnabledInServerConfig(pack.subplugin())) {
                continue;
            }
            String packId = pack.subplugin().toString();
            try {
                Registered result = registerFolder(
                    assetModule, packId, modFile, AetherhavenEmbeddedSubpluginPacks.class.getClassLoader(),
                    PACKS_ROOT + "/" + pack.folderName(), null);
                switch (result.outcome()) {
                    case NOT_FOUND ->
                        LOGGER.atWarning().log("Embedded subplugin pack '%s' not found under %s", pack.folderName(), PACKS_ROOT);
                    case NO_MANIFEST ->
                        LOGGER.atWarning().log("Embedded subplugin pack '%s' has no %s", pack.folderName(), PACK_MANIFEST_FILE);
                    case REFUSED ->
                        LOGGER.atWarning().log("Failed to register embedded asset pack %s from %s", packId, result.root());
                    case REGISTERED -> LOGGER.atInfo().log("Registered embedded asset pack %s from %s", packId, result.root());
                }
            } catch (Exception e) {
                LOGGER.atWarning().withCause(e).log("Failed to prepare embedded asset pack %s", pack.folderName());
            }
        }
    }

    /** How one attempt to register a folder as a pack ended. */
    public enum Outcome {
        /** No folder of that name with a {@code Server} folder inside: not in the mod's folder, class path or archive. */
        NOT_FOUND,
        /** The folder has no {@code asset-pack.json}. */
        NO_MANIFEST,
        /** The engine refused the pack (for example a second pack of the same name and source). */
        REFUSED,
        REGISTERED
    }

    /** @param root the pack's folder when one was found, else null */
    public record Registered(@Nonnull Outcome outcome, @Nullable Path root) {}

    /**
     * Registers one folder of a mod as an asset pack of its own, read in place: the one code path for the base's
     * optional packs and for addon packs ({@code api.AddonAssetPacks}). Call before assets load (a plugin's
     * {@code setup()}).
     *
     * @param packId the pack's name, {@code Group:Name}
     * @param modFile the mod's jar, or its folder in a dev run
     * @param loader the mod's own class loader, for a dev run whose resources sit on the class path as plain files
     * @param relativeFolder the folder inside the mod, with forward slashes and no slash at either end
     * @param versionFrom when not null, the pack takes this manifest's version instead of the one in its own file
     */
    @Nonnull
    public static Registered registerFolder(
        @Nonnull AssetModule assetModule,
        @Nonnull String packId,
        @Nonnull Path modFile,
        @Nonnull ClassLoader loader,
        @Nonnull String relativeFolder,
        @Nullable PluginManifest versionFrom
    ) throws IOException {
        Path packRoot = resolvePackRoot(modFile, loader, relativeFolder);
        if (packRoot == null) {
            return new Registered(Outcome.NOT_FOUND, null);
        }
        PluginManifest manifest = loadPackManifest(packRoot);
        if (manifest == null) {
            return new Registered(Outcome.NO_MANIFEST, packRoot);
        }
        if (versionFrom != null && versionFrom.getVersion() != null) {
            manifest.setVersion(versionFrom.getVersion());
        }
        if (!assetModule.registerPack(packId, packRoot, manifest, AssetPack.PackSource.RUNTIME)) {
            return new Registered(Outcome.REFUSED, packRoot);
        }
        markImmutableIfNotDefaultFilesystem(assetModule, packId, packRoot);
        return new Registered(Outcome.REGISTERED, packRoot);
    }

    /**
     * Packs registered as directories inside the parent JAR are ZipPaths. {@link AssetModule#registerPack} only
     * marks {@code .jar}/{@code .zip} file paths immutable, so AssetMonitor would try to watch ZipPaths with the
     * default filesystem WatchService and throw {@link java.nio.file.ProviderMismatchException}. Mark those packs
     * immutable (same as real jar packs) so monitoring is skipped. Exploded/dev packs on the default FS stay mutable.
     */
    private static void markImmutableIfNotDefaultFilesystem(
        @Nonnull AssetModule assetModule,
        @Nonnull String packId,
        @Nonnull Path packRoot
    ) {
        if (packRoot.getFileSystem().equals(FileSystems.getDefault())) {
            return;
        }
        AssetPack registered = assetModule.getAssetPack(packId);
        if (registered == null || registered.isImmutable()) {
            return;
        }
        AssetPack immutable = new AssetPack(
            registered.getPackLocation(),
            registered.getName(),
            registered.getRoot(),
            registered.getFileSystem(),
            true,
            registered.getManifest(),
            registered.getSource()
        );
        List<AssetPack> packs = assetModule.getAssetPacks();
        int index = packs.indexOf(registered);
        if (index >= 0) {
            packs.set(index, immutable);
            LOGGER.atInfo().log("Marked embedded asset pack %s immutable (non-default filesystem root)", packId);
        }
    }

    /**
     * Where a pack folder of a mod is, without registering anything: the folder beside the mod's files (a dev run from
     * a folder), the same folder on the class path as plain files (a dev run from build output), or a directory
     * inside the mod's jar, which is read in place. Null when none of the three has it with a {@code Server} folder.
     */
    @Nullable
    public static Path resolvePackRoot(@Nonnull Path modFile, @Nonnull ClassLoader loader, @Nonnull String relative)
        throws IOException {
        Path direct = modFile.resolve(relative);
        if (isPackRoot(direct)) {
            return direct.normalize();
        }
        Path fromClasspath = resolveFromClasspathResource(loader, relative);
        if (fromClasspath != null) {
            return fromClasspath;
        }
        if (!isArchive(modFile)) {
            return null;
        }
        return resolveFromModArchive(modFile, relative);
    }

    @Nullable
    private static Path resolveFromClasspathResource(@Nonnull ClassLoader loader, @Nonnull String relativePackPath) {
        String marker = relativePackPath + "/Server";
        var url = loader.getResource(marker);
        if (url == null || !"file".equals(url.getProtocol())) {
            return null;
        }
        try {
            Path serverDir = Path.of(url.toURI());
            Path packRoot = serverDir.getParent();
            return packRoot != null && isPackRoot(packRoot) ? packRoot : null;
        } catch (Exception e) {
            LOGGER.atFine().withCause(e).log("Could not resolve embedded pack from classpath resource %s", marker);
            return null;
        }
    }

    /**
     * Resolves a pack directory inside a mod archive without copying it to disk. The archive's {@link FileSystem} is
     * retained, one per archive, so asset reads keep working.
     */
    @Nullable
    private static Path resolveFromModArchive(@Nonnull Path archivePath, @Nonnull String relativePackPath)
        throws IOException {
        Path key = archivePath.toAbsolutePath().normalize();
        FileSystem fileSystem;
        synchronized (MOD_ARCHIVE_FILE_SYSTEMS) {
            fileSystem = MOD_ARCHIVE_FILE_SYSTEMS.get(key);
            if (fileSystem == null || !fileSystem.isOpen()) {
                fileSystem = openModArchive(archivePath);
                MOD_ARCHIVE_FILE_SYSTEMS.put(key, fileSystem);
            }
        }
        Path packInArchive = fileSystem.getPath(relativePackPath);
        if (!isPackRoot(packInArchive)) {
            // Some zip providers require a leading slash.
            packInArchive = fileSystem.getPath("/" + relativePackPath);
        }
        return isPackRoot(packInArchive) ? packInArchive : null;
    }

    /** Tests only: closes the archives opened so far, so a temporary jar can be deleted. */
    static void closeArchivesForTests() {
        synchronized (MOD_ARCHIVE_FILE_SYSTEMS) {
            for (FileSystem fileSystem : MOD_ARCHIVE_FILE_SYSTEMS.values()) {
                try {
                    fileSystem.close();
                } catch (IOException | RuntimeException ignored) {
                    // A test jar that will not close is the test's problem to report when it deletes it.
                }
            }
            MOD_ARCHIVE_FILE_SYSTEMS.clear();
        }
    }

    @Nonnull
    private static FileSystem openModArchive(@Nonnull Path archivePath) throws IOException {
        try {
            return FileSystems.newFileSystem(archivePath);
        } catch (FileSystemAlreadyExistsException ignored) {
            URI uri = URI.create("jar:" + archivePath.toAbsolutePath().normalize().toUri());
            return FileSystems.getFileSystem(uri);
        }
    }

    private static boolean isPackRoot(@Nonnull Path packRoot) {
        return Files.isDirectory(packRoot) && Files.isDirectory(packRoot.resolve("Server"));
    }

    @Nullable
    public static PluginManifest loadPackManifest(@Nonnull Path packRoot) throws IOException {
        Path manifestPath = packRoot.resolve(PACK_MANIFEST_FILE);
        if (!Files.isRegularFile(manifestPath)) {
            return null;
        }
        try (
            InputStreamReader reader = new InputStreamReader(Files.newInputStream(manifestPath), StandardCharsets.UTF_8)
        ) {
            char[] buffer = RawJsonReader.READ_BUFFER.get();
            RawJsonReader rawJsonReader = new RawJsonReader(reader, buffer);
            ExtraInfo extraInfo = ExtraInfo.THREAD_LOCAL.get();
            PluginManifest manifest = PluginManifest.CODEC.decodeJson(rawJsonReader, extraInfo);
            extraInfo.getValidationResults().logOrThrowValidatorExceptions(LOGGER);
            return manifest;
        }
    }

    private static boolean isArchive(@Nonnull Path path) {
        String name = path.getFileName().toString().toLowerCase();
        return name.endsWith(".jar") || name.endsWith(".zip");
    }

    private record EmbeddedPack(@Nonnull PluginIdentifier subplugin, @Nonnull String folderName) {}
}
