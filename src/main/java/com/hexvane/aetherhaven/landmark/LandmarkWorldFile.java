package com.hexvane.aetherhaven.landmark;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.post.CustodyFile;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * {@code landmarks.json}, free of the game engine: {@code {"schema": 1, "landmarks": [...]}}.
 *
 * <p>Written through {@link CustodyFile#writeAtomic} (a forced {@code .tmp}, the old file kept whole as
 * {@code landmarks.json.bak}, then one atomic rename). Read through {@link CustodyFile#readWithBackup}: a damaged file
 * falls back to the {@code .bak}. A row that cannot be read is logged and skipped; a row whose type is unknown (a pack
 * was removed) is kept as it is, so the next save does not lose it.
 */
public final class LandmarkWorldFile {
    public static final String FILE_NAME = "landmarks.json";
    public static final int SCHEMA = 1;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private LandmarkWorldFile() {}

    /** What a load found. {@code skipped} counts rows that could not be read. */
    public record Loaded(@Nonnull List<LandmarkRecord> records, int skipped, boolean fromDisk) {}

    @Nonnull
    static byte[] toBytes(@Nonnull Collection<LandmarkRecord> records) {
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA);
        JsonArray rows = new JsonArray();
        for (LandmarkRecord r : records) {
            rows.add(LandmarkRecord.GSON.toJsonTree(r));
        }
        root.add("landmarks", rows);
        return LandmarkRecord.GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
    }

    /** Parses a whole file. Throws only when the document itself is unreadable (so the backup is tried). */
    @Nonnull
    static Loaded parse(@Nonnull byte[] bytes, @Nonnull String source) {
        JsonElement root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
        if (root == null || !root.isJsonObject()) {
            throw new JsonParseException(source + " is not a JSON object");
        }
        JsonObject obj = root.getAsJsonObject();
        JsonElement schema = obj.get("schema");
        if (schema != null && schema.isJsonPrimitive() && schema.getAsInt() > SCHEMA) {
            LOG.atWarning().log("%s has schema %s, newer than this build (%s); reading what it can", source,
                schema.getAsInt(), SCHEMA);
        }
        List<LandmarkRecord> out = new ArrayList<>();
        int skipped = 0;
        JsonElement rows = obj.get("landmarks");
        if (rows != null && rows.isJsonArray()) {
            int index = 0;
            for (JsonElement row : rows.getAsJsonArray()) {
                try {
                    LandmarkRecord r = row != null && row.isJsonObject()
                        ? LandmarkRecord.GSON.fromJson(row, LandmarkRecord.class) : null;
                    if (r == null || !r.isComplete()) {
                        throw new JsonParseException("missing id, type or origin");
                    }
                    r.normalize();
                    out.add(r);
                } catch (RuntimeException e) {
                    skipped++;
                    LOG.atWarning().log("Skipping landmark row %d in %s: %s", index, source, e.getMessage());
                }
                index++;
            }
        }
        return new Loaded(out, skipped, true);
    }

    /**
     * Reads the file, or its {@code .bak}. Empty, with {@code fromDisk} false, when neither exists (a save from before
     * landmarks). When both exist and neither can be read, they are moved aside as {@code .broken-<ms>} so nothing
     * is overwritten, and the load answers empty.
     */
    @Nonnull
    static Loaded load(@Nonnull Path file) {
        try {
            Loaded loaded = CustodyFile.readWithBackup(file, bytes -> parse(bytes, file.toString()));
            return loaded != null ? loaded : new Loaded(List.of(), 0, false);
        } catch (IOException e) {
            LOG.atSevere().withCause(e).log("Cannot read %s or its backup; moving both aside and starting empty", file);
            long stamp = System.currentTimeMillis();
            moveAside(file, stamp);
            moveAside(CustodyFile.backupOf(file), stamp);
            return new Loaded(List.of(), 0, false);
        }
    }

    static void write(@Nonnull Path file, @Nonnull byte[] bytes) throws IOException {
        CustodyFile.writeAtomic(file, bytes);
    }

    private static void moveAside(@Nonnull Path path, long stamp) {
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            Files.move(path, path.resolveSibling(path.getFileName() + ".broken-" + stamp), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.atSevere().withCause(e).log("Could not move %s aside", path);
        }
    }
}
