package com.hexvane.aetherhaven.town;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.guild.VillagerDeathHandlerSystem;
import com.hexvane.aetherhaven.quest.QuestProgressionService;
import com.hexvane.aetherhaven.tourist.TouristPortalTickService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** House management block: assign villagers to residential plot slots. House quests finish when the player talks to that NPC. */
public final class HouseResidentAssignment {
    private HouseResidentAssignment() {}

    /**
     * Sets slot 0's home resident (or clears when {@code residentUuid} is null). Updates town data.
     *
     * @deprecated Prefer {@link #assignResident(TownRecord, UUID, int, UUID, TownManager, World, Store, ConstructionCatalog)}.
     */
    @Deprecated
    public static void assignResident(
        @Nonnull TownRecord town,
        @Nonnull UUID plotId,
        @Nullable UUID residentUuid,
        @Nonnull TownManager tm,
        @Nonnull ConstructionCatalog constructionCatalog
    ) {
        assignResident(town, plotId, 0, residentUuid, tm, null, null, constructionCatalog);
    }

    /**
     * Same as {@link #assignResident(TownRecord, UUID, UUID, TownManager, ConstructionCatalog)}; when {@code world} and {@code store} are
     * non-null, updates the resident NPC registry for revival UI.
     *
     * @deprecated Prefer {@link #assignResident(TownRecord, UUID, int, UUID, TownManager, World, Store, ConstructionCatalog)}.
     */
    @Deprecated
    public static void assignResident(
        @Nonnull TownRecord town,
        @Nonnull UUID plotId,
        @Nullable UUID residentUuid,
        @Nonnull TownManager tm,
        @Nullable World world,
        @Nullable Store<EntityStore> store,
        @Nonnull ConstructionCatalog constructionCatalog
    ) {
        assignResident(town, plotId, 0, residentUuid, tm, world, store, constructionCatalog);
    }

    /** What a request to house (or unhouse) a resident came to. Only the first two change the town. */
    public enum Outcome {
        ASSIGNED,
        CLEARED,
        /** The plot is missing, is not a house, is not finished, or has no such bed. */
        HOUSE_UNAVAILABLE,
        /** A visitor or guard whose own house quest has not been accepted. */
        NOT_ELIGIBLE,
        /** A newcomer cannot join before Town Level 2. */
        TOWN_TOO_SMALL,
        /** A newcomer needs more food than the town has. */
        SHORT_FOOD;

        public boolean changed() { return this == ASSIGNED || this == CLEARED; }
    }

    /**
     * Whether {@code residentUuid} may take the bed at {@code slotIndex}, without changing anything. A resident who
     * already belongs to the town can always be moved; only a newcomer is held to the food and town level rules.
     */
    @Nonnull
    public static Outcome check(
        @Nonnull TownRecord town,
        @Nonnull UUID plotId,
        int slotIndex,
        @Nullable UUID residentUuid,
        @Nonnull ConstructionCatalog constructionCatalog
    ) {
        PlotInstance pi = town.findPlotById(plotId);
        // Town housing never hands out a bed in an outpost's fort: those go only through the outpost's own page.
        if (pi != null && pi.getOutpostId() != null) {
            return Outcome.HOUSE_UNAVAILABLE;
        }
        if (pi == null
            || !constructionCatalog.matchesGameplayConstruction(
                pi.getConstructionId(),
                AetherhavenConstants.CONSTRUCTION_PLOT_HOUSE
            )
            || pi.getState() != PlotInstanceState.COMPLETE
            || slotIndex < 0) {
            return Outcome.HOUSE_UNAVAILABLE;
        }
        ConstructionDefinition def = constructionCatalog.get(pi.getConstructionId());
        int maxSlots = def != null ? def.getMaxHomeResidents() : 1;
        if (slotIndex >= maxSlots) {
            return Outcome.HOUSE_UNAVAILABLE;
        }
        return checkResident(town, residentUuid, constructionCatalog);
    }

    /** The rules about the resident alone, the same for a town house and an outpost bed. */
    @Nonnull
    private static Outcome checkResident(
        @Nonnull TownRecord town, @Nullable UUID residentUuid, @Nonnull ConstructionCatalog constructionCatalog
    ) {
        if (residentUuid == null) {
            return Outcome.CLEARED;
        }
        if (TownResidentEligibility.excludeFromHouseAssignmentPicker(town, residentUuid)) {
            return Outcome.NOT_ELIGIBLE;
        }
        if (!TownAdmission.isMember(town, residentUuid)) {
            if (TownPopulation.count(town) < 4) {
                return Outcome.TOWN_TOO_SMALL;
            }
            if (!TownPopulation.snapshot(town, constructionCatalog).canAdmit()) {
                return Outcome.SHORT_FOOD;
            }
        }
        return Outcome.ASSIGNED;
    }

