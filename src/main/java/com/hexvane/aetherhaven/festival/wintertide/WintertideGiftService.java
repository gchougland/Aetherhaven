package com.hexvane.aetherhaven.festival.wintertide;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.calendar.VillagerBirthdayService;
import com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult;
import com.hexvane.aetherhaven.festival.FestivalAttendanceService;
import com.hexvane.aetherhaven.festival.FestivalOpenAccess;
import com.hexvane.aetherhaven.festival.FestivalRewardNotify;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.reputation.VillagerReputationEntry;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerLookup;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownResidentDisplay;
import com.hexvane.aetherhaven.town.VillagerGiftLogEntry;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hexvane.aetherhaven.villager.data.VillagerDefinitionCatalog;
import com.hexvane.aetherhaven.villager.gift.GiftPreference;
import com.hexvane.aetherhaven.villager.gift.VillagerGiftRules;
import com.hexvane.aetherhaven.villager.gift.VillagerGiftService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hexvane.aetherhaven.command.TownVillagerTargetResolver;
import com.hexvane.aetherhaven.town.TownOnlinePresence;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Applies Wintertide gifts, tickets, and incoming presents. */
public final class WintertideGiftService {
    private WintertideGiftService() {}

    public static boolean isWintertideActive(@Nullable TownRecord town) {
        return town != null && WintertideIds.FESTIVAL_ID.equals(town.getActiveFestivalId());
    }

    @Nonnull
    public static WintertideSession sessionFor(@Nonnull TownRecord town, @Nonnull Store<EntityStore> store) {
        WintertideSession session = WintertideSessionIndex.getOrCreate(town.getTownId());
        ensureAssignments(town, store, session);
        return session;
    }

    public static void ensureAssignments(
        @Nonnull TownRecord town,
        @Nonnull Store<EntityStore> store,
        @Nonnull WintertideSession session
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        if (plugin == null || world == null) {
            return;
        }
        long year = 1L;
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        if (wtr != null) {
            year = AetherhavenCalendar.from(wtr.getGameDateTime()).year();
        }
        if (session.getYear() != year) {
            session.clearAll();
            session.setYear(year);
        }
        if (!session.hasAssignmentSeed()) {
            session.setAssignmentSeed(ThreadLocalRandom.current().nextLong());
        }
        List<WintertideAssignmentService.PlayerMember> players = festivalPlayers(world, town, store);
        dropStalePlayerTargets(session, world, players);
        List<WintertideAssignmentService.Resident> residents = giftableResidents(store, plugin, town.getTownId());
        Set<UUID> before = new LinkedHashSet<>(session.assignedVillagerUuids());
        WintertideAssignmentService.assignAll(
            session, players, residents, session.getAssignmentSeed()
        );
        List<UUID> newlyAssigned = new ArrayList<>();
        for (UUID villagerUuid : session.assignedVillagerUuids()) {
            if (!before.contains(villagerUuid)) {
                newlyAssigned.add(villagerUuid);
            }
        }
        if (!newlyAssigned.isEmpty()) {
            FestivalAttendanceService.interruptVillagerUuids(store, newlyAssigned);
        }
    }

    public static boolean canGiveToVillager(
        @Nonnull TownRecord town,
        @Nonnull Store<EntityStore> store,
        @Nonnull UUID playerUuid,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (!isWintertideActive(town) || npcRef == null || !npcRef.isValid()) {
            return false;
        }
        WintertideSession session = sessionFor(town, store);
        if (session.hasGiven(playerUuid)) {
            return false;
        }
        WintertideTarget target = session.getOutgoing(playerUuid);
        if (target == null || !target.isVillager()) {
            return false;
        }
        UUIDComponent nu = store.getComponent(npcRef, UUIDComponent.getComponentType());
        return nu != null && target.getUuid().equals(nu.getUuid());
    }

