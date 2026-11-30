package com.hexvane.aetherhaven.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarkTestAccess;
import com.hexvane.aetherhaven.outpost.OutpostRecord;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownWorldFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Late binding of landmarks in quests (design 14.2) and the landmark objective kinds (14.4), on the shipped quest. */
@Tag("town")
final class QuestLandmarksTest {
    static final Path QUEST_FILE = Path.of("subplugin-assets/Quests/Server/Aetherhaven/Quests/Town/q_monster_hunter_old_stones.json");
    static final String QUEST = "q_monster_hunter_old_stones";

    private final Map<UUID, LandmarkRecord> world = new HashMap<>();

    static QuestDefinition shipped() throws Exception {
        JsonObject json = JsonParser.parseString(Files.readString(QUEST_FILE)).getAsJsonObject();
        return QuestCatalog.parse(new Gson(), json);
    }

    @BeforeEach
    void setUp() {
        LandmarkTestAccess.forceFeature(true);
        QuestLandmarks.setRecordsForTests((worldName, id) -> Optional.ofNullable(world.get(id)));
    }

    @AfterEach
    void tearDown() {
        LandmarkTestAccess.forceFeature(null);
        QuestLandmarks.setRecordsForTests(null);
    }

    private static TownRecord town() {
        TownRecord town = WorkplaceQuestFixture.emptyTown();
        return town;
    }

    private LandmarkRecord ruin(LandmarkState state) {
        LandmarkRecord r = LandmarkTestAccess.record("aetherhaven:quartzite_outpost_001", 300, -200, state);
        world.put(r.id(), r);
        return r;
    }

    @Test
    void theShippedQuestNamesOneRuinForEveryStep() throws Exception {
        QuestDefinition def = shipped();
        assertTrue(QuestLandmarks.usesLandmarks(def));
        assertEquals(Set.of("ruin"), QuestLandmarks.selectors(def).keySet());
        assertTrue(QuestLandmarks.selectors(def).get("ruin").hasCriteria(), "the first step says what kind of place");
        for (var o : def.objectivesOrEmpty()) {
            assertTrue(QuestObjectiveKinds.isKnown(o.kind()), o.kind());
            if (QuestObjectiveKinds.isLandmarkKind(o.kind())) {
                assertNull(QuestLandmarks.validate(def, o), o.id());
                assertEquals("ruin", QuestLandmarks.bindOf(o));
            }
        }
        assertNull(def.assignNpcRoleId(), "must not be taken for Kael's recruitment or housing quest");
        assertFalse(CoreVillagerHousing.isHousingFor(def, "Aetherhaven_Monster_Hunter"));
    }

    @Test
    void withNoMatchingLandmarkTheQuestIsNotOfferedAndCannotStart() throws Exception {
        QuestDefinition def = shipped();
        TownRecord town = town();
        assertFalse(QuestLandmarks.offerable(def, town, s -> Optional.empty()));
        assertFalse(QuestLandmarks.bindWith(def, town, s -> Optional.empty()));
        assertTrue(town.getQuestLandmarkBindings(QUEST).isEmpty(), "nothing is half bound");
    }

    @Test
    void withTheFeatureOffTheQuestIsNotAvailableAtAll() throws Exception {
        QuestDefinition def = shipped();
        UUID id = ruin(LandmarkState.WILD).id();
        LandmarkTestAccess.forceFeature(false);
        assertFalse(QuestAvailability.isEnabled(def));
        assertFalse(QuestLandmarks.offerable(def, town(), s -> Optional.of(id)));
        assertFalse(QuestLandmarks.bindWith(def, town(), s -> Optional.of(id)));
        LandmarkTestAccess.forceFeature(true);
        assertTrue(QuestAvailability.isEnabled(def));
    }

