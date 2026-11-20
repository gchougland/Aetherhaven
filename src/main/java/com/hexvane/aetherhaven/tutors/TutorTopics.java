package com.hexvane.aetherhaven.tutors;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Which Town Journal guide topic each villager kind teaches. Files under {@link #PATH} hold
 * {@code {"topics": {"<kind>": "<topicId>"}}}; packs load after the mod and may add or replace kinds.
 */
public final class TutorTopics {
    public static final String PATH = "Server/Aetherhaven/Tutors";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile Map<String, String> byKind = Map.of();

    private TutorTopics() {}

    /** The guide topic for a villager kind, or null when none is mapped. */
    @Nullable
    public static String topicFor(@Nullable String kind) {
        if (kind == null || kind.isBlank()) {
            return null;
        }
        return byKind.get(kind.trim().toLowerCase(Locale.ROOT));
    }

    @Nonnull
    public static Map<String, String> all() {
        return byKind;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        Map<String, String> merged = new LinkedHashMap<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    merged.putAll(parse(new InputStreamReader(in, StandardCharsets.UTF_8)));
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read tutor topics %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                merged.putAll(parse(new InputStreamReader(in, StandardCharsets.UTF_8)));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read tutor topics %s", file.absolutePath());
            }
        }
        byKind = Map.copyOf(merged);
    }

    /** Reads one topics file; blank or malformed entries are skipped. Kinds are lower-cased. */
    @Nonnull
    public static Map<String, String> parse(@Nonnull Reader reader) {
        Map<String, String> out = new LinkedHashMap<>();
        JsonElement root = JsonParser.parseReader(reader);
        if (root == null || !root.isJsonObject()) {
            return out;
        }
        JsonElement topics = root.getAsJsonObject().get("topics");
        if (topics == null || !topics.isJsonObject()) {
            return out;
        }
        for (Map.Entry<String, JsonElement> e : ((JsonObject) topics).entrySet()) {
            JsonElement v = e.getValue();
            if (e.getKey().isBlank() || v == null || !v.isJsonPrimitive()) {
                continue;
            }
            String topic = v.getAsString().trim();
            if (!topic.isEmpty()) {
                out.put(e.getKey().trim().toLowerCase(Locale.ROOT), topic);
            }
        }
        return out;
    }
}
