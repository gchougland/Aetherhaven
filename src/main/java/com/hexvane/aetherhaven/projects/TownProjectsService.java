package com.hexvane.aetherhaven.projects;

import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Contributing from a player's pack, finishing a project, and handing out the thanks. World thread only. */
public final class TownProjectsService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private TownProjectsService() {}

    /** How many of a row the player carries. */
    public static int carried(@Nonnull CombinedItemContainer inventory, @Nonnull ProjectDefinition def, @Nonnull String key) {
        if (ProjectDefinition.GOLD_KEY.equals(key)) {
            return (int) Math.min(Integer.MAX_VALUE, GoldCoinPayment.totalAvailable(null, inventory, false));
        }
        for (ProjectDefinition.Requirement r : def.requirements()) {
            if (!r.key().equals(key)) continue;
            return r.isResourceType()
                ? InventoryMaterials.countResourceType(inventory, r.resourceTypeId.trim())
                : InventoryMaterials.count(inventory, r.itemId.trim());
        }
        return 0;
    }

    /**
     * Gives everything the player carries for one row, up to what the project still needs. Returns a short note for
     * the page.
     */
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
        if (!town.hasMemberOrOwner(playerUuid)) return "Only members of this town can help with its projects.";
        int level = com.hexvane.aetherhaven.town.TownPopulation.levelFor(com.hexvane.aetherhaven.town.TownPopulation.count(town));
        String locked = TownProjectRules.lockedReason(def, level);
        if (locked != null) return locked + ".";
        TownProjects state = town.getProjects();
        if (state.isCompleted(def.id)) return "This project is already finished.";
        int take;
        if (free) {
            // Creative: the whole part is covered and nothing leaves the pack.
            take = TownProjectRules.remaining(state, def, key);
            if (take <= 0) return "That part is already covered.";
        } else {
            int have = carried(inventory, def, key);
            take = TownProjectRules.acceptable(state, def, key, have);
            if (TownProjectRules.remaining(state, def, key) <= 0) return "That part is already covered.";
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
                if (need == null) return "That part is not on this project.";
                InventoryMaterials.removeAll(inventory, List.of(need));
                // Record only what really left the pack.
                take = Math.min(take, have - carried(inventory, def, key));
                if (take <= 0) return "Nothing could be taken from your pack.";
            }
        }
        TownProjectRules.record(state, def, key, playerUuid.toString(), take);
        if (!playerName.isBlank()) state.progress(def.id).names().put(playerUuid.toString(), playerName);
        String note = "You gave " + take + ". Thank you!";
        if (TownProjectRules.completeIfReady(state, def)) {
            finish(world, store, tm, town, def);
            note = "That was the last of it. The project is finished!";
        }
        tm.updateTown(town);
        if (state.isCompleted(def.id)) {
            CuriosityEvents.post(CuriosityEvents.TOWN_PROJECT_COMPLETED, town.getTownId(), playerUuid, Map.of("projectId", def.id));
        }
        return note;
    }

    /** Town log, thanks for every contributor, and the one-time reputation perk. Caller saves the town. */
    static void finish(
        @Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull ProjectDefinition def
    ) {
        TownProjects state = town.getProjects();
        TownProjects.Progress progress = state.progress(def.id);
        long day = VillagerReputationService.currentGameEpochDay(store);
        TownLogService.appendEntry(town, new TownLogEntry(day, "aetherhaven_projects.log." + def.id, Map.of()));
        if (def.giftGoldCoins > 0) {
            for (String player : progress.contributors().keySet()) {
                // Only current members can open the page to collect, so only they are thanked.
                try {
                    if (!town.hasMemberOrOwner(UUID.fromString(player))) continue;
                } catch (IllegalArgumentException bad) {
                    continue;
                }
                state.unclaimedGifts().merge(player, def.giftGoldCoins, Integer::sum);
            }
        }
        ProjectDefinition.PerkType type = def.perk == null ? null : def.perk.parsed();
        if (type == ProjectDefinition.PerkType.REPUTATION) {
            // A failure here must never stop the project from being saved: the items are already taken.
            try {
                grantReputation(world, store, tm, town, progress.contributors().keySet(), def.perk.amount);
            } catch (RuntimeException ex) {
                LOG.atWarning().withCause(ex).log("Town project %s could not give its reputation perk", def.id);
            }
        }
        LOG.atInfo().log("Town project %s finished in town %s by %d contributors", def.id, town.getTownId(), progress.contributors().size());
    }

    /**
     * Every contributor gains reputation with every core villager. A loaded villager goes through the usual check that
     * it can be befriended; one in an unloaded chunk is credited on its saved record.
     */
    public static void grantReputation(
        @Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull TownManager tm, @Nonnull TownRecord town,
        @Nonnull java.util.Collection<String> players, int amount
    ) {
        List<UUID> villagers = coreVillagers(town);
        for (String player : players) {
            UUID playerUuid;
            try { playerUuid = UUID.fromString(player); } catch (IllegalArgumentException bad) { continue; }
            for (UUID villager : villagers) {
                var entry = VillagerReputationService.getOrCreateEntry(town, playerUuid, villager);
                if (store.getExternalData().getRefFromUUID(villager) != null) {
                    VillagerReputationService.addReputationInternal(town, world, playerUuid, villager, entry, amount, tm);
                } else {
                    VillagerReputationService.setReputationCrossingMilestones(world, town, tm, playerUuid, villager, entry.getReputation() + amount);
                }
            }
        }
    }

    /** Last known entity of every core villager (townsfolk have no reputation). */
    @Nonnull
    static List<UUID> coreVillagers(@Nonnull TownRecord town) {
        List<UUID> out = new ArrayList<>();
        var plugin = com.hexvane.aetherhaven.AetherhavenPlugin.get();
        UUID nil = new UUID(0L, 0L);
        for (ResidentNpcRecord r : town.getResidentNpcRecords()) {
            if (r == null || r.getTownsfolkIdentity() != null) continue;
            UUID id = r.getLastEntityUuid();
            if (id == null || nil.equals(id) || out.contains(id)) continue;
            // Guards and other residents that cannot be befriended get nothing, loaded or not.
            if (plugin != null && !com.hexvane.aetherhaven.villager.VillagerBefriendableResolver
                    .isBefriendableByRoleId(r.getNpcRoleId().trim(), plugin)) continue;
            out.add(id);
        }
        return out;
    }

    /** Hands over thank-you gold waiting for this player. Returns the coins given; the rest waits. */
    public static int deliverGifts(
        @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull UUID playerUuid, @Nonnull CombinedItemContainer inventory
    ) {
        @Nullable TownProjects state = town.peekProjects();
        if (state == null) return 0;
        Integer owed = state.unclaimedGifts().get(playerUuid.toString());
        if (owed == null || owed <= 0) return 0;
        ItemStack coins = new ItemStack(GoldCoinPayment.coinItemId(), owed);
        if (!inventory.canAddItemStack(coins) || !inventory.addItemStack(coins).succeeded()) return 0;
        state.unclaimedGifts().remove(playerUuid.toString());
        tm.updateTown(town);
        return owed;
    }
}
