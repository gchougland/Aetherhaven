package com.hexvane.aetherhaven.asset;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner.PackJsonFile;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.shopspot.ShopLootFiles;
import com.hexvane.aetherhaven.shopspot.ShopPriceFiles;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One WARN line per file that names item ids this server has not loaded, in quest rewards, shop loot rows and shop
 * prices. Warns only: the files are read again here, apart from their loaders, and nothing they do changes.
 *
 * <p>Runs after the asset catalogs load (server start, {@code /ah reload}, a newly registered asset pack), when the
 * item map is filled. Skipped when it is empty, so an early call never reports every id as missing.
 */
public final class MissingItemIdWarnings {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String EMBEDDED_PRICES = "/defaults/shop_prices.json";

    private MissingItemIdWarnings() {}

    /** One file that named items that are not loaded. */
    public record Finding(@Nonnull String kind, @Nonnull String file, @Nonnull List<String> missing) {
        @Nonnull
        public String line() {
            return "Item ids that do not exist in " + kind + " " + file + ": " + missing;
        }
    }

    /** Reads every source file, logs one WARN line per file with missing items, and returns those findings. */
    @Nonnull
    public static List<Finding> warnAll(@Nonnull AetherhavenPlugin plugin) {
        if (!itemsLoaded()) {
            return List.of();
        }
        Predicate<String> exists = id -> Item.getAssetMap().getAsset(id) != null;
        List<Finding> out = new ArrayList<>();
        for (PackJsonFile f : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(AetherhavenAssetPaths.QUESTS)) {
            check("quest rewards", f.packName() + ":" + f.absolutePath(), read(f.absolutePath()), MissingItemIdWarnings::questRewardItemIds, exists, out);
        }
        for (String table : ShopLootFiles.knownTableIds()) {
            String json;
            try {
                json = ShopLootFiles.readEmbeddedLootJson(table);
            } catch (IOException e) {
                json = null;
            }
            check("shop loot", "defaults/shop_loot/" + table + ".json", json, MissingItemIdWarnings::lootItemIds, exists, out);
        }
        for (PackJsonFile f : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(AetherhavenAssetPaths.SHOP_LOOT)) {
            check("shop loot", f.packName() + ":" + f.absolutePath(), read(f.absolutePath()), MissingItemIdWarnings::lootItemIds, exists, out);
        }
        Path lootDir = ShopLootFiles.lootDir(plugin);
        if (Files.isDirectory(lootDir)) {
            try (Stream<Path> files = Files.list(lootDir)) {
                for (Path p : files.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList()) {
                    check("shop loot", p.toString(), read(p), MissingItemIdWarnings::lootItemIds, exists, out);
                }
            } catch (IOException ignored) {
                // an unreadable folder is reported by its own loader
            }
        }
        check("shop prices", EMBEDDED_PRICES.substring(1), embedded(EMBEDDED_PRICES), MissingItemIdWarnings::priceItemIds, exists, out);
        for (PackJsonFile f : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(AetherhavenAssetPaths.SHOP_PRICES)) {
            check("shop prices", f.packName() + ":" + f.absolutePath(), read(f.absolutePath()), MissingItemIdWarnings::priceItemIds, exists, out);
        }
        Path prices = ShopPriceFiles.pricesPath(plugin);
        if (Files.isRegularFile(prices)) {
            check("shop prices", prices.toString(), read(prices), MissingItemIdWarnings::priceItemIds, exists, out);
        }
        for (Finding f : out) {
            LOGGER.atWarning().log("%s", f.line());
        }
        return out;
    }

    private static boolean itemsLoaded() {
        try {
            return PrefabResolveUtil.assetPacksMounted() && !Item.getAssetMap().getAssetMap().isEmpty();
        } catch (RuntimeException | LinkageError notOnAServer) {
            return false;
        }
    }

