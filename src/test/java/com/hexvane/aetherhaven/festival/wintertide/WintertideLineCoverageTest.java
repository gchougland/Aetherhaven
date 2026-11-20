package com.hexvane.aetherhaven.festival.wintertide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Every core villager answers a Wintertide gift and hands one over in their own words. The dialogue page looks up
 * {@code gift.<kind>.<tier>} and {@code incoming.<kind>} for any kind other than {@code default}, so a kind without
 * those lines would show a raw key instead of text.
 */
@Tag("town")
@Tag("curiosities")
final class WintertideLineCoverageTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Path VILLAGERS = RESOURCES.resolve("Server/Aetherhaven/Villagers");
    private static final Path BUNDLE =
        RESOURCES.resolve("Server/Languages/en-US/aetherhaven_dialogue_festival_wintertide.lang");
    private static final String PREFIX = "aetherhaven.dialogue.festival.wintertide.";
    private static final List<String> TIERS = List.of("love", "like", "neutral", "dislike");

    /**
     * Kinds that deliberately speak the generic Wintertide text. Empty today: add a kind here only with a reason
     * written next to it, and only once the dialogue page falls back to the generic text for it.
     */
    private static final Set<String> USES_GENERIC_ON_PURPOSE = Set.of();

    /** Kinds that must have lines even before their villager file ships in this checkout (the 5.0 villagers). */
    private static final Set<String> EXTRA_KINDS = Set.of("curator", "stablemaster");

    @Test
    void everyCoreVillagerHasAllFiveWintertideLines() throws IOException {
        Map<String, String> lang = readLang();
        Set<String> kinds = coreVillagerKinds();
        kinds.addAll(EXTRA_KINDS);
        List<String> missing = new ArrayList<>();
        for (String kind : kinds) {
            if (USES_GENERIC_ON_PURPOSE.contains(kind)) {
                continue;
            }
            for (String key : lineKeys(kind)) {
                if (!lang.containsKey(key)) {
                    missing.add(key);
                }
            }
        }
        assertEquals(List.of(), missing, "Wintertide lines missing from the en-US bundle");
    }

    @Test
    void genericWintertideTextExistsForVisitorsAndTheDeliberateList() throws IOException {
        Map<String, String> lang = readLang();
        for (String tier : TIERS) {
            assertTrue(lang.containsKey(PREFIX + "gift." + tier + ".body"), "generic gift line " + tier);
        }
        assertTrue(lang.containsKey(PREFIX + "incoming.body"), "generic incoming line");
    }

    @Test
    void wintertideLinesArePlainAndNotBlank() throws IOException {
        Map<String, String> lang = readLang();
        int checked = 0;
        for (Map.Entry<String, String> line : lang.entrySet()) {
            String key = line.getKey();
            if (!key.startsWith(PREFIX + "gift.") && !key.startsWith(PREFIX + "incoming.")) {
                continue;
            }
            String text = line.getValue();
            assertFalse(text.isBlank(), "blank Wintertide line " + key);
            assertFalse(
                text.contains(" - ") || text.contains("—") || text.contains("–"),
                "Wintertide lines do not use dashes as pauses: " + key
            );
            checked++;
        }
        assertTrue(checked >= 100, "expected the Wintertide gift lines, found " + checked);
    }

    @Test
    void villagerWintertideGiftRowsNameAnItem() throws IOException {
        int rows = 0;
        try (Stream<Path> files = Files.list(VILLAGERS)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                JsonObject villager = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                JsonElement gifts = villager.get("wintertideGifts");
                if (gifts == null) {
                    continue;
                }
                JsonArray array = gifts.getAsJsonArray();
                assertFalse(array.isEmpty(), file.getFileName() + " has an empty wintertideGifts list");
                for (JsonElement el : array) {
                    JsonObject row = el.getAsJsonObject();
                    boolean fixed = row.has("itemId") && !row.get("itemId").getAsString().isBlank();
                    boolean pick = row.has("pickOne") && !row.getAsJsonArray("pickOne").isEmpty();
                    assertTrue(fixed || pick, file.getFileName() + " has a Wintertide gift row without an item");
                    assertTrue(!row.has("count") || row.get("count").getAsInt() > 0, file.getFileName() + " count");
                    rows++;
                }
            }
        }
        assertTrue(rows >= 7, "expected Wintertide gifts for the newer villagers, found " + rows);
    }

    private static List<String> lineKeys(String kind) {
        List<String> keys = new ArrayList<>();
        for (String tier : TIERS) {
            keys.add(PREFIX + "gift." + kind + "." + tier);
        }
        keys.add(PREFIX + "incoming." + kind);
        return keys;
    }

    private static Set<String> coreVillagerKinds() throws IOException {
        Set<String> kinds = new TreeSet<>();
        try (Stream<Path> files = Files.list(VILLAGERS)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject villager = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                JsonElement kind = villager.get("dialogueVillagerKind");
                if (kind != null && kind.isJsonPrimitive() && !kind.getAsString().isBlank()) {
                    kinds.add(festivalKind(kind.getAsString()));
                }
            }
        }
        assertTrue(kinds.size() >= 20, "expected the core villagers, found " + kinds);
        return kinds;
    }

    /** Same mapping as VillagerDialogueKindResolver: Elder Lyren speaks the elder lines. */
    private static String festivalKind(String dialogueKind) {
        String kind = dialogueKind.trim().toLowerCase(Locale.ROOT);
        return "elder_lyren".equals(kind) ? "elder" : kind;
    }

    private static Map<String, String> readLang() throws IOException {
        Map<String, String> lines = new HashMap<>();
        for (String line : Files.readAllLines(BUNDLE, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            int eq = trimmed.indexOf('=');
            if (trimmed.isEmpty() || trimmed.startsWith("#") || eq <= 0) {
                continue;
            }
            lines.put(trimmed.substring(0, eq).trim(), trimmed.substring(eq + 1).trim());
        }
        return lines;
    }
}
