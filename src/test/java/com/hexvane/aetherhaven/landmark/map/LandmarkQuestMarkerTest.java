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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** A landmark bound to an active quest shows the quest marker (design 14.6). */
@Tag("curiosities")
class LandmarkQuestMarkerTest {
    private static final String NAME = "aetherhaven_landmarks.type.quartzite_outpost_001.name";
    private final UUID myTown = UUID.randomUUID();

    private static Site site(UUID id, LandmarkState state, boolean loaded, boolean insideTown, double x) {
        return new Site(id, NAME, "Aetherhaven_Landmark_Ruin.png", "Aetherhaven_Landmark_Ruin_Cleared.png", state, null,
            insideTown, true, loaded, x, 70, 0);
    }

    @Test
    void aQuestTargetShowsTheQuestMarkerAtAnyDistanceLoadedOrNot() {
        UUID id = UUID.randomUUID();
        Viewer v = new Viewer(Set.of(), Set.of(myTown), 0, 0, Set.of(id));
        for (boolean loaded : new boolean[] {true, false}) {
            Choice c = LandmarkMarkerRules.choose(site(id, LandmarkState.WILD, loaded, false, 5000), v);
            assertNotNull(c, "loaded " + loaded);
            assertEquals(LandmarkMarkerRules.ICON_QUEST, c.image());
            assertEquals(Title.QUEST, c.title());
            assertTrue(c.always(), "sent with addIgnoreViewDistance");
            assertFalse(c.questionMark(), "never counted in the question mark cap");
        }
        // Without the quest the same unloaded, unknown landmark shows nothing.
        assertNull(LandmarkMarkerRules.choose(site(id, LandmarkState.WILD, false, false, 5000),
            new Viewer(Set.of(), Set.of(myTown), 0, 0)));
    }

    @Test
    void aQuestTargetInsideATownStillShowsNothing() {
        UUID id = UUID.randomUUID();
        assertNull(LandmarkMarkerRules.choose(site(id, LandmarkState.WILD, true, true, 10),
            new Viewer(Set.of(), Set.of(myTown), 0, 0, Set.of(id))));
    }

    @Test
    void questMarkersDoNotTakeQuestionMarkPlaces() {
        List<Site> sites = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            sites.add(site(UUID.randomUUID(), LandmarkState.WILD, true, false, 10 + i));
        }
        UUID target = UUID.randomUUID();
        sites.add(site(target, LandmarkState.WILD, true, false, 9000));
        List<Choice> sent = LandmarkMarkerRules.emit(
            LandmarkMarkerRules.chooseAll(sites, new Viewer(Set.of(), Set.of(myTown), 0, 0, Set.of(target))), c -> c.distanceSq() < 1e6);
        assertEquals(LandmarkMarkerRules.QUESTION_MARK_CAP + 1, sent.size());
        assertTrue(sent.stream().anyMatch(c -> c.landmarkId().equals(target) && c.title() == Title.QUEST));
    }

    @Test
    void theQuestIconShips() {
        assertTrue(Files.isRegularFile(Path.of("src/main/resources/Common/UI/WorldMap/MapMarkers/" + LandmarkMarkerRules.ICON_QUEST)));
    }
}
