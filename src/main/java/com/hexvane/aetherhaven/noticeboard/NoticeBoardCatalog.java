package com.hexvane.aetherhaven.noticeboard;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What each villager kind may ask for on the Notice Board, read from {@code Server/Aetherhaven/NoticeBoard/*.json}.
 * Later files (other packs) add options to a kind; the same item listed twice for a kind keeps the last entry.
 */
public final class NoticeBoardCatalog {
    public static final String PATH = "Server/Aetherhaven/NoticeBoard";
    public static final String DEFAULT_KIND = "default";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile NoticeBoardCatalog current = new NoticeBoardCatalog(Map.of());

    /** The file shape: {@code {"default":[...], "kinds":{"farmer":[...]}}}. */
    static final class FileJson {
        Map<String, List<OptionJson>> kinds;
        @com.google.gson.annotations.SerializedName("default")
        List<OptionJson> defaultList;
    }

    static final class OptionJson {
        String itemId;
        int count;
        int gold;
    }

    private final Map<String, List<NoticeBoardRules.Option>> byKind;

    NoticeBoardCatalog(@Nonnull Map<String, List<NoticeBoardRules.Option>> byKind) {
        Map<String, List<NoticeBoardRules.Option>> copy = new LinkedHashMap<>();
        byKind.forEach((k, v) -> copy.put(k, List.copyOf(v)));
        this.byKind = Map.copyOf(copy);
    }

    @Nonnull
    public static NoticeBoardCatalog get() {
        return current;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        current = load(loader);
    }

    /** The options for a villager kind, or the default options when the kind lists none. */
    @Nonnull
    public List<NoticeBoardRules.Option> optionsFor(@Nullable String kind) {
        List<NoticeBoardRules.Option> list = kind == null ? null : byKind.get(kind);
        if (list == null || list.isEmpty()) {
            list = byKind.get(DEFAULT_KIND);
        }
        return list == null ? List.of() : list;
    }

    @Nonnull
    public Map<String, List<NoticeBoardRules.Option>> all() {
        return byKind;
    }

    @Nonnull
    public static NoticeBoardCatalog load(@Nonnull ClassLoader loader) {
        Map<String, Map<String, NoticeBoardRules.Option>> merged = new LinkedHashMap<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    read(new InputStreamReader(in, StandardCharsets.UTF_8), merged, path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read notice board requests %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                read(new InputStreamReader(in, StandardCharsets.UTF_8), merged, String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read notice board requests %s", file.absolutePath());
            }
        }
        return fromMerged(merged);
    }

    /** Reads one file; used by tests too. */
    @Nonnull
    public static NoticeBoardCatalog parse(@Nonnull Reader reader) {
        Map<String, Map<String, NoticeBoardRules.Option>> merged = new LinkedHashMap<>();
        read(reader, merged, "test");
        return fromMerged(merged);
    }

    private static NoticeBoardCatalog fromMerged(Map<String, Map<String, NoticeBoardRules.Option>> merged) {
        Map<String, List<NoticeBoardRules.Option>> out = new LinkedHashMap<>();
        merged.forEach((k, v) -> out.put(k, new ArrayList<>(v.values())));
        return new NoticeBoardCatalog(out);
    }

    private static void read(Reader reader, Map<String, Map<String, NoticeBoardRules.Option>> merged, String source) {
        FileJson file = new Gson().fromJson(reader, FileJson.class);
        if (file == null) {
            return;
        }
        add(merged, DEFAULT_KIND, file.defaultList, source);
        if (file.kinds != null) {
            file.kinds.forEach((kind, list) -> add(merged, kind, list, source));
        }
    }

    private static void add(
        Map<String, Map<String, NoticeBoardRules.Option>> merged, String kind, @Nullable List<OptionJson> list, String source
    ) {
        if (kind == null || kind.isBlank() || list == null) {
            return;
        }
        Map<String, NoticeBoardRules.Option> target = merged.computeIfAbsent(kind.trim(), k -> new LinkedHashMap<>());
        for (OptionJson o : list) {
            if (o == null || o.itemId == null) {
                continue;
            }
            NoticeBoardRules.Option option = new NoticeBoardRules.Option(o.itemId.trim(), o.count, o.gold);
            if (!option.valid()) {
                LOG.atWarning().log("Skipping notice board request %s for %s in %s: counts and gold must be multiples of five",
                    o.itemId, kind, source);
                continue;
            }
            target.put(option.itemId(), option);
        }
    }
}
