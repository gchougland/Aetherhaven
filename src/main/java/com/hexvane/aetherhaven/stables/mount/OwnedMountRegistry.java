package com.hexvane.aetherhaven.stables.mount;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.Universe;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every owned mount on this server, in one file for the whole universe ({@code <universe>/aetherhaven/owned_mounts.json}).
 * One file rather than data on the player, so a horse whose owner is offline can still be checked when its chunk
 * loads, and a horse follows its owner into every world.
 *
 * <p>All access is synchronized; every change is written at once, through a temporary file.
 */
public final class OwnedMountRegistry {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object LOCK = new Object();
    @Nullable
    private static Map<String, OwnedMountRecord> records;
    @Nullable
    private static Path overridePath;

    private static final class FileData {
        private List<OwnedMountRecord> mounts = new ArrayList<>();
    }

    private OwnedMountRegistry() {}

    @Nonnull
    static String key(@Nonnull UUID owner, @Nonnull String type) {
        return owner + "|" + type;
    }

    /** The player's mount of this type, or null when they have none. The returned record is live: change it, then {@link #save}. */
    @Nullable
    public static OwnedMountRecord get(@Nonnull UUID owner, @Nonnull String type) {
        synchronized (LOCK) {
            return loaded().get(key(owner, type));
        }
    }

    /** Creates the player's mount of this type. Returns the existing one when they already have it. */
    @Nonnull
    public static OwnedMountRecord create(@Nonnull UUID owner, @Nonnull String type) {
        synchronized (LOCK) {
            Map<String, OwnedMountRecord> map = loaded();
            OwnedMountRecord existing = map.get(key(owner, type));
            if (existing != null) {
                return existing;
            }
            OwnedMountRecord created = new OwnedMountRecord(owner, type);
            map.put(key(owner, type), created);
            write(map);
            return created;
        }
    }

    /** Forgets the player's mount of this type: only for a sale that failed before the horse existed. */
    public static void remove(@Nonnull UUID owner, @Nonnull String type) {
        synchronized (LOCK) {
            if (loaded().remove(key(owner, type)) != null) {
                write(loaded());
            }
        }
    }

    /** Writes the file after a change to a record. */
    public static void save() {
        synchronized (LOCK) {
            write(loaded());
        }
    }

    /** For the checks: forget everything and read from {@code path} instead of the universe; null returns to normal. */
    static void useFileForTest(@Nullable Path path) {
        synchronized (LOCK) {
            overridePath = path;
            records = null;
            readFailed = false;
        }
    }

    @Nonnull
    private static Path path() {
        return overridePath != null ? overridePath : Universe.get().getPath().resolve("aetherhaven").resolve("owned_mounts.json");
    }

    @Nonnull
    private static Map<String, OwnedMountRecord> loaded() {
        if (records != null) {
            return records;
        }
        Map<String, OwnedMountRecord> map = new LinkedHashMap<>();
        Path file = path();
        if (Files.isRegularFile(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                FileData data = GSON.fromJson(reader, FileData.class);
                if (data != null && data.mounts != null) {
                    for (OwnedMountRecord record : data.mounts) {
                        if (record != null && record.owner() != null && !record.type().isEmpty()) {
                            map.put(key(record.owner(), record.type()), record);
                        }
                    }
                }
            } catch (IOException | RuntimeException ex) {
                LOG.atSevere().withCause(ex).log("Owned mounts: could not read %s; keeping it untouched", file);
                // Never overwrite a file we failed to read: refuse writes until a restart reads it.
                records = map;
                readFailed = true;
                return map;
            }
        }
        records = map;
        return map;
    }

    private static boolean readFailed;

    private static void write(@Nonnull Map<String, OwnedMountRecord> map) {
        if (readFailed) {
            LOG.atWarning().log("Owned mounts: not saving, the file could not be read at start");
            return;
        }
        Path file = path();
        FileData data = new FileData();
        data.mounts = new ArrayList<>(map.values());
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            LOG.atSevere().withCause(ex).log("Owned mounts: could not write %s", file);
        }
    }
}
