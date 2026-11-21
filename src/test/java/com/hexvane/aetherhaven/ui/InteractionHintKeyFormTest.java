package com.hexvane.aetherhaven.ui;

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
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The key prompt of a block or entity (its {@code InteractionHint}) must name the key the way the base game does:
 * {@code Press [{key}] to ...}. Every one of the base game's 24 hint lines and every hint of this mod that showed the
 * real key in the client uses {@code [{key}]}; the museum's hints written with a bare {@code {key}} were seen in the
 * client as "Press KEY" (Gibson's first play of the museum, 2026-11-21).
 *
 * <p>Checked: every {@code InteractionHint} in the mod's JSON (items, block types, prefab entities) and every hint key
 * the Java code hands to {@code setInteractionHint} or keeps in a {@code *_HINT} constant resolves to an English line
 * that contains {@code [{key}]}; and no English line anywhere uses {@code {key}} without the brackets.
 */
class InteractionHintKeyFormTest {
    private static final Path SERVER = Path.of("src/main/resources/Server");
    private static final Path LANG = SERVER.resolve("Languages/en-US");
    private static final Path JAVA = Path.of("src/main/java");
    private static final String FORM = "[{key}]";
    private static final Pattern BARE = Pattern.compile("(?<!\\[)\\{key\\}|\\{key\\}(?!\\])");
    private static final Pattern HINT_CONSTANT = Pattern.compile("(?:_HINT|HINT)\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern SET_HINT = Pattern.compile("setInteractionHint\\(\\s*\"([^\"]+)\"");

    @Test
    void everyEnglishKeyPlaceholderIsBracketed() throws IOException {
        List<String> bare = new ArrayList<>();
        for (Map.Entry<String, String> line : english().entrySet()) {
            if (BARE.matcher(line.getValue()).find()) {
                bare.add(line.getKey() + " = " + line.getValue());
            }
        }
        assertTrue(bare.isEmpty(), "write the key as " + FORM + " (as the base game does), not a bare {key}: " + bare);
    }

    @Test
    void everyHintOfTheModNamesTheKeyInTheGamesForm() throws IOException {
        Map<String, String> english = english();
        TreeSet<String> hints = new TreeSet<>();
        try (Stream<Path> files = Files.walk(SERVER)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonElement root;
                try {
                    root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                } catch (RuntimeException notJson) {
                    continue;
                }
                collect(root, hints);
            }
        }
        try (Stream<Path> files = Files.walk(JAVA)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                for (Pattern pattern : List.of(HINT_CONSTANT, SET_HINT)) {
                    Matcher matcher = pattern.matcher(text);
                    while (matcher.find()) {
                        if (matcher.group(1).startsWith("aetherhaven")) {
                            hints.add(matcher.group(1));
                        }
                    }
                }
            }
        }
        assertTrue(hints.size() >= 30, "only " + hints.size() + " hint keys found; the scan is broken");
        List<String> wrong = new ArrayList<>();
        for (String hint : hints) {
            if (hint.startsWith("server.")) {
                // The base game's own lines (server.lang), all written with [{key}].
                if (!hint.startsWith("server.interactionHints.")) {
                    wrong.add(hint + " (not a base-game hint line)");
                }
                continue;
            }
            String line = english.get(hint);
            if (line == null) {
                wrong.add(hint + " (no English line)");
            } else if (!line.contains(FORM)) {
                wrong.add(hint + " = " + line);
            }
        }
        assertTrue(wrong.isEmpty(), "every key prompt must contain " + FORM + ": " + wrong);
    }

    private static void collect(JsonElement element, TreeSet<String> hints) {
        if (element instanceof JsonObject object) {
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                if ("InteractionHint".equals(entry.getKey()) && entry.getValue().isJsonPrimitive()) {
                    hints.add(entry.getValue().getAsString());
                } else {
                    collect(entry.getValue(), hints);
                }
            }
        } else if (element instanceof JsonArray array) {
            for (JsonElement item : array) {
                collect(item, hints);
            }
        }
    }

    /** Every English line by its runtime key: the lang file's name, a dot, the line's key. */
    private static Map<String, String> english() throws IOException {
        Map<String, String> lines = new HashMap<>();
        try (Stream<Path> files = Files.list(LANG)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".lang")).toList()) {
                String bundle = file.getFileName().toString().replace(".lang", "");
                for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String line = raw.strip();
                    int eq = line.indexOf('=');
                    if (line.isEmpty() || line.startsWith("#") || eq <= 0) {
                        continue;
                    }
                    lines.put(bundle + "." + line.substring(0, eq).strip(), line.substring(eq + 1).strip());
                }
            }
        }
        return lines;
    }
}
