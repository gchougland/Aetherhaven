package com.hexvane.aetherhaven.archaeology;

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
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Everything a dig can give, read from every loot file under Server/Aetherhaven/Archaeology in the mod and in other
 * packs. Files are merged: a tier with an id that already exists adds its finds to that tier.
 */
public final class ArchaeologyCatalog {
    public static final String PATH = "Server/Aetherhaven/Archaeology";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile ArchaeologyCatalog current = new ArchaeologyCatalog(List.of(), List.of(), 0);

    private final List<ArchaeologyLootTable.Tier> tiers;
    private final List<ArchaeologyLootTable.Entry> failedDig;
    private final int pityDigs;
    private final AtomicBoolean unknownLogged = new AtomicBoolean();

    private ArchaeologyCatalog(
        @Nonnull List<ArchaeologyLootTable.Tier> tiers, @Nonnull List<ArchaeologyLootTable.Entry> failedDig, int pityDigs
    ) {
        this.tiers = List.copyOf(tiers);
        this.failedDig = List.copyOf(failedDig);
        this.pityDigs = pityDigs <= 0 ? ArchaeologyLootPolicy.DEFAULT_PITY_DIGS : pityDigs;
    }

    /** The catalog loaded at the last reload. Empty until the first one. */
    @Nonnull
    public static ArchaeologyCatalog get() {
        return current;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        current = load(loader);
        LOG.atInfo().log(
            "Archaeology: %d loot tiers, %d relics, a relic at least every %d digs",
            current.tiers.size(), current.relicItemIds().size(), current.pityDigs);
    }

    @Nonnull
    public List<ArchaeologyLootTable.Tier> tiers() {
        return tiers;
    }

    public int pityDigs() {
        return pityDigs;
    }

    /** What a pit gives when its find is lost to a failed dig. */
    @Nonnull
    public List<ArchaeologyLootTable.Entry> failedDig() {
        return failedDig;
    }

    /** Every find of every relic tier, in file order. */
    @Nonnull
    public List<String> relicItemIds() {
        List<String> out = new ArrayList<>();
        for (ArchaeologyLootTable.Tier tier : tiers) {
            if (!tier.relic()) {
                continue;
            }
            for (ArchaeologyLootTable.Entry entry : tier.entries()) {
                if (entry.valid() && !out.contains(entry.itemId())) {
                    out.add(entry.itemId());
                }
            }
        }
        return out;
    }

    /** Every item id any tier names, including ones this server may not have. */
    @Nonnull
    public Set<String> allItemIds() {
        Set<String> out = new LinkedHashSet<>();
        for (ArchaeologyLootTable.Tier tier : tiers) {
            for (ArchaeologyLootTable.Entry entry : tier.entries()) {
                if (entry.valid()) {
                    out.add(entry.itemId());
                }
            }
        }
        for (ArchaeologyLootTable.Entry entry : failedDig) {
            if (entry.valid()) {
                out.add(entry.itemId());
            }
        }
        return out;
    }

    /**
     * Counts the finds whose item this server does not have (another feature's item, when that feature is absent) and
     * names them in one log line, once for each time the loot is loaded. Items are looked up when a dig rolls and not
     * when the files load, because the catalog can be read before every item is registered.
     */
    public int reportUnknownOnce(@Nonnull Predicate<String> itemExists) {
        List<String> unknown = new ArrayList<>();
        for (String id : allItemIds()) {
            if (!itemExists.test(id)) {
                unknown.add(id);
            }
        }
        if (!unknown.isEmpty() && unknownLogged.compareAndSet(false, true)) {
            LOG.atInfo().log(
                "Archaeology: skipping %d finds whose items this server does not have: %s",
                unknown.size(), String.join(", ", unknown));
        }
        return unknown.size();
    }

    /** Merges loot files. A file whose id was already read replaces nothing: the first one wins. */
    @Nonnull
    public static ArchaeologyCatalog merge(@Nonnull Collection<ArchaeologyLootTable> tables) {
        Map<String, ArchaeologyLootTable> byId = new LinkedHashMap<>();
        for (ArchaeologyLootTable table : tables) {
            if (table != null && table.valid()) {
                byId.putIfAbsent(table.id(), table);
            }
        }
        Map<String, ArchaeologyLootTable.Tier> firstByTier = new LinkedHashMap<>();
        Map<String, Map<String, ArchaeologyLootTable.Entry>> entriesByTier = new LinkedHashMap<>();
        int pity = 0;
        Map<String, ArchaeologyLootTable.Entry> failed = new LinkedHashMap<>();
        for (ArchaeologyLootTable table : byId.values()) {
            if (pity <= 0) {
                pity = table.pityDigs();
            }
            for (ArchaeologyLootTable.Entry entry : table.failedDig()) {
                if (entry != null && entry.valid()) {
                    failed.putIfAbsent(entry.itemId(), entry);
                }
            }
            for (ArchaeologyLootTable.Tier tier : table.tiers()) {
                if (tier == null || !tier.valid()) {
                    continue;
                }
                firstByTier.putIfAbsent(tier.id(), tier);
                Map<String, ArchaeologyLootTable.Entry> entries =
                    entriesByTier.computeIfAbsent(tier.id(), ignored -> new LinkedHashMap<>());
                for (ArchaeologyLootTable.Entry entry : tier.entries()) {
                    if (entry != null && entry.valid()) {
                        entries.putIfAbsent(entry.itemId(), entry);
                    }
                }
            }
        }
        List<ArchaeologyLootTable.Tier> merged = new ArrayList<>();
        for (Map.Entry<String, ArchaeologyLootTable.Tier> e : firstByTier.entrySet()) {
            ArchaeologyLootTable.Tier first = e.getValue();
            merged.add(new ArchaeologyLootTable.Tier(
                first.id(), first.rarity(), first.weight(), first.relic(),
                new ArrayList<>(entriesByTier.get(e.getKey()).values())));
        }
        return new ArchaeologyCatalog(merged, new ArrayList<>(failed.values()), pity);
    }

    @Nullable
    public static ArchaeologyLootTable read(@Nonnull Reader reader) {
        return new Gson().fromJson(reader, ArchaeologyLootTable.class);
    }

    @Nonnull
    static ArchaeologyCatalog load(@Nonnull ClassLoader loader) {
        List<ArchaeologyLootTable> tables = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    add(tables, read(new InputStreamReader(in, StandardCharsets.UTF_8)), path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read archaeology loot %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                add(tables, read(new InputStreamReader(in, StandardCharsets.UTF_8)), String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read archaeology loot %s", file.absolutePath());
            }
        }
        return merge(tables);
    }

    private static void add(
        @Nonnull List<ArchaeologyLootTable> tables, @Nullable ArchaeologyLootTable table, @Nonnull String source
    ) {
        if (table != null && table.valid()) {
            tables.add(table);
        } else {
            LOG.atWarning().log("Ignoring invalid archaeology loot file %s", source);
        }
    }
}
