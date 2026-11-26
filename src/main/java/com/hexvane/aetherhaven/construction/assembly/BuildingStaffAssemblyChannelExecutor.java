package com.hexvane.aetherhaven.construction.assembly;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockSoundEvent;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocksound.config.BlockSoundSet;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.joml.Vector3d;
import org.joml.Vector3i;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Commits building-staff brush placement on the entity tick so block writes align with marker growth (preview updates
 * every entity tick; charging interactions only tick on client sync and can lag by hundreds of ms).
 */
public final class BuildingStaffAssemblyChannelExecutor {
    private static final int TRACER_STEPS = 14;
    /**
     * Size of the beads along the placement beam, as a share of the bead the guide bolt drops. The bead asset shrank
     * to two thirds; this keeps the beam's already small beads the size they were (0.42 of the old bead).
     */
    static final float BEAM_BEAD_SCALE = 0.63F;
    private static final Color TRACER_TINT = new Color((byte) 170, (byte) 255, (byte) 230);
    private static final ConcurrentHashMap<UUID, Long> LAST_NO_MANA_HINT_NS = new ConcurrentHashMap<>();
    private static final long NO_MANA_HINT_INTERVAL_NS = 2_000_000_000L;

    private static final float PLACE_SOUND_PITCH_MIN = 0.85f;
    private static final float PLACE_SOUND_PITCH_MAX = 1.15f;

    /** "Only your crew can repair an outpost". */
    public static final String CREW_ONLY_MESSAGE_KEY = "aetherhaven_outposts.repair.staff_refused";

    private BuildingStaffAssemblyChannelExecutor() {}

