package com.hexvane.aetherhaven.autonomy;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.clown.ClownCheerAssistSystem;
import com.hexvane.aetherhaven.command.AetherhavenNeedsCommand;
import com.hexvane.aetherhaven.command.AetherhavenTownsfolkCommand;
import com.hexvane.aetherhaven.command.AetherhavenVillagerCommand;
import com.hexvane.aetherhaven.guild.HiredGuardDeathRemoveSystem;
import com.hexvane.aetherhaven.guild.VillagerDeathHandlerSystem;
import com.hexvane.aetherhaven.npc.NpcFaceVisualState;
import com.hexvane.aetherhaven.poi.marker.PoiMarkerDataComponent;
import com.hexvane.aetherhaven.poi.marker.PoiMarkerEntity;
import com.hexvane.aetherhaven.poi.marker.PoiMarkerSystems;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.rescue.RescueVillagerBreakBlockSystem;
import com.hexvane.aetherhaven.schedule.VillagerScheduleService;
import com.hexvane.aetherhaven.schedule.VillagerScheduleTickState;
import com.hexvane.aetherhaven.town.CitizenDawnRevivalService;
import com.hexvane.aetherhaven.townsfolk.EntityChunkStaleReferenceCleanupSystem;
import com.hexvane.aetherhaven.townsfolk.PendingEntityRemovalSystem;
import com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentSystem;
import com.hexvane.aetherhaven.ui.VillagerNeedsOverviewPage;
import com.hexvane.aetherhaven.villager.NpcPersistentModelResyncSystem;
import com.hexvane.aetherhaven.villager.TownVillagerEnvironmentalDamageFilterSystem;
import com.hexvane.aetherhaven.villager.TownVillagerHealthTopUpSystem;
import com.hexvane.aetherhaven.villager.TownVillagerNpcWorldSpawnSanitizeSystems;
import com.hexvane.aetherhaven.villager.ResidentLastKnownPositionSystem;
import com.hexvane.aetherhaven.villager.VillagerLocateTrailSystem;
import com.hexvane.aetherhaven.villager.audit.TownVillagerAuditRemoveSystem;
import com.hexvane.aetherhaven.villager.VillagerNeedsDecaySystem;
import com.hexvane.aetherhaven.villager.AetherhavenNpcTeleportGuardSystem;
import com.hexvane.aetherhaven.villager.AetherhavenNpcUsedTeleporterGuardSystem;
import com.hexvane.aetherhaven.world.WorldSpawnStaleChunkRefCleanupSystem;
import com.hexvane.aetherhaven.placement.PlotConstructionBlockResolver;
import com.hexvane.aetherhaven.plot.ManagementBlock;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownMemberBlockAccess;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import javax.annotation.Nonnull;

public final class VillagersBootstrap {
    private VillagersBootstrap() {}

