package com.hexvane.aetherhaven.shopdisplay;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a villager-run shop sells, by display. Each file in {@code Server/Aetherhaven/ShopStock} names the shop types it
 * is for and, per display block, how many the shop needs and which stock tables those displays carry. A shop's prefab
 * only places the displays; each one is given a table when the building is finished, so authors never pick tables. The
 * same counts tell the Plot Creator how many displays of each kind to place.
 *
 * <pre>{"buildings": ["plot_bomb_shop"], "displays": [{"block": "Aetherhaven_Display_Shelf", "count": 2, "tables": ["pyro_bombs"]}]}</pre>
 *
 * A table may be listed more than once to give it more of the displays. Pack files with the same building replace the
 * shipped entry, so another mod can restock a core shop.
 */
public final class NpcShopStock {
    public static final String PATH = "Server/Aetherhaven/ShopStock";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile Map<String, Entry> byBuilding = Map.of();

    /** One shop type's displays. */
    public static final class Entry {
        List<String> buildings = List.of();
        List<Row> displays = List.of();

        @Nonnull
        public List<String> buildings() {
            return buildings == null ? List.of() : buildings;
        }

        @Nonnull
        public List<Row> displays() {
            return displays == null ? List.of() : displays;
        }

        /** The row for a display block, or null when this shop does not use it. */
        @Nullable
        public Row row(@Nullable String blockId) {
            for (Row r : displays()) {
                if (r.block() != null && r.block().equals(blockId)) {
                    return r;
                }
            }
            return null;
        }

        /** How many of each display block the shop needs, in file order. */
        @Nonnull
        public Map<String, Integer> counts() {
            Map<String, Integer> out = new LinkedHashMap<>();
            for (Row r : displays()) {
                if (r.block() != null && r.count() > 0) {
                    out.merge(r.block(), r.count(), Integer::sum);
                }
            }
            return out;
        }

        public boolean valid() {
            if (buildings().isEmpty() || displays().isEmpty()) {
                return false;
            }
            for (Row r : displays()) {
                if (r.block() == null || r.block().isBlank() || r.count() < 1 || r.tables().isEmpty()) {
                    return false;
                }
            }
            return true;
        }
    }

    /** One display block of a shop: how many, and the tables they carry. */
    public static final class Row {
        String block;
        int count;
        List<String> tables = List.of();

        public String block() {
            return block;
        }

        public int count() {
            return count;
        }

        @Nonnull
        public List<String> tables() {
            return tables == null ? List.of() : tables;
        }
    }

    private NpcShopStock() {}

    /**
     * Pure: the table the next display of a row carries, given the tables its displays already carry. Each table gets
     * displays in proportion to how often the row lists it, and in the row's order when tied, so the first displays of
     * a shop cover every table before any repeats and a rebuilt shop fills only what it lost.
     */
    @Nullable
    public static String nextTable(@Nonnull Row row, @Nonnull Collection<String> carried) {
        Map<String, Integer> listed = new LinkedHashMap<>();
        for (String t : row.tables()) {
            listed.merge(t, 1, Integer::sum);
        }
        String best = null;
        double bestShare = Double.POSITIVE_INFINITY;
        for (var e : listed.entrySet()) {
            long have = carried.stream().filter(e.getKey()::equals).count();
            double share = (double) have / e.getValue();
            if (share < bestShare) {
                bestShare = share;
                best = e.getKey();
            }
        }
        return best;
    }

    /** The entry for a construction, matching its own id or any id it counts as. */
    @Nullable
    public static Entry forConstruction(@Nullable AetherhavenPlugin plugin, @Nullable String constructionId) {
        if (constructionId == null || constructionId.isBlank()) {
            return null;
        }
        return forConstructions(plugin, List.of(constructionId));
    }

    /** The entry for the first of these construction ids that has one (directly or through what it counts as). */
    @Nullable
    public static Entry forConstructions(@Nullable AetherhavenPlugin plugin, @Nonnull Collection<String> ids) {
        Map<String, Entry> map = byBuilding;
        for (String id : ids) {
            if (id == null || id.isBlank()) {
                continue;
            }
            Entry direct = map.get(id.trim());
            if (direct != null) {
                return direct;
            }
        }
        if (plugin == null) {
            return null;
        }
        for (String id : ids) {
            if (id == null || id.isBlank()) {
                continue;
            }
            for (var e : map.entrySet()) {
                if (plugin.getConstructionCatalog().matchesGameplayConstruction(id, e.getKey())) {
                    return e.getValue();
                }
            }
        }
        return null;
    }

    @Nonnull
    public static Map<String, Entry> all() {
        return byBuilding;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        byBuilding = load(loader);
    }

    public static void replaceForTests(@Nonnull Map<String, Entry> map) {
        byBuilding = Map.copyOf(map);
    }

    @Nonnull
    static Map<String, Entry> load(@Nonnull ClassLoader loader) {
        Map<String, Entry> out = new LinkedHashMap<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    read(in, out, path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read shop stock %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                read(in, out, String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read shop stock %s", file.absolutePath());
            }
        }
        return Map.copyOf(out);
    }

    static void read(@Nonnull InputStream in, @Nonnull Map<String, Entry> out, @Nonnull String source) {
        Entry e = parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        if (e == null || !e.valid()) {
            LOG.atWarning().log("Shop stock %s is not valid and was skipped", source);
            return;
        }
        for (String b : e.buildings()) {
            out.put(b.trim(), e);
        }
    }

    @Nullable
    static Entry parse(@Nonnull java.io.Reader json) {
        return new Gson().fromJson(json, Entry.class);
    }

    /** For tests: parse one file's text. */
    @Nullable
    public static Entry parseForTests(@Nonnull String json) {
        return parse(new java.io.StringReader(json));
    }

    /** For tests: the shipped files, read from a folder of the resources. */
    @Nonnull
    public static List<Entry> shippedForTests(@Nonnull java.nio.file.Path folder) throws java.io.IOException {
        List<Entry> out = new ArrayList<>();
        try (var files = Files.list(folder)) {
            for (var p : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                try (var r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                    out.add(parse(r));
                }
            }
        }
        return out;
    }
}