    @Test
    void aQuestWithoutLandmarksIsUntouched() {
        QuestDefinition plain = new Gson().fromJson(
            "{\"schemaVersion\":1,\"id\":\"plain\",\"objectives\":[{\"id\":\"t\",\"kind\":\"dialogue_turn_in\"}]}",
            QuestDefinition.class);
        assertFalse(QuestLandmarks.usesLandmarks(plain));
        LandmarkTestAccess.forceFeature(false);
        assertTrue(QuestAvailability.isEnabled(plain));
        assertTrue(QuestLandmarks.offerable(plain, town(), s -> Optional.empty()));
        assertTrue(QuestLandmarks.bindWith(plain, town(), s -> Optional.empty()));
    }

    @Test
    void aMatchBindsOneLandmarkThatSurvivesSaveAndLoad(@TempDir Path dir) throws Exception {
        QuestDefinition def = shipped();
        TownRecord town = town();
        UUID id = ruin(LandmarkState.WILD).id();
        assertTrue(QuestLandmarks.offerable(def, town, s -> Optional.of(id)));
        assertTrue(QuestLandmarks.bindWith(def, town, s -> Optional.of(id)));
        town.addActiveQuest(QUEST);
        assertEquals(Map.of("ruin", id), town.getQuestLandmarkBindings(QUEST));
        assertEquals(Set.of(id), QuestLandmarks.activeTargets(town));

        Path file = dir.resolve("towns.json");
        Files.write(file, TownWorldFile.toJsonBytes(List.of(town)));
        TownRecord loaded = TownWorldFile.readOrEmpty(file).getTowns().get(0);
        assertEquals(Map.of("ruin", id), loaded.getQuestLandmarkBindings(QUEST), "the bound id is saved with the town");
        assertEquals(Set.of(id), QuestLandmarks.activeTargets(loaded));

        // A second resolve keeps the landmark it already has, even if another would now be nearer.
        UUID other = ruin(LandmarkState.WILD).id();
        assertTrue(QuestLandmarks.bindWith(def, loaded, s -> Optional.of(other)));
        assertEquals(id, loaded.getQuestLandmarkBindings(QUEST).get("ruin"));
        assertTrue(QuestLandmarks.offerable(def, loaded, s -> Optional.empty()), "an active bound quest stays offered");
    }

    @Test
    void bindingsEndWithTheQuest() throws Exception {
        TownRecord town = town();
        UUID id = UUID.randomUUID();
        town.addActiveQuest(QUEST);
        town.setQuestLandmarkBinding(QUEST, "ruin", id);
        town.clearActiveQuest(QUEST);
        assertTrue(town.getQuestLandmarkBindings(QUEST).isEmpty(), "given up");
        town.addActiveQuest(QUEST);
        town.setQuestLandmarkBinding(QUEST, "ruin", id);
        town.completeQuest(QUEST);
        assertTrue(town.getQuestLandmarkBindings(QUEST).isEmpty(), "finished: the marker goes");
        assertTrue(QuestLandmarks.activeTargets(town).isEmpty());
    }

    @Test
    void enteringThenClearingWalksTheQuestToItsTurnIn() throws Exception {
        QuestDefinition def = shipped();
        TownRecord town = town();
        LandmarkRecord r = ruin(LandmarkState.WILD);
        assertTrue(QuestLandmarks.bindWith(def, town, s -> Optional.of(r.id())));
        town.addActiveQuest(QUEST);
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, QUEST);
        assertEquals("find", WorkplaceQuestFixture.current(def, town));

        // Another landmark's entry counts for nothing.
        assertFalse(QuestLandmarks.completeBound(def, town, QUEST, UUID.randomUUID(), Set.of(QuestObjectiveKinds.LANDMARK_ENTERED)));
        assertTrue(QuestLandmarks.completeBound(def, town, QUEST, r.id(), Set.of(QuestObjectiveKinds.LANDMARK_ENTERED)));
        assertEquals("clear", WorkplaceQuestFixture.current(def, town));

