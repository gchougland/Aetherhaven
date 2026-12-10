package com.hexvane.aetherhaven.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.protocol.InputKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Every Aetherhaven input action is shipped, named and has a default that no other Aetherhaven action uses. */
class InputActionsAuditTest {
    private static final Path ACTIONS = Path.of("src/main/resources/Server/InputActions");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_controls.lang");
    private static final String LANG_PREFIX = "aetherhaven_controls.";
    private static final Set<String> FIELDS = Set.of("Name", "Description", "Keycode", "Scancode", "Ctrl", "Alt", "Shift",
        "GamepadButton", "Interactions");

    @Test
    void everyActionHasAFileAndEveryFileIsListed() throws IOException {
        Set<String> files;
        try (Stream<Path> s = Files.list(ACTIONS)) {
            files = s.map(p -> p.getFileName().toString())
                .filter(n -> n.endsWith(".json"))
                .map(n -> n.substring(0, n.length() - ".json".length()))
                .collect(Collectors.toCollection(TreeSet::new));
        }
        assertEquals(new TreeSet<>(AetherhavenInputActions.ALL), files,
            "Server/InputActions and AetherhavenInputActions.ALL must list the same actions");
    }

    @Test
    void everyActionIsNamedDescribedAndHasOneValidDefault() throws IOException {
        Map<String, String> lang = readLang();
        Map<String, String> chordOwner = new HashMap<>();
        for (String id : AetherhavenInputActions.ALL) {
            JsonObject json = read(id);
            for (String field : json.keySet()) {
                assertTrue(FIELDS.contains(field), id + ": unknown field " + field + " (the engine ignores it silently)");
            }
            for (String field : List.of("Name", "Description")) {
                String key = json.get(field).getAsString();
                assertTrue(key.startsWith(LANG_PREFIX), id + ": " + field + " must be an aetherhaven_controls key");
                String text = lang.get(key.substring(LANG_PREFIX.length()));
                assertTrue(text != null && !text.isBlank(), id + ": no text for " + key);
            }
            assertFalse(json.has("Keycode") && json.has("Scancode"), id + ": set Keycode or Scancode, not both");
            String keyName = json.has("Keycode") ? json.get("Keycode").getAsString() : json.get("Scancode").getAsString();
            InputKey key = InputKey.valueOf(keyName);
            String chord = ToolKeyLabels.label(key, bool(json, "Ctrl"), bool(json, "Alt"), bool(json, "Shift"));
            String previous = chordOwner.put(chord, id);
            assertEquals(null, previous, id + " and " + previous + " both default to " + chord);
        }
    }

    @Test
    void keyCapTextIsShort() {
        assertEquals("Enter", ToolKeyLabels.label(InputKey.Return, false, false, false));
        assertEquals("Shift + V", ToolKeyLabels.label(InputKey.V, false, false, true));
        assertEquals("Ctrl + Alt + 1", ToolKeyLabels.label(InputKey.Number1, true, true, false));
        assertEquals("Num 4", ToolKeyLabels.keyName(InputKey.Kp4));
        assertEquals("[", ToolKeyLabels.keyName(InputKey.LeftBracket));
        assertEquals("", ToolKeyLabels.label(null, true, false, false));
        Set<String> names = new HashSet<>();
        for (InputKey key : InputKey.values()) {
            String name = ToolKeyLabels.keyName(key);
            assertTrue(name.length() <= 10, key + " cap text is too long: " + name);
            names.add(name);
        }
        assertTrue(names.size() > 90, "most keys should have their own cap text");
    }

    private static boolean bool(JsonObject json, String field) {
        return json.has(field) && json.get(field).getAsBoolean();
    }

    private static JsonObject read(String id) throws IOException {
        return JsonParser.parseString(Files.readString(ACTIONS.resolve(id + ".json"), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static Map<String, String> readLang() throws IOException {
        Map<String, String> out = new HashMap<>();
        for (String line : Files.readAllLines(LANG, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        return out;
    }
}
