package com.hexvane.aetherhaven.outpost;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Outpost specialties and where each repaired outpost's stockpile stands, read from
 * {@code Server/Aetherhaven/Outposts/outpost_production.json}. Rates and item tables are data, so they can be tuned
 * without code. Bad rows are logged and skipped.
 */
public final class OutpostProductionCatalog {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final String RESOURCE = "Server/Aetherhaven/Outposts/outpost_production.json";

    private final Map<String, OutpostProduction.Specialty> specialties;
    private final Map<String, int[]> stockpiles;
    private final int stacksPerResident;

    private static volatile OutpostProductionCatalog loaded;

    OutpostProductionCatalog(
        @Nonnull Map<String, OutpostProduction.Specialty> specialties, @Nonnull Map<String, int[]> stockpiles, int stacksPerResident
    ) {
        this.specialties = Collections.unmodifiableMap(new LinkedHashMap<>(specialties));
        this.stockpiles = Collections.unmodifiableMap(new LinkedHashMap<>(stockpiles));
        this.stacksPerResident = Math.max(1, stacksPerResident);
    }

    /** The shipped catalog, read once. */
    @Nonnull
    public static OutpostProductionCatalog get() {
        OutpostProductionCatalog c = loaded;
        if (c == null) {
            synchronized (OutpostProductionCatalog.class) {
                c = loaded;
                if (c == null) {
                    c = loadResource();
                    loaded = c;
                }
            }
        }
        return c;
    }

    @Nonnull
    private static OutpostProductionCatalog loadResource() {
        try (InputStream in = OutpostProductionCatalog.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                LOG.atWarning().log("Missing %s: outposts make nothing", RESOURCE);
                return new OutpostProductionCatalog(Map.of(), Map.of(), 4);
            }
            return parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception e) {
            LOG.atWarning().withCause(e).log("Could not read %s: outposts make nothing", RESOURCE);
            return new OutpostProductionCatalog(Map.of(), Map.of(), 4);
        }
    }

    /** Reads a catalog. Rows that do not make sense are skipped with a log line. */
    @Nonnull
    public static OutpostProductionCatalog parse(@Nonnull Reader reader) {
        JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
        int stacks = root.has("stacksPerResident") ? root.get("stacksPerResident").getAsInt() : 4;
        Map<String, OutpostProduction.Specialty> specialties = new LinkedHashMap<>();
        if (root.has("specialties")) {
            for (JsonElement e : root.getAsJsonArray("specialties")) {
                try {
                    OutpostProduction.Specialty s = specialty(e.getAsJsonObject());
                    if (s != null) {
                        specialties.put(s.id(), s);
                    }
                } catch (RuntimeException ex) {
                    LOG.atWarning().log("Skipped an outpost specialty row: %s", ex.getMessage());
                }
            }
        }
        Map<String, int[]> stockpiles = new LinkedHashMap<>();
        if (root.has("stockpiles")) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("stockpiles").entrySet()) {
                var a = e.getValue().getAsJsonArray();
                if (a.size() == 3) {
                    stockpiles.put(e.getKey(), new int[] {a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()});
                }
            }
        }
        return new OutpostProductionCatalog(specialties, stockpiles, stacks);
    }

    @Nullable
    private static OutpostProduction.Specialty specialty(@Nonnull JsonObject o) {
        String id = o.get("id").getAsString().trim().toLowerCase(Locale.ROOT);
        double rate = o.has("perResidentPerHour") ? o.get("perResidentPerHour").getAsDouble() : 0.0;
        if (id.isEmpty() || !(rate > 0.0)) {
            LOG.atWarning().log("Skipped outpost specialty %s: no id or no rate", id);
            return null;
        }
        Map<Integer, List<OutpostProduction.Line>> tables = new LinkedHashMap<>();
        JsonObject items = o.getAsJsonObject("items");
        for (Map.Entry<String, JsonElement> e : items.entrySet()) {
            int zone = "default".equalsIgnoreCase(e.getKey()) ? 0 : Integer.parseInt(e.getKey().trim());
            List<OutpostProduction.Line> lines = new ArrayList<>();
            for (JsonElement l : e.getValue().getAsJsonArray()) {
                JsonObject line = l.getAsJsonObject();
                String item = line.get("item").getAsString().trim();
                double share = line.get("share").getAsDouble();
                if (!item.isEmpty() && share > 0.0) {
                    lines.add(new OutpostProduction.Line(item, share));
                }
            }
            if (!lines.isEmpty()) {
                tables.put(zone, List.copyOf(lines));
            }
        }
        if (!tables.containsKey(0)) {
            LOG.atWarning().log("Skipped outpost specialty %s: no default item table", id);
            return null;
        }
        String charter = o.has("charter") ? o.get("charter").getAsString().trim().toLowerCase(Locale.ROOT) : null;
        return new OutpostProduction.Specialty(id, o.get("skill").getAsString().trim().toLowerCase(Locale.ROOT), charter,
            o.get("look").getAsString().trim(), o.get("icon").getAsString().trim(), rate, tables);
    }

    @Nullable
    public OutpostProduction.Specialty specialty(@Nullable String id) {
        return id == null ? null : specialties.get(id.trim().toLowerCase(Locale.ROOT));
    }

    @Nonnull
    public Map<String, OutpostProduction.Specialty> specialties() {
        return specialties;
    }

    /** The stockpile's cell in the repaired prefab of a construction, relative to the prefab's anchor; null if none. */
    @Nullable
    public int[] stockpileLocal(@Nullable String constructionId) {
        int[] at = constructionId == null ? null : stockpiles.get(constructionId);
        return at == null ? null : at.clone();
    }

    @Nonnull
    public Map<String, int[]> stockpiles() {
        return stockpiles;
    }

    public int stacksPerResident() {
        return stacksPerResident;
    }
}
