package com.hexvane.aetherhaven.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Hook 9: one warning per file naming item ids that are not loaded; nothing else changes. */
class MissingItemIdWarningsTest {
    private static final Set<String> ITEMS = Set.of("Aetherhaven_Gold_Coin", "CozyBugs_Glass_Jar");

    @Test
    void questRewardsNameTheirItemAndRecipeIds() {
        String quests = """
            [ {"id":"q1","rewards":[{"kind":"item","itemId":"Aetherhaven_Gold_Coin","count":3},
                                    {"kind":"item","itemId":"CozyBugs_Moth_Lamp"},
                                    {"kind":"reputation","amount":5},
                                    {"kind":"learn_recipe","recipeItemId":"CozyBugs_Light_Sheet"}]},
              {"id":"q2","rewards":[{"kind":"item","itemId":"CozyBugs_Moth_Lamp"}]} ]
            """;
        var f = MissingItemIdWarnings.finding("quest rewards", "pack:q.json", quests, MissingItemIdWarnings::questRewardItemIds, ITEMS::contains);
        assertEquals(List.of("CozyBugs_Moth_Lamp", "CozyBugs_Light_Sheet"), f.missing(), "each id once per file");
        assertEquals("Item ids that do not exist in quest rewards pack:q.json: [CozyBugs_Moth_Lamp, CozyBugs_Light_Sheet]", f.line());
    }

    @Test
    void lootRowsAndPriceKeysAreChecked() {
        var loot = MissingItemIdWarnings.finding("shop loot", "l.json",
            "{\"entries\":[{\"itemId\":\"CozyBugs_Glass_Jar\"},{\"itemId\":\"CozyBugs_Net_Silk\"}]}", MissingItemIdWarnings::lootItemIds, ITEMS::contains);
        assertEquals(List.of("CozyBugs_Net_Silk"), loot.missing());
        var prices = MissingItemIdWarnings.finding("shop prices", "p.json",
            "{\"catalogRevision\":1,\"prices\":{\"Aetherhaven_Gold_Coin\":1,\"CozyBugs_Jar_Nothing\":{\"gold\":4}}}", MissingItemIdWarnings::priceItemIds, ITEMS::contains);
        assertEquals(List.of("CozyBugs_Jar_Nothing"), prices.missing());
    }

    @Test
    void aCleanOrUnreadableFileGivesNoLine() {
        assertNull(MissingItemIdWarnings.finding("shop loot", "ok.json", "{\"entries\":[{\"itemId\":\"CozyBugs_Glass_Jar\"}]}",
            MissingItemIdWarnings::lootItemIds, ITEMS::contains));
        assertNull(MissingItemIdWarnings.finding("shop loot", "bad.json", "{not json", MissingItemIdWarnings::lootItemIds, ITEMS::contains));
        assertNull(MissingItemIdWarnings.finding("shop loot", "none.json", null, MissingItemIdWarnings::lootItemIds, ITEMS::contains));
    }

    @Test
    void offAServerNothingIsCheckedSoNothingIsReportedMissing() {
        assertTrue(MissingItemIdWarnings.warnAll(null).isEmpty());
    }
}
