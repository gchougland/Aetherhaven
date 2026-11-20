package com.hexvane.aetherhaven.noticeboard;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.reputation.VillagerReputationEntry;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownOnlinePresence;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.VillagerBefriendableResolver;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The engine side of the Notice Board: posting each day's requests and handing items over. */
public final class NoticeBoardService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final String LOG_HELPED = "aetherhaven_noticeboard.log.helped";
    static final String MSG_POSTED = "aetherhaven_noticeboard.posted";

    /**
     * What happened when a player tried to hand items over. {@code goldToTreasury} is true when the pack was full.
     * {@code reputation} is true when the villager was there to receive friendship (granted, or already at maximum).
     */
    public record HandOver(@Nonnull NoticeBoardRules.Refusal refusal, int gold, int bonus, boolean reputation, boolean goldToTreasury) {}

    private NoticeBoardService() {}

    /** Core villagers who live in the town (townsfolk and villagers awaiting revival are left out). */
    @Nonnull
    public static List<NoticeBoardRules.Resident> coreResidents(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town) {
        var catalog = plugin.getVillagerDefinitionCatalog();
        List<NoticeBoardRules.Resident> out = new ArrayList<>();
        for (ResidentNpcRecord r : town.getResidentNpcRecords()) {
            if (r == null || r.getTownsfolkIdentity() != null || r.isPendingDawnRevival()) {
                continue;
            }
            String roleId = r.getNpcRoleId();
            if (roleId == null || roleId.isBlank()) {
                continue;
            }
            VillagerDefinition def = catalog.byNpcRoleId(roleId);
            if (def == null) {
                continue;
            }
            String kind = def.getDialogueVillagerKind();
            if (kind == null || kind.isBlank()) {
                kind = r.getKind();
            }
            out.add(new NoticeBoardRules.Resident(roleId, kind == null ? "" : kind));
        }
        return out;
    }

    /** Posts today's requests if the board still shows an older day. Returns true when the town changed. */
    public static boolean ensureToday(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, long today) {
        TownNoticeBoard board = town.getNoticeBoard();
        if (NoticeBoardRules.isCurrent(board, today)) {
            return false;
        }
        NoticeBoardCatalog catalog = NoticeBoardCatalog.get();
        board.post(today, NoticeBoardRules.pick(coreResidents(plugin, town), catalog::optionsFor, today, town.getTownId()));
        return true;
    }

    @Nullable
    public static UUID villagerEntityUuid(@Nonnull TownRecord town, @Nonnull String roleId) {
        for (ResidentNpcRecord r : town.getResidentNpcRecords()) {
            if (r != null && roleId.equals(r.getNpcRoleId())) {
                return r.getLastEntityUuid();
            }
        }
        return null;
    }

    /** Takes the items from the player's pack and pays them. Runs on the world thread. */
    @Nonnull
    public static HandOver handOver(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull UUID playerUuid,
        @Nonnull String playerName,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        int index,
        @Nullable Long shownDay
    ) {
        long today = VillagerReputationService.currentGameEpochDay(store);
        TownNoticeBoard board = town.getNoticeBoard();
        // The page the player clicked showed an older posting: index would point at a different request now.
        if (shownDay == null || !shownDay.equals(board.getDay())) {
            return new HandOver(NoticeBoardRules.Refusal.STALE, 0, 0, false, false);
        }
        if (index < 0 || index >= board.getRequests().size()) {
            return new HandOver(NoticeBoardRules.Refusal.UNKNOWN, 0, 0, false, false);
        }
        TownNoticeBoard.Request request = board.getRequests().get(index);
        ItemContainer pack = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        int carried = InventoryMaterials.count(pack, request.getItemId());
        NoticeBoardRules.Refusal refusal = NoticeBoardRules.canFulfil(board, index, today, carried);
        if (refusal != NoticeBoardRules.Refusal.OK) {
            return new HandOver(refusal, 0, 0, false, false);
        }
        if (!pack.removeItemStack(new ItemStack(request.getItemId(), request.getCount())).succeeded()) {
            return new HandOver(NoticeBoardRules.Refusal.NOT_ENOUGH, 0, 0, false, false);
        }
        int bonus = NoticeBoardRules.fulfil(board, index, playerUuid.toString());
        boolean toTreasury = !pay(store, playerRef, town, request.getGold() + bonus);
        // Friendship can only be given to a villager whose entity is loaded and befriendable (the same check
        // addReputationInternal makes). Check first, so no empty reputation row is written and the page tells the truth.
        boolean present = false;
        UUID villager = villagerEntityUuid(town, request.getVillagerRoleId());
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (villager != null && plugin != null) {
            try {
                Store<EntityStore> worldStore = world.getEntityStore().getStore();
                Ref<EntityStore> npcRef = worldStore.getExternalData().getRefFromUUID(villager);
                if (VillagerBefriendableResolver.isBefriendable(worldStore, npcRef, plugin)) {
                    present = true;
                    VillagerReputationEntry entry = VillagerReputationService.getOrCreateEntry(town, playerUuid, villager);
                    VillagerReputationService.addReputationInternal(
                        town, world, playerUuid, villager, entry, NoticeBoardRules.REPUTATION_PER_REQUEST, tm);
                }
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Notice board reputation failed for %s", request.getVillagerRoleId());
            }
        }
        VillagerDefinition def = plugin == null ? null : plugin.getVillagerDefinitionCatalog().byNpcRoleId(request.getVillagerRoleId());
        Map<String, String> params = new LinkedHashMap<>();
        params.put("player", playerName);
        params.put("villager", NoticeBoardPage.nameOf(def, request.getKind()));
        params.put("count", String.valueOf(request.getCount()));
        params.put("item", request.getItemId());
        params.put("_itemId", request.getItemId());
        TownLogService.appendEntry(town, new TownLogEntry(today, LOG_HELPED, params));
        tm.updateTown(town);
        CuriosityEvents.post(CuriosityEvents.NOTICE_REQUEST_DONE, town.getTownId(), playerUuid,
            Map.of("villager", request.getVillagerRoleId(), "itemId", request.getItemId()));
        return new HandOver(NoticeBoardRules.Refusal.OK, request.getGold(), bonus, present, toTreasury);
    }

    /** Gives gold to the player; when the pack is full it goes to the town treasury instead. Returns false then. */
    private static boolean pay(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> playerRef, @Nonnull TownRecord town, int gold) {
        if (gold <= 0) {
            return true;
        }
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (player != null) {
            var tx = player.giveItem(new ItemStack(GoldCoinPayment.coinItemId(), gold), playerRef, store);
            if (tx != null && tx.succeeded()) {
                // A nearly full pack can take part of the stack: the coins that did not fit go to the treasury.
                ItemStack remainder = tx.getRemainder();
                int notAdded = ItemStack.isEmpty(remainder) ? 0 : Math.min(gold, remainder.getQuantity());
                if (notAdded <= 0) {
                    return true;
                }
                town.addTreasuryGoldCoins(notAdded);
                return false;
            }
        }
        town.addTreasuryGoldCoins(gold);
        return false;
    }

    /** Posts each town's requests once a game hour when a member is online, so they appear at dawn. */
    @Nonnull
    public static GameTimeTickListener listener(@Nonnull AetherhavenPlugin core) {
        return new GameTimeTickListener() {
            @Override
            public void onSmoothGameMinuteAdvanced(
                @Nonnull Store<EntityStore> store, @Nonnull World world, @Nonnull WorldTimeResource wtr, long prev, long now
            ) {
                // The hub can advance several minutes at once, so look for a crossed hour rather than minute zero.
                if (Math.floorDiv(prev, 60L) != Math.floorDiv(now, 60L)) {
                    tickWorld(core, store, world);
                }
            }

            @Override
            public void onGameTimeDiscontinuity(
                @Nonnull Store<EntityStore> store, @Nonnull World world, @Nonnull WorldTimeResource wtr,
                @Nonnull Instant from, @Nonnull Instant to, @Nonnull LocalDateTime toDateTime, boolean backward
            ) {
                tickWorld(core, store, world);
            }
        };
    }

    /** Tells the town's online members that fresh requests are up. */
    private static void announce(@Nonnull World world, @Nonnull TownRecord town) {
        for (com.hypixel.hytale.server.core.universe.PlayerRef pr : world.getPlayerRefs()) {
            if (pr != null && pr.getUuid() != null && town.hasMemberOrOwner(pr.getUuid())) {
                pr.sendMessage(com.hypixel.hytale.server.core.Message.translation(MSG_POSTED)
                    .param("count", String.valueOf(town.getNoticeBoard().getRequests().size()))
                    .param("town", town.getDisplayName()));
            }
        }
    }

    static void tickWorld(@Nonnull AetherhavenPlugin core, @Nonnull Store<EntityStore> store, @Nonnull World world) {
        if (!com.hexvane.aetherhaven.plugin.AetherhavenFeatures.isLoaded(com.hexvane.aetherhaven.plugin.AetherhavenPluginIds.NOTICE_BOARD)) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm == null) {
            return;
        }
        Set<UUID> online = TownOnlinePresence.collectOnlinePlayerUuids(world);
        if (online.isEmpty()) {
            return;
        }
        long today = VillagerReputationService.currentGameEpochDay(store);
        for (TownRecord town : tm.allTowns()) {
            try {
                if (TownOnlinePresence.hasAffiliatedPlayerOnline(town, online) && ensureToday(core, town, today)) {
                    tm.updateTown(town);
                    if (!town.getNoticeBoard().getRequests().isEmpty()) {
                        announce(world, town);
                    }
                }
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Notice board posting failed for a town");
            }
        }
    }
}