    public static boolean holdingItem(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> playerRef) {
        InventoryComponent.Hotbar hotbar = store.getComponent(playerRef, InventoryComponent.Hotbar.getComponentType());
        ItemStack inHand = hotbar != null ? hotbar.getActiveItem() : null;
        return !ItemStack.isEmpty(inHand);
    }

    public static void applyVillagerGift(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull DialogueActionBatchResult out
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Player player = store.getComponent(playerRef, Player.getComponentType());
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (plugin == null || player == null || pu == null || npcRef == null || !npcRef.isValid()) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = resolveTown(playerRef, store, npcRef);
        if (town == null || !canGiveToVillager(town, store, pu.getUuid(), npcRef)) {
            return;
        }
        InventoryComponent.Hotbar hotbar = store.getComponent(playerRef, InventoryComponent.Hotbar.getComponentType());
        ItemStack inHand = hotbar != null ? hotbar.getActiveItem() : null;
        if (ItemStack.isEmpty(inHand)) {
            return;
        }
        NPCComponent npc = store.getComponent(npcRef, NPCComponent.getComponentType());
        if (npc == null || npc.getRoleName() == null || npc.getRoleName().isBlank()) {
            return;
        }
        VillagerDefinition def = plugin.getVillagerDefinitionCatalog().byNpcRoleId(npc.getRoleName().trim());
        GiftPreference tier = VillagerGiftRules.classifyItem(inHand.getItemId(), def);
        if (!removeOneFromActiveHotbar(playerRef, store, inHand)) {
            return;
        }
        applyReputation(playerRef, store, npcRef, plugin, tm, town, def, npc.getRoleName().trim(), inHand.getItemId(), tier);
        awardTickets(player, playerRef, store, WintertideIds.ticketCount(tier));
        VillagerGiftService.playLoveGiftParticles(npcRef, store);
        WintertideSession session = sessionFor(town, store);
        session.markGiven(pu.getUuid());
        session.setLastOutgoingPreference(pu.getUuid(), tier);
        queueIncomingSeek(store, session, pu.getUuid());
        String node =
            switch (tier) {
                case LOVE -> "gift_love";
                case LIKE -> "gift_like";
                case NEUTRAL -> "gift_neutral";
                case DISLIKE -> "gift_dislike";
            };
        Ref<EntityStore> villagerRef = npcRef;
        out.setCloseDialogue(true);
        out.setAfterClose(
            () -> openDialogue(playerRef, store, villagerRef, WintertideIds.DIALOGUE_GIFT_REACTION, node)
        );
    }

