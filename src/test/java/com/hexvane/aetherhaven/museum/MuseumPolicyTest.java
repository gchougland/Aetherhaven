package com.hexvane.aetherhaven.museum;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class MuseumPolicyTest {
    private static final long DAY = -719162L;

    private static MuseumWing wing() {
        return new MuseumWing(
            "shells", 5, "name", "description", "Shell_A",
            List.of(new MuseumWing.Exhibit("Shell_A", "hint.a"), new MuseumWing.Exhibit("Shell_B", null), new MuseumWing.Exhibit("Shell_C", null)),
            List.of(
                new MuseumWing.Reward(3, 50, 5, List.of(new MuseumWing.RewardItem("Prize", 2))),
                new MuseumWing.Reward(1, 10, 0, null)
            )
        );
    }

    @Test
    void aTownShowsOneOfEachExhibitAndADuplicateIsRefused() {
        var wing = wing();
        var museum = new TownMuseum();
        assertEquals(MuseumPolicy.Refusal.NOT_AN_EXHIBIT, MuseumPolicy.check(museum, wing, "Pebble", 5));
        assertEquals(MuseumPolicy.Refusal.NOT_HELD, MuseumPolicy.check(museum, wing, "Shell_A", 0));
        assertEquals(MuseumPolicy.Refusal.NONE, MuseumPolicy.check(museum, wing, "Shell_A", 1));
        assertTrue(MuseumPolicy.record(museum, wing, "Shell_A", "Mira", "uuid-1", DAY));
        assertEquals(MuseumPolicy.Refusal.ALREADY_SHOWN, MuseumPolicy.check(museum, wing, "Shell_A", 3));
        assertFalse(MuseumPolicy.record(museum, wing, "Shell_A", "Tobin", "uuid-2", DAY + 1));
        assertFalse(MuseumPolicy.record(museum, wing, "Pebble", "Tobin", "uuid-2", DAY));

        var donation = museum.donation("shells", "Shell_A");
        assertNotNull(donation);
        assertEquals("Mira", donation.donor());
        assertEquals("uuid-1", donation.donorUuid());
        assertEquals(DAY, donation.day());
        assertEquals(1, MuseumPolicy.donatedCount(museum, wing));
        assertFalse(MuseumPolicy.complete(museum, wing));
    }

    @Test
    void aNegativeGameDayIsARealDayNotAnUnsetOne() {
        var wing = wing();
        var museum = new TownMuseum();
        MuseumPolicy.record(museum, wing, "Shell_A", "Mira", null, DAY);
        MuseumPolicy.record(museum, wing, "Shell_B", "Mira", null, null);
        assertEquals(DAY, museum.donation("shells", "Shell_A").day());
        assertNull(museum.donation("shells", "Shell_B").day());
    }

    @Test
    void rewardStepsAreSortedReachedInTurnAndPaidOnce() {
        var wing = wing();
        assertEquals(List.of(1, 3), wing.rewards().stream().map(MuseumWing.Reward::atCount).toList());
        var museum = new TownMuseum();
        assertTrue(MuseumPolicy.dueRewards(museum, wing).isEmpty());
        assertTrue(MuseumPolicy.dueRewards(null, wing).isEmpty());

        MuseumPolicy.record(museum, wing, "Shell_A", "Mira", null, DAY);
        var due = MuseumPolicy.dueRewards(museum, wing);
        assertEquals(1, due.size());
        assertEquals(10, due.getFirst().goldCoins());
        museum.wing("shells").markPaid(1);
        museum.wing("shells").markPaid(1);
        assertTrue(MuseumPolicy.dueRewards(museum, wing).isEmpty());
        assertEquals(1, museum.wing("shells").paidSteps().size());

        MuseumPolicy.record(museum, wing, "Shell_B", "Mira", null, DAY);
        assertTrue(MuseumPolicy.dueRewards(museum, wing).isEmpty());
        MuseumPolicy.record(museum, wing, "Shell_C", "Tobin", null, DAY);
        assertTrue(MuseumPolicy.complete(museum, wing));
        assertEquals(1f, MuseumPolicy.progress(museum, wing));
        due = MuseumPolicy.dueRewards(museum, wing);
        assertEquals(1, due.size());
        assertEquals(50, due.getFirst().goldCoins());
        assertEquals("Prize", due.getFirst().items().getFirst().itemId());
        museum.wing("shells").markPaid(3);
        assertTrue(MuseumPolicy.dueRewards(museum, wing).isEmpty());
    }

    @Test
    void aStepBeyondWhatTheWingCanShowHereIsReachedWhenTheWingIsFull() {
        var wing = wing().withExhibits(List.of(new MuseumWing.Exhibit("Shell_A", null), new MuseumWing.Exhibit("Shell_B", null)));
        var museum = new TownMuseum();
        MuseumPolicy.record(museum, wing, "Shell_A", "Mira", null, DAY);
        museum.wing("shells").markPaid(1);
        assertTrue(MuseumPolicy.dueRewards(museum, wing).isEmpty());
        MuseumPolicy.record(museum, wing, "Shell_B", "Mira", null, DAY);
        assertEquals(2, MuseumPolicy.neededFor(wing, wing.rewards().get(1)));
        assertEquals(1, MuseumPolicy.dueRewards(museum, wing).size());
    }

    @Test
    void donateEverythingOffersOnlyWhatIsCarriedAndStillMissing() {
        var wing = wing();
        var museum = new TownMuseum();
        MuseumPolicy.record(museum, wing, "Shell_A", "Mira", null, DAY);
        var offered = MuseumPolicy.donatable(museum, wing, id -> id.equals("Shell_C") ? 0 : 4);
        assertEquals(List.of("Shell_B"), offered.stream().map(MuseumWing.Exhibit::itemId).toList());
        assertEquals(1, MuseumPolicy.donatedTotal(museum, List.of(wing)));
    }

    @Test
    void aRecordOfAnItemTheWingNoLongerListsIsKeptButNotCounted() {
        var museum = new TownMuseum();
        MuseumPolicy.record(museum, wing(), "Shell_C", "Mira", null, DAY);
        var smaller = wing().withExhibits(List.of(new MuseumWing.Exhibit("Shell_A", null)));
        assertEquals(0, MuseumPolicy.donatedCount(museum, smaller));
        assertNotNull(museum.donation("shells", "Shell_C"));
    }

    @Test
    void theMuseumSurvivesASaveAndAnOldSaveLoadsEmpty() {
        var gson = new Gson();
        var wing = wing();
        var town = new TownRecord();
        assertNull(town.peekMuseum());
        MuseumPolicy.record(town.getMuseum(), wing, "Shell_A", "Mira", "uuid-1", DAY);
        MuseumPolicy.record(town.getMuseum(), wing, "Shell_B", "Tobin", null, null);
        town.getMuseum().wing("shells").markPaid(1);
        town.getMuseum().wing("shells").markCompleted();

        var loaded = gson.fromJson(gson.toJson(town), TownRecord.class).getMuseum();
        assertEquals(2, MuseumPolicy.donatedCount(loaded, wing));
        assertEquals("Mira", loaded.donation("shells", "Shell_A").donor());
        assertEquals(DAY, loaded.donation("shells", "Shell_A").day());
        assertNull(loaded.donation("shells", "Shell_B").day());
        assertTrue(loaded.wing("shells").paid(1));
        assertFalse(loaded.wing("shells").paid(3));
        assertTrue(loaded.wing("shells").completed());

        // A town saved before the Museum existed, and a museum saved with nothing in it.
        var old = gson.fromJson("{}", TownRecord.class);
        assertNull(old.peekMuseum());
        assertEquals(0, MuseumPolicy.donatedCount(old.getMuseum(), wing));
        var bare = gson.fromJson("{\"wings\":{\"shells\":{}}}", TownMuseum.class);
        assertEquals(0, MuseumPolicy.donatedCount(bare, wing));
        assertFalse(bare.wing("shells").paid(1));
        assertTrue(bare.wing("shells").donated().isEmpty());
        assertNull(bare.donation("shells", "Shell_A"));
        assertEquals("", gson.fromJson("{}", TownMuseum.Donation.class).donor());
    }

    @Test
    void theGivenStackIsSavedWithItsRecordAndAnOlderRecordHasNone() {
        var gson = new Gson();
        var wing = wing();
        var town = new TownRecord();
        String stack = "{\"Id\": \"Shell_A\", \"Quantity\": 1, \"Durability\": 7.0}";
        assertTrue(MuseumPolicy.record(town.getMuseum(), wing, "Shell_A", "Mira", "uuid-1", DAY, stack));
        assertTrue(MuseumPolicy.record(town.getMuseum(), wing, "Shell_B", "Mira", "uuid-1", DAY));
        var loaded = gson.fromJson(gson.toJson(town), TownRecord.class).getMuseum();
        assertEquals(stack, loaded.donation("shells", "Shell_A").stack());
        assertNull(loaded.donation("shells", "Shell_B").stack());
        // A second stack never replaces the first: the rule that refuses a duplicate holds whatever is offered with it.
        assertFalse(MuseumPolicy.record(loaded, wing, "Shell_A", "Tobin", "uuid-2", DAY, "{\"Id\": \"Shell_A\"}"));
        assertEquals(stack, loaded.donation("shells", "Shell_A").stack());
    }

    @Test
    void aFixtureKindFileIsReadOverItsConstantAndABadOneIsLeftOut() {
        // An art role's file for a core kind may name only what it adds: block, cells and way stay the constant's.
        var hanger = MuseumFixtureKinds.parse(new java.io.StringReader(
            "{\"schema\": 1, \"kind\": \"sword_hanger\", \"seats\": [{\"point\": [0, 0.3, 0.2]}], \"fallbackShow\": \"item\","
                + " \"fallbackSeats\": [[0, 0.2, 0.1]], \"pose\": {\"yaw\": 90, \"scale\": 0.9}, \"poseByFamily\": {\"Longsword\": {\"scale\": 0.7}},"
                + " \"accepts\": [\"Weapon_Sword_*\"], \"sound\": \"Aetherhaven_Museum_Place_Steel\"}"), "test");
        assertNotNull(hanger);
        assertEquals(MuseumFixtureKinds.SWORD_HANGER, hanger.block());
        assertEquals(2, hanger.cells().size());
        assertEquals("posed", hanger.show());
        assertEquals("item", hanger.fallbackShow());
        assertArrayEquals(new double[] {0, 0.3, 0.2}, hanger.seats().getFirst().point());
        assertArrayEquals(new double[] {0, 0.2, 0.1}, hanger.fallbackSeats().getFirst().point());
        assertEquals(90, hanger.poseFor("Sword").yaw());
        assertEquals(0.9, hanger.poseFor(null).scale());
        assertEquals(0.7, hanger.poseFor("Longsword").scale());
        assertEquals("Aetherhaven_Museum_Place_Steel", hanger.sound());
        // A pack's own kind needs its block; states and statesByItem are block ids by name.
        var peg = MuseumFixtureKinds.parse(new java.io.StringReader(
            "{\"kind\": \"pack_peg\", \"block\": \"Pack_Peg\", \"show\": \"stage\", \"states\": {\"full\": \"Pack_Peg_Full\"}, \"statesByItem\": {\"Pack_Hide\": \"Pack_Peg_Hide\"}}"), "test");
        assertNotNull(peg);
        assertTrue(peg.valid());
        assertEquals(List.of("Pack_Peg", "Pack_Peg_Full", "Pack_Peg_Hide"), peg.blocks());
        assertEquals(1, peg.seats().size());
        // Left out: a newer schema, a way that is not one of the eight, a new kind without a block, not an object.
        assertNull(MuseumFixtureKinds.parse(new java.io.StringReader("{\"schema\": 2, \"kind\": \"pack_peg\", \"block\": \"Pack_Peg\"}"), "test"));
        assertNull(MuseumFixtureKinds.parse(new java.io.StringReader("{\"kind\": \"pack_peg\", \"block\": \"Pack_Peg\", \"show\": \"hologram\"}"), "test"));
        assertNull(MuseumFixtureKinds.parse(new java.io.StringReader("{\"kind\": \"pack_peg\"}"), "test"));
        assertNull(MuseumFixtureKinds.parse(new java.io.StringReader("[]"), "test"));
    }

    @Test
    void aResidentBoardInksByQuartersAndIsAllInkedOnlyWhenTheHabitatIsFull() {
        assertEquals(0, com.hexvane.aetherhaven.museum.show.ShowStage.boardStep(0, 8));
        assertEquals(1, com.hexvane.aetherhaven.museum.show.ShowStage.boardStep(1, 8));
        assertEquals(2, com.hexvane.aetherhaven.museum.show.ShowStage.boardStep(4, 8));
        assertEquals(3, com.hexvane.aetherhaven.museum.show.ShowStage.boardStep(7, 8));
        assertEquals(4, com.hexvane.aetherhaven.museum.show.ShowStage.boardStep(8, 8));
        assertEquals(0, com.hexvane.aetherhaven.museum.show.ShowStage.boardStep(3, 0));
    }
}
