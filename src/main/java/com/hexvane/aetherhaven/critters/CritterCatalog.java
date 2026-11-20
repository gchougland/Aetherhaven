package com.hexvane.aetherhaven.critters;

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
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every creature the Critter Net can catch, with the item it becomes. Other packs may add their own files. */
public final class CritterCatalog {
    public static final String PATH = "Server/Aetherhaven/Critters";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    /** One catchable creature. {@code catchChance} is 0 to 1. */
    public record Entry(@Nonnull String roleId, @Nonnull String itemId, double catchChance) {}

    /** The JSON shape of one data file. */
    static final class FileJson {
        List<EntryJson> critters;
    }

    static final class EntryJson {
        String roleId;
        String itemId;
        Double catchChance;
    }

    private static volatile CritterCatalog current = new CritterCatalog(List.of());

    private final Map<String, Entry> byRole;
    private final Map<String, Entry> byItem;

    public CritterCatalog(@Nonnull Collection<Entry> entries) {
        Map<String, Entry> roles = new LinkedHashMap<>();
        Map<String, Entry> items = new LinkedHashMap<>();
        for (Entry entry : entries) {
            roles.put(entry.roleId(), entry);
        }
        for (Entry entry : roles.values()) {
            items.put(entry.itemId(), entry);
        }
        byRole = Map.copyOf(roles);
        byItem = Map.copyOf(items);
        this.entries = List.copyOf(roles.values());
    }

    private final List<Entry> entries;

    @Nonnull
    public static CritterCatalog get() {
        return current;
    }

    static void set(@Nonnull CritterCatalog catalog) {
        current = catalog;
    }

    @Nonnull
    public List<Entry> all() {
        return entries;
    }

    @Nullable
    public Entry byRole(@Nullable String roleId) {
        return roleId == null ? null : byRole.get(roleId);
    }

    @Nullable
    public Entry byItem(@Nullable String itemId) {
        return itemId == null ? null : byItem.get(itemId);
    }

    @Nonnull
    public static CritterCatalog load(@Nonnull ClassLoader loader) {
        List<Entry> entries = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    read(new InputStreamReader(in, StandardCharsets.UTF_8), entries, path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read critter file %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                read(new InputStreamReader(in, StandardCharsets.UTF_8), entries, String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read critter file %s", file.absolutePath());
            }
        }
        return new CritterCatalog(entries);
    }

    /** Reads one data file, skipping entries that are incomplete or that name a protected creature. */
    static void read(@Nonnull Reader reader, @Nonnull List<Entry> out, @Nonnull String source) {
        FileJson file = new Gson().fromJson(reader, FileJson.class);
        if (file == null || file.critters == null) {
            LOG.atWarning().log("Critter file %s has no critters list", source);
            return;
        }
        for (EntryJson json : file.critters) {
            if (json == null || blank(json.roleId) || blank(json.itemId)) {
                LOG.atWarning().log("Skipping an incomplete critter in %s", source);
                continue;
            }
            String role = json.roleId.trim();
            if (CritterCatchPolicy.isProtectedRole(role)) {
                LOG.atWarning().log("Skipping protected creature %s in %s", role, source);
                continue;
            }
            double chance = json.catchChance == null ? 0.5 : Math.max(0.0, Math.min(1.0, json.catchChance));
            out.add(new Entry(role, json.itemId.trim(), chance));
        }
    }

    private static boolean blank(@Nullable String s) {
        return s == null || s.isBlank();
    }
}
