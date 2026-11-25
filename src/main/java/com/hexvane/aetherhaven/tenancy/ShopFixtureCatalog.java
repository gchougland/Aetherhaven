package com.hexvane.aetherhaven.tenancy;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * How each display fixture shows its stock (design A.3): where the 1 to 3 copies of a listed item stand on it, and
 * where the Sold out card stands. Loaded from {@code Server/Aetherhaven/ShopFixtures/*.json}, which other packs may add
 * to. A fixture with no entry shows one copy above its centre, as the plain Shop Spot always has.
 *
 * <p>Offsets are in blocks from the fixture block's centre at its floor, for a fixture facing north (the game's
 * default); they are turned with the block.
 */
public final class ShopFixtureCatalog {
    public static final String PATH = "Server/Aetherhaven/ShopFixtures";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile Map<String, Fixture> fixtures = Map.of();

    /** One fixture's display layout. */
    public static final class Fixture {
        @SerializedName("blockId")
        String blockId;
        /** Where copies one, two and three stand: [dx, dy, dz]. */
        @SerializedName("copies")
        List<double[]> copies;
        /** Where the Sold out card stands. */
        @SerializedName("soldOut")
        double[] soldOut;
        /** Size of the shown items, 1 = as the Shop Spot shows them. */
        @SerializedName("scale")
        float scale = 1f;

        public String blockId() {
            return blockId;
        }

        @Nonnull
        public List<double[]> copies() {
            return copies == null ? List.of() : copies;
        }

        @Nullable
        public double[] soldOut() {
            return soldOut != null && soldOut.length == 3 ? soldOut : null;
        }

        public float scale() {
            return scale <= 0f ? 1f : scale;
        }

        /** True when the entry can be used: a block, 1 to 3 copy places of three numbers each, and a card place. */
        public boolean valid() {
            if (blockId == null || blockId.isBlank() || copies == null || copies.isEmpty() || copies.size() > 3 || soldOut() == null) {
                return false;
            }
            for (double[] c : copies) {
                if (c == null || c.length != 3 || Math.abs(c[0]) > 1 || Math.abs(c[2]) > 1 || c[1] < 0 || c[1] > 3) {
                    return false;
                }
            }
            return true;
        }
    }

    private ShopFixtureCatalog() {}

    /** How many copies a stock of this size shows: 1 for 1 to 4, 2 for 5 to 15, 3 for 16 or more (design A.2). */
    public static int copiesFor(int stock) {
        if (stock <= 0) {
            return 0;
        }
        return stock <= 4 ? 1 : stock <= 15 ? 2 : 3;
    }

    @Nullable
    public static Fixture get(@Nullable String blockId) {
        if (blockId == null) {
            return null;
        }
        Map<String, Fixture> map = fixtures;
        Fixture f = map.get(blockId);
        if (f == null && blockId.startsWith("*")) {
            for (Fixture candidate : map.values()) {
                if (TenancyConstants.isBlock(blockId, candidate.blockId())) {
                    return candidate;
                }
            }
        }
        return f;
    }

    @Nonnull
    public static Collection<Fixture> all() {
        return fixtures.values();
    }

    public static void reload(@Nonnull ClassLoader loader) {
        fixtures = load(loader);
    }

    @Nonnull
    static Map<String, Fixture> load(@Nonnull ClassLoader loader) {
        Map<String, Fixture> out = new LinkedHashMap<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    read(in, out, path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read shop fixture %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                read(in, out, String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read shop fixture %s", file.absolutePath());
            }
        }
        return Map.copyOf(out);
    }

    static void read(@Nonnull InputStream in, @Nonnull Map<String, Fixture> out, @Nonnull String source) {
        Fixture f = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Fixture.class);
        if (f != null && f.valid()) {
            out.put(f.blockId, f);
        } else {
            LOG.atWarning().log("Shop fixture %s is not valid and was skipped", source);
        }
    }

    /** For tests: parse one fixture file. */
    @Nullable
    static Fixture parse(@Nonnull String json) {
        return new Gson().fromJson(json, Fixture.class);
    }

    /** Copies of a list, for tests. */
    static List<double[]> copiesOf(@Nonnull Fixture f) {
        return new ArrayList<>(f.copies());
    }
}
