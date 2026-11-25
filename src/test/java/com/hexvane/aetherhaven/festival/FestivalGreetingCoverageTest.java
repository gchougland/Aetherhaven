package com.hexvane.aetherhaven.festival;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Every core villager has festival lines of their own at every shipped festival, so nobody falls back to the generic
 * default line by accident when a new villager is added.
 */
@Tag("town")
@Tag("curiosities")
final class FestivalGreetingCoverageTest {
    private static final Gson GSON = new Gson();
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Path FESTIVALS = RESOURCES.resolve("Server/Aetherhaven/Festivals");
    private static final Path VILLAGERS = RESOURCES.resolve("Server/Aetherhaven/Villagers");
    private static final Path LANG = RESOURCES.resolve("Server/Languages/en-US");

    /**
     * Kinds that deliberately speak the festival's default lines. Empty today: add a kind here only with a reason
     * written next to it.
     */
    private static final Set<String> USES_DEFAULT_ON_PURPOSE = Set.of();

    /** Kinds that must keep their lines even if their villager file is renamed or moved (the 5.0 villagers). */
    private static final Set<String> EXTRA_KINDS = Set.of("curator", "stablemaster");

    @Test
    void everyCoreVillagerHasTheirOwnLinesAtEveryFestival() throws IOException {
        Set<String> kinds = coreVillagerKinds();
        kinds.addAll(EXTRA_KINDS);
        Map<String, FestivalDefinition> festivals = festivals();
        assertTrue(festivals.size() >= 8, "expected the eight shipped festivals, found " + festivals.keySet());

        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, FestivalDefinition> festival : festivals.entrySet()) {
            Map<String, List<String>> greetings = festival.getValue().getGreetings();
            assertTrue(
                greetings.containsKey(FestivalDefinition.GREETING_DEFAULT_KIND),
                festival.getKey() + " needs a default line for visitors and townsfolk"
            );
            for (String kind : kinds) {
                if (USES_DEFAULT_ON_PURPOSE.contains(kind)) {
                    continue;
                }
                List<String> keys = greetings.get(kind);
                if (keys == null || keys.size() < 2) {
                    missing.add(festival.getKey() + ":" + kind);
                }
            }
        }
        assertEquals(List.of(), missing, "festival:kind pairs with fewer than two lines of their own");
    }

    @Test
    void everyFestivalGreetingKeyHasPlainEnglishText() throws IOException {
        Map<String, Map<String, String>> bundles = new HashMap<>();
        int checked = 0;
        for (Map.Entry<String, FestivalDefinition> festival : festivals().entrySet()) {
            Set<String> seen = new LinkedHashSet<>();
            for (Map.Entry<String, List<String>> entry : festival.getValue().getGreetings().entrySet()) {
                for (String fullKey : entry.getValue()) {
                    assertTrue(seen.add(fullKey), festival.getKey() + " uses a greeting key twice: " + fullKey);
                    int split = fullKey.indexOf('.');
                    assertTrue(split > 0, "greeting key needs a lang bundle prefix: " + fullKey);
                    String bundle = fullKey.substring(0, split);
                    String lineKey = fullKey.substring(split + 1);
                    String text = bundles.computeIfAbsent(bundle, FestivalGreetingCoverageTest::readLang).get(lineKey);
                    assertNotNull(text, "no English line for " + fullKey);
                    assertFalse(text.isBlank(), "blank English line for " + fullKey);
                    assertFalse(
                        text.contains(" - ") || text.contains("—") || text.contains("–"),
                        "festival lines do not use dashes as pauses: " + fullKey
                    );
                    checked++;
                }
            }
        }
        assertTrue(checked > 0);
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

    private static Map<String, FestivalDefinition> festivals() throws IOException {
        Map<String, FestivalDefinition> out = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(FESTIVALS)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                FestivalDefinition def = GSON.fromJson(Files.readString(file), FestivalDefinition.class);
                assertNotNull(def, "unreadable festival " + file);
                out.put(file.getFileName().toString(), def);
            }
        }
        return out;
    }

    private static Map<String, String> readLang(String bundle) {
        Path path = LANG.resolve(bundle + ".lang");
        Map<String, String> lines = new HashMap<>();
        try {
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                int eq = trimmed.indexOf('=');
                if (trimmed.isEmpty() || trimmed.startsWith("#") || eq <= 0) {
                    continue;
                }
                lines.put(trimmed.substring(0, eq).trim(), trimmed.substring(eq + 1).trim());
            }
        } catch (IOException e) {
            throw new AssertionError("missing lang bundle " + path, e);
        }
        return lines;
    }
}
