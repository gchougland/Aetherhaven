package com.hexvane.aetherhaven.lockpick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** What a broken pick costs: a Fine pick turns into a plain one, so it lasts two breaks; the puzzle is untouched. */
@Tag("curiosities")
class LockpickSpendTest {
    private static final Path ITEMS = Path.of("src/main/resources/Server/Item/Items/Aetherhaven");

    @Test
    void aFinePickThatBreaksBecomesAPlainPick() {
        assertEquals(new LockpickSpend.Change(1, 0, 1), LockpickSpend.onBreak(0, 1));
        assertEquals(new LockpickSpend.Change(1, 0, 1), LockpickSpend.onBreak(4, 2), "Fine picks are spent first");
    }

    @Test
    void withNoFinePickAPlainOneIsUsedUp() {
        assertEquals(new LockpickSpend.Change(0, 1, 0), LockpickSpend.onBreak(3, 0));
        assertEquals(LockpickSpend.Change.NONE, LockpickSpend.onBreak(0, 0));
    }

    @Test
    void oneFinePickLastsTwoBreaks() {
        int plain = 0;
        int fine = 1;
        int breaks = 0;
        while (LockpickSpend.usable(plain, fine) > 0) {
            LockpickSpend.Change c = LockpickSpend.onBreak(plain, fine);
            fine -= c.fineTaken();
            plain += c.plainGiven() - c.plainTaken();
            breaks++;
        }
        assertEquals(2, breaks);
    }

    @Test
    void bothKindsCountAsPicksToWorkALockWith() {
        assertEquals(3, LockpickSpend.usable(1, 2));
        assertEquals(0, LockpickSpend.usable(0, 0));
    }

    @Test
    void theFinePickIsLearnedNotKnownAndKaelTeachesItAtFifty() throws IOException {
        JsonObject fine = JsonParser.parseString(Files.readString(ITEMS.resolve(LockpickSpend.FINE_ITEM + ".json"))).getAsJsonObject();
        JsonObject recipe = fine.getAsJsonObject("Recipe");
        assertTrue(recipe.get("KnowledgeRequired").getAsBoolean());
        assertEquals(2, recipe.get("OutputQuantity").getAsInt());
        assertEquals("Ingredient_Bar_Cobalt", recipe.getAsJsonArray("Input").get(0).getAsJsonObject().get("ItemId").getAsString());
        assertEquals("Ingredient_Leather_Medium", recipe.getAsJsonArray("Input").get(1).getAsJsonObject().get("ItemId").getAsString());
        assertFalse(fine.get("Model").getAsString().equals("Items/Aetherhaven/Lockpick/Lockpick.blockymodel"), "its own model");
        String kael = Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Villagers/Aetherhaven_Monster_Hunter.json"));
        assertTrue(kael.contains("\"learnRecipeItemId\": \"" + LockpickSpend.FINE_ITEM + "\""));
        String dialogue = Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Dialogue/aetherhaven_monster_hunter.json"));
        assertTrue(dialogue.contains("\"rep_reward_50_lockpick\""));
    }
}
