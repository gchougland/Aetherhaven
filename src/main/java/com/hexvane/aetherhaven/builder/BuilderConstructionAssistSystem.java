package com.hexvane.aetherhaven.builder;

import com.hexvane.aetherhaven.npc.NpcSupportUtil;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.assembly.AssemblyPassiveBoostRegistry;
import com.hexvane.aetherhaven.construction.assembly.AssemblyWorldRegistry;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyJob;
import com.hexvane.aetherhaven.construction.assembly.SiteBodies;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyPhase;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyService;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.autonomy.VillagerDoorUtil;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.schedule.VillagerScheduleDefinition;
import com.hexvane.aetherhaven.schedule.VillagerScheduleResolver;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.movement.controllers.MotionController;
import com.hypixel.hytale.server.npc.movement.NavState;
import org.joml.Vector3d;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Resident builder: during work hours, travels to assembling town plots and applies a passive assembly boost while
 * working with hammer visuals.
 */
public final class BuilderConstructionAssistSystem extends EntityTickingSystem<EntityStore> {
    private static final long SWING_INTERVAL_NS = 900_000_000L;
    private static final int PLOT_RESCAN_INTERVAL_TICKS = 40;
    private static final int DOOR_UNJAM_STUCK_TICKS = 30;
    private static final int STAND_CHECK_INTERVAL_TICKS = 40;

    private final AetherhavenPlugin plugin;
    @Nonnull
    private final Set<Dependency<EntityStore>> dependencies = RootDependency.firstSet();

    public BuilderConstructionAssistSystem(@Nonnull AetherhavenPlugin plugin) {
        this.plugin = plugin;
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return dependencies;
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Query.and(TownVillagerBinding.getComponentType(), NPCComponent.getComponentType());
    }

    @Override
    public void tick(
        float dt,
        int index,
        @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
        NPCComponent npc = archetypeChunk.getComponent(index, NPCComponent.getComponentType());
        TownVillagerBinding binding = archetypeChunk.getComponent(index, TownVillagerBinding.getComponentType());
        if (npc == null || binding == null) {
            return;
        }
        UUIDComponent fightUuid = store.getComponent(ref, UUIDComponent.getComponentType());
        if (fightUuid != null
            && com.hexvane.aetherhaven.festival.snowball.SnowballSessionIndex.isLivingFighter(fightUuid.getUuid())) {
            return;
        }
        if (!AetherhavenConstants.NPC_BUILDER.equals(npc.getRoleName())) {
            return;
        }
        if (NpcFaceVisuals.isInInteractionDialogue(ref, npc)) {
            // Talking to him at a site does not stop the work he is standing at, as before.
            BuilderConstructionAssistState talking =
                archetypeChunk.getComponent(index, BuilderConstructionAssistState.getComponentType());
            UUID talkingAt = talking != null && talking.getPhase() == BuilderConstructionAssistState.PHASE_ASSIST
                ? talking.getTargetPlotId()
                : null;
            if (talkingAt != null && talking.isBoostAppliedForTarget()) {
                AssemblyPassiveBoostRegistry.setBoost(
                    store.getExternalData().getWorld(), talkingAt, BuilderConstructionAssistState.BUILDER_PASSIVE_BOOST
                );
            }
            return;
        }

        BuilderConstructionAssistState assist =
            archetypeChunk.getComponent(index, BuilderConstructionAssistState.getComponentType());
        if (assist == null) {
            assist = new BuilderConstructionAssistState();
            commandBuffer.addComponent(ref, BuilderConstructionAssistState.getComponentType(), assist);
        }
        if (!TownVillagerBinding.KIND_BUILDER.equals(binding.getKind())) {
            clearAssist(ref, store, commandBuffer, npc, assist, null);
            return;
        }

        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.getTown(binding.getTownId());
        if (town == null || !town.hasQuestCompleted(AetherhavenConstants.QUEST_BUILDERS_HUT)) {
            clearAssist(ref, store, commandBuffer, npc, assist, null);
            return;
        }
        if (!isOnWorkSchedule(store, npc)) {
            clearAssist(ref, store, commandBuffer, npc, assist, null);
            return;
        }

        PlotInstance targetPlot = resolveAssemblingTargetPlot(world, town, ref, store, assist);
        if (targetPlot == null) {
            clearAssist(ref, store, commandBuffer, npc, assist, null);
            return;
        }

        assist.incrementTicksSincePlotRescan();

        UUID plotId = targetPlot.getPlotId();

        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (tc == null) {
            return;
        }
        Vector3d pos = tc.getPosition();

        if (!plotId.equals(assist.getTargetPlotId())) {
            // Until a stand is picked just below, the target is where the plot sign was, as it always used to be.
            assist.setTargetPlot(plotId, targetPlot.getSignX() + 0.5, targetPlot.getSignY() + 0.02, targetPlot.getSignZ() + 0.5);
            assist.setPhase(BuilderConstructionAssistState.PHASE_TRAVEL);
        }
        chooseStand(world, store, ref, targetPlot, pos, assist);
        double tx = assist.getTargetX();
        double ty = assist.getTargetY();
        double tz = assist.getTargetZ();

        if (assist.isWithinAssistRange(pos.x, pos.y, pos.z)) {
            int prevPhase = assist.getPhase();
            assist.setPhase(BuilderConstructionAssistState.PHASE_ASSIST);
            npc.setLeashPoint(new Vector3d(tx, ty, tz));
            commandBuffer.putComponent(ref, NPCComponent.getComponentType(), npc);
            BuilderConstructionVisuals.beginAssist(ref, store, commandBuffer, plugin, npc);
            // Renewed every tick he is here: the site keeps his pace, and he earns Mastery, only while he really is.
            boolean renewed =
                AssemblyPassiveBoostRegistry.setBoost(world, plotId, BuilderConstructionAssistState.BUILDER_PASSIVE_BOOST);
            // Not renewed: he was kept away long enough for his entry to run out. Bring the next step forward again.
            if (prevPhase != BuilderConstructionAssistState.PHASE_ASSIST || !assist.isBoostAppliedForTarget() || !renewed) {
                PlotAssemblyService.snapPassiveDueForBoost(
                    world, plugin, plotId, BuilderConstructionAssistState.BUILDER_PASSIVE_BOOST
                );
                assist.setBoostAppliedForTarget(true);
            }
            maybeSwingHammer(ref, store, commandBuffer, npc, assist);
            if (prevPhase != BuilderConstructionAssistState.PHASE_ASSIST) {
                applyAutonomySeek(ref, npc, commandBuffer);
            }
            commandBuffer.putComponent(ref, BuilderConstructionAssistState.getComponentType(), assist);
            return;
        }

        assist.setPhase(BuilderConstructionAssistState.PHASE_TRAVEL);
        npc.setLeashPoint(new Vector3d(tx, ty, tz));
        commandBuffer.putComponent(ref, NPCComponent.getComponentType(), npc);
        tickAssistTravel(world, npc, pos, npc.getLeashPoint(), assist);
        applyAutonomySeek(ref, npc, commandBuffer);
        commandBuffer.putComponent(ref, BuilderConstructionAssistState.getComponentType(), assist);
    }

