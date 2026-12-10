package com.hexvane.aetherhaven.stables;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class StablesPolicyTest {
    private static final Path RESOURCES = Path.of("src/main/resources");

    @Test
    void theTownSaleCountSurvivesASave() {
        TownStables stables = new TownStables();
        UUID rider = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertEquals(1, stables.recordHorse(rider));
        Gson gson = new Gson();
        TownStables restored = gson.fromJson(gson.toJson(stables), TownStables.class);
        assertEquals(1, restored.horsesBought(rider));
        assertEquals(0, restored.horsesBought(other));
        assertEquals(1, restored.totalHorses());
        // A town saved before the stables existed has no field at all.
        TownStables old = gson.fromJson("{}", TownStables.class);
        assertEquals(0, old.horsesBought(rider));
        assertEquals(0, old.totalHorses());
    }

    @Test
    void refusalsComeInTheOrderAPlayerShouldHearThem() {
        assertEquals(StablesPolicy.Refusal.NO_STABLES, StablesPolicy.check(false, true, false, false));
        assertEquals(StablesPolicy.Refusal.HERD_FULL, StablesPolicy.check(true, true, false, false));
        assertEquals(StablesPolicy.Refusal.PADDOCK_NOT_LOADED, StablesPolicy.check(true, false, false, false));
        assertEquals(StablesPolicy.Refusal.NOT_ENOUGH_GOLD, StablesPolicy.check(true, false, true, false));
        assertEquals(StablesPolicy.Refusal.NONE, StablesPolicy.check(true, false, true, true));
    }

    @Test
    void everyMessageTheSaleSendsHasEnglishTextAndThePriceInTheDialogueMatches() throws Exception {
        String sale = Files.readString(RESOURCES.resolve("Server/Languages/en-US/aetherhaven_stables.lang"));
        for (StablesPolicy.Refusal refusal : StablesPolicy.Refusal.values()) {
            String key = StablesPolicy.messageKey(refusal).substring("aetherhaven_stables.".length());
            assertTrue(sale.lines().anyMatch(line -> line.startsWith(key + "=")), "missing line " + key);
        }
        assertTrue(sale.lines().anyMatch(line -> line.startsWith("buy.failed=")));
        assertTrue(sale.lines().anyMatch(line -> line.startsWith("buy.doneBeside=")));
        String villager = Files.readString(RESOURCES.resolve("Server/Languages/en-US/aetherhaven_stablemaster.lang"));
        long price = JsonParser.parseString(Files.readString(RESOURCES.resolve("Server/Aetherhaven/Mounts/horse.json")))
            .getAsJsonObject().get("PriceGold").getAsLong();
        assertEquals(0, price % 5, "prices are multiples of five");
        assertTrue(villager.contains("(" + price + " gold)"), "the dialogue choice must show the real price");
        assertTrue(sale.contains("costs " + price + " gold"), "the refusal must show the real price");
    }

    @Test
    void thePaddockSpotIsInsideTheBuildingBoundsAndTheDialogueSellsThroughTheRegisteredAction() throws Exception {
        JsonObject building = JsonParser.parseString(
            Files.readString(RESOURCES.resolve("Server/Aetherhaven/Buildings/plot_stables.json"))).getAsJsonObject();
        var min = building.getAsJsonObject("boundsLocal").getAsJsonArray("min");
        var max = building.getAsJsonObject("boundsLocal").getAsJsonArray("max");
        int[] spot = { StablesPolicy.PADDOCK_LOCAL_X, StablesPolicy.PADDOCK_LOCAL_Y, StablesPolicy.PADDOCK_LOCAL_Z };
        for (int axis = 0; axis < 3; axis++) {
            assertTrue(spot[axis] > min.get(axis).getAsInt() && spot[axis] < max.get(axis).getAsInt(), "axis " + axis);
        }
        String dialogue = Files.readString(RESOURCES.resolve("Server/Aetherhaven/Dialogue/aetherhaven_stablemaster.json"));
        assertTrue(dialogue.contains("\"type\": \"" + StablesBootstrap.DIALOGUE_BUY + "\""));
        // The paddock spot has the clear three by three, four high, that the barn asks of a pen, in the shipped prefab.
        JsonObject prefab = JsonParser.parseString(
            Files.readString(RESOURCES.resolve("Server/Prefabs/Stables.prefab.json"))).getAsJsonObject();
        for (var element : prefab.getAsJsonArray("blocks")) {
            JsonObject block = element.getAsJsonObject();
            if (Math.abs(block.get("x").getAsInt() - spot[0]) <= 1 && Math.abs(block.get("z").getAsInt() - spot[2]) <= 1) {
                int y = block.get("y").getAsInt();
                if (y >= 0 && y <= 3) {
                    assertEquals("Empty", block.get("name").getAsString(), "paddock cell at y " + y);
                }
            }
        }
    }

    @Test
    void aNewHorseGetsANameNoneOfTheOthersHas() {
        assertEquals(3, StablesPolicy.pickName(java.util.List.of(), 3));
        assertEquals(5, StablesPolicy.pickName(java.util.List.of(3, 4), 3));
        assertEquals(0, StablesPolicy.pickName(java.util.List.of(StablesPolicy.NAME_COUNT - 1), StablesPolicy.NAME_COUNT - 1));
    }
}
