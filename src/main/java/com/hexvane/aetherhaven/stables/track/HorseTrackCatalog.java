package com.hexvane.aetherhaven.stables.track;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hexvane.aetherhaven.stables.mount.MountStat;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every training track, from the mod and from packs. A pack track for the same stat and level replaces the mod's. */
public final class HorseTrackCatalog {
    public static final String PATH = "Server/Aetherhaven/HorseTracks";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Gson GSON = new Gson();
    private static volatile Map<String, HorseTrack> tracks = Map.of();

    private HorseTrackCatalog() {}

    @Nonnull
    static String key(@Nonnull MountStat stat, int level) {
        return stat.id() + "_" + level;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        Map<String, HorseTrack> next = new LinkedHashMap<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    add(next, parse(new InputStreamReader(in, StandardCharsets.UTF_8)), path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read horse track %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                add(next, parse(new InputStreamReader(in, StandardCharsets.UTF_8)), file.absolutePath().toString());
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read horse track %s", file.absolutePath());
            }
        }
        tracks = Collections.unmodifiableMap(next);
    }

    @Nullable
    static HorseTrack parse(@Nonnull Reader reader) {
        return GSON.fromJson(reader, HorseTrack.class);
    }

    private static void add(@Nonnull Map<String, HorseTrack> into, @Nullable HorseTrack track, @Nonnull String source) {
        if (track == null || !track.isComplete()) {
            LOG.atWarning().log("Horse track %s is incomplete and was skipped", source);
            return;
        }
        into.put(key(track.stat(), track.level()), track);
    }

    /** The track that raises {@code stat} to {@code level}, or null. */
    @Nullable
    public static HorseTrack get(@Nonnull MountStat stat, int level) {
        return tracks.get(key(stat, level));
    }

    @Nonnull
    public static Collection<HorseTrack> all() {
        return tracks.values();
    }
}
