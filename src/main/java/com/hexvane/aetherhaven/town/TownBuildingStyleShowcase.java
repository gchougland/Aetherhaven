package com.hexvane.aetherhaven.town;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.plot.PlotBuildingStyles;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Town look options shown after founding (and via {@code /aetherhaven town style}): the curated looks below, then
 * any an installed asset pack declares in {@value #PACK_PATH} (one JSON file per look: styleId, image, nameLangKey,
 * descLangKey, optional author and order). A pack look is installed with the pack, so it is always ready.
 */
public final class TownBuildingStyleShowcase {
    public static final String DEFAULT_STYLE_ID = "core";
    public static final String PACK_PATH = "Server/Aetherhaven/TownStyles";

    private static final List<Entry> ENTRIES =
        List.of(
            new Entry(
                "core",
                false,
                "UI/Custom/Aetherhaven/StyleShowcases/Core.png",
                "aetherhaven_town_style.aetherhaven.townStyle.style.core.name",
                "aetherhaven_town_style.aetherhaven.townStyle.style.core.desc",
                null
            ),
            new Entry(
                "stormwind",
                false,
                "UI/Custom/Aetherhaven/StyleShowcases/Stormwind.png",
                "aetherhaven_town_style.aetherhaven.townStyle.style.stormwind.name",
                "aetherhaven_town_style.aetherhaven.townStyle.style.stormwind.desc",
                null
            ),
            new Entry(
                "jimmys village",
                true,
                "UI/Custom/Aetherhaven/StyleShowcases/JimmyVillage.png",
                "aetherhaven_town_style.aetherhaven.townStyle.style.jimmysVillage.name",
                "aetherhaven_town_style.aetherhaven.townStyle.style.jimmysVillage.desc",
                null
            ),
            new Entry(
                "fairy tale",
                true,
                "UI/Custom/Aetherhaven/StyleShowcases/Fairytale.png",
                "aetherhaven_town_style.aetherhaven.townStyle.style.fairyTale.name",
                "aetherhaven_town_style.aetherhaven.townStyle.style.fairyTale.desc",
                null
            ),
            new Entry(
                "coastal ruins",
                true,
                "UI/Custom/Aetherhaven/StyleShowcases/CoastalRuins.png",
                "aetherhaven_town_style.aetherhaven.townStyle.style.coastalRuins.name",
                "aetherhaven_town_style.aetherhaven.townStyle.style.coastalRuins.desc",
                null
            ),
            new Entry(
                "slate fjord",
                true,
                "UI/Custom/Aetherhaven/StyleShowcases/SlateFjord.png",
                "aetherhaven_town_style.aetherhaven.townStyle.style.slateFjord.name",
                "aetherhaven_town_style.aetherhaven.townStyle.style.slateFjord.desc",
                null
            )
        );

    private static volatile List<Entry> packEntries = List.of();

    private TownBuildingStyleShowcase() {}

    /** The curated looks, then the looks installed asset packs declare, in their own order. */
    @Nonnull
    public static List<Entry> entries() {
        List<Entry> extra = packEntries;
        if (extra.isEmpty()) {
            return ENTRIES;
        }
        List<Entry> all = new ArrayList<>(ENTRIES.size() + extra.size());
        all.addAll(ENTRIES);
        all.addAll(extra);
        return List.copyOf(all);
    }

    /** Re-reads the looks asset packs declare. A file that is not a complete look is skipped. */
    public static void reload() {
        replacePackEntries(readPackEntries());
    }

    /** For tests: the looks packs declare, replaced as given (curated ids are still ignored). */
    public static void replacePackEntries(@Nonnull List<PackStyle> styles) {
        Set<String> seen = new HashSet<>();
        for (Entry e : ENTRIES) {
            seen.add(e.styleId());
        }
        List<PackStyle> sorted = new ArrayList<>(styles);
        sorted.sort(Comparator.comparingInt(PackStyle::orderOrZero).thenComparing(s -> String.valueOf(s.styleId)));
        List<Entry> out = new ArrayList<>();
        for (PackStyle s : sorted) {
            Entry e = s.toEntry();
            if (e != null && seen.add(e.styleId())) {
                out.add(e);
            }
        }
        packEntries = List.copyOf(out);
    }

    @Nonnull
    private static List<PackStyle> readPackEntries() {
        List<PackStyle> out = new ArrayList<>();
        Gson gson = new Gson();
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PACK_PATH)) {
            try (Reader r = Files.newBufferedReader(file.absolutePath(), StandardCharsets.UTF_8)) {
                PackStyle s = gson.fromJson(r, PackStyle.class);
                if (s != null) {
                    out.add(s);
                }
            } catch (Exception ignored) {
                // A malformed look file is left out; the picker still shows every other look.
            }
        }
        return out;
    }

    @Nullable
    public static Entry findByStyleId(@Nullable String styleId) {
        String normalized = PlotBuildingStyles.normalize(styleId);
        if (normalized == null) {
            return null;
        }
        for (Entry entry : entries()) {
            if (normalized.equals(entry.styleId())) {
                return entry;
            }
        }
        return null;
    }

    @Nonnull
    public static String effectiveStyleId(@Nullable String stored) {
        String normalized = PlotBuildingStyles.normalize(stored);
        return normalized != null ? normalized : DEFAULT_STYLE_ID;
    }

    public record Entry(
        @Nonnull String styleId,
        boolean marketplace,
        @Nonnull String imageAssetPath,
        @Nonnull String nameLangKey,
        @Nonnull String descLangKey,
        @Nullable String author
    ) {}

    /** One look as an asset pack writes it. */
    public static final class PackStyle {
        String styleId;
        String image;
        String nameLangKey;
        String descLangKey;
        String author;
        Integer order;

        public PackStyle() {}

        public PackStyle(String styleId, String image, String nameLangKey, String descLangKey, String author, Integer order) {
            this.styleId = styleId;
            this.image = image;
            this.nameLangKey = nameLangKey;
            this.descLangKey = descLangKey;
            this.author = author;
            this.order = order;
        }

        int orderOrZero() {
            return order != null ? order : 0;
        }

        @Nullable
        Entry toEntry() {
            String id = PlotBuildingStyles.normalize(styleId);
            if (id == null || blank(image) || blank(nameLangKey) || blank(descLangKey)) {
                return null;
            }
            return new Entry(id, false, image.trim(), nameLangKey.trim(), descLangKey.trim(), blank(author) ? null : author.trim());
        }

        private static boolean blank(@Nullable String s) {
            return s == null || s.isBlank();
        }
    }
}
