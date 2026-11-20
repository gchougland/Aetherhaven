package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.hexvane.aetherhaven.museum.MuseumLedgerRules.StepState;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MuseumLedgerRulesTest {
    private static final List<Integer> NEEDED = List.of(3, 6, 9, 12);

    @Test
    void emptyWingShowsOnlyTheFirstStepAsNext() {
        assertEquals(List.of(StepState.NEXT, StepState.LATER, StepState.LATER, StepState.LATER),
            MuseumLedgerRules.stepStates(NEEDED, List.of(false, false, false, false), 0));
    }

    @Test
    void halfFilledWingShowsPaidThenNext() {
        assertEquals(List.of(StepState.PAID, StepState.PAID, StepState.NEXT, StepState.LATER),
            MuseumLedgerRules.stepStates(NEEDED, List.of(true, true, false, false), 6));
    }

    @Test
    void reachedButUnpaidStepIsReadyAndTheNextOneStillShows() {
        assertEquals(List.of(StepState.PAID, StepState.READY, StepState.NEXT, StepState.LATER),
            MuseumLedgerRules.stepStates(NEEDED, List.of(true, false, false, false), 7));
    }

    @Test
    void completedWingIsAllPaid() {
        assertEquals(List.of(StepState.PAID, StepState.PAID, StepState.PAID, StepState.PAID),
            MuseumLedgerRules.stepStates(NEEDED, List.of(true, true, true, true), 12));
    }

    @Test
    void everyLedgerTextHasEnglishAndTheBlockHintNamesTheKey() throws java.io.IOException {
        var lang = java.nio.file.Files.readAllLines(java.nio.file.Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_museum_ledger.lang"));
        var keys = new java.util.HashSet<String>();
        for (String line : lang) if (line.indexOf('=') > 0) keys.add(line.substring(0, line.indexOf('=')));
        String page = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/hexvane/aetherhaven/museum/MuseumPage.java"));
        var literal = java.util.regex.Pattern.compile("L \\+ \"([A-Za-z.]+)\"").matcher(page);
        int found = 0;
        while (literal.find()) {
            String key = literal.group(1);
            if (key.endsWith(".")) {
                // step. and tooltip. are completed with a step state's name.
                for (StepState state : StepState.values()) {
                    if (key.equals("step.") && state == StepState.LATER) continue;
                    String full = key + state.name().toLowerCase(java.util.Locale.ROOT);
                    org.junit.jupiter.api.Assertions.assertTrue(keys.contains(full), full);
                }
            } else {
                org.junit.jupiter.api.Assertions.assertTrue(keys.contains(key), key);
            }
            found++;
        }
        org.junit.jupiter.api.Assertions.assertTrue(found >= 15, "only " + found + " ledger keys found");
        org.junit.jupiter.api.Assertions.assertTrue(lang.stream().anyMatch(line -> line.startsWith("block.hint=") && line.contains("{key}")));
        org.junit.jupiter.api.Assertions.assertFalse(page.contains("donate("), "the ledger must not donate");
    }

    @Test
    void interiorWorldNameGivesItsTown() {
        UUID town = UUID.fromString("0f8e2a8c-3c1b-4f7e-9d5a-1b2c3d4e5f60");
        assertEquals(town, MuseumLedgerRules.townIdFromWorldName("instance-aetherhaven_museum-" + town));
        assertNull(MuseumLedgerRules.townIdFromWorldName("default"));
        assertNull(MuseumLedgerRules.townIdFromWorldName("instance-aetherhaven_museum-not-a-town"));
        assertNull(MuseumLedgerRules.townIdFromWorldName(null));
    }
}