    /**
     * Sets the plot's home resident at {@code slotIndex} (or clears when {@code residentUuid} is null). Updates town data.
     * When {@code world} and {@code store} are non-null, updates the resident NPC registry for revival UI.
     *
     * @return what happened, so the caller never reports a home that was not given
     */
    @Nonnull
    public static Outcome assignResident(
        @Nonnull TownRecord town,
        @Nonnull UUID plotId,
        int slotIndex,
        @Nullable UUID residentUuid,
        @Nonnull TownManager tm,
        @Nullable World world,
        @Nullable Store<EntityStore> store,
        @Nonnull ConstructionCatalog constructionCatalog
    ) {
        Outcome outcome = check(town, plotId, slotIndex, residentUuid, constructionCatalog);
        if (!outcome.changed()) {
            return outcome;
        }
        // A resident of an outpost who is given a house in town leaves the outpost: their posting there ends.
        boolean leavesOutpost = residentUuid != null && world != null && homeOnOutpost(town, residentUuid);
        apply(town, plotId, slotIndex, residentUuid, tm, world, store, constructionCatalog);
        if (leavesOutpost) {
            com.hexvane.aetherhaven.outpost.OutpostResidentsService.onHousedInTown(world, town, residentUuid);
        }
        return outcome;
    }

    /** True when the NPC sleeps in an outpost's fort. */
    public static boolean homeOnOutpost(@Nonnull TownRecord town, @Nonnull UUID residentUuid) {
        for (PlotInstance p : town.getPlotInstances()) {
            if (p.getOutpostId() != null && p.hasHomeResident(residentUuid)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code residentUuid} may take bed {@code slotIndex} in a repaired outpost's fort (design 12.1): the same
     * rules about the resident as a town house; the plot must be the finished building of an outpost.
     *
     * @param beds the outpost's fixed bed count (its plan's {@code beds})
     */
    @Nonnull
    public static Outcome checkOutpost(
        @Nonnull TownRecord town, @Nonnull UUID plotId, int slotIndex, int beds, @Nullable UUID residentUuid,
        @Nonnull ConstructionCatalog constructionCatalog
    ) {
        PlotInstance pi = town.findPlotById(plotId);
        if (pi == null || pi.getOutpostId() == null || pi.getState() != PlotInstanceState.COMPLETE
            || slotIndex < 0 || slotIndex >= beds) {
            return Outcome.HOUSE_UNAVAILABLE;
        }
        return checkResident(town, residentUuid, constructionCatalog);
    }

    /**
     * Gives (or clears) bed {@code slotIndex} in a repaired outpost's fort. Only the outpost resident page calls this.
     * The housing quest and a visitor's promotion run as for a town house: an outpost bed counts as a home.
     */
    @Nonnull
    public static Outcome assignOutpostResident(
        @Nonnull TownRecord town, @Nonnull UUID plotId, int slotIndex, int beds, @Nullable UUID residentUuid,
        @Nonnull TownManager tm, @Nullable World world, @Nullable Store<EntityStore> store,
        @Nonnull ConstructionCatalog constructionCatalog
    ) {
        Outcome outcome = checkOutpost(town, plotId, slotIndex, beds, residentUuid, constructionCatalog);
        if (outcome.changed()) {
            apply(town, plotId, slotIndex, residentUuid, tm, world, store, constructionCatalog);
        }
        return outcome;
    }

    private static void apply(
        @Nonnull TownRecord town,
        @Nonnull UUID plotId,
        int slotIndex,
        @Nullable UUID residentUuid,
        @Nonnull TownManager tm,
        @Nullable World world,
        @Nullable Store<EntityStore> store,
        @Nonnull ConstructionCatalog constructionCatalog
    ) {
        PlotInstance pi = town.findPlotById(plotId);
        ConstructionDefinition def = constructionCatalog.get(pi.getConstructionId());
        int maxSlots = Math.max(slotIndex + 1, def != null ? def.getMaxHomeResidents() : 1);
        if (residentUuid != null) {
            town.clearHomeResidentFromOtherPlots(plotId, residentUuid);
            // Same house: clear other slots so a villager occupies at most one bed.
            for (int i = 0; i < maxSlots; i++) {
                if (i == slotIndex) {
                    continue;
                }
                UUID existing = pi.getHomeResidentAt(i);
                if (residentUuid.equals(existing)) {
                    pi.setHomeResidentAt(i, null);
                }
            }
        }
        pi.setHomeResidentAt(slotIndex, residentUuid);
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (residentUuid != null && plugin != null) {
            String roleId = null;
            if (store != null) {
                Ref<EntityStore> residentRef = store.getExternalData().getRefFromUUID(residentUuid);
                NPCComponent npc =
                    residentRef != null && residentRef.isValid()
                        ? store.getComponent(residentRef, NPCComponent.getComponentType())
                        : null;
                roleId = npc != null ? npc.getRoleName() : null;
            }
            QuestProgressionService.onResidentAssigned(plugin, town, residentUuid, roleId);
        }
        tm.updateTown(town);
        if (residentUuid != null && world != null && store != null) {
            if (town.hasQuestActive(AetherhavenConstants.QUEST_HOUSE_GUARD)
                && residentUuid.equals(town.getQuestTargetEntityUuid(AetherhavenConstants.QUEST_HOUSE_GUARD))) {
                if (plugin != null) {
                    VillagerDeathHandlerSystem.promoteGuardToCitizen(world, plugin, town, tm, residentUuid, store);
                }
            }
            if (town.hasQuestActive(AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK)
                && residentUuid.equals(town.getQuestTargetEntityUuid(AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK))) {
                TouristPortalTickService.promoteTouristToCitizen(town, tm, residentUuid, world, store, plugin);
            }
            // Pool tourists (including promoted citizens) are tracked in touristRecords, not residentNpcRecords.
            if (TouristPortalTickService.findTouristRecord(town, residentUuid) == null) {
                ResidentRegistryService.syncHouseAssignment(town, tm, store, residentUuid);
            }
        }
    }
}