    private static void check(
        @Nonnull String kind,
        @Nonnull String file,
        @Nullable String json,
        @Nonnull Function<JsonElement, List<String>> ids,
        @Nonnull Predicate<String> exists,
        @Nonnull List<Finding> out
    ) {
        Finding f = finding(kind, file, json, ids, exists);
        if (f != null) {
            out.add(f);
        }
    }

    /** The finding for one file's text, or null when it names no missing item (or is not JSON: its loader says so). */
    @Nullable
    public static Finding finding(
        @Nonnull String kind,
        @Nonnull String file,
        @Nullable String json,
        @Nonnull Function<JsonElement, List<String>> ids,
        @Nonnull Predicate<String> exists
    ) {
        if (json == null) {
            return null;
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (RuntimeException malformed) {
            return null;
        }
        Set<String> missing = new LinkedHashSet<>();
        for (String id : ids.apply(root)) {
            if (!exists.test(id)) {
                missing.add(id);
            }
        }
        return missing.isEmpty() ? null : new Finding(kind, file, List.copyOf(missing));
    }

    /** {@code rewards[]} of every quest in the file (one object or an array): {@code itemId} of item rewards, {@code recipeItemId} of learn_recipe. */
    @Nonnull
    public static List<String> questRewardItemIds(@Nonnull JsonElement root) {
        List<String> out = new ArrayList<>();
        List<JsonObject> quests = new ArrayList<>();
        if (root.isJsonObject()) {
            quests.add(root.getAsJsonObject());
        } else if (root.isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray()) {
                if (e.isJsonObject()) {
                    quests.add(e.getAsJsonObject());
                }
            }
        }
        for (JsonObject quest : quests) {
            JsonElement rewards = quest.get("rewards");
            if (rewards == null || !rewards.isJsonArray()) {
                continue;
            }
            for (JsonElement r : rewards.getAsJsonArray()) {
                if (!r.isJsonObject()) {
                    continue;
                }
                JsonObject o = r.getAsJsonObject();
                String kind = string(o, "kind");
                if ("item".equalsIgnoreCase(kind)) {
                    add(out, string(o, "itemId"));
                } else if ("learn_recipe".equalsIgnoreCase(kind)) {
                    add(out, string(o, "recipeItemId"));
                }
            }
        }
        return out;
    }

    /** {@code entries[].itemId} of a shop loot table. */
    @Nonnull
    public static List<String> lootItemIds(@Nonnull JsonElement root) {
        List<String> out = new ArrayList<>();
        if (!root.isJsonObject() || !root.getAsJsonObject().has("entries") || !root.getAsJsonObject().get("entries").isJsonArray()) {
            return out;
        }
        for (JsonElement e : root.getAsJsonObject().getAsJsonArray("entries")) {
            if (e.isJsonObject()) {
                add(out, string(e.getAsJsonObject(), "itemId"));
            }
        }
        return out;
    }

    /** The keys of {@code prices} in a shop price file. */
    @Nonnull
    public static List<String> priceItemIds(@Nonnull JsonElement root) {
        List<String> out = new ArrayList<>();
        if (root.isJsonObject() && root.getAsJsonObject().has("prices") && root.getAsJsonObject().get("prices").isJsonObject()) {
            for (String key : root.getAsJsonObject().getAsJsonObject("prices").keySet()) {
                add(out, key);
            }
        }
        return out;
    }

    private static void add(@Nonnull List<String> out, @Nullable String id) {
        if (id != null && !id.isBlank()) {
            out.add(id.trim());
        }
    }

    @Nullable
    private static String string(@Nonnull JsonObject o, @Nonnull String key) {
        JsonElement v = o.get(key);
        return v != null && v.isJsonPrimitive() ? v.getAsString() : null;
    }

    @Nullable
    private static String read(@Nonnull Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    @Nullable
    private static String embedded(@Nonnull String resource) {
        try (InputStream in = MissingItemIdWarnings.class.getResourceAsStream(resource)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }
}
