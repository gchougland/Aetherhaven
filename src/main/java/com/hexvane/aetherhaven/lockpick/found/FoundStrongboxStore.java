package com.hexvane.aetherhaven.lockpick.found;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The found strongboxes of one world, and the weather each town has had today, in their own file next to the world's
 * other Aetherhaven data. Every change is written at once with an atomic replace, so a half-picked lock is on disk
 * before the page shows the press.
 */
public final class FoundStrongboxStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What one town's weather and shore did. Plain fields for Gson. */
    public static final class TownWeather {
        /** The last game day on which rain was seen over the town. */
        public long rainDay = Long.MIN_VALUE;
        /** The last dawn a box was washed up (or rolled for), so one dawn never rolls twice. */
        public long washDay = Long.MIN_VALUE;
    }

    static final class Data {
        @Nullable List<FoundStrongbox> boxes;
        @Nullable Map<String, TownWeather> towns;
        long lastDawnDay = Long.MIN_VALUE;
    }

    @Nonnull private final Path file;
    @Nonnull private final List<FoundStrongbox> boxes = new ArrayList<>();
    @Nonnull private final Map<String, TownWeather> towns = new LinkedHashMap<>();
    private long lastDawnDay = Long.MIN_VALUE;

    private FoundStrongboxStore(@Nonnull Path file) {
        this.file = file;
    }

    /** Reads the file, or starts empty. A broken file is kept aside as {@code .broken} and never overwritten silently. */
    @Nonnull
    public static FoundStrongboxStore open(@Nonnull Path file) throws IOException {
        FoundStrongboxStore store = new FoundStrongboxStore(file);
        if (Files.isRegularFile(file)) {
            Data data;
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                data = GSON.fromJson(r, Data.class);
            } catch (RuntimeException broken) {
                Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
                throw new IOException("unreadable strongbox file " + file, broken);
            }
            if (data != null) {
                if (data.boxes != null) {
                    for (FoundStrongbox box : data.boxes) {
                        if (box != null && box.tier != null) {
                            store.boxes.add(box);
                        }
                    }
                }
                if (data.towns != null) {
                    data.towns.forEach((k, v) -> {
                        if (k != null && v != null) store.towns.put(k, v);
                    });
                }
                store.lastDawnDay = data.lastDawnDay;
            }
        }
        return store;
    }

    @Nonnull
    public Path file() {
        return file;
    }

    @Nonnull
    public synchronized List<FoundStrongbox> boxes() {
        return List.copyOf(boxes);
    }

    @Nullable
    public synchronized FoundStrongbox at(int x, int y, int z) {
        for (FoundStrongbox box : boxes) {
            if (box.at(x, y, z)) {
                return box;
            }
        }
        return null;
    }

    public synchronized void put(@Nonnull FoundStrongbox box) throws IOException {
        boxes.removeIf(b -> b.at(box.x, box.y, box.z));
        boxes.add(box);
        save();
    }

    public synchronized void remove(@Nonnull FoundStrongbox box) throws IOException {
        boxes.removeIf(b -> b.at(box.x, box.y, box.z));
        save();
    }

    @Nonnull
    public synchronized TownWeather town(@Nonnull String townId) {
        return towns.computeIfAbsent(townId, k -> new TownWeather());
    }

    public synchronized long lastDawnDay() {
        return lastDawnDay;
    }

    public synchronized void setLastDawnDay(long day) {
        lastDawnDay = day;
    }

    /** Writes everything, replacing the file in one move. */
    public synchronized void save() throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Data data = new Data();
        data.boxes = new ArrayList<>(boxes);
        data.towns = new LinkedHashMap<>(towns);
        data.lastDawnDay = lastDawnDay;
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            GSON.toJson(data, w);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