        LandmarkTestAccess.setState(r, LandmarkState.CLEARED);
        assertTrue(QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, QUEST));
        assertEquals("talk", WorkplaceQuestFixture.current(def, town));

        // The ruin refills (respawn setting): the step stays done.
        LandmarkTestAccess.setState(r, LandmarkState.WILD);
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, QUEST);
        assertEquals("talk", WorkplaceQuestFixture.current(def, town));
    }

    @Test
    void clearingFirstAlsoCountsTheFindStep() throws Exception {
        QuestDefinition def = shipped();
        TownRecord town = town();
        LandmarkRecord r = ruin(LandmarkState.CLEARED);
        assertTrue(QuestLandmarks.bindWith(def, town, s -> Optional.of(r.id())));
        town.addActiveQuest(QUEST);
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, QUEST);
        assertEquals(List.of("find", "clear"), WorkplaceQuestFixture.done(def, town));
    }

    @Test
    void aLandmarkWhoseWorldIsNotLoadedProvesNothing() throws Exception {
        QuestDefinition def = shipped();
        TownRecord town = town();
        UUID unknown = UUID.randomUUID();
        assertTrue(QuestLandmarks.bindWith(def, town, s -> Optional.of(unknown)));
        town.addActiveQuest(QUEST);
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, QUEST);
        assertEquals("find", WorkplaceQuestFixture.current(def, town));
    }

    @Test
    void claimRepairAndStageReadTheTownsOutposts() {
        QuestDefinition def = new Gson().fromJson("""
            {"schemaVersion":1,"id":"q_claim","objectives":[
              {"id":"claim","kind":"landmark_claimed","landmark":{"tag":"ruin","bind":"fort"}},
              {"id":"repair","kind":"outpost_repaired","landmark":{"bind":"fort"}},
              {"id":"hold","kind":"outpost_stage","stage":"HOLD","landmark":{"bind":"fort"}}]}
            """, QuestDefinition.class);
        TownRecord town = town();
        UUID id = ruin(LandmarkState.CLEARED).id();
        assertTrue(QuestLandmarks.bindWith(def, town, s -> Optional.of(id)));
        town.addActiveQuest("q_claim");
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, "q_claim");
        assertEquals(List.of(), WorkplaceQuestFixture.done(def, town));

        OutpostRecord outpost = new OutpostRecord(UUID.randomUUID(), id, 300, -200, 24, 64);
        town.addOutpost(outpost);
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, "q_claim");
        assertEquals(List.of("claim"), WorkplaceQuestFixture.done(def, town));

        outpost.setStage("CAMP");
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, "q_claim");
        assertEquals(List.of("claim", "repair"), WorkplaceQuestFixture.done(def, town));

        outpost.setStage("STRONGHOLD");
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, "q_claim");
        assertEquals(List.of("claim", "repair", "hold"), WorkplaceQuestFixture.done(def, town));
        assertTrue(QuestLandmarks.stageReached("HOLD", "camp"));
        assertFalse(QuestLandmarks.stageReached("CAMP", "HOLD"));
    }

    @Test
    void everyLineOfTheQuestAndKaelsDialogueIsInTheLangFile() throws Exception {
        java.util.Properties lang = new java.util.Properties();
        try (var r = Files.newBufferedReader(Path.of("src/main/resources/Server/Languages/en-US/aetherhaven_landmarkquests.lang"))) {
            lang.load(r);
        }
        String text = Files.readString(QUEST_FILE)
            + Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Dialogue/aetherhaven_monster_hunter.json"));
        var m = java.util.regex.Pattern.compile("\"aetherhaven_landmarkquests\\.([A-Za-z0-9_.]+)\"").matcher(text);
        int found = 0;
        while (m.find()) {
            found++;
            assertTrue(lang.containsKey(m.group(1)), "missing lang line " + m.group(1));
        }
        assertTrue(found >= 20, "Kael's quest lines are all keyed: " + found);
        // Kael offers it only when a ruin can be bound. He finishes it once the clearing step is written down, not
        // while the ruin is cleared right now: under a respawn setting the ruin refills, and the step stays done.
        assertTrue(text.contains("\"aetherhaven.landmark_available\""));
        assertFalse(text.contains("\"aetherhaven.landmark_cleared\""));
        assertTrue(text.contains("\"objectiveId\": \"clear\""));
    }
}