    /**
     * When the channel timer has elapsed, place or break blocks in the locked brush volume.
     *
     * @return {@code true} if the brush lock was released after a placement attempt (charged gate passed).
     */
    public static boolean tryExecuteChargedBrush(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull BuildingStaffAssemblyChannelComponent channel,
        @Nonnull UUID playerUuid,
        long nowNs
    ) {
        if (com.hexvane.aetherhaven.workplace.WorkplaceToolState.isWorkplaceMode(playerRef, store)) {
            channel.resetChargeSession();
            return false;
        }
        if (!channel.hasBrushLock() || !channel.isFresh(nowNs)) {
            return false;
        }
        long elapsed = nowNs - channel.getChannelStartNs();
        if (elapsed < BuildingStaffAssemblyChannelComponent.CHANNEL_DURATION_NS) {
            return false;
        }
        Vector3i activeCell = channel.getBrushLockWorld();
        PlotAssemblyJob job = PlotAssemblyService.findJobContainingPreview(world, plugin, activeCell);
        if (job == null) {
            channel.resetChargeSession();
            return true;
        }
        TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).findTownOwningPlot(job.plotId());
        if (town == null) {
            channel.resetChargeSession();
            return true;
        }
        if (BuildingStaffDifficultyGate.isDisabled(town)) {
            channel.resetChargeSession();
            return true;
        }
        PlotInstance plot = town.findPlotById(job.plotId());
        if (plot == null || plot.getState() != PlotInstanceState.ASSEMBLING) {
            channel.resetChargeSession();
            return true;
        }
        if (!town.playerCanManageConstructions(playerUuid)) {
            channel.resetChargeSession();
            return true;
        }
        if (plot.isCrewOnly()) {
            // An outpost repair: the staff does nothing here, and says why.
            Long prev = LAST_NO_MANA_HINT_NS.get(playerUuid);
            if (prev == null || nowNs - prev >= NO_MANA_HINT_INTERVAL_NS) {
                LAST_NO_MANA_HINT_NS.put(playerUuid, nowNs);
                PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
                if (pr != null) {
                    pr.sendMessage(Message.translation(CREW_ONLY_MESSAGE_KEY));
                }
            }
            channel.resetChargeSession();
            return true;
        }
        PlotAssemblyPhase phase = AssemblyWorldRegistry.phase(world, job.plotId());
        if (phase == null) {
            channel.resetChargeSession();
            return true;
        }
        int brushRadiusBlocks = channel.getBrushChebyshevRadius();
        if (phase == PlotAssemblyPhase.PLACING) {
            if (PlotAssemblyService.resolveFrontierPlacementIndex(world, job, plot, activeCell) < 0) {
                // No frontier cell under the brush — if growth is exhausted, finalize like finishassembly.
                PlotAssemblyService.tryFinalizeWhenFrontierExhausted(world, plugin, town, plot, job);
                channel.resetChargeSession();
                return true;
            }
        } else if (PlotAssemblyService.findClearingJobForObstructedCell(world, plugin, activeCell) == null) {
            channel.resetChargeSession();
            return true;
        }
        if (!BuildingStaffMana.canAffordBlock(playerRef, store)) {
            maybeNotifyNoMana(playerRef, store, playerUuid, nowNs);
            return false;
        }
        boolean anyAction = false;
        if (phase == PlotAssemblyPhase.CLEARING) {
            ArrayList<Vector3i> batch =
                PlotAssemblyService.obstructionCellsNearChebyshev(world, job, plot, activeCell, brushRadiusBlocks);
            for (int bi = 0; bi < batch.size(); bi++) {
                if (!BuildingStaffMana.canAffordBlock(playerRef, store)) {
                    maybeNotifyNoMana(playerRef, store, playerUuid, nowNs);
                    break;
                }
                Vector3i cell = batch.get(bi);
                PlotAssemblyService.ClearingAdvanceOutcome outcome =
                    PlotAssemblyService.advanceClearingAtCell(
                        world, plugin, commandBuffer, store, town, plot, job, cell, playerUuid
                    );
                if (!outcome.progressed()) {
                    continue;
                }
                if (outcome.brokeBlock()) {
                    if (!BuildingStaffMana.consumeForBlock(playerRef, commandBuffer)) {
                        break;
                    }
                    anyAction = true;
                }
                if (plot.getState() != PlotInstanceState.ASSEMBLING) {
                    break;
                }
                if (AssemblyWorldRegistry.phase(world, job.plotId()) != PlotAssemblyPhase.CLEARING) {
                    break;
                }
            }
        } else {
            IntArrayList batch =
                PlotAssemblyService.frontierPlacementIndicesNearChebyshev(
                    world,
                    job,
                    plot,
                    activeCell,
                    brushRadiusBlocks
                );
            for (int bi = 0; bi < batch.size(); bi++) {
                if (!BuildingStaffMana.canAffordBlock(playerRef, store)) {
                    maybeNotifyNoMana(playerRef, store, playerUuid, nowNs);
                    break;
                }
                int idx = batch.getInt(bi);
                PendingBlock pendingBlock =
                    idx >= 0 && idx < job.pendingBlocks().size() ? job.pendingBlocks().get(idx) : null;
                PlotAssemblyService.PlacementAdvanceOutcome outcome =
                    PlotAssemblyService.advancePlacementAtIndex(
                        world, plugin, store, town, plot, job, idx, true, playerUuid, true, true
                    );
                if (!outcome.progressed()) {
                    continue;
                }
                if (outcome.wroteBlock()) {
                    if (!BuildingStaffMana.consumeForBlock(playerRef, commandBuffer)) {
                        break;
                    }
                    anyAction = true;
                    playStaffPlaceEffects(commandBuffer, job, pendingBlock);
                }
                if (plot.getState() != PlotInstanceState.ASSEMBLING) {
                    break;
                }
            }
        }
        channel.releaseBrushLockAfterPlacement(nowNs);
        if (anyAction) {
            spawnTracerBeadsAlongBeam(playerRef, store, activeCell);
            Vector3d p = new Vector3d(activeCell.x + 0.5, activeCell.y + 0.5, activeCell.z + 0.5);
            ParticleUtil.spawnParticleEffect(AetherhavenConstants.BUILDING_STAFF_STEP_PARTICLE_SYSTEM_ID, p, store);
        }
        return true;
    }

    private static void playStaffPlaceEffects(
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull PlotAssemblyJob job,
        @Nullable PendingBlock pendingBlock
    ) {
        if (pendingBlock == null) {
            return;
        }
        int bx = job.anchor().x + pendingBlock.x();
        int by = job.anchor().y + pendingBlock.y();
        int bz = job.anchor().z + pendingBlock.z();
        double cx = bx + 0.5;
        double cy = by + 0.5;
        double cz = bz + 0.5;
        int blockId = pendingBlock.blockId();
        ParticleUtil.spawnParticleEffect(
            AetherhavenConstants.BUILDING_STAFF_PLACE_PUFF_PARTICLE_SYSTEM_ID,
            new Vector3d(cx, cy, cz),
            commandBuffer
        );
        if (blockId != BlockType.EMPTY_ID) {
            playBlockBuildSound(blockId, cx, cy, cz, commandBuffer);
        }
    }

    private static void playBlockBuildSound(
        int blockId,
        double x,
        double y,
        double z,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        BlockType blockType = BlockType.getAssetMap().getAsset(blockId);
        if (blockType == null) {
            return;
        }
        BlockSoundSet soundSet = BlockSoundSet.getAssetMap().getAsset(blockType.getBlockSoundSetIndex());
        if (soundSet == null) {
            return;
        }
        int soundEventIndex = soundSet.getSoundEventIndices().getOrDefault(BlockSoundEvent.Build, SoundEvent.EMPTY_ID);
        if (soundEventIndex == SoundEvent.EMPTY_ID) {
            return;
        }
        float pitch =
            PLACE_SOUND_PITCH_MIN
                + java.util.concurrent.ThreadLocalRandom.current().nextFloat()
                    * (PLACE_SOUND_PITCH_MAX - PLACE_SOUND_PITCH_MIN);
        SoundUtil.playSoundEvent3d(soundEventIndex, SoundCategory.SFX, x, y, z, 1.0f, pitch, commandBuffer);
    }

    private static void maybeNotifyNoMana(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull UUID playerUuid,
        long nowNs
    ) {
        Long prev = LAST_NO_MANA_HINT_NS.get(playerUuid);
        if (prev != null && nowNs - prev < NO_MANA_HINT_INTERVAL_NS) {
            return;
        }
        LAST_NO_MANA_HINT_NS.put(playerUuid, nowNs);
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (pr != null) {
            pr.sendMessage(Message.translation("aetherhaven_misc.aetherhaven.assembly.staff.no_mana"));
        }
    }

    private static void spawnTracerBeadsAlongBeam(
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull Vector3i hit
    ) {
        TransformComponent transform = store.getComponent(playerRef, TransformComponent.getComponentType());
        if (transform == null) {
            return;
        }
        HeadRotation head = store.getComponent(playerRef, HeadRotation.getComponentType());
        float lookPitch = head != null ? head.getRotation().pitch() : transform.getRotation().pitch();
        Vector3d tip = BuildingStaffTip.estimate(transform.getPosition(), transform.getRotation().yaw(), lookPitch);
        Vector3d target = new Vector3d(hit.x + 0.5, hit.y + 0.52, hit.z + 0.5);
        List<Ref<EntityStore>> nearby = particleRecipientsForPlayer(playerRef, tip, store);
        for (int i = 1; i < TRACER_STEPS; i++) {
            double t = i / (double) TRACER_STEPS;
            double x = tip.x + (target.x - tip.x) * t;
            double y = tip.y + (target.y - tip.y) * t;
            double z = tip.z + (target.z - tip.z) * t;
            ParticleUtil.spawnParticleEffect(
                AetherhavenConstants.BUILDING_STAFF_MATERIAL_BEAD_PARTICLE_SYSTEM_ID,
                x,
                y,
                z,
                0.0F,
                0.0F,
                0.0F,
                BEAM_BEAD_SCALE,
                TRACER_TINT,
                null,
                nearby,
                store
            );
        }
    }

    @Nonnull
    private static List<Ref<EntityStore>> particleRecipientsForPlayer(
        @Nonnull Ref<EntityStore> self,
        @Nonnull Vector3d tip,
        @Nonnull Store<EntityStore> store
    ) {
        SpatialResource<Ref<EntityStore>, EntityStore> spatial = store.getResource(EntityModule.get().getPlayerSpatialResourceType());
        List<Ref<EntityStore>> fromSpatial = SpatialResource.getThreadLocalReferenceList();
        spatial.getSpatialStructure().collect(tip, ParticleUtil.DEFAULT_PARTICLE_DISTANCE, fromSpatial);
        ArrayList<Ref<EntityStore>> out = new ArrayList<>(fromSpatial.size() + 1);
        for (int i = 0; i < fromSpatial.size(); i++) {
            Ref<EntityStore> r = fromSpatial.get(i);
            if (r != null && r.isValid()) {
                out.add(r);
            }
        }
        if (self.isValid()) {
            boolean hasSelf = false;
            for (int i = 0; i < out.size(); i++) {
                if (self.equals(out.get(i))) {
                    hasSelf = true;
                    break;
                }
            }
            if (!hasSelf) {
                out.add(self);
            }
        }
        return out;
    }
}
