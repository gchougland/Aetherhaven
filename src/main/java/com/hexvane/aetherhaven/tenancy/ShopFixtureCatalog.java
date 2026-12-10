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
        /** Consecutive copy positions reserved for each separately stocked listing. Zero uses a single listing. */
        @SerializedName("copiesPerListing")
        int copiesPerListing;
        /** Where the Sold out card stands. */
        @SerializedName("soldOut")
        double[] soldOut;
        /** Available width, height and depth for each copy, in blocks. */
        @SerializedName("copySpace")
        double[] copySpace;
        /** Height of mounting hooks. Short stock hangs from the hooks, tall stock rests on the base. */
        @SerializedName("hookHeight")
        double hookHeight;
        /** Feet of the equipped figure relative to the center of its block. */
        @SerializedName("wearerOrigin")
        double[] wearerOrigin;

        public double[] wearerOrigin() {
            return wearerOrigin != null && wearerOrigin.length == 3 ? wearerOrigin : new double[3];
        }
        /** Size of the shown items, 1 = as the Shop Spot shows them. */
        @SerializedName("scale")
        float scale = 1f;
        /** How the stock is drawn: {@code copies} (default), {@code upright} or {@code worn}. */
        @SerializedName("show")
        String show;
        /**
         * Optional turn of the shown copies, [pitch, yaw, roll] in degrees, added to the display's own facing: one triple
         * for every copy, or a list with one triple per copy.
         */
        @SerializedName("rotation")
        com.google.gson.JsonElement rotation;
        /** The kinds of goods this display takes (see {@code ShopDisplayKinds}); absent means {@code ["any"]}. */
        @SerializedName("accepts")
        List<String> accepts;

        public String blockId() {
            return blockId;
        }

        @Nonnull
        public List<double[]> copies() {
            return copies == null ? List.of() : copies;
        }

        /** Where the Sold out card stands; a file without one uses its first copy place. */
        @Nullable
        public double[] soldOut() {
            if (soldOut != null && soldOut.length == 3) {
                return soldOut;
            }
            return copies != null && !copies.isEmpty() ? copies.get(0) : null;
        }

        public float scale() {
            return scale <= 0f ? 1f : scale;
        }

        /** {@code copies}, {@code upright} or {@code worn}; anything else reads as {@code copies}. */
        @Nonnull
        public String show() {
            if (show == null) {
                return SHOW_COPIES;
            }
            String s = show.trim().toLowerCase(java.util.Locale.ROOT);
            return SHOW_UPRIGHT.equals(s) || SHOW_WORN.equals(s) ? s : SHOW_COPIES;
        }

        /** The extra turn of copy {@code i} in degrees, or null for none. */
        @Nullable
        public double[] rotation(int i) {
            if (rotation == null || !rotation.isJsonArray()) {
                return null;
            }
            var array = rotation.getAsJsonArray();
            if (array.size() == 3 && array.get(0).isJsonPrimitive()) {
                return triple(array);
            }
            if (array.isEmpty()) {
                return null;
            }
            var one = array.get(Math.min(i, array.size() - 1));
            return one.isJsonArray() ? triple(one.getAsJsonArray()) : null;
        }

        @Nullable
        private static double[] triple(@Nonnull com.google.gson.JsonArray a) {
            if (a.size() != 3) {
                return null;
            }
            try {
                return new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
            } catch (RuntimeException e) {
                return null;
            }
        }

        /** The kinds taken, lower case; {@code ["any"]} when the file names none. */
        @Nonnull
        public List<String> accepts() {
            if (accepts == null || accepts.isEmpty()) {
                return List.of("any");
            }
            List<String> out = new ArrayList<>();
            for (String a : accepts) {
                if (a != null && !a.isBlank()) {
                    out.add(a.trim().toLowerCase(java.util.Locale.ROOT));
                }
            }
            return out.isEmpty() ? List.of("any") : out;
        }

        /** Independent listings offered at this fixture. A dressed figure exposes its four armour slots. */
        public int listingSlots() {
            if (SHOW_WORN.equals(show())) return 4;
            return copiesPerListing > 0 ? copies().size() / copiesPerListing : 1;
        }

        public List<Integer> copyIndices(int slot) {
            List<Integer> result = new ArrayList<>();
            for (int i = 0; i < positions(); i++) {
                if (copiesPerListing == 0 ? slot == 0 : i / copiesPerListing == slot) result.add(i);
            }
            return result;
        }

        public int positions() {
            return SHOW_WORN.equals(show()) ? Math.min(1, copies().size()) : copies().size();
        }

        /**
         * True when the entry can be used: a block, 1 to {@link #MAX_COPIES} copy places of three numbers each, inside
         * the block's neighbourhood. The Sold out card place is optional.
         */
        public boolean valid() {
            if (blockId == null || blockId.isBlank() || copies == null || copies.isEmpty() || copies.size() > MAX_COPIES
                || copiesPerListing < 0 || copiesPerListing > 0 && copies.size() % copiesPerListing != 0 || soldOut() == null) {
                return false;
            }
            if (copySpace != null && (copySpace.length != 3
                || java.util.Arrays.stream(copySpace).anyMatch(n -> !Double.isFinite(n) || n <= 0))) return false;
            for (double[] c : copies) {
                // Within the reach the display sweep looks for leftover copies after a restart (a display may span
                // several cells, as wide as a wardrobe).
                if (c == null || c.length != 3 || Math.abs(c[0]) > MAX_REACH || Math.abs(c[2]) > MAX_REACH || c[1] < 0 || c[1] > MAX_HEIGHT) {
                    return false;
                }
            }
            return true;
        }
    }

    public static final String SHOW_COPIES = "copies";
    public static final String SHOW_UPRIGHT = "upright";
    public static final String SHOW_WORN = "worn";
    /** Most copy places one display may have. */
    public static final int MAX_COPIES = 24;
    /** How far a copy may sit from the display's main cell centre, across (blocks). */
    public static final double MAX_REACH = 2.5;
    /**
     * How high a copy may sit above the display's main cell floor (blocks): two cells, so the leftover sweep never
     * reaches the display on the floor above.
     */
    public static final double MAX_HEIGHT = 2.0;

    private ShopFixtureCatalog() {}

    /**
     * How many copies a stock of this size shows: one per item left, up to the display's number of places. Five
     * potions on a five-place shelf show five; two show two; none shows none.
     */
    public static int copiesFor(int stock, int positions) {
        return Math.max(0, Math.min(stock, positions));
    }

    /** True when this block (any state) has a display layout: every such block is a shop display. */
    public static boolean isDisplay(@Nullable String blockId) {
        return get(blockId) != null;
    }

    /** For tests: load fixtures without the asset packs. */
    public static void replaceForTests(@Nonnull Map<String, Fixture> map) {
        fixtures = Map.copyOf(map);
    }

    /** For tests: parse one fixture file from any package. */
    @Nullable
    public static Fixture parseForTests(@Nonnull String json) {
        return parse(json);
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
        ShopDisplayFit.clear();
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
