package com.hexvane.aetherhaven.museum;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every wing the Museum shows, in display order. Wings come from this mod and from any other pack, and an exhibit
 * whose item does not exist on this server is left out, so a wing written for a feature that is not installed can
 * never break the Museum.
 */
public final class MuseumCatalog {
    public static final String PATH = "Server/Aetherhaven/Museum/Wings";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Object LOCK = new Object();

    /** What the files say, before any item is looked up. Items may not be loaded yet when the files are read. */
    private static volatile List<MuseumWing> raw = List.of();
    @Nullable
    private static volatile MuseumCatalog resolved;

    private final List<MuseumWing> wings;
    private final List<String> skipped;

    public MuseumCatalog(@Nonnull Collection<MuseumWing> entries, @Nonnull Predicate<String> itemExists) {
        Map<String, MuseumWing> byId = new LinkedHashMap<>();
        for (MuseumWing wing : entries) {
            if (wing != null && wing.valid()) {
                byId.putIfAbsent(wing.id(), wing);
            }
        }
        List<MuseumWing> kept = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (MuseumWing wing : byId.values()) {
            List<MuseumWing.Exhibit> real = new ArrayList<>();
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                if (itemExists.test(exhibit.itemId())) {
                    real.add(exhibit);
                } else {
                    missing.add(wing.id() + ":" + exhibit.itemId());
                }
            }
            if (!real.isEmpty()) {
                kept.add(real.size() == wing.exhibits().size() ? wing : wing.withExhibits(real));
            }
        }
        kept.sort(Comparator.comparingInt(MuseumWing::order).thenComparing(MuseumWing::id));
        wings = List.copyOf(kept);
        skipped = List.copyOf(missing);
    }

    @Nonnull
    public static MuseumCatalog empty() {
        return new MuseumCatalog(List.of(), id -> true);
    }

    @Nonnull
    public List<MuseumWing> wings() {
        return wings;
    }

    /** Exhibits left out because their item does not exist, as {@code wingId:itemId}. */
    @Nonnull
    public List<String> skipped() {
        return skipped;
    }

    @Nullable
    public MuseumWing wing(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (MuseumWing wing : wings) {
            if (wing.id().equals(id)) {
                return wing;
            }
        }
        return null;
    }

    public int totalExhibits() {
        int total = 0;
        for (MuseumWing wing : wings) {
            total += wing.exhibits().size();
        }
        return total;
    }

    /** Reads the wing files again. The items are looked up later, the first time the catalog is asked for. */
    public static void reload(@Nonnull ClassLoader loader) {
        List<MuseumWing> read = readAll(loader);
        synchronized (LOCK) {
            raw = read;
            resolved = null;
        }
    }

    /** The wings this server can really show. Call from the world thread, once the game's items are loaded. */
    @Nonnull
    public static MuseumCatalog current() {
        MuseumCatalog catalog = resolved;
        if (catalog != null) {
            return catalog;
        }
        synchronized (LOCK) {
            if (resolved != null) {
                return resolved;
            }
            MuseumCatalog built = new MuseumCatalog(raw, MuseumCatalog::itemExists);
            if (built.wings().isEmpty() && !raw.isEmpty()) {
                // The item list is not there yet. Answer for now and look again next time.
                return built;
            }
            for (String missing : built.skipped()) {
                LOG.atInfo().log("Museum exhibit left out, its item does not exist here: %s", missing);
            }
            resolved = built;
            return built;
        }
    }

    /** The wings as written, with nothing left out. For checks that compare the files with the game. */
    @Nonnull
    public static List<MuseumWing> written() {
        return raw;
    }

    private static boolean itemExists(@Nonnull String itemId) {
        try {
            return Item.getAssetMap().getAsset(itemId) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Nonnull
    static List<MuseumWing> readAll(@Nonnull ClassLoader loader) {
        List<MuseumWing> entries = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    add(entries, parse(new InputStreamReader(in, StandardCharsets.UTF_8)), path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read museum wing %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                add(entries, parse(new InputStreamReader(in, StandardCharsets.UTF_8)), String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read museum wing %s", file.absolutePath());
            }
        }
        return List.copyOf(entries);
    }

    private static void add(@Nonnull List<MuseumWing> entries, @Nullable MuseumWing wing, @Nonnull String source) {
        if (wing == null || !wing.valid()) {
            LOG.atWarning().log("Ignoring museum wing without an id or exhibits: %s", source);
            return;
        }
        // This mod's jar is on the classpath and is also a registered pack, so each of its files is seen twice.
        // The first one read wins, as it does when the catalog is built.
        for (MuseumWing seen : entries) {
            if (seen.id().equals(wing.id())) {
                return;
            }
        }
        entries.add(wing);
    }

    @Nullable
    public static MuseumWing parse(@Nonnull Reader reader) {
        return new Gson().fromJson(reader, MuseumWing.class);
    }
}
