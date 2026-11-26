package com.hexvane.aetherhaven.landmark.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.map.LandmarkMarkerRules.Choice;
import com.hexvane.aetherhaven.landmark.map.LandmarkMarkerRules.Site;
import com.hexvane.aetherhaven.landmark.map.LandmarkMarkerRules.Title;
import com.hexvane.aetherhaven.landmark.map.LandmarkMarkerRules.Viewer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class LandmarkMarkerRulesTest {
    private static final String NAME = "aetherhaven_landmarks.type.quartzite_outpost_001.name";
    private static final String KNOWN = "Aetherhaven_Landmark_Ruin.png";
    private static final String CLEARED = "Aetherhaven_Landmark_Ruin_Cleared.png";
    private final UUID myTown = UUID.randomUUID();
    private final UUID otherTown = UUID.randomUUID();

    @Nonnull
    private static Site site(@Nonnull UUID id, @Nonnull LandmarkState state, @Nullable UUID claimedBy, double x, double z) {
        return new Site(id, NAME, KNOWN, CLEARED, state, claimedBy, false, true, true, x, 70, z);
    }

    @Nonnull
    private Viewer viewer(@Nonnull Set<UUID> known) {
        return new Viewer(known, Set.of(myTown), 0, 0);
    }

    @Test
    void notEnteredShowsTheQuestionMark() {
        UUID id = UUID.randomUUID();
        Choice c = LandmarkMarkerRules.choose(site(id, LandmarkState.WILD, null, 150, 0), viewer(Set.of()));
        assertNotNull(c);
        assertEquals(LandmarkMarkerRules.ICON_UNKNOWN, c.image());
        assertEquals(Title.UNKNOWN, c.title());
        assertTrue(c.questionMark());
        assertFalse(c.always());
        assertEquals("aetherhaven-landmark-" + id, c.markerId());
        // A cleared or abandoned place the viewer never entered is still a question mark.
        assertEquals(LandmarkMarkerRules.ICON_UNKNOWN,
            LandmarkMarkerRules.choose(site(id, LandmarkState.CLEARED, null, 0, 0), viewer(Set.of())).image());
        assertEquals(LandmarkMarkerRules.ICON_UNKNOWN,
            LandmarkMarkerRules.choose(site(id, LandmarkState.ABANDONED, null, 0, 0), viewer(Set.of())).image());
    }

    @Test
    void enteredShowsTheTypedIconWithTheName() {
        UUID id = UUID.randomUUID();
        Choice c = LandmarkMarkerRules.choose(site(id, LandmarkState.WILD, null, 10, 0), viewer(Set.of(id)));
        assertEquals(KNOWN, c.image());
        assertEquals(Title.NAME, c.title());
        assertEquals(NAME, c.nameKey());
        assertFalse(c.questionMark());
        assertFalse(c.always());
    }

    @Test
    void clearedAndAbandonedShowTheClearedIcon() {
        UUID id = UUID.randomUUID();
        Choice cleared = LandmarkMarkerRules.choose(site(id, LandmarkState.CLEARED, null, 0, 0), viewer(Set.of(id)));
        assertEquals(CLEARED, cleared.image());
        assertEquals(Title.CLEARED, cleared.title());
        Choice abandoned = LandmarkMarkerRules.choose(site(id, LandmarkState.ABANDONED, null, 0, 0), viewer(Set.of(id)));
        assertEquals(CLEARED, abandoned.image());
        assertEquals(Title.ABANDONED, abandoned.title());
        // The marker id never changes with the state, so the image swaps in place.
        assertEquals(cleared.markerId(), abandoned.markerId());
    }

    @Test
    void missingIconsFallBack() {
        UUID id = UUID.randomUUID();
        Site bare = new Site(id, NAME, null, null, LandmarkState.CLEARED, null, false, true, true, 0, 0, 0);
        assertEquals(LandmarkMarkerRules.ICON_RUIN, LandmarkMarkerRules.choose(bare, viewer(Set.of(id))).image());
        Site knownOnly = new Site(id, NAME, "Custom.png", null, LandmarkState.CLEARED, null, false, true, true, 0, 0, 0);
        assertEquals("Custom.png", LandmarkMarkerRules.choose(knownOnly, viewer(Set.of(id))).image());
    }

    @Test
    void ownOutpostAlwaysShowsEvenUnloadedAndUnentered() {
        UUID id = UUID.randomUUID();
        Site far = new Site(id, NAME, KNOWN, CLEARED, LandmarkState.CLAIMED, myTown, false, true, false, 5000, 70, 5000);
        Choice c = LandmarkMarkerRules.choose(far, viewer(Set.of()));
        assertNotNull(c);
        assertEquals(LandmarkMarkerRules.ICON_OUTPOST, c.image());
        assertEquals(Title.OWN_OUTPOST, c.title());
        assertTrue(c.always());
        assertFalse(c.questionMark());
    }

    @Test
    void anotherTownsOutpost() {
        UUID id = UUID.randomUUID();
        Site s = site(id, LandmarkState.CLAIMED, otherTown, 0, 0);
        Choice known = LandmarkMarkerRules.choose(s, viewer(Set.of(id)));
        assertEquals(LandmarkMarkerRules.ICON_OUTPOST, known.image());
        assertEquals(Title.OTHER_OUTPOST, known.title());
        assertEquals(otherTown, known.town());
        assertFalse(known.always());
        assertTrue(LandmarkMarkerRules.choose(s, viewer(Set.of())).questionMark());
    }

    @Test
    void insideTownUnknownTypeAndUnloadedShowNothing() {
        UUID id = UUID.randomUUID();
        Viewer v = viewer(Set.of(id));
        assertNull(LandmarkMarkerRules.choose(
            new Site(id, NAME, KNOWN, CLEARED, LandmarkState.WILD, null, true, true, true, 0, 0, 0), v));
        assertNull(LandmarkMarkerRules.choose(
            new Site(id, NAME, KNOWN, CLEARED, LandmarkState.WILD, null, false, false, true, 0, 0, 0), v));
        assertNull(LandmarkMarkerRules.choose(
            new Site(id, NAME, KNOWN, CLEARED, LandmarkState.WILD, null, false, true, false, 0, 0, 0), v));
        // Even the viewer's own claim is hidden once the place lies in town land.
        assertNull(LandmarkMarkerRules.choose(
            new Site(id, NAME, KNOWN, CLEARED, LandmarkState.CLAIMED, myTown, true, true, true, 0, 0, 0), v));
    }

    @Test
    void onlyTheSixNearestQuestionMarksInRangeAreSent() {
        List<Site> sites = new ArrayList<>();
        List<UUID> byDistance = new ArrayList<>();
        for (int i = 10; i >= 1; i--) { // added far to near, to prove the sort
            UUID id = UUID.randomUUID();
            sites.add(site(id, LandmarkState.WILD, null, i * 40, 0));
            byDistance.add(0, id);
        }
        UUID knownFar = UUID.randomUUID();
        sites.add(site(knownFar, LandmarkState.WILD, null, 900, 0));
        UUID own = UUID.randomUUID();
        sites.add(new Site(own, NAME, KNOWN, CLEARED, LandmarkState.CLAIMED, myTown, false, true, false, 9000, 70, 0));
        Viewer v = viewer(Set.of(knownFar));

        List<Choice> all = LandmarkMarkerRules.chooseAll(sites, v);
        assertEquals(12, all.size());
        List<Choice> sent = LandmarkMarkerRules.emit(all, c -> true);
        List<UUID> questionMarks = sent.stream().filter(Choice::questionMark).map(Choice::landmarkId).toList();
        assertEquals(byDistance.subList(0, 6), questionMarks);
        assertTrue(sent.stream().anyMatch(c -> c.landmarkId().equals(knownFar)), "known markers are not capped");
        assertTrue(sent.stream().anyMatch(c -> c.landmarkId().equals(own) && c.always()), "own outpost is always sent");

        // The second nearest is out of map range (it is filtered before the cap), so the seventh moves up.
        UUID skipped = byDistance.get(1);
        List<UUID> inRange = LandmarkMarkerRules.emit(all, c -> !c.landmarkId().equals(skipped)).stream()
            .filter(Choice::questionMark).map(Choice::landmarkId).toList();
        List<UUID> expected = new ArrayList<>(byDistance.subList(0, 7));
        expected.remove(skipped);
        assertEquals(expected, inRange);
    }

    @Test
    void ownOutpostsAreSentWhateverTheRange() {
        UUID own = UUID.randomUUID();
        List<Choice> all = LandmarkMarkerRules.chooseAll(
            List.of(new Site(own, NAME, KNOWN, CLEARED, LandmarkState.CLAIMED, myTown, false, true, true, 9000, 70, 0)),
            viewer(Set.of()));
        List<Choice> sent = LandmarkMarkerRules.emit(all, c -> false);
        assertEquals(1, sent.size());
        assertTrue(sent.get(0).always());
    }
}
