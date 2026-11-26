package com.hexvane.aetherhaven.landmark.recognise;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every {@link RuinFingerprint}, loaded the way landmark types are: the mod's own files from the classpath first,
 * then every other asset pack's {@code Server/Aetherhaven/LandmarkFingerprints/*.json}; a later file for the same
 * landmark type replaces an earlier one, so another mod can add a fingerprint for its own type or retune one of these.
 * A bad file is skipped with a log line. Immutable.
 */
public final class RuinFingerprintCatalog {
    public static final String PATH = "Server/Aetherhaven/LandmarkFingerprints";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String OWN_PACK = AetherhavenPluginIds.GROUP + ":Aetherhaven";

    private final Map<String, RuinFingerprint> byType;

    public RuinFingerprintCatalog(@Nonnull Collection<RuinFingerprint> fingerprints) {
        Map<String, RuinFingerprint> map = new LinkedHashMap<>();
        for (RuinFingerprint f : fingerprints) {
            map.put(f.typeId(), f);
        }
        byType = java.util.Collections.unmodifiableMap(map);
    }

    @Nonnull
    public Collection<RuinFingerprint> all() {
        return byType.values();
    }

    @Nullable
    public RuinFingerprint byType(@Nonnull String typeId) {
        return byType.get(typeId);
    }

    /** The mod's own fingerprints only (tests, and the first pass of {@link #load}). */
    @Nonnull
    public static RuinFingerprintCatalog loadClasspath(@Nonnull ClassLoader loader) {
        Map<String, RuinFingerprint> into = new LinkedHashMap<>();
        readClasspath(loader, into);
        return new RuinFingerprintCatalog(into.values());
    }

    @Nonnull
    public static RuinFingerprintCatalog load(@Nonnull ClassLoader loader) {
        Map<String, RuinFingerprint> into = new LinkedHashMap<>();
        readClasspath(loader, into);
        List<AetherhavenPackAssetScanner.PackJsonFile> files;
        try {
            files = AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH);
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Unable to list landmark fingerprints in asset packs");
            files = List.of();
        }
        for (var file : files) {
            if (OWN_PACK.equals(file.packName())) {
                continue;
            }
            String name = file.packName() + ":" + file.absolutePath();
            try (Reader reader = Files.newBufferedReader(file.absolutePath(), StandardCharsets.UTF_8)) {
                read(reader, name, into);
            } catch (Exception e) {
                LOG.atWarning().withCause(e).log("Unable to read landmark fingerprint %s", name);
            }
        }
        return new RuinFingerprintCatalog(into.values());
    }

    private static void readClasspath(@Nonnull ClassLoader loader, @Nonnull Map<String, RuinFingerprint> into) {
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in == null) {
                    continue;
                }
                read(new InputStreamReader(in, StandardCharsets.UTF_8), path, into);
            } catch (Exception e) {
                LOG.atWarning().withCause(e).log("Unable to read landmark fingerprint %s", path);
            }
        }
    }

    static void read(@Nonnull Reader reader, @Nonnull String source, @Nonnull Map<String, RuinFingerprint> into) {
        JsonElement root = JsonParser.parseReader(reader);
        if (root == null || !root.isJsonObject()) {
            LOG.atWarning().log("Landmark fingerprint %s is not a JSON object", source);
            return;
        }
        JsonObject o = root.getAsJsonObject();
        try {
            RuinFingerprint f = RuinFingerprint.parse(o, source);
            into.put(f.typeId(), f);
        } catch (RuinFingerprint.BadFingerprint bad) {
            LOG.atWarning().log("Skipping landmark fingerprint %s: %s", source, bad.getMessage());
        }
    }
}
