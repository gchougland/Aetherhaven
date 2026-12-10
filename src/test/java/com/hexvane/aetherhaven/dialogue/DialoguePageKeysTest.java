package com.hexvane.aetherhaven.dialogue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.server.core.Message;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The shipped {@code K.pageN} lines: every page follows its line and the page before it, sits on a line the dialogue
 * page shows as a villager's words (a node's text or intro), and is short enough to be one step.
 */
final class DialoguePageKeysTest {
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US");
    private static final Path DIALOGUE = Path.of("src/main/resources/Server/Aetherhaven/Dialogue");
    /** One page holds a couple of sentences; a single sentence longer than this stays whole on its page. */
    private static final int PAGE_CHARS = 260;

    private static Map<String, String> englishLines() throws IOException {
        Map<String, String> all = new HashMap<>();
        try (Stream<Path> files = Files.list(LANG)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".lang")).toList()) {
                String bundle = f.getFileName().toString().replace(".lang", "");
                Properties p = new Properties();
                try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                    p.load(r);
                }
                for (String k : p.stringPropertyNames()) {
                    all.put(bundle + "." + k, p.getProperty(k));
                }
            }
        }
        return all;
    }

    private static Set<String> nodeBodies() throws IOException {
        Set<String> out = new HashSet<>();
        try (Stream<Path> files = Files.walk(DIALOGUE)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                    collectBodies(JsonParser.parseReader(r), false, out);
                }
            }
        }
        return out;
    }

    private static void collectBodies(JsonElement e, boolean inChoices, Set<String> out) {
        if (e instanceof JsonObject o) {
            for (Map.Entry<String, JsonElement> en : o.entrySet()) {
                String k = en.getKey();
                JsonElement v = en.getValue();
                if (!inChoices && (k.equals("text") || k.equals("introText")) && v.isJsonPrimitive()) {
                    out.add(v.getAsString());
                }
                collectBodies(v, inChoices || k.equals("choices"), out);
            }
        } else if (e instanceof JsonArray a) {
            for (JsonElement x : a) {
                collectBodies(x, inChoices, out);
            }
        }
    }

    @Test
    void everyPageFollowsItsLineOnALineVillagersSay() throws IOException {
        Map<String, String> lang = englishLines();
        Set<String> bodies = nodeBodies();
        List<String> problems = new ArrayList<>();
        int pages = 0;
        for (Map.Entry<String, String> e : lang.entrySet()) {
            String key = e.getKey();
            int cut = key.lastIndexOf(DialogueNodePaging.PAGE_KEY_SUFFIX);
            if (cut <= 0 || !key.substring(cut + DialogueNodePaging.PAGE_KEY_SUFFIX.length()).matches("\\d+")) {
                continue;
            }
            pages++;
            String base = key.substring(0, cut);
            int n = Integer.parseInt(key.substring(cut + DialogueNodePaging.PAGE_KEY_SUFFIX.length()));
            if (n < 2 || n > DialogueNodePaging.MAX_PAGES) {
                problems.add(key + ": page numbers run from 2 to " + DialogueNodePaging.MAX_PAGES);
            }
            if (!lang.containsKey(base)) {
                problems.add(key + ": no line " + base);
            }
            if (n > 2 && !lang.containsKey(base + DialogueNodePaging.PAGE_KEY_SUFFIX + (n - 1))) {
                problems.add(key + ": page " + (n - 1) + " is missing, so this page is never shown");
            }
            if (!bodies.contains(base)) {
                problems.add(key + ": " + base + " is not a node's text or intro, so nothing shows its pages");
            }
        }
        for (Map.Entry<String, String> e : lang.entrySet()) {
            boolean paged = lang.containsKey(e.getKey() + DialogueNodePaging.PAGE_KEY_SUFFIX + "2");
            boolean isPage = e.getKey().matches(".*\\.page\\d+$");
            if ((paged || isPage) && e.getValue().length() > PAGE_CHARS && e.getValue().split("(?<=[.!?])\\s+").length > 1) {
                problems.add(e.getKey() + ": a page of " + e.getValue().length() + " characters; split it at a sentence");
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
        assertTrue(pages >= 100, "the long villager lines ship in steps (" + pages + " pages found)");
    }

    @Test
    void theElderSaysTheGoldLessonInFourSteps() throws IOException {
        Map<String, String> lang = englishLines();
        String k = "aetherhaven_dialogue_elder.aetherhaven.dialogue.aetherhaven_elder.gold_explainer.body";
        List<Message> pages = DialogueNodePaging.split(Message.translation(k), lang::containsKey);
        assertEquals(4, pages.size());
        assertEquals(k + ".page4", pages.get(3).getMessageId());
    }

    @Test
    void aTranslatedLineIsNotFollowedByEnglishPages() {
        String k = "b.line";
        Map<String, Map<String, String>> langs = Map.of(
            "en-US", Map.of(k, "One.", k + ".page2", "Two."),
            // German has the whole old line but no pages yet: the game would fill page2 with English.
            "de-DE", Map.of(k, "Eins. Zwei.", k + ".page2", "Two."),
            // French has no translation of the line at all: English throughout, pages included.
            "fr-FR", Map.of(k, "One.", k + ".page2", "Two."),
            // Spanish has translated the pages too.
            "es-ES", Map.of(k, "Uno.", k + ".page2", "Dos.")
        );
        java.util.function.BiFunction<String, String, String> lookup = (lng, key) -> langs.get(lng).get(key);
        assertTrue(DialogueNodePaging.pageShown(k + ".page2", "en-US", lookup));
        assertFalse(DialogueNodePaging.pageShown(k + ".page2", "de-DE", lookup));
        assertTrue(DialogueNodePaging.pageShown(k + ".page2", "fr-FR", lookup));
        assertTrue(DialogueNodePaging.pageShown(k + ".page2", "es-ES", lookup));
        assertFalse(DialogueNodePaging.pageShown(k + ".page3", "en-US", lookup));
    }
}
