package com.hexvane.aetherhaven.visitor;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar.Season;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Merchants who visit a town for a day: one JSON file each under {@code Server/Aetherhaven/VisitingMerchants} in any
 * asset pack. The NPC role, its dialogue and its shop are ordinary assets of the same pack; this only says when it
 * comes.
 */
public final class VisitingMerchantCatalog {
    public static final String PACK_PATH = "Server/Aetherhaven/VisitingMerchants";
    private static final Gson GSON = new Gson();

    private static volatile List<VisitingMerchantDefinition> merchants = List.of();

    private VisitingMerchantCatalog() {}

    @Nonnull
    public static List<VisitingMerchantDefinition> all() {
        return merchants;
    }

    @Nullable
    public static VisitingMerchantDefinition get(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (VisitingMerchantDefinition d : merchants) {
            if (d.id().equals(id)) {
                return d;
            }
        }
        return null;
    }

    /** Reads every pack's files. A file that does not parse or lacks an id or role is left out. */
    public static void reload() {
        List<FileShape> read = new ArrayList<>();
        for (AetherhavenPackAssetScanner.PackJsonFile f : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PACK_PATH)) {
            try (Reader r = Files.newBufferedReader(f.absolutePath(), StandardCharsets.UTF_8)) {
                FileShape shape = GSON.fromJson(r, FileShape.class);
                if (shape != null) {
                    read.add(shape);
                }
            } catch (IOException | JsonParseException | IllegalStateException ignored) {
                // A broken file brings no merchant; the rest still load.
            }
        }
        replace(read);
    }

    static void replace(@Nonnull List<FileShape> files) {
        Map<String, VisitingMerchantDefinition> byId = new LinkedHashMap<>();
        for (FileShape f : files) {
            VisitingMerchantDefinition d = f.toDefinition();
            if (d != null) {
                byId.putIfAbsent(d.id(), d);
            }
        }
        merchants = List.copyOf(byId.values());
    }

    /** The JSON as written. */
    static final class FileShape {
        String id;
        String npcRoleId;
        List<String> seasons;
        Integer chancePercent;
        Integer startHour;
        Integer endHour;
        String arrivalLangKey;

        @Nullable
        VisitingMerchantDefinition toDefinition() {
            if (id == null || id.isBlank() || npcRoleId == null || npcRoleId.isBlank()) {
                return null;
            }
            Set<Season> when = EnumSet.noneOf(Season.class);
            if (seasons != null) {
                for (String s : seasons) {
                    if (s == null) {
                        continue;
                    }
                    for (Season season : Season.values()) {
                        if (season.name().equalsIgnoreCase(s.trim())) {
                            when.add(season);
                        }
                    }
                }
            }
            int start = startHour != null ? Math.clamp(startHour, 0, 23) : 9;
            int end = endHour != null ? Math.clamp(endHour, 1, 24) : 18;
            if (end <= start) {
                return null;
            }
            int chance = chancePercent != null ? Math.clamp(chancePercent, 0, 100) : 25;
            return new VisitingMerchantDefinition(
                id.trim().toLowerCase(Locale.ROOT),
                npcRoleId.trim(),
                when.isEmpty() ? EnumSet.allOf(Season.class) : when,
                chance,
                start,
                end,
                arrivalLangKey != null && !arrivalLangKey.isBlank() ? arrivalLangKey.trim() : null);
        }
    }
}
