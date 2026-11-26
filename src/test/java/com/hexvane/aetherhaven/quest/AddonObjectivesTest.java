package com.hexvane.aetherhaven.quest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.api.AddonQuestObjectives;
import com.hexvane.aetherhaven.api.AddonRegistration;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.quest.data.QuestObjective;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Quest objectives counted by an addon: shown live per player, written down at the turn-in, inert when unknown. */
@Tag("town")
final class AddonObjectivesTest {
    private static final String QUEST = "q_jars";
    private static final String TYPE = "testaddon.jars_held";
    private static final String JSON =
        """
        {
          "schemaVersion": 1,
          "id": "q_jars",
          "objectives": [
            {"id": "note", "kind": "journal", "text": "A note."},
            {"id": "catch", "kind": "addon", "type": "testaddon.jars_held", "required": 3, "family": "moths",
             "text": "Catch three bugs."},
            {"id": "show", "kind": "dialogue_turn_in", "text": "Show them."}
          ]
        }
        """;

    private final Ref<EntityStore> player = new Ref<>(null, 1);
    private final Ref<EntityStore> other = new Ref<>(null, 2);
    private final List<AddonRegistration> registered = new ArrayList<>();

    @AfterEach
    void unregister() {
        registered.forEach(AddonRegistration::unregister);
    }

    private static QuestDefinition quest() {
        return QuestCatalog.parse(new Gson(), JsonParser.parseString(JSON).getAsJsonObject());
    }

