package com.hexvane.aetherhaven.hunter;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Hunt families an add-on or modpack declares as data, one JSON file each under {@link #FOLDER} in any asset pack:
 * {@code {"Id","Name","Description","Role","Icon","UnlockItems","UnlockGold","Drops":{"Item":count}}}. The role must be
 * a dedicated lootless role ({@code "DropList": ""}, {@code "IsMemory": false}), never a world spawn role, and the
 * icon is the unlock sample, so it must be one of the drops. A family whose role or icon is not loaded (its mod is
 * missing) is left out with a warning.
 */
public final class HuntFamilyData {
    public static final String FOLDER = "Server/Aetherhaven/HuntFamilies";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private HuntFamilyData() {}

    /** Runs on every asset catalog reload. */
    public static void reload() {
        var loaded = new ArrayList<HuntFamily>();
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(FOLDER)) {
            try (Reader in = Files.newBufferedReader(file.absolutePath(), StandardCharsets.UTF_8)) {
                var family = parse(JsonParser.parseReader(in).getAsJsonObject());
                String missing = missing(family, HuntFamilyData::roleBuilt,
                    id -> Item.getAssetMap().getAsset(id) != null);
                if (missing == null && (HuntFamily.builtIn(family.id()) || loaded.stream().anyMatch(f -> f.id().equals(family.id()))))
                    missing = "its id is already used";
                if (missing != null) {
                    LOG.atWarning().log("Hunt family %s from %s left out: %s", family.id(), file.packName(), missing);
                    continue;
                }
                loaded.add(family);
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Ignoring invalid hunt family %s", file.absolutePath());
            }
        }
        HuntFamily.replaceData(loaded);
        LOG.atInfo().log("Hunt families from data: %s", loaded.stream().map(HuntFamily::id).toList());
    }

    static HuntFamily parse(JsonObject json) {
        var drops = new LinkedHashMap<String, Integer>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("Drops").entrySet()) {
            drops.put(e.getKey(), e.getValue().getAsInt());
        }
        var family = new HuntFamily(text(json, "Id"), text(json, "Name"), text(json, "Description"), text(json, "Role"),
            text(json, "Icon"), json.get("UnlockItems").getAsInt(), json.get("UnlockGold").getAsInt(), drops, null);
        if (!drops.containsKey(family.icon())) throw new IllegalArgumentException("Icon must be one of the drops");
        return family;
    }

    /** @return what is missing, or null when the role and every item are loaded */
    static String missing(HuntFamily family, Predicate<String> role, Predicate<String> item) {
        if (!role.test(family.role())) return "role " + family.role();
        List<String> items = new ArrayList<>(family.drops().keySet());
        for (String id : items) if (!item.test(id)) return "item " + id;
        return null;
    }

    /** A role that failed to build keeps its index, so ask for a valid builder rather than an index. */
    private static boolean roleBuilt(String id) {
        var npcs = NPCPlugin.get();
        if (npcs == null) return false;
        int index = npcs.getIndex(id);
        return index >= 0 && npcs.tryGetCachedValidRole(index) != null;
    }

    private static String text(JsonObject json, String key) {
        var value = json.get(key);
        if (value == null || !value.isJsonPrimitive()) throw new IllegalArgumentException("Missing " + key);
        return value.getAsString();
    }
}
