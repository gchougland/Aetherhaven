package com.hexvane.aetherhaven.dialogue;

import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Pluggable game state for dialogue conditions; extend when achievements / village sim exist. */
public interface DialogueWorldView {
    boolean hasAchievement(@Nonnull String id);

    boolean getFlag(@Nonnull String id);

    boolean hasItem(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String itemId, int minCount);

    /**
     * How many items the player carries whose item has this tag ({@code Family=CozyBugs}, or {@code Family} for the
     * key alone). For the condition {@code item_tag}.
     */
    default int countItemsWithTag(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String tag) {
        if (store.getComponent(playerRef, Player.getComponentType()) == null) {
            return 0;
        }
        CombinedItemContainer inv = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        return com.hexvane.aetherhaven.inventory.ItemTags.count(inv, tag);
    }

    boolean isVillagerInTown(@Nonnull String villagerId);

    /** Town-scoped quest active (Aetherhaven towns). Default: false. */
    default boolean townQuestActive(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String questId
    ) {
        return false;
    }

    /** Town-scoped quest completed. Default: false. */
    default boolean townQuestCompleted(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String questId
    ) {
        return false;
    }

    /** World-NPC-scoped quest active. Default: false. */
    default boolean worldQuestActive(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String questId
    ) {
        return false;
    }

    /** World-NPC-scoped quest completed. Default: false. */
    default boolean worldQuestCompleted(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String questId
    ) {
        return false;
    }

    /** True if the player's town has a COMPLETE plot with this construction id. */
    default boolean townHasCompletePlot(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String constructionId
    ) {
        return false;
    }

    /** True if the player owns an Aetherhaven town in the current world. */
    default boolean aetherhavenHasTown(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store) {
        return false;
    }

    /** True when the player may accept new town quests (member permissions), aligned with {@code start_quest}. */
    default boolean aetherhavenPlayerCanAcceptQuests(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store
    ) {
        return false;
    }

    /** True if an NPC with this role id is currently listed in the town's inn visitor pool (loaded entity only). */
    default boolean innPoolHasNpcRole(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String npcRoleId
    ) {
        return false;
    }

    /**
     * True when the inn exists, the build-inn quest is complete, and the town's inn visitor pool list has no entries
     * (every inn-eligible role is already a resident, so no travelers are assigned beds).
     */
    default boolean townInnVisitorPoolEmpty(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store) {
        return false;
    }

