package com.hexvane.aetherhaven.critters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Hooks A1 (a shared swing with a catch bonus) and A2 (the Critter Net recipe gate). */
@Tag("curiosities")
class CritterAddonHooksTest {
    private static final CritterCatalog CATALOG = new CritterCatalog(List.of(new CritterCatalog.Entry("Frog_Green", "Critter_Frog", 0.5)));
    private static final CritterCatchPolicy.Target FROG =
        new CritterCatchPolicy.Target("Frog_Green", false, false, false, false, false, false, false);

    @Test
    void aSwingWithNoBonusIsTheNetsOwnSwing() {
        Random a = new Random(42);
        Random b = new Random(42);
        for (int i = 0; i < 500; i++) {
            assertEquals(CritterCatchPolicy.swing(CATALOG, FROG, a), CritterCatchPolicy.swing(CATALOG, FROG, b, 0.0));
        }
    }

    @Test
    void aBonusRaisesTheChanceButNeverCatchesProtectedCreatures() {
        assertEquals(CritterCatchPolicy.Outcome.CAUGHT, CritterCatchPolicy.swing(CATALOG, FROG, new FixedRandom(0.9), 0.5));
        assertEquals(CritterCatchPolicy.Outcome.ESCAPED, CritterCatchPolicy.swing(CATALOG, FROG, new FixedRandom(0.9), 0.0));
        CritterCatchPolicy.Target villagerFrog = new CritterCatchPolicy.Target("Frog_Green", true, false, false, false, false, false, false);
        assertEquals(CritterCatchPolicy.Outcome.PROTECTED, CritterCatchPolicy.swing(CATALOG, villagerFrog, new FixedRandom(0.0), 1.0));
    }

    @Test
    void theGateHidesTheRecipeOnlyWhenBugCatchingIsLoaded() {
        assertFalse(CritterNetRecipeGate.shouldHide(id -> false), "without the mod nothing is hidden");
        assertFalse(CritterNetRecipeGate.shouldHide(id -> !id.equals(CritterNetRecipeGate.BUG_CATCHING)));
        assertTrue(CritterNetRecipeGate.shouldHide(id -> id.equals(new PluginIdentifier("Hexvane", "CozyTalesBugCatching"))));
    }

    @Test
    void theGateNamesExactlyTheNetsOwnRecipe() throws Exception {
        Path item = Path.of("src/main/resources/Server/Item/Items/Aetherhaven/Aetherhaven_Critter_Net.json");
        JsonObject json = JsonParser.parseString(Files.readString(item, StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(json.has("Recipe"), "the net declares one recipe in its item file");
        assertTrue(CritterNetRecipeGate.isGatedRecipeId("Aetherhaven_Critter_Net_Recipe_Generated_0"));
        assertFalse(CritterNetRecipeGate.isGatedRecipeId("Aetherhaven_Critter_Jar_Recipe_Generated_0"));
        assertFalse(CritterNetRecipeGate.isGatedRecipeId(null));
    }

    /** A random source that always rolls the same number. */
    private static final class FixedRandom extends Random {
        private final double roll;

        FixedRandom(double roll) {
            this.roll = roll;
        }

        @Override
        public double nextDouble() {
            return roll;
        }
    }
}
