package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.quest.data.QuestObjective;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A housing quest finished with an outpost bed (design 12.1: "the outpost plot is a house"). A visitor whose house
 * quest is open may be given a bed in a repaired fort instead of a new house: the steps that only lead to a house in
 * town (taking a house plot token, staking and building the house) are then not needed, so they are marked done; the
 * bed itself proves the assignment step, and the visitor is talked to at the fort to finish. Steps the player owes
 * the visitor first (the move in gift) still have to be done. A finished quest is never touched.
 */
public final class OutpostHousing {
    /** Steps that only lead to a house in town; an outpost bed takes their place. */
    static final Set<String> REPLACED_BY_A_BED = Set.of(
        "plot_token_received", "plot_blueprint_received", "plot_blueprint_learned", "construction_placed", "construction_built",
        "journal");
    static final String ASSIGN = "assign_house_resident";

    private OutpostHousing() {}

    private static boolean is(@Nonnull QuestObjective o, @Nonnull String kind) {
        return o.kind() != null && o.kind().trim().toLowerCase(Locale.ROOT).equals(kind);
    }

    /** Whether the quest has a step a bed can stand for. */
    public static boolean housesInABed(@Nullable QuestDefinition def) {
        if (def == null) {
            return false;
        }
        for (QuestObjective o : def.objectivesOrEmpty()) {
            if (is(o, ASSIGN)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The first step before the bed that the player must still do themselves (the move in gift), or null when the
     * visitor may be given an outpost bed now.
     */
    @Nullable
    public static QuestObjective stepFirst(@Nonnull QuestDefinition def, @Nonnull TownRecord town, @Nonnull String questId) {
        for (QuestObjective o : def.objectivesOrEmpty()) {
            if (is(o, ASSIGN)) {
                return null;
            }
            String kind = o.kind() == null ? "" : o.kind().trim().toLowerCase(Locale.ROOT);
            if (REPLACED_BY_A_BED.contains(kind) || o.id() == null || o.id().isBlank()) {
                continue;
            }
            if (!town.isQuestObjectiveComplete(questId, o.id())) {
                return o;
            }
        }
        return null;
    }

    /**
     * Marks done the steps before the bed that only lead to a house in town. Call it just before the bed is given.
     *
     * @return how many steps were marked
     */
    public static int markStepsABedReplaces(@Nonnull QuestDefinition def, @Nonnull TownRecord town, @Nonnull String questId) {
        if (!town.hasQuestActive(questId)) {
            return 0;
        }
        int marked = 0;
        for (QuestObjective o : def.objectivesOrEmpty()) {
            if (is(o, ASSIGN)) {
                break;
            }
            String kind = o.kind() == null ? "" : o.kind().trim().toLowerCase(Locale.ROOT);
            if (REPLACED_BY_A_BED.contains(kind) && o.id() != null && !o.id().isBlank()
                && town.completeQuestObjective(questId, o.id())) {
                marked++;
            }
        }
        return marked;
    }
}
