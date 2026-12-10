package com.hexvane.aetherhaven.inn;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.poi.PoiEntry;
import com.hexvane.aetherhaven.production.FarmFields;
import com.hexvane.aetherhaven.production.PlotProductionState;
import com.hexvane.aetherhaven.production.ProductionCatalog;
import com.hexvane.aetherhaven.production.ProductionEffectiveCatalog;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.poi.PoiRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.ResidentRegistryService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** When the farm plot prefab completes, move Irienne from the inn pool to the farm WORK POI. Quest completes on dialogue. */
public final class FarmerPlotCompletion {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private FarmerPlotCompletion() {}

    public static void onFarmBuilt(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull UUID farmPlotId,
        @Nonnull TownManager tm
    ) {
        planStandingCrops(world, plugin, town, farmPlotId, tm);
        if (!town.hasQuestActiveOrCompleted(AetherhavenConstants.QUEST_FARM_PLOT)) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();

        PoiRegistry reg = AetherhavenWorldRegistries.getOrCreatePoiRegistry(world, plugin);
        PoiEntry work = null;
        for (PoiEntry e : reg.listByTown(town.getTownId())) {
            if (farmPlotId.equals(e.getPlotId()) && e.getTags().contains("WORK")) {
                work = e;
                break;
            }
        }
        if (work == null) {
            LOGGER.atWarning().log("No WORK POI for farm plot %s", farmPlotId);
            return;
        }

        Ref<EntityStore> farmerRef = findFarmerRef(store, town);
        if (farmerRef == null || !farmerRef.isValid()) {
            return;
        }
        UUIDComponent uuidComp = store.getComponent(farmerRef, UUIDComponent.getComponentType());
        UUID farmerUuid = uuidComp != null ? uuidComp.getUuid() : null;
        if (farmerUuid != null) {
            town.getInnPoolNpcIds().removeIf(s -> {
                try {
                    return farmerUuid.equals(UUID.fromString(s.trim()));
                } catch (Exception e) {
                    return false;
                }
            });
        }
        store.putComponent(
            farmerRef,
            TownVillagerBinding.getComponentType(),
            new TownVillagerBinding(town.getTownId(), TownVillagerBinding.KIND_FARMER, farmPlotId, farmPlotId)
        );
        VillagerAutonomySystem.promptWorkplaceTravel(
            farmerRef,
            store,
            VillagerAutonomySystem.resolveAutonomyNowMs(store)
        );
        town.addInnVisitorPoolExcludedRoleId(AetherhavenConstants.NPC_FARMER);
        if (uuidComp != null) {
            ResidentRegistryService.upsert(
                town,
                tm,
                AetherhavenConstants.NPC_FARMER,
                TownVillagerBinding.KIND_FARMER,
                farmPlotId,
                uuidComp.getUuid()
            );
        }
        tm.updateTown(town);
        LOGGER.atInfo().log("Assigned farmer to farm plot %s; pathing to work POI", farmPlotId);
    }

    /**
     * The farm arrives with crops in its beds. They become its first crop plan, so Irienne tends and harvests them
     * instead of standing at her post while the farm produces by itself.
     */
    static void planStandingCrops(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull UUID farmPlotId,
        @Nonnull TownManager tm
    ) {
        PlotInstance plot = town.findPlotById(farmPlotId);
        if (plot == null) {
            return;
        }
        if (!world.isInThread()) {
            LOGGER.atWarning().log("Farm plot %s finished off the world thread; its beds were not planned", farmPlotId);
            return;
        }
        PlotProductionState production = FarmFields.production(town, plot);
        ProductionCatalog.Entry entry = ProductionEffectiveCatalog.effective(
            plugin.getProductionCatalog(), plugin.getWorkplaceUnlockCatalog(), FarmFields.CONSTRUCTION, production);
        int planned = FarmFields.planStandingCrops(world, town, plot, production, entry);
        if (planned > 0) {
            tm.updateTown(town);
            LOGGER.atInfo().log("Farm plot %s starts with a crop plan of %d beds from the crops it was built with", farmPlotId, planned);
        }
    }

    @Nullable
    private static Ref<EntityStore> findFarmerRef(@Nonnull Store<EntityStore> store, @Nonnull TownRecord town) {
        List<String> ids = town.getInnPoolNpcIds();
        for (String sid : ids) {
            try {
                UUID u = UUID.fromString(sid.trim());
                Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(u);
                if (ref == null || !ref.isValid()) {
                    continue;
                }
                var npcType = NPCComponent.getComponentType();
                NPCComponent npc = npcType != null ? store.getComponent(ref, npcType) : null;
                if (npc != null && AetherhavenConstants.NPC_FARMER.equals(npc.getRoleName())) {
                    return ref;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }
}
