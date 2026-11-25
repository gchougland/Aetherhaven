package com.hexvane.aetherhaven.shopdisplay;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Tuning for player-placed shop displays, from {@code Server/Aetherhaven/ShopDisplays/*.json}. Other packs may add
 * files: maps and lists are merged, a number in a later file replaces an earlier one.
 *
 * <ul>
 *   <li>{@code rentedShopBuyChance}: how likely a villager or tourist at a stocked display of a rented shop buys (a
 *       rented shop has no clerk).</li>
 *   <li>{@code caps}: how many displays each shop building takes, by construction id; {@code defaultCap} otherwise.</li>
 *   <li>{@code starterDisplays}: what a new building of that id puts in its Stock Chest once, when it is finished.</li>
 *   <li>{@code kinds}: which items count as weapons, tools, armour, food and materials (see {@link ShopDisplayKinds}).</li>
 * </ul>
 */
public final class ShopDisplayRules {
    public static final String PATH = "Server/Aetherhaven/ShopDisplays";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile ShopDisplayRules current = defaults();

    /** One item kind's matching rules. */
    public static final class KindRule {
        @SerializedName("categories")
        List<String> categories = new ArrayList<>();
        @SerializedName("typeTags")
        List<String> typeTags = new ArrayList<>();
        @SerializedName("items")
        List<String> items = new ArrayList<>();
        @SerializedName("itemPrefixes")
        List<String> itemPrefixes = new ArrayList<>();

        @Nonnull
        List<String> categories() {
            return categories == null ? List.of() : categories;
        }

        @Nonnull
        List<String> typeTags() {
            return typeTags == null ? List.of() : typeTags;
        }

        @Nonnull
        List<String> items() {
            return items == null ? List.of() : items;
        }

        @Nonnull
        List<String> itemPrefixes() {
            return itemPrefixes == null ? List.of() : itemPrefixes;
        }

        void addAll(@Nonnull KindRule other) {
            categories = merged(categories(), other.categories());
            typeTags = merged(typeTags(), other.typeTags());
            items = merged(items(), other.items());
            itemPrefixes = merged(itemPrefixes(), other.itemPrefixes());
        }
    }

    /** One stack of a starter set. */
    public record Starter(@Nonnull String item, int count) {}

    private static final class StarterRow {
        @SerializedName("item")
        String item;
        @SerializedName("count")
        int count = 1;
    }

    private static final class FileRows {
        @SerializedName("rentedShopBuyChance")
        Double rentedShopBuyChance;
        @SerializedName("defaultCap")
        Integer defaultCap;
        @SerializedName("caps")
        Map<String, Integer> caps;
        @SerializedName("starterDisplays")
        Map<String, List<StarterRow>> starterDisplays;
        @SerializedName("kinds")
        Map<String, KindRule> kinds;
    }

    private double rentedShopBuyChance = 0.5;
    private int defaultCap = 10;
    private final Map<String, Integer> caps = new LinkedHashMap<>();
    private final Map<String, List<Starter>> starters = new LinkedHashMap<>();
    private final Map<String, KindRule> kinds = new LinkedHashMap<>();

    private ShopDisplayRules() {}

    @Nonnull
    public static ShopDisplayRules get() {
        return current;
    }

    /** The built-in values, used until the files load and by tests. */
    @Nonnull
    public static ShopDisplayRules defaults() {
        ShopDisplayRules r = new ShopDisplayRules();
        r.caps.put("plot_shop_corner", 10);
        r.caps.put("plot_player_shop", 16);
        return r;
    }

    public double rentedShopBuyChance() {
        return Math.max(0d, Math.min(1d, rentedShopBuyChance));
    }

    /** How many displays this building takes. */
    public int capFor(@Nullable String constructionId) {
        Integer cap = constructionId == null ? null : caps.get(constructionId);
        return Math.max(0, cap != null ? cap : defaultCap);
    }

    /** The cap of a building, else of the building it counts as, else the default. */
    public int capFor(@Nullable String constructionId, @Nullable String countsAsId) {
        return constructionId != null && caps.containsKey(constructionId) ? capFor(constructionId) : capFor(countsAsId);
    }

    @Nonnull
    public List<Starter> startersFor(@Nullable String constructionId) {
        List<Starter> s = constructionId == null ? null : starters.get(constructionId);
        return s == null ? List.of() : s;
    }

    @Nullable
    KindRule kind(@Nonnull String kind) {
        return kinds.get(kind);
    }

    public static void reload(@Nonnull ClassLoader loader) {
        ShopDisplayRules r = defaults();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    r.read(new InputStreamReader(in, StandardCharsets.UTF_8), path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read shop display rules %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                r.read(new InputStreamReader(in, StandardCharsets.UTF_8), String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read shop display rules %s", file.absolutePath());
            }
        }
        current = r;
    }

    /** For tests: the defaults with these files merged on top, in order. */
    @Nonnull
    public static ShopDisplayRules parse(@Nonnull String... jsons) {
        ShopDisplayRules r = defaults();
        for (String json : jsons) {
            r.read(new StringReader(json), "test");
        }
        return r;
    }

    /** A copy with one building's cap changed (the check command proves the cap without placing ten displays). */
    @Nonnull
    public ShopDisplayRules withCap(@Nonnull String constructionId, int cap) {
        ShopDisplayRules r = new ShopDisplayRules();
        r.rentedShopBuyChance = rentedShopBuyChance;
        r.defaultCap = defaultCap;
        r.caps.putAll(caps);
        r.caps.put(constructionId, cap);
        r.starters.putAll(starters);
        r.kinds.putAll(kinds);
        return r;
    }

    /** For tests and the check command: use these rules. */
    public static void use(@Nonnull ShopDisplayRules rules) {
        current = rules;
    }

    private void read(@Nonnull Reader reader, @Nonnull String source) {
        FileRows f = new Gson().fromJson(reader, FileRows.class);
        if (f == null) {
            LOG.atWarning().log("Shop display rules %s are empty", source);
            return;
        }
        if (f.rentedShopBuyChance != null && Double.isFinite(f.rentedShopBuyChance)) {
            rentedShopBuyChance = f.rentedShopBuyChance;
        }
        if (f.defaultCap != null) {
            defaultCap = f.defaultCap;
        }
        if (f.caps != null) {
            f.caps.forEach((id, cap) -> {
                if (id != null && cap != null) {
                    caps.put(id, cap);
                }
            });
        }
        if (f.starterDisplays != null) {
            f.starterDisplays.forEach((id, rows) -> {
                if (id == null || rows == null) {
                    return;
                }
                List<Starter> list = new ArrayList<>();
                for (StarterRow row : rows) {
                    if (row != null && row.item != null && !row.item.isBlank() && row.count > 0) {
                        list.add(new Starter(row.item.trim(), row.count));
                    }
                }
                starters.put(id, List.copyOf(list));
            });
        }
        if (f.kinds != null) {
            f.kinds.forEach((name, rule) -> {
                if (name != null && rule != null) {
                    kinds.computeIfAbsent(name.trim().toLowerCase(Locale.ROOT), k -> new KindRule()).addAll(rule);
                }
            });
        }
    }

    @Nonnull
    private static List<String> merged(@Nonnull List<String> a, @Nonnull List<String> b) {
        List<String> out = new ArrayList<>(a);
        for (String s : b) {
            if (s != null && !s.isBlank() && !out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }
}
