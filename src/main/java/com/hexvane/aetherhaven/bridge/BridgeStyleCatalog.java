package com.hexvane.aetherhaven.bridge;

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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every bridge style, in the order the Bridge Builder steps through them. Other packs may add their own. */
public final class BridgeStyleCatalog {
    public static final String PATH = "Server/Aetherhaven/Bridges";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile BridgeStyleCatalog current = new BridgeStyleCatalog(List.of());

    private final List<BridgeStyle> styles;

    public BridgeStyleCatalog(@Nonnull Collection<BridgeStyle> entries) {
        Map<String, BridgeStyle> byId = new LinkedHashMap<>();
        for (BridgeStyle style : entries) {
            if (style != null && style.valid()) {
                // A later pack with the same id replaces the bundled style.
                byId.put(style.id(), style);
            }
        }
        List<BridgeStyle> sorted = new ArrayList<>(byId.values());
        sorted.sort(Comparator.comparingInt(BridgeStyle::order).thenComparing(BridgeStyle::id));
        styles = List.copyOf(sorted);
    }

    @Nonnull
    public static BridgeStyleCatalog get() {
        return current;
    }

    static void set(@Nonnull BridgeStyleCatalog catalog) {
        current = catalog;
    }

    @Nonnull
    public List<BridgeStyle> all() {
        return styles;
    }

    /** The style at a position in the cycle, wrapping around; null only when no style is loaded. */
    @Nullable
    public BridgeStyle at(int index) {
        return styles.isEmpty() ? null : styles.get(Math.floorMod(index, styles.size()));
    }

    @Nonnull
    public static BridgeStyleCatalog load(@Nonnull ClassLoader loader) {
        List<BridgeStyle> entries = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    read(new InputStreamReader(in, StandardCharsets.UTF_8), entries, path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read bridge style %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                read(new InputStreamReader(in, StandardCharsets.UTF_8), entries, String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read bridge style %s", file.absolutePath());
            }
        }
        return new BridgeStyleCatalog(entries);
    }

    static void read(@Nonnull Reader reader, @Nonnull List<BridgeStyle> entries, @Nonnull String source) {
        BridgeStyle style = new Gson().fromJson(reader, BridgeStyle.class);
        if (style != null && style.valid()) {
            entries.add(style);
        } else {
            LOG.atWarning().log("Ignoring invalid bridge style %s", source);
        }
    }
}
