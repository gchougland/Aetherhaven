package com.hexvane.aetherhaven.quest;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.api.AddonQuestObjectives;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.quest.data.QuestObjective;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The base's side of objectives counted by an addon ({@code kind: addon}, {@link AddonQuestObjectives}): one place
 * that reads them for the quest tracker, the journal, dialogue conditions and the finishing of a quest.
 *
 * <p>An addon objective has two states. Its count is the looking player's, read live from the addon, and is what the
 * tracker and journal show. It is written into the town's quest progress (and then stays done, like every other
 * step) only by {@link #latch}, which runs when a player finishes the quest in dialogue or the addon asks for a
 * recheck. Nothing here writes during a read.
 */
public final class AddonObjectives {
    /** The line shown for an objective whose addon is not installed. */
    public static final String MISSING_KEY = "aetherhaven_quests_portals.aetherhaven.quest.addonObjectiveMissing";

    private AddonObjectives() {}

    public static boolean is(@Nullable QuestObjective objective) {
        return objective != null
            && objective.kind() != null
            && AddonQuestObjectives.KIND.equalsIgnoreCase(objective.kind().trim());
    }

    /** The objective's count for a player. Unavailable when it is not an addon objective or its addon is gone. */
    @Nonnull
    public static AddonQuestObjectives.Progress progress(
        @Nonnull QuestObjective objective, @Nullable Ref<EntityStore> viewer, @Nullable Store<EntityStore> store
    ) {
        if (!is(objective)) {
            return new AddonQuestObjectives.Progress(false, 0, 1);
        }
        return AddonQuestObjectives.read(objective.rawOrBuilt(), viewer, store);
    }

    /** True for an addon objective this player meets right now. */
    public static boolean liveComplete(
        @Nonnull QuestObjective objective, @Nullable Ref<EntityStore> viewer, @Nullable Store<EntityStore> store
    ) {
        return is(objective) && viewer != null && progress(objective, viewer, store).complete();
    }

    /**
     * What follows an addon objective's line: its count, {@code  (2/3)}, or the missing-mod line. Null for every
     * other kind of objective.
     *
     * @param done true when the step is already written down as done; the count then reads full
     */
    @Nullable
    public static Message suffix(
        @Nonnull QuestObjective objective, boolean done, @Nullable Ref<EntityStore> viewer, @Nullable Store<EntityStore> store
    ) {
        if (!is(objective)) {
            return null;
        }
        AddonQuestObjectives.Progress progress = progress(objective, viewer, store);
        if (done) {
            return Message.raw(" (" + progress.required() + "/" + progress.required() + ")");
        }
        if (!progress.available()) {
            return Message.raw(" ").insert(Message.translation(MISSING_KEY));
        }
        return Message.raw(" (" + progress.shown() + "/" + progress.required() + ")");
    }

    /** The part of a tracker row's change key that an addon objective adds, so the row redraws when the count moves. */
    @Nonnull
    public static String key(
        @Nonnull QuestObjective objective, @Nullable Ref<EntityStore> viewer, @Nullable Store<EntityStore> store
    ) {
        if (!is(objective)) {
            return "";
        }
        AddonQuestObjectives.Progress progress = progress(objective, viewer, store);
        return progress.available() ? progress.shown() + "/" + progress.required() : "missing";
    }

    /**
     * Writes down the addon objectives this player meets now, in the quest's order, stopping at the first step of
     * any kind that is still open. Reconcile the quest first. Call it from a player's own action on the world thread
     * (a dialogue action, an addon's event), never from a tick system; the caller saves the town.
     *
     * @return true when at least one objective was written down
     */
    public static boolean latch(
        @Nonnull QuestDefinition def,
        @Nonnull TownRecord town,
        @Nonnull String questId,
        @Nonnull Ref<EntityStore> player,
        @Nullable Store<EntityStore> store
    ) {
        // In order, and only as far as the quest has really come. A step written down proves the steps before it
        // to the quest's reconciling, so an addon step is never written while an earlier step is still open: holding
        // three jars must not tick "build the hut" for the player.
        boolean changed = false;
        for (QuestObjective objective : def.objectivesOrEmpty()) {
            if (QuestProgressionService.isJournalObjective(objective)) {
                continue;
            }
            if (QuestProgressionService.isObjectiveComplete(town, questId, objective)) {
                continue;
            }
            if (!is(objective)
                || objective.id() == null
                || objective.id().isBlank()
                || !progress(objective, player, store).complete()) {
                break;
            }
            changed |= town.completeQuestObjective(questId, objective.id());
        }
        return changed;
    }

    /** True while the quest has an addon objective that is not written down as done: it cannot be finished yet. */
    public static boolean anyOpen(@Nonnull QuestDefinition def, @Nonnull TownRecord town, @Nonnull String questId) {
        for (QuestObjective objective : def.objectivesOrEmpty()) {
            if (!is(objective)) {
                continue;
            }
            if (objective.id() == null
                || objective.id().isBlank()
                || !town.isQuestObjectiveComplete(questId, objective.id().trim())) {
                return true;
            }
        }
        return false;
    }

    /** {@link AddonQuestObjectives#recheck}: latches for every active quest of the player's town and saves it. */
    public static boolean recheck(@Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !player.isValid()) {
            return false;
        }
        UUIDComponent uuid = store.getComponent(player, UUIDComponent.getComponentType());
        if (uuid == null) {
            return false;
        }
        World world = store.getExternalData().getWorld();
        TownManager local = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = AetherhavenWorldRegistries.findTownForPlayerAcrossWorlds(uuid.getUuid(), local);
        if (town == null || !town.playerCanCompleteQuests(uuid.getUuid())) {
            return false;
        }
        boolean changed = false;
        for (String questId : town.getActiveQuestIdsSnapshot()) {
            QuestDefinition def = plugin.getQuestCatalog().get(questId);
            if (def != null) {
                changed |= QuestProgressionService.reconcile(plugin, town, questId);
                changed |= latch(def, town, questId, player, store);
            }
        }
        if (changed) {
            TownManager owning = AetherhavenWorldRegistries.townManagerForTown(town);
            (owning != null ? owning : local).updateTown(town);
            com.hexvane.aetherhaven.hud.AetherhavenHudRefreshSystem.requestRefresh(world);
        }
        return changed;
    }
}
