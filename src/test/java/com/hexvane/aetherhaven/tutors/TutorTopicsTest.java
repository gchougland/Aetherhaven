package com.hexvane.aetherhaven.tutors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Every core villager teaches a guide topic that exists, through one choice on their main dialogue hub. */
@Tag("curiosities")
class TutorTopicsTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Path TOPICS = RES.resolve("Server/Aetherhaven/Tutors/topics.json");
    private static final Path GUIDE = RES.resolve("Server/Aetherhaven/GuideTopics/en-US");
    private static final Path VILLAGERS = RES.resolve("Server/Aetherhaven/Villagers");
    private static final Path DIALOGUE = RES.resolve("Server/Aetherhaven/Dialogue");
    private static final Path LANG = RES.resolve("Server/Languages/en-US/aetherhaven_tutors.lang");
    /**
     * Villagers whose main hub carries the guide choice. Not the Merchant (another feature edits that file tonight),
     * the seasonal Halloween villager, or villagers added by features merged separately (Curator, Stablemaster).
     */
    private static final Set<String> WITH_CHOICE = Set.of("alchemist", "bard", "blacksmith", "builder", "chef", "clown",
        "crafter", "crystal_keeper", "doctor", "druid", "elder_lyren", "farmer", "florist", "furniture_merchant",
        "guild_master", "innkeeper", "leatherworker", "logger", "miner", "monster_hunter", "priestess", "pyrotechnic",
        "rancher", "warehouse_manager");

    private static Map<String, String> topics() throws IOException {
        return TutorTopics.parse(new StringReader(Files.readString(TOPICS, StandardCharsets.UTF_8)));
    }

    private static Map<String, String> treeByKind() throws IOException {
        Map<String, String> out = new HashMap<>();
        try (Stream<Path> files = Files.list(VILLAGERS)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject v = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
                out.put(v.get("dialogueVillagerKind").getAsString(), v.get("residentTreeId").getAsString());
            }
        }
        return out;
    }

    @Test
    void everyCoreVillagerKindHasATopic() throws IOException {
        Map<String, String> topics = topics();
        Map<String, String> kinds = treeByKind();
        assertTrue(kinds.size() >= 26, "expected the core villagers, found " + kinds.size());
        for (String kind : kinds.keySet()) {
            assertNotNull(topics.get(kind), "villager kind " + kind + " has no tutor topic");
        }
    }

    @Test
    void everyMappedTopicExistsAndIsInTheGuideList() throws IOException {
        Set<String> reachable = guideNavIds();
        for (var e : topics().entrySet()) {
            assertTrue(Files.isRegularFile(GUIDE.resolve(e.getValue() + ".md")), e.getKey() + ": missing " + e.getValue());
            assertTrue(reachable.contains(e.getValue()), e.getKey() + ": " + e.getValue() + " is not in the guide list");
        }
    }

    @Test
    void eachMainHubHasOneGuideChoiceForItsOwnTopic() throws IOException {
        Map<String, String> topics = topics();
        Set<String> langKeys = new HashSet<>();
        for (String line : Files.readAllLines(LANG, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0) {
                assertTrue(line.substring(eq + 1).trim().length() > 0, line);
                langKeys.add("aetherhaven_tutors." + line.substring(0, eq).trim());
            }
        }
        Map<String, JsonObject> trees = new HashMap<>();
        try (Stream<Path> files = Files.list(DIALOGUE)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject t = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
                trees.put(t.get("id").getAsString(), t);
            }
        }
        int checked = 0;
        for (var e : treeByKind().entrySet()) {
            String kind = e.getKey();
            JsonObject tree = trees.get(e.getValue());
            assertNotNull(tree, kind + ": no resident tree " + e.getValue());
            List<JsonObject> guideChoices = new ArrayList<>();
            for (var node : tree.getAsJsonObject("nodes").entrySet()) {
                JsonObject n = node.getValue().getAsJsonObject();
                if (!n.has("choices")) continue;
                for (var c : n.getAsJsonArray("choices")) {
                    JsonObject choice = c.getAsJsonObject();
                    if (!choice.has("actions")) continue;
                    for (var a : choice.getAsJsonArray("actions")) {
                        if (TutorsBootstrap.ACTION_OPEN_GUIDE.equals(a.getAsJsonObject().get("type").getAsString())) {
                            assertEquals("main_hub", node.getKey(), kind + ": guide choice outside the main hub");
                            guideChoices.add(choice);
                        }
                    }
                }
            }
            if (!WITH_CHOICE.contains(kind)) {
                continue;
            }
            assertEquals(1, guideChoices.size(), kind + ": expected exactly one guide choice");
            JsonObject choice = guideChoices.getFirst();
            assertTrue(choice.get("next").isJsonNull(), kind);
            assertEquals("UI/Custom/open-book.png", choice.get("icon").getAsString(), kind);
            assertTrue(langKeys.contains(choice.get("text").getAsString()), kind + ": text key missing from aetherhaven_tutors.lang");
            String topic = choice.getAsJsonArray("actions").get(0).getAsJsonObject().get("topic").getAsString();
            assertEquals(topics.get(kind), topic, kind + ": choice topic differs from topics.json");
            checked++;
        }
        assertEquals(WITH_CHOICE.size(), checked, "a villager in WITH_CHOICE has no resident tree");
    }

    @Test
    void anActionTopicWinsThenTheKindThenTheVillagersHub() {
        JsonObject explicit = JsonParser.parseString("{\"type\":\"open_guide\",\"topic\":\"mechanic_clinic\"}").getAsJsonObject();
        assertEquals("mechanic_clinic", TutorsBootstrap.resolveTopic(explicit, "farmer"));
        JsonObject bare = JsonParser.parseString("{\"type\":\"open_guide\"}").getAsJsonObject();
        assertEquals(TutorsBootstrap.FALLBACK_TOPIC, TutorsBootstrap.resolveTopic(bare, "no_such_kind"));
        assertEquals(TutorsBootstrap.FALLBACK_TOPIC, TutorsBootstrap.resolveTopic(bare, null));
    }

    @Test
    void parsingSkipsBlankEntriesAndLowerCasesKinds() {
        Map<String, String> parsed = TutorTopics.parse(new StringReader(
            "{\"topics\":{\"Doctor\":\"mechanic_clinic\",\"bard\":\"\",\"\":\"x\",\"odd\":{}}}"));
        assertEquals(Map.of("doctor", "mechanic_clinic"), parsed);
        assertTrue(TutorTopics.parse(new StringReader("[]")).isEmpty());
    }

    /** Topic ids reachable from the welcome page through each English file's sub-topics, as the journal walks them. */
    private static Set<String> guideNavIds() throws IOException {
        Set<String> seen = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>(List.of("welcome"));
        while (!queue.isEmpty()) {
            String id = queue.poll();
            Path f = GUIDE.resolve(id + ".md");
            if (!seen.add(id) || !Files.isRegularFile(f)) continue;
            boolean inFront = false, inSubs = false;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.trim().equals("---")) {
                    if (inFront) break;
                    inFront = true;
                    continue;
                }
                if (!inFront) continue;
                if (line.startsWith("sub-topics:")) {
                    inSubs = true;
                } else if (inSubs && line.trim().startsWith("- ")) {
                    queue.add(line.trim().substring(2).trim());
                } else if (!line.startsWith(" ")) {
                    inSubs = false;
                }
            }
        }
        return seen;
    }
}
