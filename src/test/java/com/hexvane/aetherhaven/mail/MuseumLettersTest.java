package com.hexvane.aetherhaven.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The Curator's museum letters can only arrive if each one answers an event the museum really posts: a Count step that
 * exists in {@code core_count.json}, or a wing that is in the catalogue. Nothing else would notice a letter that never
 * fires, so this test reads the shipped files.
 */
@Tag("curiosities")
class MuseumLettersTest {
    private static final Path LETTERS = Path.of("src/main/resources/Server/Aetherhaven/Mail/Letters");
    private static final Path MUSEUM = Path.of("src/main/resources/Server/Aetherhaven/Museum");

    @Test
    void everyMuseumLetterAnswersARealEventAndEveryStepAndWingHasOne() throws IOException {
        int steps = JsonParser.parseString(Files.readString(MUSEUM.resolve("SetPieces/core_count.json"), StandardCharsets.UTF_8))
            .getAsJsonObject().getAsJsonObject("when").getAsJsonArray("museumFraction").size();
        Set<String> wings = new TreeSet<>();
        try (Stream<Path> files = Files.list(MUSEUM.resolve("Wings"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject wing = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                int firm = 0;
                if (wing.has("exhibits")) {
                    for (JsonElement exhibit : wing.getAsJsonArray("exhibits")) {
                        JsonObject e = exhibit.getAsJsonObject();
                        if (!(e.has("pending") && e.get("pending").getAsBoolean())) {
                            firm++;
                        }
                    }
                }
                if (firm > 0) {
                    wings.add(wing.get("id").getAsString());
                }
            }
        }
        Map<String, String> stepLetters = new TreeMap<>();
        Map<String, String> wingLetters = new TreeMap<>();
        int firstPiece = 0;
        try (Stream<Path> files = Files.list(LETTERS)) {
            for (Path file : files.filter(p -> p.getFileName().toString().startsWith("museum_")).toList()) {
                MailLetter letter = new Gson().fromJson(Files.readString(file, StandardCharsets.UTF_8), MailLetter.class);
                MailLetter.Trigger t = letter.trigger();
                assertEquals("Aetherhaven_Curator", letter.sender(), file + ": the Curator writes the museum's letters");
                assertEquals(MailPolicy.EVENT, t.type(), file.toString());
                assertTrue(letter.once(), file + ": a museum letter is sent once");
                assertFalse(letter.hasAttachments(), file + ": the museum pays its own rewards; letters enclose nothing");
                switch (t.event()) {
                    case CuriosityEvents.MUSEUM_DONATED -> {
                        assertTrue(t.match().isEmpty(), file.toString());
                        firstPiece++;
                    }
                    case CuriosityEvents.MUSEUM_COUNT_STEP -> {
                        assertEquals(Set.of("setPiece", "stage"), t.match().keySet(), file.toString());
                        assertEquals("core_count", t.match().get("setPiece"), file + ": only the Count's own piece has letters");
                        int stage = Integer.parseInt(t.match().get("stage"));
                        assertTrue(stage >= 1 && stage <= steps, file + ": core_count has stages 1 to " + steps);
                        assertEquals(null, stepLetters.put(t.match().get("stage"), letter.id()), file + ": one letter per step");
                    }
                    case CuriosityEvents.MUSEUM_WING_COMPLETED -> {
                        assertEquals(Set.of("wingId"), t.match().keySet(), file.toString());
                        String wing = t.match().get("wingId");
                        assertTrue(wings.contains(wing), file + ": no wing with exhibits is called " + wing);
                        assertEquals(null, wingLetters.put(wing, letter.id()), file + ": one letter per wing");
                    }
                    default -> throw new AssertionError(file + ": the museum never posts " + t.event());
                }
            }
        }
        assertEquals(1, firstPiece, "one letter for the first piece");
        assertEquals(steps, stepLetters.size(), "a letter for every Count step: " + stepLetters);
        assertEquals(wings, wingLetters.keySet(), "a letter for every wing that has exhibits");
    }
}
