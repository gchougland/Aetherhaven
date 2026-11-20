package com.hexvane.aetherhaven.lots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.territory.TownTerritoryGuard;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownRecord;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.UUID;
import org.joml.Vector3i;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The hook the territory systems really call, on a real town record, and the Lot Sign's files. */
@Tag("curiosities")
class LotTerritoryHookTest {
    private static final UUID HOLDER = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-000000000012");

    /** A sold nine by nine lot at x 11..19, z 6..14, y 67..82, and a building plot at x 30..40, z 0..10. */
    private static TownRecord town() {
        TownRecord town = new TownRecord();
        Lot lot = new Lot(10, 70, 10, 3);
        lot.setOffer(Lot.OFFER_SALE);
        town.getLots().put(lot);
        assertTrue(LotRules.take(lot, HOLDER, "Holder", -719_100L));
        town.addPlotInstance(new PlotInstance(
            UUID.fromString("00000000-0000-4000-8000-0000000000aa"), "plot_inn", PlotInstanceState.COMPLETE,
            new PlotFootprintRecord(30, 60, 0, 40, 90, 10), 29, 70, 5, 0L));
        return town;
    }

    @Test
    void theHookOpensOnlyTheHoldersOwnBox() {
        TownRecord town = town();
        assertTrue(TownTerritoryGuard.lotHolderMayEdit(town, HOLDER, 11, 67, 6, true));
        assertTrue(TownTerritoryGuard.lotHolderMayEdit(town, HOLDER, 19, 82, 14, true));
        for (int[] c : new int[][] {{10, 70, 10}, {20, 70, 10}, {15, 70, 5}, {15, 70, 15}, {15, 66, 10}, {15, 83, 10}}) {
            assertFalse(
                TownTerritoryGuard.lotHolderMayEdit(town, HOLDER, c[0], c[1], c[2], true),
                c[0] + "," + c[1] + "," + c[2]);
        }
        assertFalse(TownTerritoryGuard.lotHolderMayEdit(town, OTHER, 15, 70, 10, true));
        assertFalse(TownTerritoryGuard.lotHolderMayEdit(town, HOLDER, 15, 70, 10, false), "feature switched off");
    }

    @Test
    void theHookNeverTakesAwayWhatTheTownAllowed() {
        TownRecord town = town();
        assertTrue(TownTerritoryGuard.allowsWithLots(true, town, OTHER, new Vector3i(15, 70, 10)));
        assertTrue(TownTerritoryGuard.allowsWithLots(true, town, OTHER, new Vector3i(100, 70, 100)));
        assertTrue(TownTerritoryGuard.allowsWithLots(true, new TownRecord(), OTHER, new Vector3i(0, 0, 0)));
    }

    @Test
    void aTownWithoutLotsAnswersAsBefore() {
        TownRecord plain = new TownRecord();
        assertFalse(TownTerritoryGuard.allowsWithLots(false, plain, HOLDER, new Vector3i(15, 70, 10)));
        assertEquals(null, plain.peekLots(), "asking must not create lot state on a town that has none");
    }

    @Test
    void aPlotPlacedOverALotStaysClosedToTheHolder() {
        TownRecord town = town();
        // Put a second, held lot where the building plot stands, as if the plot were placed after the sale.
        Lot under = new Lot(29, 70, 5, 3);
        under.setOffer(Lot.OFFER_SALE);
        town.getLots().put(under);
        assertTrue(LotRules.take(under, HOLDER, "Holder", -719_100L));
        assertTrue(under.box().contains(34, 70, 5));
        assertTrue(TownTerritoryGuard.columnInsideAnyPlot(town, 34, 5));
        assertFalse(TownTerritoryGuard.lotHolderMayEdit(town, HOLDER, 34, 70, 5, true));
    }

    @Test
    void theCharterStaysClosedToAHolderEvenInsideTheirLot() {
        TownRecord town = town();
        town.setCharterPosition(15, 70, 10);
        assertFalse(TownTerritoryGuard.lotHolderMayEdit(town, HOLDER, 15, 70, 10, true));
        assertFalse(TownTerritoryGuard.lotHolderMayEdit(town, HOLDER, 16, 71, 11, true));
        assertTrue(TownTerritoryGuard.lotHolderMayEdit(town, HOLDER, 18, 70, 10, true));
        Lot around = new Lot(10, 70, 10, 3);
        assertTrue(
            LotRules.validate(new TownLots(), around, (x, z) -> true, com.hexvane.aetherhaven.lots.LotsService.plotBoxes(town))
                == LotRules.Problem.OVERLAPS_PLOT,
            "a new lot may not be drawn around the charter");
    }

    @Test
    void theLotSignShipsWithItsNameHintAndPage() throws IOException {
        JsonObject item;
        try (InputStream in = resource("Server/Item/Items/Aetherhaven/" + LotsConstants.LOT_SIGN_ITEM_ID + ".json")) {
            item = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        JsonObject block = item.getAsJsonObject("BlockType");
        String page = block.getAsJsonObject("Interactions").getAsJsonObject("Use").getAsJsonArray("Interactions")
            .get(0).getAsJsonObject().getAsJsonObject("Page").get("Id").getAsString();
        assertEquals(LotsConstants.PAGE_LOT_SIGN, page);
        item.getAsJsonObject("Recipe").getAsJsonArray("Input").forEach(input ->
            assertEquals(0, input.getAsJsonObject().get("Quantity").getAsInt() % 5, input.toString()));

        Properties lang = new Properties();
        try (InputStream in = resource("Server/Languages/en-US/aetherhaven_lots.lang")) {
            lang.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        String hintKey = block.get("InteractionHint").getAsString();
        assertTrue(hintKey.startsWith("aetherhaven_lots."));
        assertTrue(lang.getProperty(hintKey.substring("aetherhaven_lots.".length()), "").contains("{key}"));
        for (String key : new String[] {
            item.getAsJsonObject("TranslationProperties").get("Name").getAsString(),
            item.getAsJsonObject("TranslationProperties").get("Description").getAsString(),
            LotsConstants.KEY_NOT_IN_TOWN, LotsConstants.KEY_SIGN_HELD, LotsConstants.KEY_SIGN_NOT_YOURS,
            LotsConstants.KEY_RENT_PAID, LotsConstants.KEY_RENT_MISSED, LotsConstants.KEY_RENT_RETURNED,
            LotsConstants.KEY_EVICTED, LotsConstants.LOG_SOLD, LotsConstants.LOG_RENTED, LotsConstants.LOG_RENT_PAID,
            LotsConstants.LOG_RETURNED, LotsConstants.LOG_LAPSED, LotsConstants.LOG_EVICTED
        }) {
            assertTrue(key.startsWith("aetherhaven_lots."), key);
            assertNotNull(lang.getProperty(key.substring("aetherhaven_lots.".length())), key);
        }
    }

    private static InputStream resource(String path) {
        InputStream in = LotTerritoryHookTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(in, path);
        return in;
    }
}