    /**
     * Picks where he stands for this site, and looks at it again every {@link #STAND_CHECK_INTERVAL_TICKS}: beside the
     * building, never in a cell that is still to be filled. The plot sign's old place, where he used to stand, is often
     * inside the building.
     */
    private static void chooseStand(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull PlotInstance plot,
        @Nonnull Vector3d pos,
        @Nonnull BuilderConstructionAssistState assist
    ) {
        Box body = SiteBodies.localBox(store, ref);
        if (assist.isStandChosen()) {
            if (!assist.standCheckDue(STAND_CHECK_INTERVAL_TICKS)
                || BuilderSiteStand.stillGood(world, assist.getTargetX(), assist.getTargetY(), assist.getTargetZ(), body)) {
                return;
            }
        }
        PlotAssemblyJob job = AssemblyWorldRegistry.get(world, plot.getPlotId());
        Vector3d stand = job == null ? null : BuilderSiteStand.choose(world, job, pos, body);
        if (stand == null) {
            stand = BuilderSiteStand.nearSign(world, plot.getSignX(), plot.getSignY(), plot.getSignZ(), body);
        }
        if (stand != null) {
            assist.setStand(stand.x, stand.y, stand.z);
        } else {
            // Nowhere safe was found. Keep the spot he has; the site itself still places no block into him.
            assist.setStand(assist.getTargetX(), assist.getTargetY(), assist.getTargetZ());
        }
    }

    private static void tickAssistTravel(
        @Nonnull World world,
        @Nonnull NPCComponent npc,
        @Nonnull Vector3d pos,
        @Nonnull Vector3d leash,
        @Nonnull BuilderConstructionAssistState assist
    ) {
        VillagerDoorUtil.tryOpenDoorsTowardLeash(world, pos, leash, null);
        NavState nav = NavState.INIT;
        if (npc.getRole() != null) {
            MotionController mc = npc.getRole().getActiveMotionController();
            if (mc != null) {
                nav = mc.getNavState();
            }
        }
        if (nav == NavState.BLOCKED || nav == NavState.DEFER) {
            assist.incrementTravelStuckTicks();
            if (assist.getTravelStuckTicks() >= DOOR_UNJAM_STUCK_TICKS) {
                VillagerDoorUtil.tryUnjamDoorsAlongPath(world, pos, leash);
            }
        } else if (nav == NavState.PROGRESSING || nav == NavState.INIT) {
            assist.resetTravelStuckTicks();
        }
    }

    public static boolean shouldSkipAutonomy(@Nullable BuilderConstructionAssistState assist) {
        return assist != null && assist.isActive();
    }

