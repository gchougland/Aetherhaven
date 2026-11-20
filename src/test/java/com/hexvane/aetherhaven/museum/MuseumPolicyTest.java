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
}