    private static TownRecord townWith(QuestDefinition def) {
        TownRecord town = new TownRecord();
        town.addActiveQuest(QUEST);
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, QUEST);
        return town;
    }

    /** An addon in which the first player holds {@code held} jars and nobody else holds any. */
    private AtomicInteger addon() {
        AtomicInteger held = new AtomicInteger();
        registered.add(AddonQuestObjectives.register(TYPE, (objective, who, store) -> who == player ? held.get() : 0));
        return held;
    }

    private static QuestObjective step(QuestDefinition def, String id) {
        return def.objectivesOrEmpty().stream().filter(o -> id.equals(o.id())).findFirst().orElseThrow();
    }

    @Test
    void theProviderGetsTheWholeObjectiveAsTheFileWroteIt() {
        QuestDefinition def = quest();
        List<String> seen = new ArrayList<>();
        registered.add(AddonQuestObjectives.register(TYPE, (objective, who, store) -> {
            seen.add(objective.get("family").getAsString() + ":" + objective.get("required").getAsInt());
            return 1;
        }));
        AddonQuestObjectives.Progress progress = AddonObjectives.progress(step(def, "catch"), player, null);
        assertEquals(List.of("moths:3"), seen);
        assertEquals(new AddonQuestObjectives.Progress(true, 1, 3), progress);
    }

    @Test
    void theCountIsThePlayersOwnAndTheStepIsPassedOnlyForWhoMeetsIt() {
        QuestDefinition def = quest();
        TownRecord town = townWith(def);
        AtomicInteger held = addon();
        held.set(2);
        assertEquals("catch", QuestProgressionService.currentObjective(def, town, QUEST, player, null).id());
        assertEquals("2/3", AddonObjectives.key(step(def, "catch"), player, null));

        held.set(5);
        assertEquals("3/3", AddonObjectives.key(step(def, "catch"), player, null), "the count shown never passes the count asked");
        assertEquals("show", QuestProgressionService.currentObjective(def, town, QUEST, player, null).id());
        assertTrue(QuestProgressionService.isObjectiveComplete(town, QUEST, step(def, "catch"), player, null));
        // Another member of the town holds none, and a read with no player counts none.
        assertEquals("catch", QuestProgressionService.currentObjective(def, town, QUEST, other, null).id());
        assertEquals("catch", QuestProgressionService.currentObjective(def, town, QUEST, null, null).id());
        assertEquals("catch", QuestProgressionService.currentObjective(def, town, QUEST).id());
        // Looking never writes anything down.
        assertFalse(town.isQuestObjectiveComplete(QUEST, "catch"));
    }

    @Test
    void theTurnInIsRefusedWhileTheCountIsShortAndWritesTheStepDownOnceItIsMet() {
        QuestDefinition def = quest();
        TownRecord town = townWith(def);
        AtomicInteger held = addon();
        held.set(2);
        assertFalse(AddonObjectives.latch(def, town, QUEST, player, null));
        assertTrue(AddonObjectives.anyOpen(def, town, QUEST), "the quest stays open");
        assertFalse(QuestProgressionService.allObjectivesComplete(def, town, QUEST));

        held.set(3);
        assertTrue(AddonObjectives.latch(def, town, QUEST, player, null));
        assertFalse(AddonObjectives.anyOpen(def, town, QUEST));
        assertTrue(town.isQuestObjectiveComplete(QUEST, "catch"));
        assertEquals("show", QuestProgressionService.currentObjective(def, town, QUEST).id());

        // Written down, it stays done for everyone, even when the jars are given away.
        held.set(0);
        assertFalse(AddonObjectives.latch(def, town, QUEST, player, null), "nothing new to write");
        assertEquals("show", QuestProgressionService.currentObjective(def, town, QUEST, other, null).id());
        town.completeQuestObjective(QUEST, "show");
        assertTrue(QuestProgressionService.allObjectivesComplete(def, town, QUEST));
    }

    @Test
    void aLaterStepNeverTicksAnAddonStep() {
        QuestDefinition def = quest();
        TownRecord town = townWith(def);
        addon();
        // The turn-in written down by some other route must not pull the addon step with it.
        town.completeQuestObjective(QUEST, "show");
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, QUEST);
        assertFalse(town.isQuestObjectiveComplete(QUEST, "catch"));
        assertFalse(QuestProgressionService.mayImputeObjectiveCompleteFromWorldState(def, step(def, "catch")));
        assertFalse(QuestProgressionService.allObjectivesComplete(def, town, QUEST));
    }

    /** Holding the jars must not finish a quest whose earlier step, such as taking the plot token, is still open. */
    @Test
    void anAddonStepIsNotWrittenDownWhileAnEarlierStepIsOpen() {
        QuestDefinition def = QuestCatalog.parse(new Gson(), JsonParser.parseString(
            """
            {"schemaVersion": 1, "id": "q_jars", "objectives": [
              {"id": "token", "kind": "plot_token_received", "text": "Take the token."},
              {"id": "catch", "kind": "addon", "type": "testaddon.jars_held", "required": 3},
              {"id": "more", "kind": "addon", "type": "testaddon.jars_held", "required": 2},
              {"id": "show", "kind": "dialogue_turn_in", "text": "Show them."}]}
            """).getAsJsonObject());
        TownRecord town = townWith(def);
        addon().set(3);

        assertFalse(AddonObjectives.latch(def, town, QUEST, player, null));
        QuestProgressionService.reconcile(def, ConstructionCatalog.empty(), town, QUEST);
        assertFalse(town.isQuestObjectiveComplete(QUEST, "token"), "the count met must not tick the step before it");
        assertFalse(town.isQuestObjectiveComplete(QUEST, "catch"));
        assertTrue(AddonObjectives.anyOpen(def, town, QUEST));
        assertEquals("token", QuestProgressionService.currentObjective(def, town, QUEST, player, null).id());

        // Once the earlier step is really done, both addon steps in a row are written down in one go.
        town.completeQuestObjective(QUEST, "token");
        assertTrue(AddonObjectives.latch(def, town, QUEST, player, null));
        assertTrue(town.isQuestObjectiveComplete(QUEST, "catch"));
        assertTrue(town.isQuestObjectiveComplete(QUEST, "more"));
        assertFalse(town.isQuestObjectiveComplete(QUEST, "show"));
        assertFalse(AddonObjectives.anyOpen(def, town, QUEST));
    }

    /** {@code type} and {@code required} are new words on an objective: a pack that used them otherwise still loads. */
    @Test
    void oddValuesForTheNewWordsDoNotStopAQuestLoading() {
        QuestDefinition def = assertDoesNotThrow(() -> new Gson().fromJson(
            """
            {"schemaVersion": 1, "id": "q_jars", "objectives": [
              {"id": "a", "kind": "custom", "type": {"x": 1}, "required": true},
              {"id": "b", "kind": "addon", "type": 7, "required": "many"},
              {"id": "c", "kind": "addon", "required": [3]}]}
            """,
            QuestDefinition.class));
        assertEquals(3, def.objectivesOrEmpty().size());
        for (QuestObjective objective : def.objectivesOrEmpty()) {
            assertNull(objective.addonType());
            assertEquals(1, objective.required());
            assertFalse(AddonObjectives.progress(objective, player, null).available());
        }
    }

    @Test
    void aQuestWhoseAddonIsGoneLoadsShowsAsMissingAndCannotBeFinished() {
        QuestDefinition def = quest();
        TownRecord town = townWith(def);
        QuestObjective step = step(def, "catch");
        AddonQuestObjectives.Progress progress = assertDoesNotThrow(() -> AddonObjectives.progress(step, player, null));
        assertEquals(new AddonQuestObjectives.Progress(false, 0, 3), progress);
        assertFalse(progress.complete());
        assertEquals("missing", AddonObjectives.key(step, player, null));
        assertEquals(AddonObjectives.MISSING_KEY, AddonObjectives.suffix(step, false, player, null).getChildren().get(0).getMessageId());
        assertEquals("catch", QuestProgressionService.currentObjective(def, town, QUEST, player, null).id());
        assertFalse(AddonObjectives.latch(def, town, QUEST, player, null));
        assertTrue(AddonObjectives.anyOpen(def, town, QUEST));
        assertFalse(QuestProgressionService.allObjectivesComplete(def, town, QUEST));

        // The addon comes back: the same quest counts again, with nothing lost.
        AtomicInteger held = addon();
        held.set(3);
        assertTrue(AddonObjectives.latch(def, town, QUEST, player, null));
        // And goes again after the step was written down: the step stays done.
        unregister();
        registered.clear();
        assertFalse(AddonObjectives.anyOpen(def, town, QUEST));
        assertEquals(" (3/3)", AddonObjectives.suffix(step, true, player, null).getRawText());
    }

    @Test
    void aProviderThatThrowsCountsAsNothingAndBreaksNothing() {
        QuestDefinition def = quest();
        TownRecord town = townWith(def);
        registered.add(AddonQuestObjectives.register(TYPE, (objective, who, store) -> { throw new IllegalStateException("boom"); }));
        assertEquals(new AddonQuestObjectives.Progress(true, 0, 3), AddonObjectives.progress(step(def, "catch"), player, null));
        assertFalse(AddonObjectives.latch(def, town, QUEST, player, null));
        assertEquals(" (0/3)", AddonObjectives.suffix(step(def, "catch"), false, player, null).getRawText());
    }

    @Test
    void otherKindsOfStepAreLeftAlone() {
        QuestDefinition def = quest();
        addon();
        QuestObjective talk = step(def, "show");
        assertFalse(AddonObjectives.is(talk));
        assertNull(AddonObjectives.suffix(talk, false, player, null));
        assertEquals("", AddonObjectives.key(talk, player, null));
        assertFalse(AddonObjectives.liveComplete(talk, player, null));
        assertFalse(AddonObjectives.progress(talk, player, null).available());
    }

    @Test
    void aQuestReadByPlainGsonStillKnowsItsTypeAndCount() {
        QuestDefinition def = new Gson().fromJson(JSON, QuestDefinition.class);
        AtomicInteger held = addon();
        held.set(3);
        QuestObjective step = step(def, "catch");
        assertEquals(TYPE, step.addonType());
        assertEquals(3, step.required());
        assertTrue(AddonObjectives.liveComplete(step, player, null));
    }

    @Test
    void aQuestWithNoAddonStepReadsExactlyAsBefore() {
        QuestDefinition def = new Gson().fromJson(
            """
            {"schemaVersion": 1, "id": "q_jars", "objectives": [
              {"id": "token", "kind": "plot_token_received"}, {"id": "show", "kind": "dialogue_turn_in"}]}
            """,
            QuestDefinition.class);
        TownRecord town = townWith(def);
        assertFalse(AddonObjectives.anyOpen(def, town, QUEST));
        assertFalse(AddonObjectives.latch(def, town, QUEST, player, null));
        assertEquals(
            QuestProgressionService.currentObjective(def, town, QUEST).id(),
            QuestProgressionService.currentObjective(def, town, QUEST, player, null).id());
    }

    /** Town quests only: in a player quest the step stays open. It never completes by itself and never throws. */
    @Test
    void anAddonStepInAPlayerQuestStaysOpen() {
        QuestDefinition def = quest();
        QuestCatalog catalog = QuestCatalog.of(Map.of(QUEST, def));
        AtomicInteger held = addon();
        held.set(9);
        PlayerQuestProgress progress = new PlayerQuestProgress();
        progress.addActiveQuest(QUEST);
        progress.initQuestObjectiveProgress(QUEST, def.trackableObjectiveIds());
        QuestObjective current = assertDoesNotThrow(() -> PlayerQuestProgressionService.currentObjective(catalog, progress, QUEST));
        assertNotNull(current);
        assertEquals("catch", current.id());
        assertFalse(PlayerQuestProgressionService.allObjectivesComplete(catalog, progress, QUEST));
        assertFalse(PlayerQuestProgressionService.tryCompleteActiveQuests(catalog, progress));
        assertTrue(progress.hasQuestActive(QUEST));
    }
}
