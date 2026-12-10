package com.hexvane.aetherhaven.ui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.quest.QuestRewardService;
import com.hexvane.aetherhaven.quest.data.QuestReward;
import com.hexvane.aetherhaven.questboard.QuestBoardCatalog;
import com.hexvane.aetherhaven.questboard.HuntQuestBoardHandler;
import com.hexvane.aetherhaven.questboard.RaidQuestBoardHandler;
import com.hexvane.aetherhaven.questboard.QuestBoardGiverDisplay;
import com.hexvane.aetherhaven.questboard.QuestBoardItemRequirement;
import com.hexvane.aetherhaven.questboard.QuestBoardService;
import com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord;
import com.hexvane.aetherhaven.questboard.QuestBoardSlotState;
import com.hexvane.aetherhaven.questboard.TownQuestBoardRank;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class QuestBoardPage extends AetherhavenInteractiveCustomUIPage<QuestBoardPage.PageData> implements ShowsTownGold {
    private static final String CARD_ROW = "#QuestBoardRoot #Content #CardRowScroll #CardRow";
    private static final int MAX_ITEMS = 6;
    private static final int MAX_REWARD_ITEMS = 6;

    /**
     * {@code append(ui)} must run only once per page instance; repeating it on every {@link #sendUpdate} duplicates the
     * whole tree and breaks card selectors.
     */
    private boolean templateAppended;
    /** The Diamond UI board (QuestBoardPage_Diamond.ui): same ids, so every command below goes to either document. */
    private final boolean diamond;

    public QuestBoardPage(@Nonnull PlayerRef playerRef) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PageData.CODEC);
        diamond = QuestBoardDiamond.wanted(playerRef);
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull UICommandBuilder commandBuilder,
        @Nonnull UIEventBuilder eventBuilder,
        @Nonnull Store<EntityStore> store
    ) {
        if (!templateAppended) {
            commandBuilder.append(diamond ? "Aetherhaven/QuestBoardPage_Diamond.ui" : "Aetherhaven/QuestBoardPage.ui");
            templateAppended = true;
        }
        AetherhavenUiLocalization.applyQuestBoardPage(commandBuilder);
        populateContent(ref, commandBuilder, eventBuilder, store);
    }

    private void populateContent(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull UICommandBuilder commandBuilder,
        @Nonnull UIEventBuilder eventBuilder,
        @Nonnull Store<EntityStore> store
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        World world = store.getExternalData().getWorld();
        if (plugin == null || uc == null) {
            showBlocked(commandBuilder, Message.translation("aetherhaven_common.aetherhaven.common.pluginNotLoaded"));
            return;
        }

        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveTownAtPlayerOrActive(world, store, ref, tm);
        if (town == null) {
            showBlocked(commandBuilder, Message.translation("aetherhaven_ui_shell.aetherhaven.ui.questJournal.needTown"));
            return;
        }
        if (!town.playerHasQuestPermission(uc.getUuid())) {
            showBlocked(commandBuilder, Message.translation("aetherhaven_ui_shell.aetherhaven.ui.questJournal.noPermission"));
            return;
        }

        QuestBoardCatalog catalog = plugin.getQuestBoardCatalog();
        Random rng = new Random(town.getTownId().hashCode() ^ System.nanoTime());
        QuestBoardService.ensureBoardInitialized(town, store, catalog, rng);
        tm.updateTown(town);

        commandBuilder.set("#BlockedMessage.Visible", false);
        commandBuilder.set("#RankBar.Visible", true);
        commandBuilder.set("#CardRowScroll.Visible", true);

        applyRankBar(commandBuilder, town, catalog, diamond);
        applyCards(commandBuilder, eventBuilder, town, store, catalog, uc.getUuid(), diamond);
    }

    private static void showBlocked(@Nonnull UICommandBuilder commandBuilder, @Nonnull Message msg) {
        commandBuilder.set("#BlockedMessage.Visible", true);
        commandBuilder.set("#BlockedMessage.TextSpans", msg);
        commandBuilder.set("#RankBar.Visible", false);
        commandBuilder.set("#CardRowScroll.Visible", false);
    }

    private static void applyRankBar(
        @Nonnull UICommandBuilder cmd, @Nonnull TownRecord town, @Nonnull QuestBoardCatalog catalog, boolean diamond
    ) {
        int xp = town.getQuestBoardRankXp();
        String tier = TownQuestBoardRank.tierIdForXp(xp, catalog);
        String icon = TownQuestBoardRank.iconPathForRank(tier, catalog);
        cmd.set("#TownRankIcon.AssetPath", diamond ? QuestBoardDiamond.rankIcon(tier, icon) : icon);
        cmd.set(
            "#TownRankLabel.TextSpans",
            Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.townRankLabel")
        );
        QuestBoardRankBarUi.apply(cmd, xp, catalog, diamond);
    }

    private static void applyCards(
        @Nonnull UICommandBuilder cmd,
        @Nonnull UIEventBuilder evt,
        @Nonnull TownRecord town,
        @Nonnull Store<EntityStore> store,
        @Nonnull QuestBoardCatalog catalog,
        @Nonnull UUID playerUuid,
        boolean diamond
    ) {
        cmd.clear(CARD_ROW);
        List<QuestBoardSlotRecord> slots = town.getQuestBoardSlots();
        int n = Math.min(slots.size(), catalog.slotCount());
        for (int i = 0; i < n; i++) {
            QuestBoardSlotRecord slot = slots.get(i);
            cmd.append(CARD_ROW, diamond ? "Aetherhaven/QuestBoardCard_Diamond.ui" : "Aetherhaven/QuestBoardCard.ui");
            String card = CARD_ROW + "[" + i + "]";
            QuestBoardSlotState state = slot.stateEnum();

            if (state == QuestBoardSlotState.EMPTY) {
                cmd.set(card + " #EmptyHint.Visible", true);
                cmd.set(card + " #CardInner.Visible", false);
                cmd.set(
                    card + " #EmptyHint.TextSpans",
                    Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.emptySlot")
                );
                continue;
            }

            cmd.set(card + " #EmptyHint.Visible", false);
            cmd.set(card + " #CardInner.Visible", true);

            if (state == QuestBoardSlotState.COMPLETED) {
                cmd.set(card + " #CardBody.Visible", false);
                cmd.set(card + " #CardFooter.Visible", false);
                cmd.set(card + " #CompletedOnly.Visible", true);
                cmd.set(
                    card + " #CompletedBanner.TextSpans",
                    Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.completedBanner")
                        .insert(Message.raw("\n"))
                        .insert(Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.completedRefreshHint"))
                );
                continue;
            }

            cmd.set(card + " #CompletedOnly.Visible", false);
            cmd.set(card + " #CardBody.Visible", true);
            cmd.set(card + " #CardFooter.Visible", true);
            cmd.set(card + " #ProfileButton.Visible", slot.isRescueQuest());
            if (slot.isRescueQuest()) {
                cmd.set(card + " #ProfileButton.TextSpans", Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.rescueProfileButton"));
                evt.addEventBinding(CustomUIEventBindingType.Activating, card + " #ProfileButton",
                    new EventData().append("Action", "RescueProfile").append("SlotIndex", String.valueOf(i)), false);
            }
            cmd.set(card + " #CardHeader.Visible", true);
            cmd.set(card + " #QuestDescription.Visible", true);
            cmd.set(card + " #RequestedLabel.Visible", true);
            cmd.set(card + " #ItemRow.Visible", true);
            cmd.set(card + " #RewardLabelHeader.Visible", true);
            cmd.set(card + " #DaysLeft.Visible", true);
            cmd.set(card + " #ActionButton.Visible", true);
            if (slot.isHuntQuest() || slot.isRaidQuest()) {
                cmd.set(
                    card + " #RequestedLabel.TextSpans",
                    Message.translation(
                        slot.isRescueQuest()
                            ? "aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.requestedRescueLabel"
                            : slot.isRaidQuest()
                            ? "aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.requestedRaidLabel"
                            : slot.isMineQuest()
                                ? "aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.requestedMineLabel"
                                : "aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.requestedHuntLabel"
                    )
                );
            } else {
                cmd.set(
                    card + " #RequestedLabel.TextSpans",
                    Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.requestedLabel")
                );
            }
            cmd.set(
                card + " #RewardLabelHeader.TextSpans",
                Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.rewardLabel")
            );

            String questRank = slot.getQuestRank() != null ? slot.getQuestRank() : "E";
            String rankIcon = TownQuestBoardRank.iconPathForRank(questRank, catalog);
            cmd.set(card + " #QuestRankIcon.AssetPath", diamond ? QuestBoardDiamond.rankIcon(questRank, rankIcon) : rankIcon);
            if (diamond) {
                String kind = QuestBoardDiamond.kind(slot);
                cmd.setObject(card + " #KindBand.Background", QuestBoardDiamond.kindBand(kind));
                cmd.set(card + " #KindIcon.ItemId", QuestBoardDiamond.kindIcon(kind));
            }
            cmd.set(card + " #Portrait.AssetPath", QuestBoardGiverDisplay.portraitPath(slot, store));
            cmd.set(card + " #QuestTitle.TextSpans", QuestBoardService.displayTitle(slot, town, store, catalog));
            cmd.set(card + " #QuestDescription.TextSpans", QuestBoardService.displayDescription(slot, town, store, catalog));

            applyObjectiveRow(cmd, card, slot, diamond);
            applyRewardRow(cmd, card, slot, store, town, diamond);

            if (state == QuestBoardSlotState.ACCEPTED) {
                cmd.set(card + " #DaysLeft.Visible", true);
                int days = QuestBoardService.daysRemaining(slot);
                cmd.set(
                    card + " #DaysLeft.TextSpans",
                    Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.daysLeft").param("days", String.valueOf(days))
                );
                cmd.set(
                    card + " #ActionButton.TextSpans",
                    Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.abandonButton")
                );
                if (town.playerCanAbandonQuests(playerUuid)) {
                    cmd.set(card + " #ActionButton.Disabled", false);
                    evt.addEventBinding(
                        CustomUIEventBindingType.Activating,
                        card + " #ActionButton",
                        new EventData().append("Action", "AbandonSlot").append("SlotIndex", String.valueOf(i)),
                        false
                    );
                } else {
                    cmd.set(card + " #ActionButton.Disabled", true);
                }
            } else {
                cmd.set(card + " #DaysLeft.Visible", true);
                cmd.set(
                    card + " #DaysLeft.TextSpans",
                    Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.daysLimit")
                        .param("days", String.valueOf(slot.getDaysLimit()))
                );
                cmd.set(
                    card + " #ActionButton.TextSpans",
                    Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.acceptButton")
                );
                cmd.set(card + " #ActionButton.Disabled", false);
                if (town.playerCanAcceptQuests(playerUuid)) {
                    evt.addEventBinding(
                        CustomUIEventBindingType.Activating,
                        card + " #ActionButton",
                        new EventData().append("Action", "AcceptSlot").append("SlotIndex", String.valueOf(i)),
                        false
                    );
                } else {
                    cmd.set(card + " #ActionButton.Disabled", true);
                }
            }
        }
    }

    private static void applyObjectiveRow(
        @Nonnull UICommandBuilder cmd, @Nonnull String card, @Nonnull QuestBoardSlotRecord slot, boolean diamond
    ) {
        if (slot.isRaidQuest()) {
            cmd.set(card + " #ItemRow.Visible", false);
            cmd.set(card + " #ObjectiveText.Visible", true);
            cmd.set(card + " #ObjectiveText.TextSpans", RaidQuestBoardHandler.raidObjectiveCardText(slot));
            return;
        }
        if (slot.isHuntQuest()) {
            cmd.set(card + " #ItemRow.Visible", false);
            cmd.set(card + " #ObjectiveText.Visible", true);
            cmd.set(card + " #ObjectiveText.TextSpans", HuntQuestBoardHandler.huntObjectiveCardText(slot));
            return;
        }
        cmd.set(card + " #ObjectiveText.Visible", false);
        cmd.clear(card + " #ItemRow");
        List<QuestBoardItemRequirement> items = slot.requiredItemsOrEmpty();
        int count = Math.min(items.size(), MAX_ITEMS);
        int slotIndex = 0;
        for (int j = 0; j < count; j++) {
            QuestBoardItemRequirement req = items.get(j);
            ItemGridSlot gridSlot = AetherhavenUiItemGrids.slotForKnownItem(req.itemIdOrEmpty(), req.count());
            if (gridSlot == null) {
                continue;
            }
            cmd.append(card + " #ItemRow", diamond ? "Aetherhaven/QuestBoardItemSlot_Diamond.ui" : "Aetherhaven/QuestBoardItemSlot.ui");
            String itemSel = card + " #ItemRow[" + slotIndex + "]";
            slotIndex++;
            AetherhavenUiItemGrids.setSingleSlot(cmd, itemSel + " #ItemIcon", gridSlot);
        }
        cmd.set(card + " #ItemRow.Visible", slotIndex > 0);
    }

    private static void applyRewardRow(
        @Nonnull UICommandBuilder cmd,
        @Nonnull String card,
        @Nonnull QuestBoardSlotRecord slot,
        @Nonnull Store<EntityStore> store,
        @Nonnull TownRecord town,
        boolean diamond
    ) {
        List<QuestReward> itemRewards = QuestBoardService.itemRewards(slot);
        QuestRewardService.ReputationRewardPreview repRw = QuestBoardService.firstReputationReward(slot);
        boolean hasItems = !itemRewards.isEmpty();
        boolean hasRep = repRw != null;

        cmd.clear(card + " #RewardItemsRow");
        if (hasItems) {
            int count = Math.min(itemRewards.size(), MAX_REWARD_ITEMS);
            int slotIndex = 0;
            for (int j = 0; j < count; j++) {
                QuestReward rw = itemRewards.get(j);
                ItemGridSlot gridSlot = AetherhavenUiItemGrids.slotForKnownItem(rw.itemId().trim(), rw.count());
                if (gridSlot == null) {
                    continue;
                }
                cmd.append(card + " #RewardItemsRow", diamond ? "Aetherhaven/QuestBoardItemSlot_Diamond.ui" : "Aetherhaven/QuestBoardItemSlot.ui");
                String itemSel = card + " #RewardItemsRow[" + slotIndex + "]";
                slotIndex++;
                AetherhavenUiItemGrids.setSingleSlot(cmd, itemSel + " #ItemIcon", gridSlot);
            }
            cmd.set(card + " #RewardItemsRow.Visible", slotIndex > 0);
        } else {
            cmd.set(card + " #RewardItemsRow.Visible", false);
        }

        if (hasRep) {
            cmd.set(card + " #RewardReputationLine.Visible", true);
            String roleId = repRw.npcRoleId();
            if (roleId == null || roleId.isBlank()) {
                roleId = slot.getGiverRoleId();
            }
            Message villagerName =
                roleId != null && !roleId.isBlank()
                    ? Message.translation("aetherhaven_ui_journal_items_tail.npcRoles." + roleId.trim() + ".name")
                    : Message.raw(QuestBoardGiverDisplay.giverName(slot, store, town));
            cmd.set(
                card + " #RewardReputationLine.TextSpans",
                Message.translation("aetherhaven_ui_journal_items_tail.aetherhaven.ui.townJournal.rewardReputationLine")
                    .param("amount", String.valueOf(repRw.amount()))
                    .param("villager", villagerName)
            );
        } else {
            cmd.set(card + " #RewardReputationLine.Visible", false);
            cmd.set(card + " #RewardReputationLine.TextSpans", Message.raw(""));
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PageData data) {
        if (data.action == null || data.action.isBlank()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        if (plugin == null || uc == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveTownAtPlayerOrActive(world, store, ref, tm);
        if (town == null) {
            return;
        }
        QuestBoardCatalog catalog = plugin.getQuestBoardCatalog();
        int slotIndex = parseSlotIndex(data.slotIndex);

        if ("RescueProfile".equalsIgnoreCase(data.action)) {
            PlayerRef viewer = store.getComponent(ref, PlayerRef.getComponentType());
            var player = store.getComponent(ref, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            if (viewer == null || player == null || slotIndex < 0 || slotIndex >= town.getQuestBoardSlots().size()) {
                return;
            }
            QuestBoardSlotRecord rescue = town.getQuestBoardSlots().get(slotIndex);
            if (rescue.isRescueQuest() && rescue.getRescueCharacterId() != null) {
                player.getPageManager().openCustomPage(ref, store, TownsfolkProfilePage.preview(viewer, town.getTownId(),
                    rescue.getRescueCharacterId(), rescue.rescueSkillBoostsOrEmpty()));
            }
            return;
        }
        if ("AcceptSlot".equalsIgnoreCase(data.action)) {
            QuestBoardSlotRecord slotBefore = town.getQuestBoardSlots().get(slotIndex);
            boolean wasRaidOffer = slotBefore.stateEnum() == QuestBoardSlotState.OFFER && slotBefore.isRaidQuest();
            boolean wasRescueOffer = wasRaidOffer && slotBefore.isRescueQuest();
            QuestBoardService.AcceptOutcome outcome =
                QuestBoardService.acceptOfferOutcome(town, uc.getUuid(), slotIndex, catalog, world, store);
            tm.updateTown(town);
            PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
            if (pr != null) {
                // One message for each outcome. RAID_NOT_READY has already told the player why.
                String toast = switch (outcome) {
                    case ACCEPTED -> "acceptedToast";
                    case RAID_NO_GROUND -> wasRaidOffer ? "raidNoGroundToast" : null;
                    case RAID_FAILED -> wasRaidOffer ? (wasRescueOffer ? "rescueStartFailedToast" : "raidSpawnFailedToast") : null;
                    default -> null;
                };
                if (toast != null) {
                    pr.sendMessage(Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard." + toast));
                }
            }
        } else if ("AbandonSlot".equalsIgnoreCase(data.action)) {
            boolean abandoned = QuestBoardService.abandonOffer(town, uc.getUuid(), slotIndex, catalog, world, store);
            tm.updateTown(town);
            PlayerRef abandonPr = store.getComponent(ref, PlayerRef.getComponentType());
            if (abandonPr != null) {
                if (abandoned) {
                    abandonPr.sendMessage(Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.abandonedToast"));
                } else {
                    abandonPr.sendMessage(Message.translation("aetherhaven_ui_quest_board.aetherhaven.ui.questBoard.abandonFailedToast"));
                }
            }
        } else {
            return;
        }

        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder evt = new UIEventBuilder();
        populateContent(ref, cmd, evt, store);
        sendUpdate(cmd, evt, false);
    }

    private static int parseSlotIndex(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return -1;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static final class PageData {
        public static final BuilderCodec<PageData> CODEC =
            BuilderCodec.builder(PageData.class, PageData::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
                .add()
                .append(new KeyedCodec<>("SlotIndex", Codec.STRING), (d, v) -> d.slotIndex = v, d -> d.slotIndex)
                .add()
                .build();

        @Nullable
        private String action;
        @Nullable
        private String slotIndex;
    }
}