    public static void registerAssetCodecs(@Nonnull AetherhavenPlugin core) {
        OpenCustomUIInteraction.registerCustomPageSupplier(
            core,
            VillagerNeedsOverviewPage.class,
            AetherhavenConstants.PAGE_VILLAGER_NEEDS,
            (ref, componentAccessor, playerRef, context) -> {
                if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.VILLAGERS)) {
                    return null;
                }
                BlockPosition targetBlock = context.getTargetBlock();
                if (targetBlock == null) {
                    return null;
                }
                Store<EntityStore> store = ref.getStore();
                World world = store.getExternalData().getWorld();
                PlotConstructionBlockResolver.PlotConstructionTarget target =
                    PlotConstructionBlockResolver.resolveForPlotUi(world, targetBlock, ManagementBlock.getComponentType());
                if (target == null) {
                    return null;
                }
                Ref<ChunkStore> blockRef = target.blockRef();
                Store<ChunkStore> cs = blockRef.getStore();
                ManagementBlock mb = cs.getComponent(blockRef, ManagementBlock.getComponentType());
                if (mb == null || mb.getTownId().isBlank()) {
                    return null;
                }
                UUID playerUuid = playerRef.getUuid();
                if (playerUuid == null) {
                    return null;
                }
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                if (plugin == null) {
                    return null;
                }
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                if (TownMemberBlockAccess.denyIfNotMember(playerRef, tm, mb.getTownId(), playerUuid)) {
                    return null;
                }
                UUID townUuid = TownMemberBlockAccess.parseTownId(mb.getTownId());
                if (townUuid == null) {
                    return null;
                }
                return new VillagerNeedsOverviewPage(playerRef, townUuid);
            }
        );
    }

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin plugin) {
        PoiMarkerDataComponent.register(plugin.getEntityStoreRegistry());
        plugin.getEntityStoreRegistry().registerSystem(new TownVillagerNpcWorldSpawnSanitizeSystems.OnAdd());
        plugin.getEntityStoreRegistry().registerSystem(new TownVillagerAuditRemoveSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new TownVillagerNpcWorldSpawnSanitizeSystems.EachTick());
        NpcFaceVisualState.register(plugin.getEntityStoreRegistry());
        com.hexvane.aetherhaven.npc.NpcServicePause.register(plugin.getEntityStoreRegistry());
        VillagerLifeState.register(plugin.getEntityStoreRegistry());
        VillagerSeatExit.register(plugin.getEntityStoreRegistry());
        VillagerMouthPlayback.register(plugin.getEntityStoreRegistry());
        VillagerAutonomyDebugTag.register(plugin.getEntityStoreRegistry());
        VillagerScheduleTickState.register(plugin.getEntityStoreRegistry());
        plugin
            .getEntityRegistry()
            .registerEntity(
                "AetherhavenPoiMarker",
                PoiMarkerEntity.class,
                world -> {
                    PoiMarkerEntity e = new PoiMarkerEntity();
                    if (world != null) {
                        e.loadIntoWorld(world);
                    }
                    return e;
                },
                PoiMarkerEntity.CODEC
            );
        plugin.getChunkStoreRegistry().registerSystem(new ChunkUnloadMountDisconnectSystem());
        var entityCleanup = new EntityChunkStaleReferenceCleanupSystem();
        plugin.getChunkStoreRegistry().registerSystem(entityCleanup);
        plugin.getChunkStoreRegistry().registerSystem(entityCleanup.sections());
        plugin.getChunkStoreRegistry().registerSystem(entityCleanup.sectionChanges());
        plugin.getEntityStoreRegistry().registerSystem(entityCleanup.removals());
        plugin.getChunkStoreRegistry().registerSystem(new WorldSpawnStaleChunkRefCleanupSystem());
        plugin.getEntityStoreRegistry().registerSystem(new VillagerNeedsDecaySystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new ResidentLastKnownPositionSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new VillagerLocateTrailSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new VillagerBlockMountSafetySystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new VillagerMountedPoseSystem());
        plugin.getEntityStoreRegistry().registerSystem(new VillagerMountedPoseSystem.Dismount());
        plugin.getEntityStoreRegistry().registerSystem(new BlockMountDeathCleanupSystem());
        plugin.getEntityStoreRegistry().registerSystem(new VillagerAutonomySystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new VillagerLifeSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.clinic.ClinicCareSystem(core));
        com.hexvane.aetherhaven.hunter.HuntOpponent.register(plugin.getEntityStoreRegistry());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.hunter.HuntService());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.hunter.HuntService.DamageFilter());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.hunter.HuntService.Knockouts());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.hunter.HuntService.Deaths());
        com.hexvane.aetherhaven.workplace.ApprenticeRanchAnimals.register(plugin.getEntityStoreRegistry(),core);
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.workplace.RanchAnimalLifecycle.Deaths(core));
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.workplace.RanchAnimalLifecycle.Removals(core));
        plugin.getEntityStoreRegistry().registerSystem(new ClownCheerAssistSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new VillagerFollowPlayerSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new VillagerMoodVisualSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new DoorwaySeparationBypassSystem());
        plugin.getEntityStoreRegistry().registerSystem(new AetherhavenNpcTeleportGuardSystem());
        plugin.getEntityStoreRegistry().registerSystem(new AetherhavenNpcUsedTeleporterGuardSystem());
        plugin.getEntityStoreRegistry().registerSystem(new PendingEntityRemovalSystem());
        com.hexvane.aetherhaven.posting.PostingPlaceResolvers.registerDefaults();
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.posting.PostingReconcileSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(com.hexvane.aetherhaven.townsfolk.PendingEntityRemovalService.lifecycle());
        plugin.getEntityStoreRegistry().registerSystem(new TownsfolkAssignmentSystem());
        plugin.getEntityStoreRegistry().registerSystem(new VillagerDeathHandlerSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new HiredGuardDeathRemoveSystem(core));
        plugin.getEntityStoreRegistry().registerSystem(new TownVillagerEnvironmentalDamageFilterSystem());
        plugin.getEntityStoreRegistry().registerSystem(new TownVillagerHealthTopUpSystem.OnAdd());
        plugin.getEntityStoreRegistry().registerSystem(new TownVillagerHealthTopUpSystem.AfterRecalculate());
        plugin.getEntityStoreRegistry().registerSystem(new RescueVillagerBreakBlockSystem(core));
        var halloweenCoffins = new com.hexvane.aetherhaven.rescue.HalloweenCoffinUseSystem(core);
        plugin.getEntityStoreRegistry().registerSystem(halloweenCoffins);
        plugin.getEntityStoreRegistry().registerSystem(halloweenCoffins.openings());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.rescue.HalloweenRescueSystems());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.rescue.HalloweenRescueSystems.Deaths());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.rescue.HalloweenRescueSystems.Reconcile());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.rescue.HalloweenRescueSystems.Lifecycle());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.halloween.HalloweenGameSystems.Use());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.halloween.HalloweenGameSystems.Break());
        plugin.getEntityStoreRegistry().registerSystem(new com.hexvane.aetherhaven.halloween.HalloweenGameSystems.Reconcile());
        com.hexvane.aetherhaven.halloween.HalloweenGameService.register(core);
        core.getDialogueConditionRegistry().register("halloween_rescue_season", (condition, player, store, npc) ->
            com.hexvane.aetherhaven.halloween.HalloweenResident.rescueSeason());
        core.getDialogueConditionRegistry().register("halloween_rescue_available", (condition, player, store, npc) ->
            com.hexvane.aetherhaven.halloween.HalloweenResident.canAcceptRescue(player,store,npc));
        plugin.getEntityStoreRegistry().registerSystem(new PoiMarkerSystems.EnsurePrefabCopyable());
        plugin.getEntityStoreRegistry().registerSystem(new NpcPersistentModelResyncSystem());
        core.registerAetherhavenSubcommand(new AetherhavenNeedsCommand());
        core.registerAetherhavenSubcommand(new AetherhavenVillagerCommand());
        core.registerAetherhavenSubcommand(new AetherhavenTownsfolkCommand());
        core.registerAetherhavenSubcommand(new com.hexvane.aetherhaven.command.AetherhavenPostingCommand());
    }

    @Nonnull
    public static GameTimeTickListener createVillagerScheduleGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return new GameTimeTickListener() {
            @Override
            public void onSmoothGameMinuteAdvanced(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                long prevEpochMinute,
                long newEpochMinute
            ) {
                VillagerScheduleService.applyForWorld(world, store, core, false);
                CitizenDawnRevivalService.scheduleTickFromHub(world, core, wtr);
            }

            @Override
            public void onGameTimeDiscontinuity(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                @Nonnull Instant from,
                @Nonnull Instant to,
                @Nonnull LocalDateTime toDateTime,
                boolean backward
            ) {
                if (!backward) {
                    CitizenDawnRevivalService.catchUpAfterTimeJump(world, core, store, wtr, from, to);
                }
                VillagerScheduleService.applyForWorld(world, store, core, true);
                CitizenDawnRevivalService.scheduleTickFromHub(world, core, wtr);
            }
        };
    }
}
