package com.hexvane.aetherhaven.shears;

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

/** Loads the Sapling Shears data from the mod and every pack, and holds the current rules. */
public final class SaplingShearsCatalog {
    public static final String PATH = "Server/Aetherhaven/Shears";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile SaplingShearsRules current = SaplingShearsRules.empty();

    private SaplingShearsCatalog() {}

    @Nonnull
    public static SaplingShearsRules get() {
        return current;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        current = load(loader);
    }

    @Nonnull
    public static SaplingShearsRules load(@Nonnull ClassLoader loader) {
        List<SaplingShearsRules.FileData> files = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    files.add(SaplingShearsRules.parse(new InputStreamReader(in, StandardCharsets.UTF_8)));
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read sapling shears data %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                files.add(SaplingShearsRules.parse(new InputStreamReader(in, StandardCharsets.UTF_8)));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read sapling shears data %s", file.absolutePath());
            }
        }
        return SaplingShearsRules.merge(files);
    }
}
