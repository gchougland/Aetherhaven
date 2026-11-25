package com.hexvane.aetherhaven.lockpick.found;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/** Loads {@link StrongboxSources} from the mod and from every pack on each catalog reload. */
public final class StrongboxSourcesCatalog {
    public static final String PATH = "Server/Aetherhaven/Lockpicking/Sources";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile StrongboxSources current = StrongboxSources.empty();

    private StrongboxSourcesCatalog() {}

    @Nonnull
    public static StrongboxSources get() {
        return current;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        current = load(loader);
    }

    @Nonnull
    public static StrongboxSources load(@Nonnull ClassLoader loader) {
        Gson gson = new Gson();
        List<StrongboxSources.File> files = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    files.add(gson.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), StrongboxSources.File.class));
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read strongbox sources %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                files.add(gson.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), StrongboxSources.File.class));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read strongbox sources %s", file.absolutePath());
            }
        }
        return StrongboxSources.merge(files);
    }
}