    private static void applyAutonomySeek(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull NPCComponent npc,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        if (npc.getRole() == null || !VillagerAutonomySystemSupports.supportsAutonomyPoiRoleState(ref, npc)) {
            return;
        }
        NpcSupportUtil.setState(ref, AetherhavenConstants.NPC_STATE_AUTONOMY_POI, null, commandBuffer);
        commandBuffer.putComponent(ref, NPCComponent.getComponentType(), npc);
    }

    private void clearAssist(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull NPCComponent npc,
        @Nonnull BuilderConstructionAssistState assist,
        @Nullable UUID plotId
    ) {
        World world = store.getExternalData().getWorld();
        UUID prev = assist.getTargetPlotId();
        if (prev != null) {
            AssemblyPassiveBoostRegistry.setBoost(world, prev, 0);
        }
        if (assist.getPhase() != BuilderConstructionAssistState.PHASE_OFF) {
            BuilderConstructionVisuals.endAssist(ref, store, commandBuffer, npc);
        }
        assist.clearTarget();
        VillagerAutonomySystem.clearAutonomySeekState(ref, npc, commandBuffer);
        commandBuffer.putComponent(ref, BuilderConstructionAssistState.getComponentType(), assist);
    }

    private void maybeSwingHammer(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull NPCComponent npc,
        @Nonnull BuilderConstructionAssistState assist
    ) {
        long now = System.nanoTime();
        if (now - assist.getLastSwingNs() < SWING_INTERVAL_NS) {
            return;
        }
        assist.setLastSwingNs(now);
        BuilderConstructionVisuals.swingHammer(ref, store, commandBuffer, npc);
    }

    private boolean isOnWorkSchedule(@Nonnull Store<EntityStore> store, @Nonnull NPCComponent npc) {
        VillagerDefinition vdef = plugin.getVillagerDefinitionCatalog().byNpcRoleId(AetherhavenConstants.NPC_BUILDER);
        if (vdef == null) {
            return false;
        }
        VillagerScheduleDefinition schedule =
            plugin.getVillagerDefinitionCatalog().effectiveSchedule(AetherhavenConstants.NPC_BUILDER, plugin.getVillagerScheduleRegistry());
        if (schedule == null) {
            return false;
        }
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        if (wtr == null) {
            return false;
        }
        LocalDateTime gameTime = wtr.getGameDateTime();
        String loc = VillagerScheduleResolver.activeLocationSymbol(schedule, gameTime);
        return VillagerScheduleResolver.LOC_WORK.equals(loc);
    }

    @Nullable
    private PlotInstance resolveAssemblingTargetPlot(
        @Nonnull World world,
        @Nonnull TownRecord town,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull BuilderConstructionAssistState assist
    ) {
        UUID cachedId = assist.getTargetPlotId();
        if (cachedId != null && assist.getTicksSincePlotRescan() < PLOT_RESCAN_INTERVAL_TICKS) {
            PlotInstance cached = town.findPlotById(cachedId);
            if (cached != null
                && cached.getState() == PlotInstanceState.ASSEMBLING
                && !cached.isCrewOnly()
                && AssemblyWorldRegistry.get(world, cachedId) != null) {
                return cached;
            }
        }
        assist.resetTicksSincePlotRescan();
        return findBestAssemblingPlot(world, town, ref, store);
    }

    @Nullable
    private PlotInstance findBestAssemblingPlot(
        @Nonnull World world,
        @Nonnull TownRecord town,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store
    ) {
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (tc == null) {
            return null;
        }
        Vector3d pos = tc.getPosition();
        PlotInstance bestClearing = null;
        PlotInstance bestOther = null;
        double bestClearingDistSq = Double.MAX_VALUE;
        double bestOtherDistSq = Double.MAX_VALUE;
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot.getState() != PlotInstanceState.ASSEMBLING || plot.isCrewOnly()) {
                // An outpost repair is its posted crew's work; the Builder does not walk out to it or boost it.
                continue;
            }
            UUID plotId = plot.getPlotId();
            if (AssemblyWorldRegistry.get(world, plotId) == null) {
                continue;
            }
            double dx = (plot.getSignX() + 0.5) - pos.x;
            double dz = (plot.getSignZ() + 0.5) - pos.z;
            double distSq = dx * dx + dz * dz;
            if (AssemblyWorldRegistry.phase(world, plotId) == PlotAssemblyPhase.CLEARING) {
                if (distSq < bestClearingDistSq) {
                    bestClearingDistSq = distSq;
                    bestClearing = plot;
                }
            } else if (distSq < bestOtherDistSq) {
                bestOtherDistSq = distSq;
                bestOther = plot;
            }
        }
        return bestClearing != null ? bestClearing : bestOther;
    }

    /** Package-private bridge so builder system can call autonomy helpers without circular dependency on private methods. */
    static final class VillagerAutonomySystemSupports {
        private VillagerAutonomySystemSupports() {}

        static boolean supportsAutonomyPoiRoleState(@Nonnull Ref<EntityStore> ref, @Nonnull NPCComponent npc) {
            return com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem.supportsAutonomyPoiRoleState(ref, npc);
        }
    }
}
