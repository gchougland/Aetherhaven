package com.hexvane.aetherhaven.communitycenter;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.TownProjectRules;
import com.hexvane.aetherhaven.projects.TownProjects;
import com.hexvane.aetherhaven.projects.TownProjectsService;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;

/** Giving to a Community Center bundle, finishing it, and repairing its room. World thread only. */
public final class CommunityCenterService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private CommunityCenterService() {}

    /** Every member of the town, the owner first. */
    @Nonnull
    static List<String> members(@Nonnull TownRecord town) {
        List<String> out = new ArrayList<>();
        UUID owner = town.getOwnerUuid();
        if (owner != null) out.add(owner.toString());
        for (UUID m : town.getMemberPlayerUuids()) if (!out.contains(m.toString())) out.add(m.toString());
        return out;
    }

    /** Gives everything the player carries for one row of a bundle, up to what it still needs. Returns a note for the page. */
    @Nonnull
    public static String contribute(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull UUID playerUuid,
        @Nonnull String playerName,
        @Nonnull CombinedItemContainer inventory,
        @Nonnull ProjectDefinition def,
        @Nonnull String key,
        boolean free
    ) {
        if (!town.hasMemberOrOwner(playerUuid)) return "Only members of this town can help restore its Community Center.";
        CommunityCenterCatalog catalog = CommunityCenterCatalog.get();
        CommunityRoom room = catalog.roomOfBundle(def.id);
        if (room == null) return "That bundle is not part of the Community Center.";
        int level = TownPopulation.levelFor(TownPopulation.count(town));
        String locked = CommunityCenterRules.lockedReason(room, level);
        if (locked != null) return locked + ".";
        TownProjects state = town.getProjects();
        if (state.isCompleted(def.id)) return "This bundle is already complete.";
        if (TownProjectRules.remaining(state, def, key) <= 0) return "That part is already covered.";
        int take;
        if (free) {
            // Creative: the whole part is covered and nothing leaves the pack.
            take = TownProjectRules.remaining(state, def, key);
            if (take <= 0) return "That part is already covered.";
        } else {
            int have = TownProjectsService.carried(inventory, def, key);
            take = TownProjectRules.acceptable(state, def, key, have);
            if (take <= 0) return "You are not carrying anything for that part.";
            if (ProjectDefinition.GOLD_KEY.equals(key)) {
                if (!GoldCoinPayment.trySpend(town, inventory, take, false)) return "The coins could not be taken from your pack.";
            } else {
                MaterialRequirement need = null;
                for (ProjectDefinition.Requirement r : def.requirements()) {
                    if (r.key().equals(key)) {
                        need = r.isResourceType() ? MaterialRequirement.ofResourceType(r.resourceTypeId.trim(), take)
                            : MaterialRequirement.ofItem(r.itemId.trim(), take);
                        break;
                    }
                }
                if (need == null) return "That part is not in this bundle.";
                InventoryMaterials.removeAll(inventory, List.of(need));
                take = Math.min(take, have - TownProjectsService.carried(inventory, def, key));
                if (take <= 0) return "Nothing could be taken from your pack.";
            }
        }
        TownProjectRules.record(state, def, key, playerUuid.toString(), take);
        if (!playerName.isBlank()) state.progress(def.id).names().put(playerUuid.toString(), playerName);
        String note = "You gave " + take + ". Thank you!";
        if (TownProjectRules.completeIfReady(state, def)) {
            bundleFinished(store, town, room, def);
            note = "That completes the bundle! Every townsperson has " + def.giftGoldCoins + " gold waiting here.";
            if (CommunityCenterRules.repairIfReady(state, room)) {
                roomRepaired(world, store, tm, town, room);
                note = "That was the room's last bundle. The " + roomName(room) + " is being restored!";
            }
        }
        tm.updateTown(town);
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin != null) {
            RoomRepairService.placeAllStations(world, plugin, town);
            if (CommunityCenterRules.needsSwap(state, room)) RoomRepairService.applyPending(world, plugin, town.getTownId());
        }
        return note;
    }

    /** Town log and a thank-you for every member of the town. Caller saves the town. */
    static void bundleFinished(
        @Nonnull Store<EntityStore> store, @Nonnull TownRecord town, @Nonnull CommunityRoom room, @Nonnull ProjectDefinition def
    ) {
        TownProjects state = town.getProjects();
        long day = VillagerReputationService.currentGameEpochDay(store);
        TownLogService.appendEntry(town, new TownLogEntry(day, "aetherhaven_community.log.bundle." + room.id, Map.of()));
        if (def.giftGoldCoins > 0) {
            for (String member : members(town)) state.unclaimedGifts().merge(member, def.giftGoldCoins, Integer::sum);
        }
        LOG.atInfo().log("Community Center bundle %s finished in town %s", def.id, town.getTownId());
    }

    /** Town log and the room's one-time reputation. The perk was stored by {@link CommunityCenterRules#repairIfReady}. */
    static void roomRepaired(
        @Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull CommunityRoom room
    ) {
        long day = VillagerReputationService.currentGameEpochDay(store);
        TownLogService.appendEntry(town, new TownLogEntry(day, "aetherhaven_community.log.room." + room.id, Map.of()));
        int reputation = CommunityCenterRules.reputationToGive(town.getProjects(), room);
        if (reputation > 0) {
            try {
                TownProjectsService.grantReputation(world, store, tm, town, members(town), reputation);
            } catch (RuntimeException ex) {
                LOG.atWarning().withCause(ex).log("Community Center room %s could not give its reputation", room.id);
            }
        }
        LOG.atInfo().log("Community Center room %s repaired in town %s", room.id, town.getTownId());
    }

    @Nonnull
    private static String roomName(@Nonnull CommunityRoom room) {
        return room.id.replace('_', ' ');
    }
}
