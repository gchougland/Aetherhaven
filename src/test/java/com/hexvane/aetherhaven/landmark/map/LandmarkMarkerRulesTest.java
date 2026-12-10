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

    // ----------------------------------------------------------------------------------------------------------
    // Loaded range is the viewer's own, not "some chunk in memory" (owner's report 2026-12-05: a question mark on the
    // compass far away, nothing there, and it went as he walked up).

    /** A viewer standing at x, z who has exactly these chunk columns loaded (as their ChunkTracker would say). */
    @Nonnull
    private Viewer viewerTracking(@Nonnull Set<UUID> known, @Nonnull List<Site> sites, double x, double z, @Nonnull Set<Long> columns) {
        return new Viewer(known, Set.of(myTown), x, z, Set.of(), LandmarkMarkerRules.inLoadedRange(sites, columns::contains));
    }

    private static long column(double x, double z) {
        return com.hypixel.hytale.math.util.ChunkUtil.indexChunkFromBlock((int) Math.floor(x), (int) Math.floor(z));
    }

    @Test
    void aChunkInMemoryButNotSentToTheViewerShowsNoMarker() {
        // The world map held the ruin's chunk for a moment to draw a tile: in memory, so the site says loaded, but
        // the player is 800 blocks away and was never sent that chunk. Before the fix this showed a question mark.
        UUID unentered = UUID.randomUUID();
        UUID entered = UUID.randomUUID();
        List<Site> sites = List.of(site(unentered, LandmarkState.WILD, null, 800, 0), site(entered, LandmarkState.CLEARED, null, -800, 0));
        Viewer v = viewerTracking(Set.of(entered), sites, 0, 0, Set.of(column(0, 0)));
        assertNull(LandmarkMarkerRules.choose(sites.get(0), v));
        assertNull(LandmarkMarkerRules.choose(sites.get(1), v));
        assertTrue(LandmarkMarkerRules.chooseAll(sites, v).isEmpty());
    }

    @Test
    void theMarkerAppearsOnceTheViewerHasTheChunkAndStaysAsTheyWalkUp() {
        UUID id = UUID.randomUUID();
        Site ruin = site(id, LandmarkState.WILD, null, 300.5, 40.5);
        List<Site> sites = List.of(ruin);
        Set<Long> columns = new java.util.HashSet<>();
        // Far away and not yet sent: nothing.
        assertNull(LandmarkMarkerRules.choose(ruin, viewerTracking(Set.of(), sites, 0, 0, columns)));
        // The player's own range reaches it: the question mark, and it stays at every step closer.
        columns.add(column(300.5, 40.5));
        for (double x = 0; x <= 300; x += 25) {
            Choice c = LandmarkMarkerRules.choose(ruin, viewerTracking(Set.of(), sites, x, 40, columns));
            assertNotNull(c, "missing at x=" + x);
            assertEquals(LandmarkMarkerRules.ICON_UNKNOWN, c.image());
        }
        // Stepping inside turns it into the ruin icon in place, never a gap.
        Choice inside = LandmarkMarkerRules.choose(ruin, viewerTracking(Set.of(id), sites, 300, 40, columns));
        assertEquals(KNOWN, inside.image());
        assertEquals(LandmarkMarkerRules.markerId(id), inside.markerId());
    }

    @Test
    void aChunkTheViewerHasButTheWorldUnloadedShowsNothing() {
        UUID id = UUID.randomUUID();
        Site gone = new Site(id, NAME, KNOWN, CLEARED, LandmarkState.WILD, null, false, true, false, 10, 70, 10);
        Viewer v = viewerTracking(Set.of(), List.of(gone), 0, 0, Set.of(column(10, 10)));
        assertNull(LandmarkMarkerRules.choose(gone, v));
    }

    @Test
    void ownOutpostsAndQuestTargetsStillShowOutsideTheViewersRange() {
        UUID own = UUID.randomUUID();
        UUID quest = UUID.randomUUID();
        List<Site> sites = List.of(
            new Site(own, NAME, KNOWN, CLEARED, LandmarkState.CLAIMED, myTown, false, true, false, 5000, 70, 0),
            new Site(quest, NAME, KNOWN, CLEARED, LandmarkState.WILD, null, false, true, false, -5000, 70, 0));
        Viewer v = new Viewer(Set.of(), Set.of(myTown), 0, 0, Set.of(quest), Set.of());
        assertEquals(LandmarkMarkerRules.ICON_OUTPOST, LandmarkMarkerRules.choose(sites.get(0), v).image());
        assertEquals(LandmarkMarkerRules.ICON_QUEST, LandmarkMarkerRules.choose(sites.get(1), v).image());
    }

    @Test
    void inLoadedRangeUsesTheMarkerPositionsChunkColumn() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        // Either side of a chunk border (32 blocks), including negative coordinates.
        List<Site> sites = List.of(site(a, LandmarkState.WILD, null, -0.5, 31.9), site(b, LandmarkState.WILD, null, 0.5, 32.1));
        assertEquals(Set.of(a), LandmarkMarkerRules.inLoadedRange(sites, Set.of(column(-1, 31))::contains));
        assertEquals(Set.of(b), LandmarkMarkerRules.inLoadedRange(sites, Set.of(column(0, 32))::contains));
        assertTrue(LandmarkMarkerRules.inLoadedRange(sites, i -> false).isEmpty());
    }
}
