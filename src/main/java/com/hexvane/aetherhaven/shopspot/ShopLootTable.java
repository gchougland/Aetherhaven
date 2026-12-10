package com.hexvane.aetherhaven.shopspot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class ShopLootTable {
    /**
     * What a gated row asks of the town whose stall is being stocked. A row without gates never asks.
     *
     * <p>{@link #bestReputation} is the highest reputation any member of the town has with a resident of that role
     * (stock is the town's, not one player's).
     */
    public interface TownGates {
        int townLevel();

        int bestReputation(@Nonnull String npcRoleId);
    }

    /** {@code "minReputation": {"npcRoleId": "...", "amount": n}} on a loot row. */
    public record ReputationGate(@Nonnull String npcRoleId, int amount) {}

    public static final class Entry {
        private final String itemId;
        private final int weight;
        private final int stockMin;
        private final int stockMax;
        @Nullable
        private final Integer minTownLevel;
        @Nullable
        private final ReputationGate minReputation;

        public Entry(@Nonnull String itemId, int weight, int stockMin, int stockMax) {
            this(itemId, weight, stockMin, stockMax, null, null);
        }

        public Entry(
            @Nonnull String itemId,
            int weight,
            int stockMin,
            int stockMax,
            @Nullable Integer minTownLevel,
            @Nullable ReputationGate minReputation
        ) {
            this.minTownLevel = minTownLevel;
            this.minReputation = minReputation;
            this.itemId = itemId;
            this.weight = Math.max(0, weight);
            int min = Math.max(1, stockMin);
            int max = Math.max(1, stockMax);
            if (max < min) {
                int tmp = min;
                min = max;
                max = tmp;
            }
            this.stockMin = min;
            this.stockMax = max;
        }

        @Nonnull
        public String getItemId() {
            return itemId;
        }

        public int getWeight() {
            return weight;
        }

        public int getStockMin() {
            return stockMin;
        }

        public int getStockMax() {
            return stockMax;
        }

        @Nullable
        public Integer getMinTownLevel() {
            return minTownLevel;
        }

        @Nullable
        public ReputationGate getMinReputation() {
            return minReputation;
        }

        public boolean isGated() {
            return minTownLevel != null || minReputation != null;
        }

        /** Whether this row may be stocked in that town. A gated row with no town to ask is closed. */
        public boolean opensFor(@Nullable TownGates town) {
            if (!isGated()) {
                return true;
            }
            if (town == null) {
                return false;
            }
            if (minTownLevel != null && town.townLevel() < minTownLevel) {
                return false;
            }
            return minReputation == null || town.bestReputation(minReputation.npcRoleId()) >= minReputation.amount();
        }
    }

    private final List<Entry> entries;
    private final int totalWeight;
    private final boolean anyGated;

    private ShopLootTable(@Nonnull List<Entry> entries) {
        this.entries = entries;
        int sum = 0;
        boolean gated = false;
        for (Entry e : entries) {
            sum += e.weight;
            gated |= e.isGated();
        }
        this.totalWeight = sum;
        this.anyGated = gated;
    }

    @Nonnull
    public static ShopLootTable empty() {
        return new ShopLootTable(List.of());
    }

    /** Parsed loot JSON including optional {@code replace} flag for pack merge layers. */
    public record Parsed(@Nonnull ShopLootTable table, boolean replace) {}

    @Nonnull
    public static ShopLootTable parseJson(@Nonnull String json) {
        return parseJsonWithFlags(json).table();
    }

    @Nonnull
    public static Parsed parseJsonWithFlags(@Nonnull String json) {
        List<Entry> list = new ArrayList<>();
        boolean replace = false;
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            return new Parsed(new ShopLootTable(list), false);
        }
        JsonObject obj = root.getAsJsonObject();
        if (obj.has("replace") && obj.get("replace").isJsonPrimitive()) {
            replace = obj.get("replace").getAsBoolean();
        }
        JsonArray arr = obj.getAsJsonArray("entries");
        if (arr == null) {
            return new Parsed(new ShopLootTable(list), replace);
        }
        int defaultMin = AetherhavenConstants.SHOP_LOOT_DEFAULT_STOCK_MIN;
        int defaultMax = AetherhavenConstants.SHOP_LOOT_DEFAULT_STOCK_MAX;
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject row = el.getAsJsonObject();
            String itemId = row.has("itemId") ? row.get("itemId").getAsString() : "";
            int weight = row.has("weight") ? row.get("weight").getAsInt() : 1;
            int stockMin = row.has("stockMin") ? row.get("stockMin").getAsInt() : defaultMin;
            int stockMax = row.has("stockMax") ? row.get("stockMax").getAsInt() : defaultMax;
            if (itemId != null && !itemId.isBlank() && weight > 0) {
                list.add(new Entry(itemId.trim(), weight, stockMin, stockMax, minTownLevel(row), minReputation(row)));
            }
        }
        return new Parsed(new ShopLootTable(list), replace);
    }

    @Nullable
    private static Integer minTownLevel(@Nonnull JsonObject row) {
        JsonElement v = row.get("minTownLevel");
        return v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber() ? v.getAsInt() : null;
    }

    @Nullable
    private static ReputationGate minReputation(@Nonnull JsonObject row) {
        JsonElement v = row.get("minReputation");
        if (v == null || !v.isJsonObject()) {
            return null;
        }
        JsonObject o = v.getAsJsonObject();
        JsonElement role = o.get("npcRoleId");
        JsonElement amount = o.get("amount");
        if (role == null || !role.isJsonPrimitive() || role.getAsString().isBlank()) {
            return null;
        }
        int n = amount != null && amount.isJsonPrimitive() && amount.getAsJsonPrimitive().isNumber() ? amount.getAsInt() : 0;
        return new ReputationGate(role.getAsString().trim(), n);
    }

    /** Append another table's entries (pack merge without replace). */
    @Nonnull
    public ShopLootTable withAppended(@Nonnull ShopLootTable other) {
        if (other.entries.isEmpty()) {
            return this;
        }
        if (entries.isEmpty()) {
            return other;
        }
        List<Entry> merged = new ArrayList<>(entries.size() + other.entries.size());
        merged.addAll(entries);
        merged.addAll(other.entries);
        return new ShopLootTable(merged);
    }

    @Nonnull
    public List<Entry> getEntries() {
        return Collections.unmodifiableList(entries);
    }

    public int entryCount() {
        return entries.size();
    }

    @Nonnull
    public static ShopLootTable loadFromFile(@Nonnull Path path, @Nonnull String fallbackJson) throws IOException {
        if (!Files.isRegularFile(path)) {
            return parseJson(fallbackJson);
        }
        return parseJson(Files.readString(path, StandardCharsets.UTF_8));
    }

    @Nullable
    public Entry rollEntry() {
        if (entries.isEmpty() || totalWeight <= 0) {
            return null;
        }
        int roll = ThreadLocalRandom.current().nextInt(totalWeight);
        int acc = 0;
        for (Entry e : entries) {
            acc += e.weight;
            if (roll < acc) {
                return isValidItem(e.itemId) ? e : null;
            }
        }
        Entry last = entries.get(entries.size() - 1);
        return isValidItem(last.itemId) ? last : null;
    }

    @Nullable
    public Entry rollEntryWithRetries(int maxAttempts) {
        for (int i = 0; i < maxAttempts; i++) {
            Entry entry = rollEntry();
            if (entry != null) {
                return entry;
            }
        }
        return null;
    }

    /**
     * {@link #rollEntryWithRetries(int)} for a stall of {@code town}: rows whose gates that town does not meet are left
     * out before the weighted roll, so they never use up a retry. A table without gated rows rolls exactly as before.
     */
    @Nullable
    public Entry rollEntryWithRetries(int maxAttempts, @Nullable TownGates town) {
        return openFor(town).rollEntryWithRetries(maxAttempts);
    }

    /** The rows whose item passes {@code keep}: a display rolls only goods it can hold. */
    @Nonnull
    public ShopLootTable filtered(@Nonnull java.util.function.Predicate<String> keep) {
        List<Entry> open = new ArrayList<>(entries.size());
        for (Entry e : entries) {
            if (keep.test(e.itemId)) {
                open.add(e);
            }
        }
        return open.size() == entries.size() ? this : new ShopLootTable(open);
    }

    /** The rows a stall of {@code town} may roll: this same table when no row is gated. */
    @Nonnull
    public ShopLootTable openFor(@Nullable TownGates town) {
        if (!anyGated) {
            return this;
        }
        List<Entry> open = new ArrayList<>(entries.size());
        for (Entry e : entries) {
            if (e.opensFor(town)) {
                open.add(e);
            }
        }
        return new ShopLootTable(open);
    }

    private static boolean isValidItem(@Nonnull String itemId) {
        return Item.getAssetMap().getAsset(itemId) != null;
    }
}
