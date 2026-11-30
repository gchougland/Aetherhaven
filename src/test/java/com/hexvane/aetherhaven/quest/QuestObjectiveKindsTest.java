package com.hexvane.aetherhaven.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.quest.data.QuestObjective;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkWorkType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Every objective kind the mod had before the objective registry behaves exactly as it did. The expected lines were
 * recorded from the code as it stood before the registry was written, and must not change.
 */
@Tag("town")
final class QuestObjectiveKindsTest {
    private static final Gson GSON = new Gson();
    private static final String QUEST = "kinds_test";

    /** The kinds the old hardcoded switch knew, in its order. */
    static final List<String> EXISTING_KINDS = List.of(
        "journal",
        "plot_token_received",
        "plot_blueprint_received",
        "plot_blueprint_learned",
        "construction_placed",
        "construction_built",
        "dialogue_turn_in",
        "assign_house_resident",
        "tourist_move_in_items",
        "item_crafted",
        "charter_placed",
        "workplace_type_unlocked",
        "workplace_marked",
        "workplace_type_chosen",
        "workplace_bench_placed",
        "workplace_food_tended",
        "custom",
        "addon",
        "entity_kills");

    /** What each kind did, recorded before the registry: see {@link #fingerprint}. */
    private static final Map<String, String> RECORDED = new LinkedHashMap<>();