    public static void beginPlayerGift(
        @Nonnull Ref<EntityStore> giverRef,
        @Nonnull Ref<EntityStore> receiverRef,
        @Nonnull Store<EntityStore> store
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUIDComponent giverUuid = store.getComponent(giverRef, UUIDComponent.getComponentType());
        UUIDComponent receiverUuid = store.getComponent(receiverRef, UUIDComponent.getComponentType());
        Player giver = store.getComponent(giverRef, Player.getComponentType());
        Player receiver = store.getComponent(receiverRef, Player.getComponentType());
        PlayerRef receiverPr = store.getComponent(receiverRef, PlayerRef.getComponentType());
        if (plugin == null
            || giverUuid == null
            || receiverUuid == null
            || giver == null
            || receiver == null
            || receiverPr == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownRecord town = resolveTown(giverRef, store, null);
        if (town == null || !isWintertideActive(town)) {
            return;
        }
        WintertideSession session = sessionFor(town, store);
        WintertideTarget target = session.getOutgoing(giverUuid.getUuid());
        if (target == null
            || !target.isPlayer()
            || !receiverUuid.getUuid().equals(target.getUuid())
            || session.hasGiven(giverUuid.getUuid())) {
            return;
        }
        if (session.getPendingPlayerGift() != null) {
            return;
        }
        InventoryComponent.Hotbar hotbar = store.getComponent(giverRef, InventoryComponent.Hotbar.getComponentType());
        ItemStack inHand = hotbar != null ? hotbar.getActiveItem() : null;
        if (ItemStack.isEmpty(inHand) || !removeOneFromActiveHotbar(giverRef, store, inHand)) {
            return;
        }
        // The gift is the very item that left the giver's hand, kept whole. It is also saved with the town until it
        // is answered, so neither a restart nor the festival ending can lose it.
        ItemStack gift = inHand.withQuantity(1) != null ? inHand.withQuantity(1) : inHand;
        holdGift(world, town, session, giverUuid.getUuid(), receiverUuid.getUuid(), gift);
        openDialogue(receiverRef, store, null, WintertideIds.DIALOGUE_PLAYER_RATE, "rate");
    }

    /**
     * One item has left the giver's hand. It waits in the session for the receiver's answer and is saved with the
     * town at once.
     */
    public static void holdGift(
        @Nonnull World world,
        @Nonnull TownRecord town,
        @Nonnull WintertideSession session,
        @Nonnull UUID giver,
        @Nonnull UUID receiver,
        @Nonnull ItemStack gift
    ) {
        session.setPendingPlayerGift(new WintertideSession.PendingPlayerGift(giver, receiver, gift));
        town.festivalHeldItems().holdWintertideGift(giver, receiver, gift);
        com.hexvane.aetherhaven.festival.FestivalHeldItemsService.saved(world, town);
    }

    public static void applyPlayerRating(
        @Nonnull Ref<EntityStore> receiverRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull GiftPreference preference,
        @Nonnull DialogueActionBatchResult out
    ) {
        UUIDComponent receiverUuid = store.getComponent(receiverRef, UUIDComponent.getComponentType());
        TownRecord town = resolveTown(receiverRef, store, null);
        if (receiverUuid == null || town == null) {
            out.setCloseDialogue(true);
            return;
        }
        WintertideSession session = sessionFor(town, store);
        WintertideSession.PendingPlayerGift pending = session.getPendingPlayerGift();
        if (pending == null || !pending.receiverUuid().equals(receiverUuid.getUuid())) {
            out.setCloseDialogue(true);
            return;
        }
        Ref<EntityStore> giverRef = store.getExternalData().getRefFromUUID(pending.giverUuid());
        Player giver = giverRef != null && giverRef.isValid()
            ? store.getComponent(giverRef, Player.getComponentType())
            : null;
        Player receiver = store.getComponent(receiverRef, Player.getComponentType());
        // The receiver takes the item itself. With a full inventory it lands at their feet, and if they cannot take
        // it at all it goes back to the giver.
        World giftWorld = store.getExternalData().getWorld();
        town.festivalHeldItems().clearWintertideGift();
        if (receiver != null && com.hexvane.aetherhaven.festival.FestivalHeldItemsService.handBack(store, receiverRef, pending.stack())) {
            com.hexvane.aetherhaven.festival.FestivalRewardQueue.queueOutcome(
                receiverUuid.getUuid(), com.hexvane.aetherhaven.festival.FestivalRewardQueue.Outcome.GIFTED);
            FestivalRewardNotify.notify(store, receiverRef, pending.stack());
        } else {
            com.hexvane.aetherhaven.festival.FestivalHeldItemsService.giveOrOwe(
                giftWorld, store, town.festivalHeldItems(), pending.giverUuid(), pending.stack());
        }
        com.hexvane.aetherhaven.festival.FestivalHeldItemsService.saved(giftWorld, town);
        if (giver != null && giverRef != null) {
            awardTickets(giver, giverRef, store, WintertideIds.ticketCount(preference));
        }
        session.markGiven(pending.giverUuid());
        session.setLastOutgoingPreference(pending.giverUuid(), preference);
        session.setPendingPlayerGift(null);
        if (giverRef != null && giverRef.isValid()) {
            queueIncomingSeek(store, session, pending.giverUuid());
        }
        WintertidePlayerGiftInteractSync.clear(receiverRef, store);
        out.setCloseDialogue(true);
    }

    public static void onDialogueDismissed(
        @Nonnull String treeId,
        @Nonnull UUID playerUuid,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (WintertideIds.DIALOGUE_INCOMING.equals(treeId)) {
            Ref<EntityStore> playerRef = store.getExternalData().getRefFromUUID(playerUuid);
            if (playerRef != null && playerRef.isValid()) {
                giveIncomingGift(playerRef, store, npcRef);
            }
            return;
        }
        if (!WintertideIds.DIALOGUE_PLAYER_RATE.equals(treeId)) {
            return;
        }
        // The receiver may be a visitor from another town, so the town is found by the gift that waits for them.
        TownRecord town = townAwaitingAnswerFrom(store, playerUuid);
        if (town == null) {
            return;
        }
        WintertideSession session = WintertideSessionIndex.get(town.getTownId());
        if (session == null) {
            return;
        }
        WintertideSession.PendingPlayerGift pending = session.getPendingPlayerGift();
        if (pending == null || !pending.receiverUuid().equals(playerUuid)) {
            return;
        }
        returnPendingGift(store.getExternalData().getWorld(), store, town, session);
        com.hexvane.aetherhaven.festival.FestivalHeldItemsService.saved(store.getExternalData().getWorld(), town);
    }

    /**
     * A gift that will not be answered goes back to its giver: at once when they are in this world, otherwise it is
     * set aside with the town and handed over the next time they are. Never dropped unseen and never deleted. The
     * caller saves the town.
     *
     * @param session the live session, or null when there is none (after a restart, or once the festival is over)
     */
    public static void returnPendingGift(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull TownRecord town,
        @Nullable WintertideSession session
    ) {
        WintertideSession.PendingPlayerGift pending = session != null ? session.getPendingPlayerGift() : null;
        if (session != null) {
            session.setPendingPlayerGift(null);
        }
        if (pending == null && !town.hasFestivalHeldItems()) {
            return;
        }
        var held = town.festivalHeldItems();
        var saved = held.wintertideGift();
        // The session's gift and the town's saved one are the same gift: it is handed back once.
        UUID giver = pending != null ? pending.giverUuid() : saved != null ? saved.giver() : null;
        ItemStack stack = pending != null ? pending.stack() : saved != null ? saved.stack() : null;
        if (giver == null || ItemStack.isEmpty(stack)) {
            // Nothing readable to hand over. Saved text that cannot be read is left for a later version, not deleted.
            return;
        }
        held.clearWintertideGift();
        com.hexvane.aetherhaven.festival.FestivalHeldItemsService.giveOrOwe(world, store, held, giver, stack);
    }

    /**
     * Minute check for a gift saved with the town. One that a receiver who is here is still answering is left alone;
     * any other (the server restarted, the festival ended, the receiver left) goes back to its giver.
     *
     * @return true when the town's held items changed
     */
    public static boolean settleHeldGift(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull TownRecord town) {
        if (!town.hasFestivalHeldItems() || town.festivalHeldItems().wintertideGift() == null) {
            return false;
        }
        WintertideSession session = WintertideSessionIndex.get(town.getTownId());
        WintertideSession.PendingPlayerGift pending = session != null ? session.getPendingPlayerGift() : null;
        if (pending != null
            && com.hexvane.aetherhaven.festival.FestivalHeldItemsService.onlineRef(world, pending.receiverUuid()) != null
            && System.currentTimeMillis() - session.getPendingSinceMs() < ANSWER_MS) {
            return false;
        }
        var before = town.festivalHeldItems().wintertideGift();
        returnPendingGift(world, store, town, session);
        return town.festivalHeldItems().wintertideGift() != before;
    }

    public static void giveIncomingGift(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        Player player = store.getComponent(playerRef, Player.getComponentType());
        TownRecord town = resolveTown(playerRef, store, npcRef);
        if (pu == null || player == null || town == null) {
            return;
        }
        WintertideSession session = sessionFor(town, store);
        if (session.hasReceived(pu.getUuid())) {
            return;
        }
        WintertideTarget incoming = session.getIncoming(pu.getUuid());
        if (incoming == null || !incoming.isVillager()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        VillagerDefinition def = null;
        String kind = incoming.getVillagerKind();
        if (plugin != null && npcRef != null && npcRef.isValid()) {
            NPCComponent npc = store.getComponent(npcRef, NPCComponent.getComponentType());
            if (npc != null && npc.getRoleName() != null) {
                def = plugin.getVillagerDefinitionCatalog().byNpcRoleId(npc.getRoleName().trim());
            }
        }
        Random rnd = new Random(
            session.getAssignmentSeed()
                ^ pu.getUuid().getLeastSignificantBits()
                ^ incoming.getUuid().getMostSignificantBits()
        );
        for (ItemStack stack : WintertideGifts.toItemStacks(WintertideGifts.pick(kind, def, rnd))) {
            FestivalRewardNotify.giveGift(player, playerRef, store, stack);
        }
        session.markReceived(pu.getUuid());
        if (npcRef != null && npcRef.isValid()) {
            WintertideGiftSeekSystem.clearSeek(npcRef, store);
        }
    }

    public static void queueIncomingSeek(
        @Nonnull Store<EntityStore> store,
        @Nonnull WintertideSession session,
        @Nonnull UUID playerUuid
    ) {
        if (session.hasReceived(playerUuid) || session.isSeekQueued(playerUuid)) {
            return;
        }
        WintertideTarget incoming = session.getIncoming(playerUuid);
        if (incoming == null || !incoming.isVillager()) {
            return;
        }
        Ref<EntityStore> npcRef = store.getExternalData().getRefFromUUID(incoming.getUuid());
        if (npcRef == null || !npcRef.isValid()) {
            return;
        }
        WintertideGiftSeekSystem.startSeek(npcRef, store, playerUuid);
        session.markSeekQueued(playerUuid);
    }

    /**
     * Everyone who takes part in this town's Wintertide: online members plus any visitor standing in the town, so
     * a guest at the festival is given somebody to hand a present to.
     */
    @Nonnull
    static List<WintertideAssignmentService.PlayerMember> festivalPlayers(
        @Nonnull World world,
        @Nonnull TownRecord town,
        @Nonnull Store<EntityStore> store
    ) {
        Set<UUID> online = TownOnlinePresence.collectOnlinePlayerUuids(world);
        Set<UUID> taking = new LinkedHashSet<>();
        UUID ownerUuid = town.getOwnerUuid();
        if (ownerUuid != null && online.contains(ownerUuid)) {
            taking.add(ownerUuid);
        }
        for (UUID member : town.getMemberPlayerUuids()) {
            if (online.contains(member)) {
                taking.add(member);
            }
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin != null) {
            taking.addAll(FestivalOpenAccess.playersAttending(plugin, town, store));
        }
        List<WintertideAssignmentService.PlayerMember> out = new ArrayList<>();
        for (UUID playerUuid : taking) {
            String name =
                town.isOwner(playerUuid)
                    ? TownPlayerLookup.ownerDisplayName(world, town)
                    : TownPlayerLookup.displayNameForUuid(world, playerUuid);
            out.add(new WintertideAssignmentService.PlayerMember(playerUuid, name));
        }
        return out;
    }

    private static void dropStalePlayerTargets(
        @Nonnull WintertideSession session,
        @Nonnull World world,
        @Nonnull List<WintertideAssignmentService.PlayerMember> onlineTownMembers
    ) {
        Set<UUID> onlineWorld = TownOnlinePresence.collectOnlinePlayerUuids(world);
        for (UUID giver : List.copyOf(session.assignedPlayerUuids())) {
            if (session.hasGiven(giver)) {
                continue;
            }
            WintertideTarget outgoing = session.getOutgoing(giver);
            if (outgoing != null && outgoing.isPlayer() && !onlineWorld.contains(outgoing.getUuid())) {
                session.removeOutgoing(giver);
            }
            WintertideTarget incoming = session.getIncoming(giver);
            if (incoming != null && incoming.isPlayer()) {
                session.removeIncoming(giver);
            }
        }
    }

    public static void onTownMemberPlayerReady(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull UUID playerUuid
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownForPlayerInWorld(playerUuid);
        if (!isWintertideActive(town)) {
            return;
        }
        sessionFor(town, store);
    }

    /**
     * Sets who this player should give a Wintertide gift to. Used by the creative festival command.
     * Clears their given flag so they can give again.
     */
    @Nullable
    public static WintertideTarget applyForcedOutgoing(
        @Nonnull TownRecord town,
        @Nonnull Store<EntityStore> store,
        @Nonnull UUID playerUuid,
        @Nonnull String rawTarget
    ) {
        if (!isWintertideActive(town)) {
            return null;
        }
        WintertideSession session = sessionFor(town, store);
        WintertideTarget target = resolveForcedOutgoing(town, store, playerUuid, rawTarget);
        if (target == null) {
            return null;
        }
        session.putOutgoing(playerUuid, target);
        session.clearGiven(playerUuid);
        WintertideSession.PendingPlayerGift pending = session.getPendingPlayerGift();
        if (pending != null && playerUuid.equals(pending.giverUuid())) {
            // Their unanswered gift is theirs again, not gone.
            returnPendingGift(store.getExternalData().getWorld(), store, town, session);
            com.hexvane.aetherhaven.festival.FestivalHeldItemsService.saved(store.getExternalData().getWorld(), town);
        }
        if (target.isVillager()) {
            FestivalAttendanceService.interruptVillagerUuids(store, List.of(target.getUuid()));
        }
        return target;
    }

    @Nullable
    private static WintertideTarget resolveForcedOutgoing(
        @Nonnull TownRecord town,
        @Nonnull Store<EntityStore> store,
        @Nonnull UUID selfUuid,
        @Nonnull String rawTarget
    ) {
        World world = store.getExternalData().getWorld();
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (world == null || plugin == null) {
            return null;
        }
        String trimmed = rawTarget.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        UUID playerUuid = TownPlayerLookup.resolvePlayerUuid(world, trimmed);
        if (playerUuid != null) {
            if (selfUuid.equals(playerUuid)) {
                return null;
            }
            if (!TownOnlinePresence.collectOnlinePlayerUuids(world).contains(playerUuid)) {
                return null;
            }
            return WintertideTarget.player(playerUuid, TownPlayerLookup.displayNameForUuid(world, playerUuid));
        }
        List<WintertideAssignmentService.Resident> residents = giftableResidents(store, plugin, town.getTownId());
        WintertideAssignmentService.Resident byName = null;
        int nameHits = 0;
        for (WintertideAssignmentService.Resident resident : residents) {
            if (trimmed.equalsIgnoreCase(resident.displayName())) {
                byName = resident;
                nameHits++;
            }
        }
        if (nameHits == 1 && byName != null) {
            return WintertideTarget.villager(byName.uuid(), byName.kind(), byName.displayName());
        }
        TownVillagerTargetResolver.Outcome resolved =
            TownVillagerTargetResolver.resolve(town, world, store, trimmed);
        if (resolved.isOk()) {
            UUID villagerUuid = resolved.villagerUuidOrThrow();
            for (WintertideAssignmentService.Resident resident : residents) {
                if (villagerUuid.equals(resident.uuid())) {
                    return WintertideTarget.villager(resident.uuid(), resident.kind(), resident.displayName());
                }
            }
        }
        for (WintertideAssignmentService.Resident resident : residents) {
            if (trimmed.equalsIgnoreCase(resident.uuid().toString())) {
                return WintertideTarget.villager(resident.uuid(), resident.kind(), resident.displayName());
            }
        }
        return null;
    }

    @Nonnull
    static List<WintertideAssignmentService.Resident> giftableResidents(
        @Nonnull Store<EntityStore> store,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull UUID townId
    ) {
        List<WintertideAssignmentService.Resident> out = new ArrayList<>();
        VillagerDefinitionCatalog catalog = plugin.getVillagerDefinitionCatalog();
        store.forEachChunk(
            Query.and(
                TownVillagerBinding.getComponentType(),
                UUIDComponent.getComponentType(),
                NPCComponent.getComponentType()
            ),
            (chunk, commandBuffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    TownVillagerBinding binding = chunk.getComponent(i, TownVillagerBinding.getComponentType());
                    UUIDComponent uc = chunk.getComponent(i, UUIDComponent.getComponentType());
                    NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                    if (binding == null || uc == null || npc == null) {
                        continue;
                    }
                    if (!townId.equals(binding.getTownId())) {
                        continue;
                    }
                    String kind = binding.getKind();
                    if (kind == null
                        || TownVillagerBinding.isVisitorKind(kind)
                        || TownVillagerBinding.isRescueKind(kind)
                        || TownVillagerBinding.KIND_GUARD.equals(kind)
                        || TownVillagerBinding.KIND_TOWNSFOLK.equals(kind)) {
                        continue;
                    }
                    String role = npc.getRoleName() != null ? npc.getRoleName().trim() : "";
                    VillagerDefinition def = catalog.byNpcRoleId(role);
                    if (def == null) {
                        continue;
                    }
                    Ref<EntityStore> ref = chunk.getReferenceTo(i);
                    String name = def.getDisplayName();
                    if (ref != null && ref.isValid()) {
                        name = TownResidentDisplay.resolveFromEntity(store, ref, role, plugin).displayName();
                    }
                    out.add(new WintertideAssignmentService.Resident(uc.getUuid(), kind, name));
                }
            }
        );
        return out;
    }

    private static void applyReputation(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> npcRef,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nullable VillagerDefinition def,
        @Nonnull String roleName,
        @Nonnull String itemId,
        @Nonnull GiftPreference tier
    ) {
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        UUIDComponent nu = store.getComponent(npcRef, UUIDComponent.getComponentType());
        if (pu == null || nu == null) {
            return;
        }
        int delta = WintertideIds.reputationDelta(tier);
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        boolean birthdayToday = wtr != null && def != null && VillagerBirthdayService.isBirthdayToday(def, wtr.getGameDateTime());
        if (birthdayToday && delta > 0) {
            delta *= 2;
        }
        VillagerReputationEntry e = VillagerReputationService.getOrCreateEntry(town, pu.getUuid(), nu.getUuid());
        World world = store.getExternalData().getWorld();
        int before = e.getReputation();
        if (delta != 0) {
            VillagerReputationService.addReputationInternal(town, world, pu.getUuid(), nu.getUuid(), e, delta, tm);
        } else {
            tm.updateTown(town);
        }
        VillagerGiftService.notifyReputationChange(playerRef, store, e.getReputation() - before);
        long day = VillagerReputationService.currentGameEpochDay(store);
        town.appendVillagerGiftLog(roleName, new VillagerGiftLogEntry(itemId, tier, pu.getUuid().toString(), day));
        tm.updateTown(town);
    }

    private static void awardTickets(
        @Nonnull Player player,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        int count
    ) {
        if (count <= 0) {
            return;
        }
        FestivalRewardNotify.giveAndNotify(
            player,
            playerRef,
            store,
            new ItemStack(WintertideIds.WINTER_TICKET_ITEM_ID, count)
        );
    }

    static void openDialogue(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull String treeId,
        @Nonnull String entryNodeId
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Player player = store.getComponent(playerRef, Player.getComponentType());
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (plugin == null || player == null || pr == null || plugin.getDialogueCatalog().get(treeId) == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        player
            .getPageManager()
            .openCustomPage(
                playerRef,
                store,
                new com.hexvane.aetherhaven.ui.DialoguePage(
                    pr,
                    plugin.getDialogueCatalog(),
                    plugin.createDialogueWorldView(world, npcRef),
                    treeId,
                    entryNodeId,
                    npcRef
                )
            );
    }

    private static boolean removeOneFromActiveHotbar(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull ItemStack inHand
    ) {
        InventoryComponent.Hotbar hotbar = store.getComponent(playerRef, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null) {
            return false;
        }
        byte slot = hotbar.getActiveSlot();
        if (slot < 0) {
            return false;
        }
        ItemContainer container = hotbar.getInventory();
        int q = inHand.getQuantity();
        ItemStack replacement;
        if (q <= 1) {
            replacement = ItemStack.EMPTY;
        } else {
            ItemStack dec = inHand.withQuantity(q - 1);
            replacement = dec != null ? dec : ItemStack.EMPTY;
        }
        // Only an item that really left the hand becomes a gift. Otherwise it would exist twice.
        return container.replaceItemStackInSlot(slot, inHand, replacement).succeeded();
    }

    @Nullable
    public static TownRecord resolveTown(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        if (npcRef != null && npcRef.isValid()) {
            UUIDComponent npcUuid = store.getComponent(npcRef, UUIDComponent.getComponentType());
            if (npcUuid != null) {
                String id = npcUuid.getUuid().toString();
                for (TownRecord town : tm.allTowns()) {
                    if (!isWintertideActive(town)) {
                        continue;
                    }
                    for (String raw : town.getActiveFestivalNpcEntityUuids()) {
                        if (raw != null && id.equalsIgnoreCase(raw.trim())) {
                            return town;
                        }
                    }
                }
            }
            TownVillagerBinding binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
            if (binding != null && binding.getTownId() != null) {
                TownRecord town = tm.getTown(binding.getTownId());
                if (isWintertideActive(town)) {
                    return town;
                }
            }
        }
        UUIDComponent pu = store.getComponent(playerRef, UUIDComponent.getComponentType());
        if (pu != null) {
            TownRecord home = tm.findTownForPlayerInWorld(pu.getUuid());
            if (isWintertideActive(home)) {
                return home;
            }
        }
        // A visitor has no home town here, so fall back to the town they are standing in.
        TransformComponent tc = store.getComponent(playerRef, TransformComponent.getComponentType());
        if (tc != null && world != null) {
            TownRecord standingIn =
                tm.findTownContainingBlock(
                    world.getName(),
                    (int) Math.floor(tc.getPosition().x),
                    (int) Math.floor(tc.getPosition().z)
                );
            if (isWintertideActive(standingIn)) {
                return standingIn;
            }
        }
        return null;
    }

    @Nullable
    public static TownRecord resolveTownByPlayerUuid(@Nonnull Store<EntityStore> store, @Nonnull UUID playerUuid) {
        return resolveTownByPlayer(store, playerUuid);
    }

    @Nullable
    private static TownRecord townAwaitingAnswerFrom(@Nonnull Store<EntityStore> store, @Nonnull UUID receiver) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
        for (TownRecord candidate : tm.allTowns()) {
            WintertideSession session = WintertideSessionIndex.get(candidate.getTownId());
            WintertideSession.PendingPlayerGift pending = session != null ? session.getPendingPlayerGift() : null;
            if (pending != null && receiver.equals(pending.receiverUuid())) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * How long a receiver who is here may take to answer. After that the gift goes back to its giver, so a dialogue
     * that never opened or was left open cannot hold the gift, or block the town's other gifts, for the whole festival.
     */
    private static final long ANSWER_MS = 3L * 60L * 1000L;

    @Nullable
    private static TownRecord resolveTownByPlayer(@Nonnull Store<EntityStore> store, @Nonnull UUID playerUuid) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord home = tm.findTownForPlayerInWorld(playerUuid);
        return isWintertideActive(home) ? home : null;
    }
}
