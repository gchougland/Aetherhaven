package com.hexvane.aetherhaven.stables.mount;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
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

/** Loads every mount type from the mod and from packs. A pack file with the same id replaces the mod's. */
public final class MountTypeCatalog {
    public static final String PATH = "Server/Aetherhaven/Mounts";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Gson GSON = new Gson();
    private static volatile Map<String, MountType> byId = Map.of();

    private MountTypeCatalog() {}

    public static void reload(@Nonnull ClassLoader loader) {
        Map<String, MountType> next = new LinkedHashMap<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    add(next, parse(new InputStreamReader(in, StandardCharsets.UTF_8)), path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read mount type %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                add(next, parse(new InputStreamReader(in, StandardCharsets.UTF_8)), file.absolutePath().toString());
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read mount type %s", file.absolutePath());
            }
        }
        byId = Collections.unmodifiableMap(next);
    }

    @Nullable
    static MountType parse(@Nonnull Reader reader) {
        return GSON.fromJson(reader, MountType.class);
    }

    private static void add(@Nonnull Map<String, MountType> into, @Nullable MountType type, @Nonnull String source) {
        if (type == null || !type.isComplete()) {
            LOG.atWarning().log("Mount type %s is missing its Id, Role or WhistleItem and was skipped", source);
            return;
        }
        into.put(type.id(), type);
    }

    @Nullable
    public static MountType get(@Nullable String id) {
        return id == null ? null : byId.get(id);
    }

    /** The mount type whose whistle is this item, or null. */
    @Nullable
    public static MountType byWhistle(@Nullable String itemId) {
        if (itemId == null) {
            return null;
        }
        for (MountType type : byId.values()) {
            if (type.whistleItem().equals(itemId)) {
                return type;
            }
        }
        return null;
    }

    @Nonnull
    public static Collection<MountType> all() {
        return byId.values();
    }

    /** For tests. */
    static void setForTest(@Nonnull Map<String, MountType> types) {
        byId = Map.copyOf(types);
    }
}
