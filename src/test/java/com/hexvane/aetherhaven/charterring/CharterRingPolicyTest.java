package com.hexvane.aetherhaven.charterring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.charterring.CharterRingPolicy.Verdict;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class CharterRingPolicyTest {
    private static final Path DATA = Path.of("src/main/resources/" + CharterRingTuning.FILE);
    private static final Path ITEM = Path.of("src/main/resources/Server/Item/Items/Aetherhaven/Aetherhaven_Charter_Ring.json");
    private static final Path LANG = Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_charterring.lang");

    private static CharterRingTuning shipped() throws IOException {
        CharterRingTuning tuning = CharterRingTuning.parse(new StringReader(Files.readString(DATA, StandardCharsets.UTF_8)));
        assertNotNull(tuning);
        return tuning;
    }

    private static CharterRingPolicy.Decision decide(long now, Long readyAt, Long damage, CharterRingTuning t) {
        return CharterRingPolicy.decide(now, readyAt, damage, false, false, false, true, false, t);
    }

    @Test
    void shippedTuningMatchesTheDesign() throws IOException {
        CharterRingTuning t = shipped();
        assertEquals("Aetherhaven_Charter_Ring", t.itemId());
        assertEquals(300, t.cooldownSeconds());
        assertEquals(3, t.windUpSeconds());
        assertEquals(10, t.damageLockoutSeconds());
    }

    @Test
    void missingFieldsFallBackToDefaults() {
        CharterRingTuning t = CharterRingTuning.parse(new StringReader("{\"cooldownSeconds\": -4}"));
        assertNotNull(t);
        assertEquals(300, t.cooldownSeconds());
        assertEquals(3, t.windUpSeconds());
        assertEquals(10, t.damageLockoutSeconds());
        assertEquals(1.5, t.cancelMoveDistance());
        assertEquals("Teleport", t.arrivalParticle());
    }

    @Test
    void refusalsComeInAFixedOrder() throws IOException {
        CharterRingTuning t = shipped();
        assertEquals(Verdict.DEAD, CharterRingPolicy.decide(0, 9_999L, 0L, true, true, true, false, false, t).verdict());
        assertEquals(Verdict.PAGE_OPEN, CharterRingPolicy.decide(0, 9_999L, 0L, false, true, true, false, false, t).verdict());
        assertEquals(Verdict.BUSY, CharterRingPolicy.decide(0, 9_999L, 0L, false, false, true, false, false, t).verdict());
        assertEquals(Verdict.NO_TOWN, CharterRingPolicy.decide(0, 9_999L, 0L, false, false, false, false, false, t).verdict());
        assertEquals(Verdict.WRONG_WORLD, CharterRingPolicy.decide(0, 9_999L, 0L, false, false, false, false, true, t).verdict());
        assertEquals(Verdict.COOLDOWN, decide(0, 9_999L, 0L, t).verdict());
        assertEquals(Verdict.DAMAGED, decide(0, null, 0L, t).verdict());
        assertEquals(Verdict.OK, decide(0, null, null, t).verdict());
    }

    @Test
    void cooldownCountsDownAndRoundsUp() throws IOException {
        CharterRingTuning t = shipped();
        long used = 1_000_000L;
        long ready = CharterRingPolicy.readyAt(used, t);
        assertEquals(used + 300_000L, ready);
        CharterRingPolicy.Decision justAfter = decide(used + 1, ready, null, t);
        assertEquals(Verdict.COOLDOWN, justAfter.verdict());
        assertEquals(300, justAfter.secondsLeft());
        assertEquals(1, decide(ready - 1, ready, null, t).secondsLeft());
        assertTrue(decide(ready, ready, null, t).allowed());
        assertEquals(List.of(4L, 5L), List.of(CharterRingPolicy.minutesAndSeconds(245)[0], CharterRingPolicy.minutesAndSeconds(245)[1]));
    }

    @Test
    void aHitLocksTheRingForTenSeconds() throws IOException {
        CharterRingTuning t = shipped();
        long hit = 50_000L;
        assertEquals(10, decide(hit, null, hit, t).secondsLeft());
        assertEquals(Verdict.DAMAGED, decide(hit + 9_999L, null, hit, t).verdict());
        assertTrue(decide(hit + 10_000L, null, hit, t).allowed());
    }

    @Test
    void windUpBreaksOnMovementOrAHitAfterItStarted() throws IOException {
        CharterRingTuning t = shipped();
        assertFalse(CharterRingPolicy.windUpBroken(0, 64, 0, 1.0, 64, 0.5, 1_000L, null, t));
        assertTrue(CharterRingPolicy.windUpBroken(0, 64, 0, 2.0, 64, 0, 1_000L, null, t));
        assertTrue(CharterRingPolicy.windUpBroken(0, 64, 0, 0, 64, 0, 1_000L, 1_500L, t));
        assertFalse(CharterRingPolicy.windUpBroken(0, 64, 0, 0, 64, 0, 1_000L, 900L, t), "a hit before warming is the lockout's job");
        assertFalse(CharterRingPolicy.windUpStale(4_000L, 1_000L, t), "a normal wind-up is still warming");
        assertTrue(CharterRingPolicy.windUpStale(15_000L, 1_000L, t), "a lost wind-up must not leave the ring busy forever");
    }

    @Test
    void landingColumnsSurroundTheCharterNearestFirst() {
        List<CharterRingPolicy.Offset> columns = CharterRingPolicy.standCandidates(3);
        assertEquals(48, columns.size());
        Set<CharterRingPolicy.Offset> unique = new HashSet<>(columns);
        assertEquals(columns.size(), unique.size());
        assertFalse(unique.contains(new CharterRingPolicy.Offset(0, 0)), "never inside the charter itself");
        assertEquals(new CharterRingPolicy.Offset(1, 0), columns.getFirst());
        int last = 0;
        for (CharterRingPolicy.Offset o : columns) {
            int d = o.dx() * o.dx() + o.dz() * o.dz();
            assertTrue(d >= last);
            last = d;
        }
        double[] fallback = CharterRingPolicy.fallbackStand(10, 64, -3);
        assertEquals(12.5, fallback[0]);
        assertEquals(64.0, fallback[1]);
        assertEquals(-2.5, fallback[2]);
        assertTrue(CharterRingPolicy.standNearCharter(66, 64, 3));
        assertFalse(CharterRingPolicy.standNearCharter(Integer.MIN_VALUE, 64, 3));
        assertFalse(CharterRingPolicy.standNearCharter(70, 64, 3));
    }

    @Test
    void anUncheckedFallbackLandingIsLookedAtAgainOnArrival() {
        // Unreadable, blocked or a different height: look again while the player still stands there.
        assertTrue(CharterRingPolicy.recheckFallbackLanding(0.0, Integer.MIN_VALUE, 64));
        assertTrue(CharterRingPolicy.recheckFallbackLanding(0.5, 65, 64));
        assertTrue(CharterRingPolicy.recheckFallbackLanding(0.5, 61, 64));
        // The fallback column is a clear stand at the charter's height: leave the player alone.
        assertFalse(CharterRingPolicy.recheckFallbackLanding(0.0, 64, 64));
        // The player already walked away from the landing spot: never pull them back.
        assertFalse(CharterRingPolicy.recheckFallbackLanding(4.0, Integer.MIN_VALUE, 64));
        assertFalse(CharterRingPolicy.recheckFallbackLanding(100.0, 65, 64));
    }

    @Test
    void aCancelledWindUpRestsBrieflyWithoutShorteningALongerWait() {
        long now = 1_000_000L;
        assertEquals(now + CharterRingPolicy.CANCEL_REST_MS, CharterRingPolicy.readyAfterCancel(now, null));
        assertEquals(now + CharterRingPolicy.CANCEL_REST_MS, CharterRingPolicy.readyAfterCancel(now, now - 5_000L));
        assertEquals(now + 60_000L, CharterRingPolicy.readyAfterCancel(now, now + 60_000L));
        CharterRingTuning t = CharterRingTuning.parse(new StringReader("{}"));
        assertNotNull(t);
        CharterRingPolicy.Decision d = decide(now + 1_000L, CharterRingPolicy.readyAfterCancel(now, null), null, t);
        assertEquals(Verdict.COOLDOWN, d.verdict());
        assertEquals(9L, d.secondsLeft());
    }

    @Test
    void itemIsCraftedAtThePlanningDeskInFivesAndPromptsItsOnlyInput() throws IOException {
        JsonObject item = JsonParser.parseString(Files.readString(ITEM, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject recipe = item.getAsJsonObject("Recipe");
        assertEquals("Aetherhaven_TownPlanningDesk",
            recipe.getAsJsonArray("BenchRequirement").get(0).getAsJsonObject().get("Id").getAsString());
        var inputs = recipe.getAsJsonArray("Input");
        assertEquals("Ingredient_Bar_Gold", inputs.get(0).getAsJsonObject().get("ItemId").getAsString());
        assertEquals(0, inputs.get(0).getAsJsonObject().get("Quantity").getAsInt() % 5);
        assertTrue(inputs.get(1).getAsJsonObject().get("ItemId").getAsString().startsWith("Rock_Gem_"));
        assertEquals(1, inputs.get(1).getAsJsonObject().get("Quantity").getAsInt());
        JsonObject interactions = item.getAsJsonObject("Interactions");
        assertEquals(Set.of("Secondary"), interactions.keySet());
        assertEquals(CharterRingUseInteraction.TYPE, interactions.getAsJsonObject("Secondary")
            .getAsJsonArray("Interactions").get(0).getAsJsonObject().get("Type").getAsString());
        assertFalse(item.get("Categories").toString().contains("Items.Weapons"));
    }

    @Test
    void everyMessageTheRingSendsHasEnglishText() throws IOException {
        String lang = Files.readString(LANG, StandardCharsets.UTF_8);
        for (String key : List.of("msg.noTown", "msg.wrongWorld", "msg.cooldown", "msg.damaged", "msg.busy", "msg.dead",
            "msg.pageOpen", "msg.windUp", "msg.cancelMoved", "msg.cancelDamaged", "msg.cancelGone", "toast.arrived",
            "items.Aetherhaven_Charter_Ring.name", "items.Aetherhaven_Charter_Ring.description")) {
            assertTrue(lang.contains("\n" + key + " =") || lang.startsWith(key + " ="), key);
        }
        assertTrue(lang.contains("{minutes}") && lang.contains("{seconds}") && lang.contains("{town}"));
    }
}
