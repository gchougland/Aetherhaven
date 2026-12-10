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
    static String key(@Nonnull UUID owner, @Nonnull String type, @Nonnull String id) {
        return owner + "|" + type + "|" + id;
    }

    /**
     * The player's mount of this type that the whistle calls, or null when they have none. The returned record is
     * live: change it, then {@link #save}.
     */
    @Nullable
    public static OwnedMountRecord get(@Nonnull UUID owner, @Nonnull String type) {
        synchronized (LOCK) {
            for (OwnedMountRecord record : loaded().values()) {
                if (record.active() && owner.equals(record.owner()) && type.equals(record.type())) {
                    return record;
                }
            }
            return null;
        }
    }

    /** One particular mount, by the id its entities carry; null when it was sold or never existed. */
    @Nullable
    public static OwnedMountRecord byId(@Nonnull UUID owner, @Nonnull String type, @Nonnull String id) {
        synchronized (LOCK) {
            return loaded().get(key(owner, type, id));
        }
    }

    /** All the player's mounts of this type, oldest first. */
    @Nonnull
    public static List<OwnedMountRecord> list(@Nonnull UUID owner, @Nonnull String type) {
        synchronized (LOCK) {
            List<OwnedMountRecord> out = new ArrayList<>();
            for (OwnedMountRecord record : loaded().values()) {
                if (owner.equals(record.owner()) && type.equals(record.type())) {
                    out.add(record);
                }
            }
            return out;
        }
    }

    /**
     * A new mount of this type for the player, made the one the whistle calls. The mount that was called before is
     * returned in {@code previous[0]} (or null), so the caller can send its entity back to the Stables.
     */
    @Nonnull
    public static OwnedMountRecord create(@Nonnull UUID owner, @Nonnull String type, @Nullable OwnedMountRecord[] previous) {
        synchronized (LOCK) {
            Map<String, OwnedMountRecord> map = loaded();
            OwnedMountRecord before = get(owner, type);
            String id = UUID.randomUUID().toString();
            OwnedMountRecord created = new OwnedMountRecord(owner, type, id);
            if (before != null) {
                before.setActive(false);
            }
            created.setActive(true);
            map.put(key(owner, type, id), created);
            write(map);
            if (previous != null && previous.length > 0) {
                previous[0] = before;
            }
            return created;
        }
    }

    /**
     * Makes {@code id} the mount the whistle calls. Returns the one called before (null when none, or when it was this
     * one already); null too when no such mount exists.
     */
    @Nullable
    public static OwnedMountRecord setActive(@Nonnull UUID owner, @Nonnull String type, @Nonnull String id) {
        synchronized (LOCK) {
            OwnedMountRecord chosen = byId(owner, type, id);
            if (chosen == null || chosen.active()) {
                return null;
            }
            OwnedMountRecord before = get(owner, type);
            if (before != null) {
                before.setActive(false);
            }
            chosen.setActive(true);
            write(loaded());
            return before;
        }
    }

    /**
     * Forgets one mount (a sale, or a purchase that failed before the horse existed). When it was the one the whistle
     * called and others remain, the oldest of them is called from now on.
     */
    public static void remove(@Nonnull UUID owner, @Nonnull String type, @Nonnull String id) {
        synchronized (LOCK) {
            OwnedMountRecord gone = loaded().remove(key(owner, type, id));
            if (gone == null) {
                return;
            }
            if (gone.active()) {
                List<OwnedMountRecord> rest = list(owner, type);
                if (!rest.isEmpty()) {
                    rest.getFirst().setActive(true);
                }
            }
            write(loaded());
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
                            map.put(key(record.owner(), record.type(), record.id()), record);
                        }
                    }
                    callOneEach(map);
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

    /**
     * Every rider has exactly one called mount of each type they own: a save from before several mounts were allowed
     * has its one mount marked, and a hand-edited file with none or several is put right (the oldest wins).
     */
    private static void callOneEach(@Nonnull Map<String, OwnedMountRecord> map) {
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (OwnedMountRecord record : map.values()) {
            if (record.active()) {
                String group = record.owner() + "|" + record.type();
                if (seen.containsKey(group)) {
                    record.setActive(false);
                }
                seen.put(group, true);
            }
        }
        for (OwnedMountRecord record : map.values()) {
            String group = record.owner() + "|" + record.type();
            if (!seen.containsKey(group)) {
                record.setActive(true);
                seen.put(group, true);
            }
        }
        // A horse from before horses had names gets one, unlike any other of its owner's.
        for (OwnedMountRecord record : map.values()) {
            if (record.nameIndex() >= 0) {
                continue;
            }
            java.util.Set<Integer> taken = new java.util.HashSet<>();
            for (OwnedMountRecord other : map.values()) {
                if (other.nameIndex() >= 0 && java.util.Objects.equals(other.owner(), record.owner())) {
                    taken.add(other.nameIndex());
                }
            }
            record.setNameIndex(com.hexvane.aetherhaven.stables.StablesPolicy.pickName(taken, Math.floorMod(record.id().hashCode() + String.valueOf(record.owner()).hashCode(), com.hexvane.aetherhaven.stables.StablesPolicy.NAME_COUNT)));
        }
    }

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
