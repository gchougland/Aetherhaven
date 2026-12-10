package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.BuilderWorkVisuals;
import com.hexvane.aetherhaven.autonomy.CourierWorkService;
import com.hexvane.aetherhaven.autonomy.PoiAutonomyVisuals;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.autonomy.WorkTravelRecovery;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock;
import com.hexvane.aetherhaven.construction.assembly.AssemblyWorldRegistry;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyFrontierRuntime;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyJob;
import com.hexvane.aetherhaven.npc.NpcStandStill;
import com.hexvane.aetherhaven.posting.NpcPosting;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.warehouse.WarehouseBatch;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.entities.NPCEntity;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * What the player sees of a repair crew while the outpost is loaded (design 10.4 "then visibly"): each crew member
 * walks to a stand beside a piece the crew is about to place and swings a hammer there. Nothing here earns or
 * places anything: {@link OutpostRepairService} places at the crew rate whether or not anybody is standing well.
 */
final class OutpostCrewVisuals {
    private OutpostCrewVisuals() {}

    static void animate(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
        @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot,
        @Nonnull PlotAssemblyJob job, @Nonnull OutpostRepairService.Runtime rt
    ) {
        Map<String, NpcPosting> postings = town.getPostingsOrNull();
        if (postings == null) {
            return;
        }
        Map<UUID, String> crew = new HashMap<>();
        List<String> keys = OutpostRepairService.crewKeys(town, outpost).stream().filter(OutpostRepairService::canRepair).toList();
        for (String key : keys) {
            NpcPosting p = postings.get(key);
            if (p != null && p.getEntityUuid() != null && !p.inTransit()) {
                crew.put(p.getEntityUuid(), key);
            }
        }
        if (crew.isEmpty()) {
            return;
        }
        List<int[]> targets = targets(world, plot, job, rt, keys.size());
        if (targets.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        store.forEachChunk(
            Query.and(NPCComponent.getComponentType(), TownsfolkCharacterBinding.getComponentType(), UUIDComponent.getComponentType()),
            (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    UUIDComponent id = chunk.getComponent(i, UUIDComponent.getComponentType());
                    String key = id == null ? null : crew.get(id.getUuid());
                    if (key == null) {
                        continue;
                    }
                    Ref<EntityStore> ref = chunk.getReferenceTo(i);
                    NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                    TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
                    if (npc == null || transform == null) {
                        continue;
                    }
                    int[] target = targets.get(Math.floorMod(keys.indexOf(key), targets.size()));
                    Vector3d position = new Vector3d(transform.getPosition());
                    Vector3d stand = rt.stands.get(key);
                    if (stand == null || stand.distanceSquared(target[0] + 0.5, stand.y, target[2] + 0.5) > 25.0
                        || Math.abs(stand.y - target[1]) > 4.0) {
                        stand = findStand(world, target, position);
                        if (stand == null) {
                            rt.stands.remove(key);
                        } else {
                            rt.stands.put(key, stand);
                        }
                    }
                    if (stand != null && !CourierWorkService.arrived(position, stand)) {
                        npc.setLeashPoint(new Vector3d(stand));
                        VillagerAutonomySystem.applyAutonomyRoleState(ref, npc, buffer);
                        WorkTravelRecovery.keepMoving(ref, store, buffer, npc, position, stand, now);
                        buffer.putComponent(ref, NPCComponent.getComponentType(), npc);
                        continue;
                    }
                    NpcStandStill.hold(ref, store, npc, stand != null ? stand : position, buffer);
                    PoiAutonomyVisuals.applyBodyYaw(ref, store, buffer,
                        (float) (Math.atan2(target[0] + 0.5 - position.x, target[2] + 0.5 - position.z) + Math.PI));
                    if (now >= rt.nextStrike.getOrDefault(key, 0L)) {
                        rt.nextStrike.put(key, now + BuilderWorkVisuals.strikeIntervalMs(plugin.getEquipmentProfileCatalog()));
                        BuilderWorkVisuals.strike(ref, buffer, plugin.getEquipmentProfileCatalog());
                    }
                }
            });
    }

    /** Cells the crew is about to work on: the next pieces of the frontier, else the last cell they changed. */
    @Nonnull
    private static List<int[]> targets(
        @Nonnull World world, @Nonnull PlotInstance plot, @Nonnull PlotAssemblyJob job,
        @Nonnull OutpostRepairService.Runtime rt, int want
    ) {
        List<int[]> out = new ArrayList<>();
        if (rt.clears != null) {
            for (int[] c : rt.clears) {
                if (out.size() >= want) {
                    break;
                }
                out.add(c);
            }
        }
        PlotAssemblyFrontierRuntime frontier = AssemblyWorldRegistry.frontierRuntime(world, plot.getPlotId());
        if (frontier != null && out.size() < want) {
            var it = frontier.frontierIterator();
            int scanned = 0;
            while (it.hasNext() && out.size() < want && scanned++ < 256) {
                PendingBlock pb = job.pendingBlocks().get(it.nextInt());
                out.add(new int[] {job.anchor().x + pb.x(), job.anchor().y + pb.y(), job.anchor().z + pb.z()});
            }
        }
        if (out.isEmpty() && rt.lastCell != null) {
            out.add(rt.lastCell);
        }
        return out;
    }

    /** A place to stand within two blocks of the cell, at its height or a little under it; null when there is none. */
    private static Vector3d findStand(@Nonnull World world, @Nonnull int[] cell, @Nonnull Vector3d from) {
        for (int down = 0; down <= 3; down++) {
            Vector3d stand = CourierWorkService.approach(world, new WarehouseBatch.Point(cell[0], cell[1] - down, cell[2]), from, 0);
            if (stand != null) {
                return stand;
            }
        }
        return null;
    }
}