    static {
        RECORDED.put("journal", "track=false world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[o, talk] start=[o]");
        RECORDED.put("plot_token_received", "track=true world=false impute=true deferImpute=false empty=false built=false work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("plot_blueprint_received", "track=true world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("plot_blueprint_learned", "track=true world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("construction_placed", "track=true world=false impute=true deferImpute=true empty=false built=true work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("construction_built", "track=true world=false impute=true deferImpute=true empty=false built=true work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("dialogue_turn_in", "track=true world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("assign_house_resident", "track=true world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("tourist_move_in_items", "track=true world=false impute=false deferImpute=false empty=false built=false work=false afterTalk=[talk] start=[]");
        RECORDED.put("item_crafted", "track=true world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("charter_placed", "track=true world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("workplace_type_unlocked", "track=true world=false impute=false deferImpute=false empty=false built=false work=true afterTalk=[talk] start=[]");
        RECORDED.put("workplace_marked", "track=true world=false impute=false deferImpute=false empty=false built=false work=true afterTalk=[talk] start=[]");
        RECORDED.put("workplace_type_chosen", "track=true world=false impute=false deferImpute=false empty=false built=false work=true afterTalk=[talk] start=[]");
        RECORDED.put("workplace_bench_placed", "track=true world=true impute=false deferImpute=false empty=false built=false work=false afterTalk=[talk] start=[]");
        RECORDED.put("workplace_food_tended", "track=true world=false impute=false deferImpute=false empty=false built=false work=false afterTalk=[talk] start=[]");
        RECORDED.put("custom", "track=true world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[o, talk] start=[]");
        RECORDED.put("addon", "track=true world=false impute=false deferImpute=false empty=false built=false work=false afterTalk=[talk] start=[]");
        RECORDED.put("entity_kills", "track=false world=false impute=true deferImpute=true empty=false built=false work=false afterTalk=[talk] start=[]");
    }

    @Test
    void everyExistingKindBehavesAsBefore() {
        Map<String, String> actual = new LinkedHashMap<>();
        for (String kind : EXISTING_KINDS) {
            actual.put(kind, fingerprint(kind));
        }
        StringBuilder printed = new StringBuilder();
        actual.forEach((k, v) -> printed.append("        RECORDED.put(\"").append(k).append("\", \"").append(v).append("\");\n"));
        assertEquals(RECORDED, actual, "Fingerprints now:\n" + printed);
    }

    @Test
    void everyExistingKindIsKnownAndOthersAreNot() {
        for (String kind : EXISTING_KINDS) {
            assertEquals(true, QuestObjectiveKinds.isKnown(kind), kind);
            assertEquals(true, QuestObjectiveKinds.isKnown(" " + kind + " "), "trimmed " + kind);
        }
        assertEquals(false, QuestObjectiveKinds.isKnown("not_a_kind"));
        assertEquals(false, QuestObjectiveKinds.isKnown("Journal"), "the old switch was case sensitive");
        assertEquals(EXISTING_KINDS, QuestObjectiveKinds.builtInKinds());
    }

    @Test
    void landmarkKindsAreKnownToo() {
        for (String kind : List.of("landmark_discovered", "landmark_entered", "landmark_cleared", "landmark_claimed",
            "outpost_repaired", "outpost_stage")) {
            assertEquals(true, QuestObjectiveKinds.isKnown(kind), kind);
            assertEquals(true, QuestObjectiveKinds.isLandmarkKind(kind), kind);
        }
        for (String kind : EXISTING_KINDS) {
            assertEquals(false, QuestObjectiveKinds.isLandmarkKind(kind), kind);
        }
    }

    /**
     * One line per kind: trackable, needs the world, may be imputed (in a plain quest and in one whose first step is
     * a move in gift), proved by state in three towns, and which steps stand done after a later step was written and
     * the quest reconciled, and right after the quest started.
     */
    private static String fingerprint(String kind) {
        QuestDefinition def = quest(kind, false);
        QuestDefinition deferred = quest(kind, true);
        QuestObjective o = def.objectivesOrEmpty().get(0);
        QuestObjective deferredO = deferred.objectivesOrEmpty().get(1);
        ConstructionCatalog none = ConstructionCatalog.empty();
        boolean empty = QuestProgressionService.isStateComplete(none, WorkplaceQuestFixture.emptyTown(), def, o);
        boolean built = QuestProgressionService.isStateComplete(none, builtTown(), def, o);
        boolean work = QuestProgressionService.isStateComplete(none, workTown(), def, o);

        TownRecord afterTalk = WorkplaceQuestFixture.emptyTown();
        afterTalk.addActiveQuest(QUEST);
        afterTalk.initQuestObjectiveProgress(QUEST, def.trackableObjectiveIds());
        afterTalk.initQuestKillProgress(QUEST, def.entityKillObjectiveIds());
        afterTalk.completeQuestObjective(QUEST, "talk");
        QuestProgressionService.reconcile(def, none, afterTalk, QUEST);

        TownRecord start = WorkplaceQuestFixture.emptyTown();
        start.addActiveQuest(QUEST);
        QuestProgressionService.reconcile(def, none, start, QUEST);

        return "track=" + QuestDefinition.isTrackableObjective(o)
            + " world=" + QuestProgressionService.needsWorld(o)
            + " impute=" + QuestProgressionService.mayImputeObjectiveCompleteFromWorldState(def, o)
            + " deferImpute=" + QuestProgressionService.mayImputeObjectiveCompleteFromWorldState(deferred, deferredO)
            + " empty=" + empty + " built=" + built + " work=" + work
            + " afterTalk=" + done(def, afterTalk) + " start=" + done(def, start);
    }

    private static List<String> done(QuestDefinition def, TownRecord town) {
        List<String> out = new ArrayList<>();
        for (QuestObjective o : def.objectivesOrEmpty()) {
            if (QuestProgressionService.isObjectiveComplete(town, QUEST, o)) {
                out.add(o.id());
            }
        }
        return out;
    }

    private static TownRecord builtTown() {
        TownRecord town = WorkplaceQuestFixture.emptyTown();
        WorkplaceQuestFixture.moveIn(town, "x");
        return town;
    }

    private static TownRecord workTown() {
        Supplier<TownRecord> make = () -> WorkplaceQuestFixture.townFor(TownsfolkWorkType.SMELTING);
        TownRecord town = make.get();
        String refused = town.getApprenticeWorkplaces().unlock(town, TownsfolkWorkType.SMELTING);
        if (refused != null) {
            throw new AssertionError(refused);
        }
        WorkplaceQuestFixture.save(town, TownsfolkWorkType.SMELTING, "Forge");
        return town;
    }

    private static QuestDefinition quest(String kind, boolean deferredFirst) {
        JsonObject q = new JsonObject();
        q.addProperty("schemaVersion", 1);
        q.addProperty("id", QUEST);
        q.addProperty("grantPlotTokenConstructionId", "plot_of_x");
        var objectives = new com.google.gson.JsonArray();
        if (deferredFirst) {
            JsonObject gift = new JsonObject();
            gift.addProperty("id", "gift");
            gift.addProperty("kind", "tourist_move_in_items");
            objectives.add(gift);
        }
        JsonObject o = new JsonObject();
        o.addProperty("id", "o");
        o.addProperty("kind", kind);
        o.addProperty("constructionId", "plot_of_x");
        o.addProperty("killCount", 1);
        o.add("entityTagsAny", GSON.toJsonTree(List.of("Hostile")));
        o.addProperty("type", "test.counted");
        objectives.add(o);
        JsonObject talk = new JsonObject();
        talk.addProperty("id", "talk");
        talk.addProperty("kind", "dialogue_turn_in");
        objectives.add(talk);
        q.add("objectives", objectives);
        return QuestCatalog.parse(GSON, q);
    }
}
