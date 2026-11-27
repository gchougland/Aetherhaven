package com.hexvane.aetherhaven.dialogue;

import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.bard.BardPlaybackMode;
import com.hexvane.aetherhaven.bard.BardPerformanceService;
import com.hexvane.aetherhaven.rescue.RescueVillagerDespawnEffects;
import com.hexvane.aetherhaven.rescue.RescueVillagerTriggers;
import com.hexvane.aetherhaven.guild.GuardHireService;
import com.hexvane.aetherhaven.guild.VillagerDeathHandlerSystem;
import com.hexvane.aetherhaven.tourist.TouristMoveInRequirements;
import com.hexvane.aetherhaven.tourist.TouristPortalTickService;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.calendar.PlayerBirthdayGiftService;
import com.hexvane.aetherhaven.autonomy.VillagerFollowPlayerSystem;
import com.hexvane.aetherhaven.festival.carnival.CarnivalWheelPlacementService;
import com.hexvane.aetherhaven.patrol.GuardFollowPlayerSystem;
import com.hexvane.aetherhaven.questboard.TownRankCapacity;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.gaiadraught.GaiaDraughtMetadata;
import com.hexvane.aetherhaven.gaiadraught.GaiaDraughtService;
import com.hexvane.aetherhaven.gaiadraught.GaiaDraughtState;
import com.hexvane.aetherhaven.gaiadraught.PlayerHealUtil;
import com.hexvane.aetherhaven.inn.InnPoolService;
import com.hexvane.aetherhaven.inn.InnVisitorShopPromotion;
import com.hexvane.aetherhaven.townsfolk.PendingEntityRemovalService;
import com.hexvane.aetherhaven.quest.QuestAvailability;
import com.hexvane.aetherhaven.quest.QuestCatalog;
import com.hexvane.aetherhaven.quest.QuestLifecycleEffects;
import com.hexvane.aetherhaven.quest.QuestPlotBlueprintOnStart;
import com.hexvane.aetherhaven.quest.QuestPlotTokenOnStart;
import com.hexvane.aetherhaven.quest.QuestProgressionService;
import com.hexvane.aetherhaven.quest.QuestRewardService;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.reputation.ReputationRewardCatalog;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.villager.gift.VillagerGiftService;
import com.hexvane.aetherhaven.ui.WorldQuestBoardPage;
import com.hexvane.aetherhaven.worldnpc.WorldNpcBinding;
import com.hexvane.aetherhaven.worldnpc.WorldNpcPlacementRecord;
import com.hexvane.aetherhaven.worldnpc.WorldNpcPlayerProgress;
import com.hexvane.aetherhaven.worldnpc.WorldNpcRegistry;
import com.hexvane.aetherhaven.worldnpc.WorldNpcReputationService;
import com.hexvane.aetherhaven.worldnpc.WorldQuestProgressionService;
import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.protocol.packets.interface_.EventTitleStyle;
import com.hypixel.hytale.server.core.util.EventTitleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class DialogueActionExecutor {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String BANNER_SOUND_EVENT_ID = "SFX_Discovery_Z1_Short";

    public void runBatch(
        @Nonnull List<JsonObject> actions,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out
    ) {
        runBatch(actions, playerRef, store, out, null);
    }

    public void runBatch(
        @Nonnull List<JsonObject> actions,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out,
        @Nullable Ref<EntityStore> npcRef
    ) {
        for (JsonObject a : actions) {
            apply(a, playerRef, store, out, npcRef);
        }
    }

    private void apply(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out,
        @Nullable Ref<EntityStore> npcRef
    ) {
        String type = getType(a);
        if (type == null) {
            LOGGER.atWarning().log("Dialogue action missing type: %s", a);
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin != null
            && plugin.getDialogueActionRegistry().dispatch(type, a, playerRef, store, out, npcRef)) {
            return;
        }
        switch (type) {
            case "open_barn_shop" -> {
                if(plugin==null||npcRef==null||!npcRef.isValid())return;
                var binding=store.getComponent(npcRef,TownVillagerBinding.getComponentType());
                if(binding==null||!TownVillagerBinding.KIND_RANCHER.equals(binding.getKind()))return;
                var manager=AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(),plugin);
                var town=manager.getTown(binding.getTownId());if(town==null)return;
                var barn=town.getPlotInstances().stream().filter(p->com.hexvane.aetherhaven.production.NativeHerdService.barn(plugin,p)).findFirst().orElse(null);
                if(barn==null){var pr=store.getComponent(playerRef,com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());if(pr!=null)pr.sendMessage(Message.raw("Build a barn before buying animals."));return;}
                UUID townId=town.getTownId(),plotId=barn.getPlotId();out.setCloseDialogue(true);
                out.setAfterClose(()->{
                    if(!playerRef.isValid())return;
                    var player=store.getComponent(playerRef,Player.getComponentType());
                    var pr=store.getComponent(playerRef,com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if(player!=null&&pr!=null)player.getPageManager().openCustomPage(playerRef,store,new com.hexvane.aetherhaven.workplace.RancherHerdPage(pr,townId,plotId,true));
                });
            }
            case "open_buy_page" -> {
                // The villager buys from the player. What it buys and for how much comes from api.VillagerBuyers.
                NPCComponent buyer = npcRef == null || !npcRef.isValid() ? null : store.getComponent(npcRef, NPCComponent.getComponentType());
                String role = buyer == null || buyer.getRoleName() == null ? "" : buyer.getRoleName().trim();
                if (role.isEmpty()) return;
                if (!com.hexvane.aetherhaven.api.VillagerBuyers.hasBuyer(role)) {
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (pr != null) pr.sendMessage(Message.translation(com.hexvane.aetherhaven.ui.VillagerBuyPage.KEY_NOT_BUYING));
                    return;
                }
                out.setCloseDialogue(true);
                out.setAfterClose(() -> com.hexvane.aetherhaven.ui.VillagerBuyPage.open(playerRef, store, role, npcRef));
            }
            case "open_hunts" -> {
                if(plugin==null||npcRef==null||!npcRef.isValid())return;
                var binding=store.getComponent(npcRef,TownVillagerBinding.getComponentType());
                if(binding==null||!com.hexvane.aetherhaven.hunter.HuntService.KIND.equals(binding.getKind()))return;
                UUID townId=binding.getTownId();out.setCloseDialogue(true);
                out.setAfterClose(()->{
                    if(!playerRef.isValid()||!npcRef.isValid())return;
                    var player=store.getComponent(playerRef,Player.getComponentType());
                    var pr=store.getComponent(playerRef,com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if(player!=null&&pr!=null)player.getPageManager().openCustomPage(playerRef,store,new com.hexvane.aetherhaven.hunter.HuntPage(pr,townId,npcRef));
                });
            }
            case "open_clinic" -> {
                if (plugin == null || npcRef == null || !npcRef.isValid()) return;
                var binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
                if (binding == null || !com.hexvane.aetherhaven.clinic.ClinicCareSystem.KIND.equals(binding.getKind())) return;
                UUID townId = binding.getTownId();
                out.setCloseDialogue(true);
                out.setAfterClose(() -> {
                    if (!playerRef.isValid() || !npcRef.isValid()) return;
                    var player = store.getComponent(playerRef, Player.getComponentType());
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (player != null && pr != null) player.getPageManager().openCustomPage(playerRef, store,
                        new com.hexvane.aetherhaven.clinic.ClinicPage(pr, townId, npcRef));
                });
            }
            case "open_warehouse", "open_courier_roster" -> {
                if (plugin == null || npcRef == null || !npcRef.isValid()) return;
                var binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
                if (binding == null || !com.hexvane.aetherhaven.warehouse.WarehouseAccess.MANAGER_KIND.equals(binding.getKind())) return;
                UUID townId = binding.getTownId();
                boolean couriers = "open_courier_roster".equals(type);
                out.setCloseDialogue(true);
                out.setAfterClose(() -> {
                    if (!playerRef.isValid()) return;
                    var player = store.getComponent(playerRef, Player.getComponentType());
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (player == null || pr == null) return;
                    if (couriers) com.hexvane.aetherhaven.ui.QuestJournalPage.openWork(playerRef,store,pr,townId);
                    else player.getPageManager().openCustomPage(playerRef, store,
                        new com.hexvane.aetherhaven.warehouse.WarehousePage(pr, townId));
                });
            }
            case "open_inn_outreach" -> {
                if (npcRef == null || !npcRef.isValid()) return;
                var binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
                if (binding == null || !TownVillagerBinding.KIND_INNKEEPER.equals(binding.getKind())) return;
                UUID townId = binding.getTownId();
                out.setCloseDialogue(true);
                out.setAfterClose(() -> {
                    if (!playerRef.isValid()) return;
                    Player player = store.getComponent(playerRef, Player.getComponentType());
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (player != null && pr != null) player.getPageManager().openCustomPage(playerRef, store,
                        new com.hexvane.aetherhaven.inn.InnOutreachPage(pr, townId));
                });
            }
            case "open_core_mastery" -> {
                if (npcRef == null || !npcRef.isValid()) return;
                var binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
                if (binding == null || binding.getKind() == null) return;
                UUID townId = binding.getTownId(); String kind = binding.getKind();
                out.setCloseDialogue(true);
                out.setAfterClose(() -> {
                    if (!playerRef.isValid()) return;
                    Player player = store.getComponent(playerRef, Player.getComponentType());
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (player != null && pr != null) player.getPageManager().openCustomPage(playerRef, store,
                        new com.hexvane.aetherhaven.mastery.CoreMasteryPage(pr, townId, kind, npcRef));
                });
            }
            case "guard_collect_spoils" -> {
                if(npcRef==null||!npcRef.isValid())return;
                var town=com.hexvane.aetherhaven.patrol.GuardSpoils.town(npcRef,store);
                var npcId=store.getComponent(npcRef,UUIDComponent.getComponentType());
                var playerId=store.getComponent(playerRef,UUIDComponent.getComponentType());
                if(town==null||npcId==null||playerId==null||!town.hasMemberOrOwner(playerId.getUuid())||!town.playerCanManageConstructions(playerId.getUuid()))return;
                var guard=com.hexvane.aetherhaven.patrol.GuardSpoils.guard(town,npcId.getUuid());
                if(guard==null||!a.has("enabled"))return;
                guard.setCollectMobDrops(a.get("enabled").getAsBoolean());
                AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(),AetherhavenPlugin.get()).updateTown(town);
                out.setGotoNodeId("main_hub");
            }
            case "open_backpack_workshop" -> {
                if (npcRef == null || !npcRef.isValid()) return;
                var binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
                if (binding == null || !"leatherworker".equals(binding.getKind())) return;
                out.setCloseDialogue(true);
                out.setAfterClose(() -> {
                    if (!playerRef.isValid()) return;
                    Player player = store.getComponent(playerRef, Player.getComponentType());
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (player != null && pr != null) player.getPageManager().openCustomPage(playerRef, store,
                        new com.hexvane.aetherhaven.backpack.BackpackWorkshopPage(pr, npcRef));
                });
            }
            case "open_pattern_book" -> {
                if (npcRef == null || !npcRef.isValid()) return;
                var binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
                if (binding == null || !com.hexvane.aetherhaven.crafter.PatternBookService.KIND.equals(binding.getKind())) return;
                out.setCloseDialogue(true);
                out.setAfterClose(() -> {
                    if (!playerRef.isValid()) return;
                    Player player = store.getComponent(playerRef, Player.getComponentType());
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (player != null && pr != null) player.getPageManager().openCustomPage(playerRef, store,
                        new com.hexvane.aetherhaven.crafter.PatternBookPage(pr, npcRef));
                });
            }
            case "open_workplace_upgrades" -> {
                if (npcRef == null || !npcRef.isValid()) return;
                var binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
                if (binding == null || !com.hexvane.aetherhaven.workplace.WorkplaceUpgradesPage.supports(binding.getKind())) return;
                UUID townId = binding.getTownId(); String supervisor = binding.getKind();
                out.setCloseDialogue(true);
                out.setAfterClose(() -> {
                    if (!playerRef.isValid()) return;
                    Player player = store.getComponent(playerRef, Player.getComponentType());
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (player != null && pr != null) player.getPageManager().openCustomPage(playerRef, store,
                        new com.hexvane.aetherhaven.workplace.WorkplaceUpgradesPage(pr, townId, supervisor));
                });
            }
            case "open_townsfolk_profile" -> {
                if (npcRef == null || !npcRef.isValid()) return;
                var character = store.getComponent(npcRef, com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding.getComponentType());
                var binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
                if (character == null || binding == null) return;
                UUID profileTown = binding.getTownId();
                String characterId = character.getCharacterId();
                UUID profileResident = npcUuidFromRef(store, npcRef);
                out.setCloseDialogue(true);
                out.setAfterClose(() -> {
                    if (!playerRef.isValid()) return;
                    Player player = store.getComponent(playerRef, Player.getComponentType());
                    var pr = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                    if (player != null && pr != null) player.getPageManager().openCustomPage(playerRef, store,
                        new com.hexvane.aetherhaven.ui.TownsfolkProfilePage(pr, profileTown, characterId, profileResident));
                });
            }
            case "close" -> out.setCloseDialogue(true);
            case "elder_repair" -> {
                ElderRepairActions.schedule(stringField(a, "repair"), playerRef, store, npcRef);
                out.setCloseDialogue(true);
            }
            case "goto" -> {
                String node = stringField(a, "node");
                if (node != null && !node.isBlank()) {
                    out.setGotoNodeId(node.trim());
                }
            }
            case "open_barter_shop" -> {
                String shop = stringField(a, "shop");
                if (shop != null && !shop.isBlank()) {
                    out.setOpenBarterShopAfterClose(shop.trim());
                }
            }
            case "open_blacksmith_repair" -> out.setOpenBlacksmithRepairAfterClose(true);
            case "open_geode_ui" -> out.setOpenGeodePageAfterClose(true);
            case "open_prop_shop" -> openPropShop(playerRef, store, out, npcRef);
            case "open_jewelry_appraisal" -> {
                out.setOpenJewelryAppraisalAfterClose(true);
                out.setJewelryAppraisalChargeGold(boolField(a, "chargeGold", true));
            }
            case "give_item" -> giveItem(a, playerRef, store);
            case "unlock_achievement" -> LOGGER.atInfo().log(
                "[Dialogue stub] unlock_achievement id=%s",
                stringField(a, "id")
            );
            case "set_main_hub_opener" -> setMainHubOpener(a, playerRef, store, npcRef);
            case "start_quest" -> startQuest(a, playerRef, store, npcRef);
            case "complete_quest" -> completeQuest(a, playerRef, store, npcRef);
            case "abandon_quest" -> abandonQuest(a, playerRef, store, npcRef);
            case "reputation_reward_grant" -> reputationRewardGrant(a, playerRef, store, npcRef);
            case "gift_villager" -> giftVillager(a, playerRef, store, out, npcRef);
            case "player_birthday_receive_gift" -> {
                try {
                    PlayerBirthdayGiftService.giveIncomingGift(playerRef, store, npcRef);
                } catch (RuntimeException e) {
                    LOGGER.atWarning().withCause(e).log("Could not give birthday gift");
                } finally {
                    out.setCloseDialogue(true);
                }
            }
            case "open_world_quest_board" -> openWorldQuestBoard(a, playerRef, store, out, npcRef);
            case "gaia_draught_refill" -> gaiaDraughtRefill(playerRef, store, npcRef);
            case "gaia_draught_upgrade_shard" -> gaiaDraughtUpgradeShard(playerRef, store, npcRef);
            case "gaia_draught_upgrade_catalyst" -> gaiaDraughtUpgradeCatalyst(playerRef, store, npcRef);
            case "priestess_gold_heal" -> priestessGoldHeal(playerRef, store, npcRef);
            case "hire_guild_adventurer" -> hireGuildAdventurer(playerRef, store, npcRef, out);
            case "invite_guild_resident" -> {
                if (npcRef == null || !npcRef.isValid()) return;
                var active = AetherhavenPlugin.get();
                var recipient = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
                if (active == null || recipient == null) return;
                var local = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), active);
                var town = townForDialogue(playerRef, store, local, npcRef);
                if (town == null) return;
                var error = com.hexvane.aetherhaven.guild.GuildResidentInvitation.invite(store, town, owningTownManager(town, local), active, recipient.getUuid(), playerRef, npcRef);
                if (error != null) recipient.sendMessage(error);
                else { recipient.sendMessage(Message.raw("Welcome to town. Assign them a home using its town records shelf, then talk to them to finish their house quest.")); out.setCloseDialogue(true); }
            }
            case "dismiss_hired_guard" -> dismissHiredGuard(playerRef, store, npcRef, out);
            case "despawn_npc" -> despawnNpc(a, playerRef, store, npcRef);
            case "play_bard_song" -> playBardSong(a, playerRef, store, npcRef);
            case "start_bard_shuffle" -> startBardShuffle(playerRef, store, npcRef);
            case "loop_current_bard_song" -> loopCurrentBardSong(store, npcRef);
            case "stop_bard_song" -> stopBardSong(playerRef, store, npcRef);
            case "start_follow_player" -> startFollowPlayer(playerRef, store, npcRef);
            case "stop_follow_player" -> stopFollowPlayer(store, npcRef);
            case "guard_escort_order" -> {
                UUIDComponent playerId = store.getComponent(playerRef, UUIDComponent.getComponentType());
                if (npcRef != null && playerId != null && a.has("order") && a.get("order").isJsonPrimitive()) {
                    GuardFollowPlayerSystem.applyEscortOrder(npcRef, store, playerId.getUuid(), a.get("order").getAsString());
                }
            }
            case "deliver_tourist_move_in_items" -> deliverTouristMoveInItems(playerRef, store, npcRef);
            default -> LOGGER.atWarning().log("Unknown dialogue action type: %s", type);
        }
    }

    private static void setMainHubOpener(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        String langKey = stringField(a, "langKey");
        if (langKey == null || langKey.isBlank()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        WorldNpcBinding worldBinding = worldBinding(store, npcRef);
        if (worldBinding != null && pu != null) {
            WorldNpcReputationService.setPendingMainHubBody(
                world,
                plugin,
                pu.getUuid(),
                worldBinding.getPlacementId(),
                langKey.trim()
            );
            return;
        }
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        UUID npcUuid = npcUuidFromRef(store, npcRef);
        if (pu == null || npcUuid == null) {
            return;
        }
        VillagerReputationService.setPendingMainHubBodyLangKey(town, tm, pu.getUuid(), npcUuid, langKey.trim());
    }

    private static void startQuest(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        String id = stringField(a, "id");
        if (id == null || id.isBlank()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (pu == null) {
            return;
        }
        String qid = id.trim();
        QuestCatalog quests = plugin.getQuestCatalog();
        QuestDefinition qdef = quests.get(qid);
        if (qdef != null && !QuestAvailability.isEnabled(qdef)) {
            return;
        }
        if (worldBinding(store, npcRef) != null || WorldQuestProgressionService.isWorldQuest(qdef)) {
            if (!WorldQuestProgressionService.startQuest(plugin, world, pu.getUuid(), qid)) {
                return;
            }
            PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
            if (pr != null) {
                sendEventTitleBanner(
                    pr,
                    Message.translation("aetherhaven_misc.aetherhaven.banner.quest.started.secondary")
                        .param("name", quests.displayName(qid)),
                    Message.translation("aetherhaven_misc.aetherhaven.banner.quest.started.primary"),
                    true
                );
                playBannerSound(playerRef, store);
            }
            return;
        }
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        if (!town.playerCanAcceptQuests(pu.getUuid())) {
            return;
        }
        UUID npcUuid = npcUuidFromRef(store, npcRef);
        if (com.hexvane.aetherhaven.town.TownAdmission.isAdmissionQuest(plugin, qid)) {
            Message blocked = com.hexvane.aetherhaven.town.TownAdmission.blockedForNpc(plugin, town, npcRef, store);
            if (blocked != null) {
                var recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
                if (recipient != null) recipient.sendMessage(blocked);
                return;
            }
        }
        if (qdef != null && qdef.repeatOrDefault().isPerEntity()) {
            if (town.hasQuestActive(qid)) {
                return;
            }
            if (npcUuid != null && town.hasQuestCompletedForEntity(qid, npcUuid)) {
                return;
            }
            if (town.hasQuestCompleted(qid)) {
                town.clearGlobalQuestCompletion(qid);
            }
        } else if (town.hasQuestActive(qid)) {
            return;
        }
        // A quest that names a landmark binds it now; when none is known it is not offered and cannot start.
        if (qdef != null && !com.hexvane.aetherhaven.quest.QuestLandmarks.bindOnStart(world, town, qdef,
            com.hexvane.aetherhaven.quest.QuestLandmarks.Asker.of(store, playerRef, npcRef))) {
            PlayerRef refused = store.getComponent(playerRef, PlayerRef.getComponentType());
            if (refused != null) {
                refused.sendMessage(Message.translation("aetherhaven_landmarkquests.noneKnown"));
            }
            return;
        }
        town.addActiveQuest(qid);
        if (qdef != null) {
            boolean bindTarget = boolField(a, "bindTargetEntity", false) || qdef.assignByEntity();
            if (bindTarget && npcUuid != null) {
                town.setQuestTargetEntityUuid(qid, npcUuid);
            }
            QuestProgressionService.initialize(plugin, town, qid);
            com.hexvane.aetherhaven.quest.QuestLandmarks.catchUpOnStart(world, town, qdef, store, playerRef);
            QuestLifecycleEffects.runOnStart(world, plugin, town, tm, qdef, npcUuid);
            if (!QuestProgressionService.deferPlotTokenOnQuestStart(qdef)
                && QuestPlotTokenOnStart.grantIfConfigured(plugin, qdef, town, playerRef, store)) {
                QuestProgressionService.markStartGrant(
                    plugin,
                    town,
                    qid,
                    QuestProgressionService.PLOT_TOKEN_RECEIVED
                );
            }
            if (QuestPlotBlueprintOnStart.grantIfConfigured(plugin, qdef, playerRef, store)) {
                QuestProgressionService.markStartGrant(
                    plugin,
                    town,
                    qid,
                    QuestProgressionService.PLOT_BLUEPRINT_RECEIVED
                );
            }
        }
        if (a.has("lockInnVisitor") && a.get("lockInnVisitor").isJsonPrimitive() && a.get("lockInnVisitor").getAsBoolean()
            && npcUuid != null) {
            town.addInnLockedEntity(npcUuid);
            InnPoolService.ensureVisitorListedInInnPool(town, npcUuid);
        }
        if (npcUuid != null && town.isInnVisitorLocked(npcUuid)) {
            InnPoolService.ensureVisitorListedInInnPool(town, npcUuid);
        }
        InnVisitorShopPromotion.tryPromoteReadyWorkplaces(world, plugin, town, tm);
        tm.updateTown(town);
        if (qdef != null && qdef.autoStart() != null) {
            // Taken from a villager before the town was given it: it must not be pushed on the town a second time.
            town.markQuestAutoStarted(qid);
            tm.updateTown(town);
        }
        if (qdef != null && qdef.autoPin()) {
            com.hexvane.aetherhaven.quest.QuestAutoPin.applyToOnlineMembers(world, plugin, town);
        }
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (pr != null) {
            sendEventTitleBanner(
                pr,
                Message.translation("aetherhaven_misc.aetherhaven.banner.quest.started.secondary")
                    .param("name", quests.displayName(qid)),
                Message.translation("aetherhaven_misc.aetherhaven.banner.quest.started.primary"),
                true
            );
            playBannerSound(playerRef, store);
        }
    }

    private static void completeQuest(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        String id = stringField(a, "id");
        if (id == null || id.isBlank()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (pu == null) {
            return;
        }
        String qid = id.trim();
        QuestDefinition precheck = plugin.getQuestCatalog().get(qid);
        if (precheck != null && !QuestAvailability.isEnabled(precheck)) {
            return;
        }
        if (worldBinding(store, npcRef) != null || WorldQuestProgressionService.isWorldQuest(precheck)) {
            if (!ensureWorldQuestActiveForDialogueComplete(plugin, world, pu.getUuid(), qid, precheck)) {
                return;
            }
            if (!WorldQuestProgressionService.advanceDialogueTurnIn(plugin, world, pu.getUuid(), qid)) {
                return;
            }
            if (!WorldQuestProgressionService.completeQuest(plugin, world, pu.getUuid(), qid)) {
                return;
            }
            PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
            if (pr != null) {
                sendEventTitleBanner(
                    pr,
                    Message.translation("aetherhaven_misc.aetherhaven.banner.quest.completed.secondary")
                        .param("name", plugin.getQuestCatalog().displayName(qid)),
                    Message.translation("aetherhaven_misc.aetherhaven.banner.quest.completed.primary"),
                    true
                );
                playBannerSound(playerRef, store);
                pr.sendMessage(
                    Message.translation("aetherhaven_quests_portals.aetherhaven.quest.completed")
                        .param("name", plugin.getQuestCatalog().displayName(qid))
                );
            }
            return;
        }
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        if (!town.playerCanCompleteQuests(pu.getUuid())) {
            return;
        }
        if(com.hexvane.aetherhaven.halloween.HalloweenResident.RESCUE_QUEST.equals(qid.trim())
            &&!com.hexvane.aetherhaven.halloween.HalloweenResident.canAcceptRescue(playerRef,store,npcRef))return;
        if (com.hexvane.aetherhaven.town.TownAdmission.isAdmissionQuest(plugin, qid)) {
            Message blocked = com.hexvane.aetherhaven.town.TownAdmission.blockedForNpc(plugin, town, npcRef, store);
            if (blocked != null) {
                PlayerRef recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
                if (recipient != null) recipient.sendMessage(blocked);
                return;
            }
        }
        if (!town.hasQuestActive(qid)) {
            if (town.hasQuestCompleted(qid)) {
                return;
            }
            if (precheck == null || !QuestProgressionService.allObjectivesComplete(plugin, town, qid)) {
                return;
            }
            if (!town.playerCanAcceptQuests(pu.getUuid())) {
                return;
            }
            UUID npcUuidForStart = npcUuidFromRef(store, npcRef);
            town.addActiveQuest(qid);
            QuestProgressionService.initialize(plugin, town, qid);
            QuestLifecycleEffects.runOnStart(world, plugin, town, tm, precheck, npcUuidForStart);
            tm.updateTown(town);
        }
        if (precheck != null) {
            // Steps an addon counts are written down here, for the player who is finishing the quest. One that is
            // short, or whose addon is not installed, keeps the quest open.
            QuestProgressionService.reconcile(plugin, town, qid);
            com.hexvane.aetherhaven.quest.AddonObjectives.latch(precheck, town, qid, playerRef, store);
            if (com.hexvane.aetherhaven.quest.AddonObjectives.anyOpen(precheck, town, qid)) {
                tm.updateTown(town);
                return;
            }
        }
        if (precheck != null && !QuestProgressionService.advanceDialogueTurnIn(plugin, town, qid)) {
            tm.updateTown(town);
            return;
        }
        UUID npcUuid = npcUuidFromRef(store, npcRef);
        com.hexvane.aetherhaven.town.BuildingQuestResidentReconcileService.reconcileQuestSpeaker(
            world, plugin, town, tm, store, qid, npcRef
        );
        applyQuestCompletion(world, plugin, town, tm, qid, playerRef, npcUuid, store);
        com.hexvane.aetherhaven.hud.AetherhavenHudRefreshSystem.requestRefresh(world);
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (pr != null) {
            sendEventTitleBanner(
                pr,
                Message.translation("aetherhaven_misc.aetherhaven.banner.quest.completed.secondary")
                    .param("name", plugin.getQuestCatalog().displayName(qid)),
                Message.translation("aetherhaven_misc.aetherhaven.banner.quest.completed.primary"),
                true
            );
            playBannerSound(playerRef, store);
            pr.sendMessage(
                Message.translation("aetherhaven_quests_portals.aetherhaven.quest.completed")
                    .param("name", plugin.getQuestCatalog().displayName(qid))
            );
        }
    }

    public static void applyQuestCompletion(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull TownManager tm,
        @Nonnull String qid
    ) {
        applyQuestCompletion(world, plugin, town, tm, qid, null, null, null);
    }

    public static void applyQuestCompletion(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull TownManager tm,
        @Nonnull String qid,
        @Nullable Ref<EntityStore> rewardPlayerRef,
        @Nullable UUID beneficiaryNpcUuid,
        @Nullable Store<EntityStore> store
    ) {
        QuestDefinition def = plugin.getQuestCatalog().get(qid);
        if (def != null && !QuestAvailability.isEnabled(def)) {
            return;
        }
        UUID guardPromoteUuid = null;
        boolean wasActiveForXp = town.hasQuestActive(qid);
        UUID touristPromoteUuid = null;
        if (AetherhavenConstants.QUEST_HOUSE_GUARD.equals(qid.trim())) {
            guardPromoteUuid = town.getQuestTargetEntityUuid(qid);
            if (guardPromoteUuid == null && beneficiaryNpcUuid != null) {
                guardPromoteUuid = beneficiaryNpcUuid;
            }
        }
        if (AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK.equals(qid.trim())) {
            touristPromoteUuid = town.getQuestTargetEntityUuid(qid);
            if (touristPromoteUuid == null && beneficiaryNpcUuid != null) {
                touristPromoteUuid = beneficiaryNpcUuid;
            }
        }
        if (def != null && def.repeatOrDefault().isPerEntity()) {
            UUID target = town.getQuestTargetEntityUuid(qid);
            if (target == null) {
                target = beneficiaryNpcUuid;
            }
            if (target != null) {
                town.completeQuestForEntity(qid, target);
            } else {
                town.completeQuest(qid);
            }
        } else {
            town.completeQuest(qid);
        }
        if (def != null) {
            QuestLifecycleEffects.runOnComplete(world, plugin, town, tm, def, null);
            if (rewardPlayerRef != null && store != null) {
                QuestRewardService.grantNonReputationRewards(def, town, tm, rewardPlayerRef, store);
                if (wasActiveForXp) com.hexvane.aetherhaven.leveling.LevelingIntegration.rewardCompletion(rewardPlayerRef, store, false);
            }
        }
        if (rewardPlayerRef != null
            && store != null
            && qid.trim().equals(AetherhavenConstants.QUEST_PRIESTESS_GAIA_DRAUGHT)) {
            world.execute(() -> {
                if (!rewardPlayerRef.isValid()) {
                    return;
                }
                Store<EntityStore> liveStore = rewardPlayerRef.getStore();
                Player player = liveStore.getComponent(rewardPlayerRef, Player.getComponentType());
                if (player != null) {
                    player.giveItem(GaiaDraughtMetadata.createFreshStack(true), rewardPlayerRef, liveStore);
                }
            });
        }
        tm.updateTown(town);
        if (AetherhavenConstants.QUEST_CLOWN_RESCUE.equals(qid.trim())) {
            UUID townId = town.getTownId();
            world.execute(() -> CarnivalWheelPlacementService.refreshFaceAfterClownUnlock(world, townId));
        }
        if (guardPromoteUuid != null && store != null) {
            VillagerDeathHandlerSystem.promoteGuardToCitizen(world, plugin, town, tm, guardPromoteUuid, store);
            tm.updateTown(town);
        }
        if (touristPromoteUuid != null) {
            TouristPortalTickService.promoteTouristToCitizen(town, tm, touristPromoteUuid, world, store, plugin);
        }
        if (store != null && (isInnVisitorJobQuestForResidentPromotion(qid) || InnVisitorShopPromotion.isInnPoolShopQuest(plugin, qid))) {
            InnVisitorShopPromotion.tryPromoteReadyWorkplaces(world, plugin, town, tm);
            InnPoolService.repairInnPoolForTown(world, plugin, town, tm, store, false);
        }
        // Finishing a quest is when a villager moves in, which may be what a quest that starts by itself waits for.
        com.hexvane.aetherhaven.quest.QuestAutoStartService.evaluateSoon(world, plugin, town.getTownId());
        if (rewardPlayerRef != null && beneficiaryNpcUuid != null && store != null) {
            UUIDComponent pu = store.getComponent(rewardPlayerRef, UUIDComponent.getComponentType());
            Ref<EntityStore> npcRef = store.getExternalData().getRefFromUUID(beneficiaryNpcUuid);
            NPCComponent npc = npcRef != null ? store.getComponent(npcRef, NPCComponent.getComponentType()) : null;
            if (pu != null && npc != null && npc.getRoleName() != null) {
                VillagerReputationService.addQuestReputation(
                    world,
                    town,
                    tm,
                    pu.getUuid(),
                    beneficiaryNpcUuid,
                    npc.getRoleName(),
                    qid
                );
            }
        }
    }

    /** Job quests whose completion should sync inn visitors to resident bindings when the matching plot is built. */
    private static boolean isInnVisitorJobQuestForResidentPromotion(@Nonnull String qid) {
        String q = qid.trim();
        return q.equals(AetherhavenConstants.QUEST_MERCHANT_STALL)
            || q.equals(AetherhavenConstants.QUEST_FARM_PLOT)
            || q.equals(AetherhavenConstants.QUEST_BLACKSMITH_SHOP)
            || q.equals(AetherhavenConstants.QUEST_GAIA_ALTAR)
            || q.equals(AetherhavenConstants.QUEST_MINERS_HUT)
            || q.equals(AetherhavenConstants.QUEST_LUMBERMILL)
            || q.equals(AetherhavenConstants.QUEST_BARN)
            || q.equals(AetherhavenConstants.QUEST_CRYSTAL_KEEPERS_SHOP)
            || q.equals(AetherhavenConstants.QUEST_PYROTECHNIC_SHOP)
            || q.equals(AetherhavenConstants.QUEST_FLORIST_SHOP)
            || q.equals(AetherhavenConstants.QUEST_FURNITURE_SHOP)
            || q.equals(AetherhavenConstants.QUEST_CHEF_RESTAURANT)
            || q.equals(AetherhavenConstants.QUEST_BUILDERS_HUT)
            || q.equals(AetherhavenConstants.QUEST_BUILD_GUILD_HALL);
    }

    @Nullable
    private static UUID npcUuidFromRef(@Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef) {
        if (npcRef == null || !npcRef.isValid()) {
            return null;
        }
        UUIDComponent nu = store.getComponent(npcRef, UUIDComponent.getComponentType());
        return nu != null ? nu.getUuid() : null;
    }

    /**
     * Rescue and similar trees use {@code complete_quest} without {@code start_quest}. When every objective is already
     * satisfied (including zero-objective quests), activate once so completion can persist for inn pool gating.
     */
    private static boolean ensureWorldQuestActiveForDialogueComplete(
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull World world,
        @Nonnull UUID playerUuid,
        @Nonnull String questId,
        @Nullable QuestDefinition def
    ) {
        WorldNpcRegistry registry = AetherhavenWorldRegistries.getOrCreateWorldNpcRegistry(world, plugin);
        WorldNpcPlayerProgress progress = registry.getOrCreatePlayerProgress(playerUuid);
        if (progress.hasQuestActive(questId)) {
            return true;
        }
        if (progress.hasQuestCompleted(questId)) {
            return false;
        }
        if (def == null || !WorldQuestProgressionService.isWorldQuest(def)) {
            return false;
        }
        if (!WorldQuestProgressionService.allObjectivesComplete(plugin, progress, questId)) {
            return false;
        }
        return WorldQuestProgressionService.startQuest(plugin, world, playerUuid, questId);
    }

    private static void giftVillager(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out,
        @Nullable Ref<EntityStore> npcRef
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        WorldNpcBinding worldBinding = worldBinding(store, npcRef);
        if (worldBinding != null) {
            giftWorldNpc(a, playerRef, store, out, worldBinding, plugin, world);
            return;
        }
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        VillagerGiftService.GiftApplyResult res = VillagerGiftService.applyGiftFromDialogue(
            a, playerRef, store, npcRef, plugin, tm, town
        );
        if (res.success() && res.gotoNodeId() != null) {
            out.setGotoNodeId(res.gotoNodeId());
            return;
        }
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (pr == null || res.failReason() == null) {
            if (pr != null) {
                pr.sendMessage(Message.translation("aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.generic"));
            }
            return;
        }
        String msgKey = giftFailKey(res.failReason());
        pr.sendMessage(Message.translation(msgKey));
    }

    private static void giftWorldNpc(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out,
        @Nonnull WorldNpcBinding worldBinding,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull World world
    ) {
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        Player player = store.getComponent(playerRef, Player.getComponentType());
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (pu == null || player == null) {
            return;
        }
        var hotbar = store.getComponent(playerRef, InventoryComponent.Hotbar.getComponentType());
        ItemStack hand = hotbar != null ? hotbar.getActiveItem() : null;
        if (ItemStack.isEmpty(hand)) {
            if (pr != null) {
                pr.sendMessage(Message.translation("aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.emptyHand"));
            }
            return;
        }
        String itemId = hand.getItemId();
        var def = plugin.getVillagerDefinitionCatalog().byNpcRoleId(worldBinding.getNpcRoleId());
        int delta = 5;
        String gotoNode = stringField(a, "gotoLike");
        if (def != null) {
            if (def.getGiftLoves().contains(itemId)) {
                delta = 15;
                gotoNode = stringField(a, "gotoLove");
            } else if (def.getGiftLikes().contains(itemId)) {
                delta = 10;
                gotoNode = stringField(a, "gotoLike");
            } else if (def.getGiftDislikes().contains(itemId)) {
                delta = -5;
                gotoNode = stringField(a, "gotoDislike");
            }
        }
        if (!WorldNpcReputationService.tryGift(
            world,
            plugin,
            store,
            pu.getUuid(),
            worldBinding.getPlacementId(),
            delta
        )) {
            if (pr != null) {
                pr.sendMessage(Message.translation("aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.weeklyLimit"));
            }
            return;
        }
        if (hotbar != null) {
            byte slot = hotbar.getActiveSlot();
            if (slot >= 0) {
                var container = hotbar.getInventory();
                int q = hand.getQuantity();
                ItemStack replacement =
                    q <= 1
                        ? ItemStack.EMPTY
                        : (hand.withQuantity(q - 1) != null ? hand.withQuantity(q - 1) : ItemStack.EMPTY);
                container.replaceItemStackInSlot(slot, hand, replacement);
            }
        }
        if (gotoNode != null && !gotoNode.isBlank()) {
            out.setGotoNodeId(gotoNode.trim());
        }
    }

    @Nonnull
    private static String giftFailKey(@Nonnull VillagerGiftService.GiftEligibility.Reason reason) {
        return switch (reason) {
            case VISITOR -> "aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.visitor";
            case EMPTY_HAND -> "aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.emptyHand";
            case DAILY_LIMIT -> "aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.dailyLimit";
            case WEEKLY_LIMIT -> "aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.weeklyLimit";
            case NOT_BEFRIENDABLE -> "aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.generic";
            case NO_CONTEXT, NO_PLAYER -> "aetherhaven_dialogue_gift.aetherhaven.dialogue.gift.fail.generic";
        };
    }

    private static void reputationRewardGrant(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        String rewardId = stringField(a, "rewardId");
        if (rewardId == null || rewardId.isBlank() || npcRef == null || !npcRef.isValid()) {
            return;
        }
        ReputationRewardCatalog.ReputationRewardDefinition def = ReputationRewardCatalog.byId(rewardId.trim());
        if (def == null) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (pu == null || player == null) {
            return;
        }
        WorldNpcBinding worldBinding = worldBinding(store, npcRef);
        if (worldBinding != null) {
            if (!WorldNpcReputationService.claimPendingReward(
                world,
                plugin,
                pu.getUuid(),
                worldBinding.getPlacementId(),
                def.rewardId()
            )) {
                return;
            }
            grantReputationRewardItems(def, playerRef, store, player, null, null);
            return;
        }
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        UUIDComponent nu = store.getComponent(npcRef, UUIDComponent.getComponentType());
        if (nu == null || !town.playerCanCompleteQuests(pu.getUuid())) {
            return;
        }
        if (!com.hexvane.aetherhaven.villager.VillagerBefriendableResolver.isBefriendable(store, npcRef, plugin)) {
            return;
        }
        if (!VillagerReputationService.claimPendingReward(town, tm, pu.getUuid(), nu.getUuid(), def.rewardId())) {
            return;
        }
        grantReputationRewardItems(def, playerRef, store, player, town, tm);
    }

    private static void grantReputationRewardItems(
        @Nonnull ReputationRewardCatalog.ReputationRewardDefinition def,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull Player player,
        @Nullable TownRecord rewardTown,
        @Nullable TownManager rewardManager
    ) {
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        String learnId = def.learnRecipeItemId();
        if (learnId != null && !learnId.isBlank()) {
            String learnedItemId = learnId.trim();
            String learnedLabel = resolveItemLabel(pr, learnedItemId);
            var plugin = AetherhavenPlugin.get();
            boolean townRecipe = rewardTown != null && plugin != null
                && com.hexvane.aetherhaven.workplace.WorkplaceRecipeUnlocks.grant(rewardTown, plugin.getApprenticeRecipes().all(), learnedItemId);
            if (townRecipe) rewardManager.updateTown(rewardTown);
            else CraftingPlugin.learnRecipe(playerRef, learnedItemId, store);
            sendEventTitleBanner(
                pr,
                Message.translation("aetherhaven_misc.aetherhaven.banner.reputation.unlock.recipe")
                    .param("item", learnedLabel),
                Message.translation("aetherhaven_misc.aetherhaven.banner.reputation.unlock.primary"),
                false
            );
            playBannerSound(playerRef, store);
            return;
        }
        String itemId = def.itemId() != null ? def.itemId().trim() : "";
        if (itemId.isBlank() || def.itemCount() <= 0) {
            return;
        }
        int count = Math.max(1, Math.min(def.itemCount(), 9999));
        ItemStack stack = new ItemStack(itemId, count);
        player.giveItem(stack, playerRef, store);
        sendEventTitleBanner(
            pr,
            Message.translation("aetherhaven_misc.aetherhaven.banner.reputation.unlock.item")
                .param("item", resolveItemLabel(pr, itemId))
                .param("count", count),
            Message.translation("aetherhaven_misc.aetherhaven.banner.reputation.unlock.primary"),
            false
        );
        playBannerSound(playerRef, store);
    }

    private static void abandonQuest(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        String id = stringField(a, "id");
        if (id == null || id.isBlank()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        UUIDComponent puAb = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (puAb == null) {
            return;
        }
        String qid = id.trim();
        QuestDefinition def = plugin.getQuestCatalog().get(qid);
        if (worldBinding(store, npcRef) != null || WorldQuestProgressionService.isWorldQuest(def)) {
            if (!WorldQuestProgressionService.abandonQuest(plugin, world, puAb.getUuid(), qid)) {
                return;
            }
            PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
            if (pr != null) {
                pr.sendMessage(
                    Message.translation("aetherhaven_quests_portals.aetherhaven.quest.abandoned")
                        .param("name", plugin.getQuestCatalog().displayName(qid))
                );
            }
            return;
        }
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = AetherhavenWorldRegistries.findTownForPlayerAcrossWorlds(puAb.getUuid(), localTm);
        if (town == null || !town.playerCanAbandonQuests(puAb.getUuid())) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        town.clearActiveQuest(qid);
        if (def != null) {
            QuestLifecycleEffects.runOnAbandon(world, plugin, town, tm, def, null);
        }
        tm.updateTown(town);
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (pr != null) {
            pr.sendMessage(
                Message.translation("aetherhaven_quests_portals.aetherhaven.quest.abandoned")
                    .param("name", plugin.getQuestCatalog().displayName(qid))
            );
        }
    }

    private static void openWorldQuestBoard(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out,
        @Nullable Ref<EntityStore> npcRef
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        String profileId = stringField(a, "profileId");
        if (profileId == null || profileId.isBlank()) {
            WorldNpcBinding binding = worldBinding(store, npcRef);
            if (binding != null) {
                WorldNpcPlacementRecord placement =
                    AetherhavenWorldRegistries.getOrCreateWorldNpcRegistry(
                            store.getExternalData().getWorld(),
                            plugin
                        )
                        .findPlacement(binding.getPlacementId());
                if (placement != null) {
                    profileId = placement.boardProfileIdOrEmpty();
                }
            }
        }
        if (profileId == null || profileId.isBlank()) {
            profileId = "hub_default";
        }
        String resolvedProfile = profileId.trim();
        out.setCloseDialogue(true);
        out.setAfterClose(() -> {
            Ref<EntityStore> pref = playerRef;
            if (!pref.isValid()) {
                return;
            }
            Store<EntityStore> st = pref.getStore();
            Player player = st.getComponent(pref, Player.getComponentType());
            PlayerRef pr = st.getComponent(pref, PlayerRef.getComponentType());
            if (player == null || pr == null) {
                return;
            }
            player.getPageManager().openCustomPage(pref, st, new WorldQuestBoardPage(pr, resolvedProfile));
        });
    }

    @Nullable
    private static WorldNpcBinding worldBinding(@Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npcRef) {
        if (npcRef == null || !npcRef.isValid()) {
            return null;
        }
        return store.getComponent(npcRef, WorldNpcBinding.getComponentType());
    }

    @Nullable
    private static TownRecord townForDialogue(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm,
        @Nullable Ref<EntityStore> npcRef
    ) {
        UUIDComponent uuidComp = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (uuidComp == null) {
            return null;
        }
        UUID playerUuid = uuidComp.getUuid();
        if (npcRef != null && npcRef.isValid()) {
            TownVillagerBinding b = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
            if (b != null) {
                TownRecord t = AetherhavenWorldRegistries.getTownAcrossWorlds(b.getTownId(), tm);
                if (t != null && t.hasMemberOrOwner(playerUuid)) {
                    return t;
                }
                return null;
            }
        }
        return AetherhavenWorldRegistries.findTownForPlayerAcrossWorlds(playerUuid, tm);
    }

    /** Prefer the town's home-world manager so updates persist when talking in a portal instance. */
    @Nonnull
    private static TownManager owningTownManager(@Nonnull TownRecord town, @Nonnull TownManager fallback) {
        TownManager owning = AetherhavenWorldRegistries.townManagerForTown(town);
        return owning != null ? owning : fallback;
    }

    private static void openPropShop(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out,
        @Nullable Ref<EntityStore> npcRef
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        if (world == null) {
            return;
        }
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = null;
        if (npcRef != null && npcRef.isValid()) {
            TownVillagerBinding b = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
            if (b != null) {
                town = AetherhavenWorldRegistries.getTownAcrossWorlds(b.getTownId(), localTm);
            }
        }
        if (town == null) {
            town = townForDialogue(playerRef, store, localTm, npcRef);
        }
        if (town == null) {
            return;
        }
        out.setOpenPropShopAfterClose(true);
        out.setOpenPropShopTownId(town.getTownId());
        out.setCloseDialogue(true);
    }

    private static void gaiaDraughtRefill(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        CombinedItemContainer inv = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        GaiaDraughtMetadata.ServiceTarget target = GaiaDraughtMetadata.selectServiceTarget(
            inv,
            GaiaDraughtMetadata.ServiceKind.REFILL
        );
        if (inv == null || target == null) {
            return;
        }
        ItemStack prev = inv.getItemStack(target.slot());
        if (prev == null || prev.isEmpty()) {
            return;
        }
        ItemStack next = GaiaDraughtMetadata.refillToCapacity(target.stack());
        GaiaDraughtService.replaceStackInCombinedSlot(inv, target.slot(), prev, next);
    }

    private static void gaiaDraughtUpgradeShard(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (town == null || pu == null) {
            return;
        }
        CombinedItemContainer inv = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        GaiaDraughtMetadata.ServiceTarget target = GaiaDraughtMetadata.selectServiceTarget(
            inv,
            GaiaDraughtMetadata.ServiceKind.SHARD_UPGRADE
        );
        if (inv == null || target == null) {
            return;
        }
        GaiaDraughtState s = GaiaDraughtMetadata.readProgress(target.stack());
        if (!s.canApplyShardUpgrade()) {
            return;
        }
        if (!GaiaDraughtService.hasItem(inv, AetherhavenConstants.ITEM_SHARD_OF_GAIA, 1)) {
            return;
        }
        boolean allowTreasury = town.playerCanSpendTreasuryGold(pu.getUuid());
        long cost = AetherhavenConstants.gaiaDraughtShardUpgradeGoldCost(s.getShardUpgradeCount());
        if (!GoldCoinPayment.canAfford(town, inv, cost, allowTreasury)) {
            return;
        }
        if (!GaiaDraughtService.removeOneItemFromInventory(playerRef, store, AetherhavenConstants.ITEM_SHARD_OF_GAIA)) {
            return;
        }
        if (!GoldCoinPayment.trySpend(town, inv, cost, allowTreasury)) {
            return;
        }
        ItemStack prev = inv.getItemStack(target.slot());
        if (prev == null || prev.isEmpty()) {
            return;
        }
        ItemStack next = GaiaDraughtMetadata.tryApplyShardUpgrade(target.stack());
        if (next == prev) {
            return;
        }
        GaiaDraughtService.replaceStackInCombinedSlot(inv, target.slot(), prev, next);
        UiSoundEffects.play2dUi(playerRef, store, AetherhavenConstants.SFX_WORKBENCH_UPGRADE_COMPLETE);
    }

    private static void gaiaDraughtUpgradeCatalyst(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (town == null || pu == null) {
            return;
        }
        CombinedItemContainer inv = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        GaiaDraughtMetadata.ServiceTarget target = GaiaDraughtMetadata.selectServiceTarget(
            inv,
            GaiaDraughtMetadata.ServiceKind.CATALYST_UPGRADE
        );
        if (inv == null || target == null) {
            return;
        }
        GaiaDraughtState s = GaiaDraughtMetadata.readProgress(target.stack());
        if (!s.canApplyCatalystUpgrade()) {
            return;
        }
        if (!GaiaDraughtService.hasItem(inv, AetherhavenConstants.ITEM_VERDANT_CATALYST, 1)) {
            return;
        }
        boolean allowTreasury = town.playerCanSpendTreasuryGold(pu.getUuid());
        long cost = AetherhavenConstants.gaiaDraughtCatalystUpgradeGoldCost(s.getCatalystUpgradeCount());
        if (!GoldCoinPayment.canAfford(town, inv, cost, allowTreasury)) {
            return;
        }
        if (!GaiaDraughtService.removeOneItemFromInventory(playerRef, store, AetherhavenConstants.ITEM_VERDANT_CATALYST)) {
            return;
        }
        if (!GoldCoinPayment.trySpend(town, inv, cost, allowTreasury)) {
            return;
        }
        ItemStack prev = inv.getItemStack(target.slot());
        if (prev == null || prev.isEmpty()) {
            return;
        }
        ItemStack next = GaiaDraughtMetadata.tryApplyCatalystUpgrade(target.stack());
        if (next == prev) {
            return;
        }
        GaiaDraughtService.replaceStackInCombinedSlot(inv, target.slot(), prev, next);
        UiSoundEffects.play2dUi(playerRef, store, AetherhavenConstants.SFX_WORKBENCH_UPGRADE_COMPLETE);
    }

    private static void priestessGoldHeal(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (town == null || pu == null) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        float missing = PlayerHealUtil.missingHealth(playerRef, store);
        if (missing <= 0f) {
            return;
        }
        int per = Math.max(1, AetherhavenConstants.PRIESTESS_HEAL_HEALTH_PER_GOLD_COIN);
        long cost = (long) Math.ceil(missing / (float) per);
        CombinedItemContainer inv = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        if (inv == null) {
            return;
        }
        boolean allowTreasury = town.playerCanSpendTreasuryGold(pu.getUuid());
        if (!GoldCoinPayment.canAfford(town, inv, cost, allowTreasury)) {
            return;
        }
        if (!GoldCoinPayment.trySpend(town, inv, cost, allowTreasury)) {
            return;
        }
        PlayerHealUtil.healToFull(playerRef, store);
        tm.updateTown(town);
        UiSoundEffects.play2dUi(playerRef, store, AetherhavenConstants.SFX_PRIESTESS_HEAL);
    }

    private static void despawnNpc(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        String requiredQuest = blankToNull(stringField(a, "requiredCompletedTownQuest"));
        if (requiredQuest != null) {
            var plugin = AetherhavenPlugin.get();
            if (plugin == null) return;
            var manager = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
            var town = townForDialogue(playerRef, store, manager, npcRef);
            if (town == null || !town.hasQuestCompleted(requiredQuest)) return;
        }
        UUID npcUuid = npcUuidFromRef(store, npcRef);
        if (npcUuid == null) {
            return;
        }
        String particle = blankToNull(stringField(a, "particleSystemId"));
        String sound = blankToNull(stringField(a, "soundEventId"));
        if (particle == null && sound == null && npcRef != null && npcRef.isValid()) {
            TownVillagerBinding binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
            if (binding != null) {
                var trigger = RescueVillagerTriggers.byBindingKind(binding.getKind());
                if (trigger != null) {
                    particle = trigger.vanishParticleSystemId();
                    sound = trigger.vanishSoundEventId();
                }
            }
        }
        if (particle == null) {
            particle = AetherhavenConstants.CRYSTAL_KEEPER_RESCUE_VANISH_PARTICLE_SYSTEM_ID;
        }
        if (sound == null) {
            sound = AetherhavenConstants.CRYSTAL_KEEPER_RESCUE_VANISH_SOUND_EVENT_ID;
        }
        if (npcRef != null && npcRef.isValid()) {
            RescueVillagerDespawnEffects.playAtNpc(npcRef, store, particle, sound);
        }
        World world = store.getExternalData().getWorld();
        PendingEntityRemovalService.schedule(world, npcUuid, "dialogue_rescue_vanish");
    }

    private static void playBardSong(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        String songId = stringField(a, "songId");
        if (songId == null || songId.isBlank()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        boolean loop = boolField(a, "loop", false);
        BardPerformanceService.startSong(
            store,
            null,
            npcRef,
            plugin,
            songId.trim(),
            loop ? BardPlaybackMode.LOOP : BardPlaybackMode.ONCE,
            new String[0]
        );
        BardPerformanceService.applyForcedMusicForPlayer(playerRef, store, npcRef);
    }

    private static void startBardShuffle(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        BardPerformanceService.startShuffle(store, null, npcRef, plugin);
        BardPerformanceService.applyForcedMusicForPlayer(playerRef, store, npcRef);
    }

    private static void loopCurrentBardSong(
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        BardPerformanceService.enableLoop(store, null, npcRef);
    }

    private static void stopBardSong(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        BardPerformanceService.stopOnStore(store, npcRef);
    }

    private static void startFollowPlayer(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        UUIDComponent playerUuid = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (playerUuid == null) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null) {
            return;
        }
        if (!TownRankCapacity.canStartFollow(
            store,
            playerUuid.getUuid(),
            town,
            plugin.getQuestBoardCatalog(),
            npcRef
        )) {
            PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
            if (pr != null) {
                int limit = TownRankCapacity.maxFollowers(town, plugin.getQuestBoardCatalog());
                pr.sendMessage(
                    Message.translation("aetherhaven_dialogue_follow.aetherhaven.dialogue.follow.limitReached")
                        .param("limit", String.valueOf(limit))
                );
            }
            return;
        }
        TownVillagerBinding binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
        if (binding != null && TownVillagerBinding.KIND_GUARD.equals(binding.getKind())) {
            GuardFollowPlayerSystem.startFollow(npcRef, store, playerUuid.getUuid());
            return;
        }
        VillagerFollowPlayerSystem.startFollow(npcRef, store, playerUuid.getUuid());
    }

    private static void stopFollowPlayer(
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        TownVillagerBinding binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
        if (binding != null && TownVillagerBinding.KIND_GUARD.equals(binding.getKind())) {
            GuardFollowPlayerSystem.stopFollow(npcRef, store, true);
            return;
        }
        VillagerFollowPlayerSystem.stopFollow(npcRef, store, true);
    }

    private static void deliverTouristMoveInItems(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (pu == null) {
            return;
        }
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null || !town.playerCanCompleteQuests(pu.getUuid())) {
            return;
        }
        String qid = AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK;
        if (!town.hasQuestActive(qid)) {
            return;
        }
        if (!worldViewNpcIsQuestTarget(town, store, npcRef, qid)) {
            return;
        }
        var requirements = TouristMoveInRequirements.forNpc(plugin, store, npcRef);
        if (requirements.isEmpty()) {
            requirements = TouristMoveInRequirements.forQuestTarget(plugin, town, store);
        }
        if (requirements.isEmpty()) {
            return;
        }
        if (!TouristMoveInRequirements.playerHasAll(playerRef, store, requirements)) {
            return;
        }
        if (!TouristMoveInRequirements.removeAll(playerRef, store, requirements)) {
            return;
        }
        if (!QuestProgressionService.completeTouristMoveInItems(plugin, town, qid)) {
            return;
        }
        QuestDefinition qdef = plugin.getQuestCatalog().get(qid);
        if (qdef != null && QuestPlotTokenOnStart.grantIfConfigured(plugin, qdef, town, playerRef, store)) {
            QuestProgressionService.markStartGrant(plugin, town, qid, QuestProgressionService.PLOT_TOKEN_RECEIVED);
        }
        TownManager tm = owningTownManager(town, localTm);
        tm.updateTown(town);
    }

    private static boolean worldViewNpcIsQuestTarget(
        @Nonnull TownRecord town,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull String questId
    ) {
        UUID npcUuid = npcUuidFromRef(store, npcRef);
        if (npcUuid == null) {
            return false;
        }
        UUID target = town.getQuestTargetEntityUuid(questId);
        return target != null && target.equals(npcUuid);
    }

    private static void giveItem(
        @Nonnull JsonObject a,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store
    ) {
        String item = stringField(a, "item");
        if (item == null || item.isBlank()) {
            item = stringField(a, "itemId");
        }
        if (item == null || item.isBlank()) {
            return;
        }
        int count = 1;
        if (a.has("count") && a.get("count").isJsonPrimitive()) {
            try {
                count = a.get("count").getAsInt();
            } catch (Exception ignored) {
                count = 1;
            }
        }
        count = Math.max(1, Math.min(count, 9999));
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (player == null) {
            return;
        }
        ItemStack stack = new ItemStack(item.trim(), count);
        player.giveItem(stack, playerRef, store);
    }

    private static boolean boolField(@Nonnull JsonObject a, @Nonnull String key, boolean def) {
        if (!a.has(key) || !a.get(key).isJsonPrimitive()) {
            return def;
        }
        try {
            return a.get(key).getAsBoolean();
        } catch (Exception e) {
            return def;
        }
    }

    @Nullable
    private static String getType(@Nonnull JsonObject a) {
        return stringField(a, "type");
    }

    @Nullable
    private static String stringField(@Nonnull JsonObject a, @Nonnull String key) {
        if (!a.has(key) || !a.get(key).isJsonPrimitive()) {
            return null;
        }
        return a.get(key).getAsString();
    }

    @Nullable
    private static String blankToNull(@Nullable String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static void sendEventTitleBanner(
        @Nullable PlayerRef playerRef,
        @Nonnull Message primary,
        @Nonnull Message secondary,
        boolean isMajor
    ) {
        if (playerRef == null) {
            return;
        }
        EventTitleUtil.showEventTitleToPlayer(
            playerRef,
            primary,
            secondary,
            isMajor ? EventTitleStyle.Major : EventTitleStyle.Default,
            null,
            4.0F,
            0.7F,
            0.9F
        );
    }

    @Nonnull
    private static String resolveItemLabel(@Nullable PlayerRef playerRef, @Nonnull String itemId) {
        return UiMaterialLabels.itemLabelForPlayer(playerRef, itemId);
    }

    private static void hireGuildAdventurer(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull DialogueActionBatchResult out
    ) {
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        if (GuardHireService.tryHire(world, plugin, town, tm, playerRef, npcRef, store)) {
            out.setCloseDialogue(true);
        } else {
            out.setGotoNodeId("hire_confirm");
        }
    }

    private static void dismissHiredGuard(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull DialogueActionBatchResult out
    ) {
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager localTm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = townForDialogue(playerRef, store, localTm, npcRef);
        if (town == null) {
            return;
        }
        TownManager tm = owningTownManager(town, localTm);
        var identity = store.getComponent(npcRef, com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding.getComponentType());
        var recipient = store.getComponent(playerRef, com.hypixel.hytale.server.core.universe.PlayerRef.getComponentType());
        var resident = store.getComponent(npcRef, UUIDComponent.getComponentType());
        if (identity == null || recipient == null || resident == null) return;
        String error = com.hexvane.aetherhaven.guild.GuardDutyService.change(store, town, tm, plugin,
            recipient.getUuid(), resident.getUuid(), identity.getCharacterId(), null);
        if (error == null) out.setCloseDialogue(true);
        else { recipient.sendMessage(Message.raw(error)); out.setGotoNodeId("dismiss_confirm"); }
    }

    private static void playBannerSound(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store) {
        int index = SoundEvent.getAssetMap().getIndex(BANNER_SOUND_EVENT_ID);
        if (index == Integer.MIN_VALUE) {
            return;
        }
        SoundUtil.playSoundEvent2d(playerRef, index, SoundCategory.UI, store);
    }
}