    /**
     * True if the speaking NPC is registered as home resident on a complete house plot in the player's town
     * (used to finish house quests after the management block assignment).
     */
    default boolean townNpcHomeResidentOnHousePlot(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    /** Active hotbar stack matches {@code itemId} with at least {@code minCount} (1 if not listed). */
    default boolean playerHoldsItemInActiveHotbar(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String itemId, int minCount
    ) {
        return false;
    }

    default boolean playerHoldsAnyItemInActiveHotbar(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store
    ) {
        return false;
    }

    default boolean villagerGiftAllowed(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    /**
     * Shown after the choice label when the gift choice is disabled only due to daily/weekly gift limits
     * (see {@code giftDisableWhenNotAllowed} in dialogue JSON). {@code null} when N/A.
     */
    @Nullable
    default Message villagerGiftBlockMessage(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return null;
    }

    /** Gold coins in inventory plus optional treasury debit per town rules. */
    default boolean goldCoinPaymentCanAfford(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef, long cost
    ) {
        return false;
    }

    default boolean playerHealthBelowMax(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store) {
        return false;
    }

    default boolean gaiaDraughtUnlocked(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef) {
        return false;
    }

    default boolean gaiaDraughtChargesBelowCapacity(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean gaiaDraughtCapacityBelowMax(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean gaiaDraughtHealTierBelowMax(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    /** True when the next shard capacity upgrade is affordable at its current scaled gold tithe. */
    default boolean gaiaDraughtShardUpgradeGoldAffordable(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    /** True when the next catalyst heal upgrade is affordable at its current scaled gold tithe. */
    default boolean gaiaDraughtCatalystUpgradeGoldAffordable(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    /** Gold tithe for the player's next shard upgrade (0 when no town/state). */
    default long nextGaiaDraughtShardUpgradeGoldCost(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return 0L;
    }

    /** Gold tithe for the player's next catalyst upgrade (0 when no town/state). */
    default long nextGaiaDraughtCatalystUpgradeGoldCost(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return 0L;
    }

    /** All {@code entity_kills} objectives for the active town quest meet their kill counts (or one objective if id given). */
    default boolean townQuestEntityKillsMet(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull String questId,
        @Nullable String objectiveId
    ) {
        return false;
    }

    /** True when the player is hurt and can pay Serah's gold heal (inventory plus allowed treasury). */
    default boolean priestessHealGoldAffordable(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean npcIsGuildHallAdventurer(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean guardHireAffordable(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default long guardHireGoldCost(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return 0L;
    }

    default int hiredGuardCount(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store
    ) {
        return 0;
    }

    default int maxHiredGuards(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store
    ) {
        return 0;
    }

    default boolean guardHireAtLimit(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store
    ) {
        return false;
    }

    @Nonnull
    default String guardHireGuardTypeLangKey(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
    ) {
        return "aetherhaven_items.aetherhaven.patrolWand.guardTypeKnight";
    }

    default boolean playerHasUnhousedHiredGuard(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store
    ) {
        return false;
    }

    default boolean guardHouseQuestTargetHoused(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store
    ) {
        return false;
    }

    default boolean npcIsUnhousedHiredGuard(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean npcIsHiredGuard(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean npcIsActiveTourist(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean npcIsInvitedUnhousedTownsfolk(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean npcIsQuestTarget(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull String questId
    ) {
        return false;
    }

    default boolean questTargetEntityHoused(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String questId
    ) {
        return false;
    }

    default boolean questCompletedForNpc(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull String questId
    ) {
        return false;
    }

    default boolean playerHasTouristMoveInItems(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        return false;
    }

    default boolean townQuestObjectiveIncomplete(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull String questId,
        @Nonnull String objectiveId
    ) {
        return false;
    }

    default boolean townQuestObjectiveComplete(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull String questId,
        @Nonnull String objectiveId
    ) {
        return false;
    }

    /**
     * True when a quest that starts by itself could be handed to the player's town now: its {@code autoStart}
     * condition holds and the town has neither the quest nor its completion. Lets a villager offer it again after
     * it was abandoned.
     */
    default boolean townQuestAutoStartReady(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull String questId
    ) {
        return false;
    }

    /** True when another loaded town villager is within {@code radiusBlocks} of the speaking NPC. */
    default boolean npcOtherVillagerNearby(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        float radiusBlocks,
        @Nullable String kindFilter
    ) {
        return false;
    }

    /** Player friendship with the speaking villager is at least {@code hearts} full hearts (0–10). */
    default boolean npcReputationHeartsAtLeast(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        int hearts
    ) {
        return false;
    }

    /** Player friendship with the speaking villager is below {@code hearts} full hearts (0–10). */
    default boolean npcReputationHeartsBelow(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        int hearts
    ) {
        return false;
    }

    /** Speaking NPC min hunger/energy/fun is at least {@code percent}. */
    default boolean npcMoodAtLeast(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        int percent
    ) {
        return false;
    }

    /** Speaking NPC min hunger/energy/fun is below {@code percent}. */
    default boolean npcMoodBelow(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        int percent
    ) {
        return false;
    }

    /** Speaking NPC hunger is at least {@code percent}. */
    default boolean npcHungerAtLeast(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        int percent
    ) {
        return false;
    }

    /** Speaking NPC hunger is below {@code percent}. */
    default boolean npcHungerBelow(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        int percent
    ) {
        return false;
    }

    /** Player completed a town quest board quest within the last {@code withinDays} dawn days. */
    default boolean playerRecentlyFinishedQuestBoardQuest(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        int withinDays,
        @Nullable String giverRoleId,
        @Nullable String configEntryId
    ) {
        return false;
    }

    /** Player failed or abandoned a town quest board quest within the last {@code withinDays} dawn days. */
    default boolean playerRecentlyFailedQuestBoardQuest(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        int withinDays
    ) {
        return false;
    }

    final class DefaultDialogueWorldView implements DialogueWorldView {
        @Override
        public boolean hasAchievement(@Nonnull String id) {
            return false;
        }

        @Override
        public boolean getFlag(@Nonnull String id) {
            return false;
        }

        @Override
        public boolean hasItem(
            @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String itemId, int minCount
        ) {
            Player player = store.getComponent(playerRef, Player.getComponentType());
            if (player == null) {
                return false;
            }
            CombinedItemContainer inv = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
            return InventoryMaterials.count(inv, itemId) >= minCount;
        }

        @Override
        public boolean isVillagerInTown(@Nonnull String villagerId) {
            return false;
        }

        @Override
        public boolean playerHoldsItemInActiveHotbar(
            @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String itemId, int minCount
        ) {
            return false;
        }

        @Override
        public boolean playerHoldsAnyItemInActiveHotbar(
            @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store
        ) {
            return false;
        }

        @Override
        public boolean villagerGiftAllowed(
            @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
        ) {
            return false;
        }

        @Override
        @Nullable
        public Message villagerGiftBlockMessage(
            @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef
        ) {
            return null;
        }
    }
}
