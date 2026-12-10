package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.autonomy.CourierWorkService;
import com.hexvane.aetherhaven.warehouse.WarehouseBatch;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hexvane.aetherhaven.posting.PostingDuty;
import com.hexvane.aetherhaven.posting.NpcPosting;
import com.hexvane.aetherhaven.posting.PostingPlace;
import com.hexvane.aetherhaven.posting.Postings;
import com.hexvane.aetherhaven.tourist.TouristRecord;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownSaveCoordinator;
import com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentKinds;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.townsfolk.TownsfolkExistenceService;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolCheckoutRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolPersistence;
import com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity;
import com.hexvane.aetherhaven.villager.AetherhavenVillagerHandle;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.reference.InvalidatablePersistentRef;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentDisplayName;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.SpawnMarkerReference;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.RoleChangeSystem;
import com.hypixel.hytale.server.spawning.spawnmarkers.SpawnMarkerEntity;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.UUID;
import org.joml.Vector3d;

/** Adopts existing settlement NPCs in place, retaining their UUID, initialized model and attachments. */
public final class SettlementOutpostResidents {
    private SettlementOutpostResidents() {}

    public static int beds(OutpostRecord outpost) {
        return outpost.settlementBeds() == null ? outpost.settlementResidents().size() : outpost.settlementBeds().size();
    }

    static void reconcileNearby(World world, AetherhavenPlugin plugin, TownRecord town, OutpostRecord outpost) {
        var landmark = OutpostRepairService.landmarkOf(world, outpost);
        if (landmark == null) return;
        for (var player : world.getPlayerRefs()) {
            var transform = player.getTransform();
            if (transform != null && near(landmark.bounds(), transform.getPosition())) {
                reconcile(world, plugin, town, outpost);
                return;
            }
        }
    }

    static boolean near(LandmarkBox box, Vector3d pos) {
        double dx = Math.max(0, Math.max(box.minX() - pos.x, pos.x - box.maxX() - 1));
        double dz = Math.max(0, Math.max(box.minZ() - pos.z, pos.z - box.maxZ() - 1));
        return dx * dx + dz * dz <= 96 * 96;
    }

    static String species(LandmarkType type) {
        if (type == null || type.outpost() == null || type.outpost().purchaseGold() <= 0) return null;
        if (type.hasTag("feran")) return "feran";
        if (type.hasTag("kweebec")) return "kweebec";
        return null;
    }

    static boolean nativeRole(String species, String id) {
        if (id == null) return false;
        String prefix = "feran".equals(species) ? "Feran" : "Kweebec";
        return id.equals(prefix) || id.startsWith(prefix + "_")
            || id.equals("Temple_" + prefix) || id.startsWith("Temple_" + prefix + "_");
    }

    public static void reconcile(World world, AetherhavenPlugin plugin, TownRecord town, OutpostRecord outpost) {
        var landmark = OutpostRepairService.landmarkOf(world, outpost);
        var type = landmark == null ? null : Landmarks.typeOf(landmark);
        String species = species(type);
        if (species == null) return;
        if (outpost.settlementBeds() == null) {
            var roots = SettlementBeds.survey(world, landmark.bounds());
            if (roots == null) return;
            outpost.recordSettlementBeds(roots);
            save(world, town);
        }
        if (beds(outpost) == 0) return;
        var npcPlugin = NPCPlugin.get();
        int role = npcPlugin.getIndex(AetherhavenConstants.NPC_TOWNSFOLK);
        if (role < 0 || npcPlugin.tryGetCachedValidRole(role) == null) return;
        var store = world.getEntityStore().getStore();
        var area = landmark.bounds();
        var locals = new LinkedHashSet<Ref<EntityStore>>();
        var markers = new ArrayList<Ref<EntityStore>>();
        var readyMarkers = new java.util.HashMap<Ref<EntityStore>, java.util.List<UUID>>();
        var enrolledSources = new java.util.HashSet<UUID>();
        for (String id : outpost.settlementResidents()) {
            var original = SettlementResidentIdentity.parse(id);
            if (original != null) enrolledSources.add(original.original());
        }
        store.forEachChunk(Query.and(TransformComponent.getComponentType(), SpawnMarkerEntity.getComponentType()), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var marker = chunk.getComponent(i, SpawnMarkerEntity.getComponentType());
                if (nativeRole(species, marker.getSpawnMarkerId())
                    && inside(area, chunk.getComponent(i, TransformComponent.getComponentType()).getPosition())) markers.add(chunk.getReferenceTo(i));
            }
        });
        store.forEachChunk(Query.and(TransformComponent.getComponentType(), NPCComponent.getComponentType()), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var npc = chunk.getComponent(i, NPCComponent.getComponentType());
                if (!inside(area, chunk.getComponent(i, TransformComponent.getComponentType()).getPosition())) continue;
                var binding = chunk.getComponent(i, TownsfolkCharacterBinding.getComponentType());
                var id = binding == null ? null : SettlementResidentIdentity.parse(binding.getCharacterId());
                if (nativeRole(species, npc.getRoleName())
                    || id != null && landmark.id().equals(id.landmark())) locals.add(chunk.getReferenceTo(i));
            }
        });
        // Marker-owned residents may be serialized inside their marker even in a fully loaded village.
        for (var ref : markers) {
            var marker = store.getComponent(ref, SpawnMarkerEntity.getComponentType());
            var flock = marker.getStoredFlock();
            if (flock != null && flock.hasStoredNPCs() && outpost.settlementResidents().size() < beds(outpost)) {
                var restored = new ArrayList<Ref<EntityStore>>();
                flock.restoreNPCs(restored, store);
                var refs = new InvalidatablePersistentRef[restored.size()];
                for (int i = 0; i < restored.size(); i++) {
                    var member = restored.get(i);
                    refs[i] = new InvalidatablePersistentRef();
                    refs[i].setEntity(member, store);
                    var transform = store.getComponent(member, TransformComponent.getComponentType());
                    if (transform != null) transform.getPosition().set(marker.getSpawnPosition());
                }
                marker.setNpcReferences(refs);
                marker.setSpawnCount(refs.length);
                marker.setDespawnStarted(false);
                if (marker.getCachedMarker() != null) marker.setTimeToDeactivation(marker.getCachedMarker().getDeactivationTime());
                SpawnMarkerEntity.markForSaving(ref, store);
            }
            var members = new ArrayList<Ref<EntityStore>>();
            var originalIds = new ArrayList<UUID>();
            for (var tracked : marker.getNpcReferences()) {
                if (tracked == null || tracked.getUuid() == null) continue;
                originalIds.add(tracked.getUuid());
                if (enrolledSources.contains(tracked.getUuid())) continue;
                var member = tracked.getEntity(store);
                if (member != null && member.isValid()) members.add(member);
            }
            readyMarkers.put(ref, originalIds);
            locals.addAll(members);
        }
        var adopted = new java.util.HashSet<UUID>();
        for (var ref : locals) {
            if (!ref.isValid()) continue;
            var owner = store.getComponent(ref, SpawnMarkerReference.getComponentType());
            if (owner != null && !readyMarkers.containsKey(owner.getReference().getEntity(store))) continue;
            if (adopt(world, plugin, town, outpost, landmark.id(), species, role, ref, store)) {
                adopted.add(store.getComponent(ref, UUIDComponent.getComponentType()).getUuid());
            }
        }
        for (var entry : readyMarkers.entrySet()) {
            if (entry.getValue().stream().noneMatch(id -> adopted.contains(id) || enrolledSources.contains(id))) continue;
            var marker = store.getComponent(entry.getKey(), SpawnMarkerEntity.getComponentType());
            var remaining = java.util.Arrays.stream(marker.getNpcReferences())
                .filter(member -> member != null && !adopted.contains(member.getUuid()) && !enrolledSources.contains(member.getUuid()))
                .toArray(InvalidatablePersistentRef[]::new);
            marker.setNpcReferences(remaining);
            marker.setSpawnCount(remaining.length);
            if (remaining.length == 0) {
                store.removeEntity(entry.getKey(), RemoveReason.REMOVE);
            } else {
                SpawnMarkerEntity.markForSaving(entry.getKey(), store);
            }
        }
        for (int i = outpost.settlementResidents().size(); i < beds(outpost); i++) {
            var bed = outpost.settlementBeds().get(i);
            Vector3d from = new Vector3d(bed.x() + .5, bed.y(), bed.z() + .5);
            var stand = CourierWorkService.approach(world, new WarehouseBatch.Point(bed.x(), bed.y(), bed.z()), from, 0);
            if (stand == null) {
                int[] flag = outpost.standardPos();
                if (flag != null) stand = CourierWorkService.approach(world, new WarehouseBatch.Point(flag[0], flag[1], flag[2]), from, i);
            }
            if (stand == null) return;
            String residentRole = "feran".equals(species) ? "Feran_Civilian" : "Kweebec_Sapling";
            var spawned = npcPlugin.spawnNPC(store, residentRole, null, stand, Rotation3f.ZERO);
            if (spawned == null) return;
            if (!adopt(world, plugin, town, outpost, landmark.id(), species, role, spawned.first(), store)) {
                store.removeEntity(spawned.first(), RemoveReason.REMOVE);
                return;
            }
        }
    }

    private static boolean inside(LandmarkBox box, Vector3d pos) {
        return box.contains((int)Math.floor(pos.x), (int)Math.floor(pos.y), (int)Math.floor(pos.z));
    }

    private static boolean adopt(World world, AetherhavenPlugin plugin, TownRecord town, OutpostRecord outpost,
                                 UUID landmark, String species, int role, Ref<EntityStore> ref, Store<EntityStore> store) {
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        var model = store.getComponent(ref, ModelComponent.getComponentType());
        var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
        if (npc == null || npc.getRole() == null || model == null || uuid == null
            || store.getComponent(ref, DeathComponent.getComponentType()) != null) return false;
        String modelId = model.getModel().getModelAssetId();
        if (modelId == null || !SettlementResidentIdentity.supportsModel(species, modelId)) return false;
        UUID entity = uuid.getUuid();
        var prior = store.getComponent(ref, TownVillagerBinding.getComponentType());
        var binding = store.getComponent(ref, TownsfolkCharacterBinding.getComponentType());
        var resident = binding == null ? null : SettlementResidentIdentity.parse(binding.getCharacterId());
        if (resident != null && !resident.landmark().equals(landmark)) return false;
        // A posting or clinic may have recreated this citizen under a new entity UUID.
        String id = resident == null ? new SettlementResidentIdentity(modelId, landmark, entity).characterId() : resident.characterId();
        boolean enrolled = outpost.settlementResidents().contains(id);
        if (!enrolled && outpost.settlementResidents().size() >= beds(outpost)) return false;
        if (prior != null && (!town.getTownId().equals(prior.getTownId()) || binding == null || !id.equals(binding.getCharacterId()))) return false;
        if (prior != null && outpost.settlementResidents().contains(id) && !nativeRole(species, npc.getRoleName())
            && town.getTouristRecords().stream().anyMatch(r -> id.equals(r.getCharacterId()) && r.isCitizen() && r.getSettlementAppearance() != null)
            && TownsfolkPoolPersistence.getOrLoad(world, plugin).isCheckedOut(town.getTownId(), id)) return true;
        if (binding != null && !id.equals(binding.getCharacterId())) return false;
        var def = plugin.getTownsfolkCharacterCatalog().byId(id);
        if (def == null) return false;
        String kind = TownsfolkAssignmentKinds.TOURIST;
        if (prior == null) {
            store.putComponent(ref, TownsfolkCharacterBinding.getComponentType(),
                new TownsfolkCharacterBinding(id, "", kind, modelId, def.getPersonalityIds()));
            store.putComponent(ref, TownVillagerBinding.getComponentType(),
                new TownVillagerBinding(town.getTownId(), TownVillagerBinding.KIND_TOWNSFOLK, null));
            store.putComponent(ref, AetherhavenVillagerHandle.getComponentType(), new AetherhavenVillagerHandle("Townsfolk_" + id + "_" + town.getTownId().toString().substring(0, 8)));
            store.putComponent(ref, PersistentDisplayName.getComponentType(), new PersistentDisplayName(Message.raw(def.getDisplayName())));
        }
        var pool = TownsfolkPoolPersistence.getOrLoad(world, plugin);
        if (!pool.isCheckedOut(town.getTownId(), id)) {
            TownsfolkExistenceService.registerSpawn(world, plugin,
                new TownsfolkPoolCheckoutRecord(id, town.getTownId().toString(), entity.toString(), kind, ""));
        }
        var row = town.getTouristRecords().stream().filter(r -> id.equals(r.getCharacterId())).findFirst().orElse(null);
        if (row == null) {
            row = new TouristRecord(id, entity, landmark, true, true);
            town.getTouristRecords().add(row);
        }
        row.setCitizen(true);
        row.setInvitedToStay(true);
        if (row.getSettlementAppearance() == null) row.setSettlementAppearance(TouristRecord.SettlementAppearance.capture(model.getModel()));
        String key = Postings.townsfolkKey(id);
        outpost.enrollSettlementResident(id);
        if (town.findPosting(key) == null && !enrolled) {
            // The resident already stands here. Transferring from town would remove it to simulate travel.
            var posting = new NpcPosting(key, PostingPlace.outpost(outpost.id()), PostingDuty.RESIDENT, 0);
            posting.setEntityUuid(entity);
            town.getOrCreatePostings().put(key, posting);
        }
        if (store.getComponent(ref, SpawnMarkerReference.getComponentType()) != null)
            store.removeComponent(ref, SpawnMarkerReference.getComponentType());
        if (!npc.getRole().isRoleChangeRequested() && !AetherhavenConstants.NPC_TOWNSFOLK.equals(npc.getRoleName()))
            RoleChangeSystem.requestRoleChange(ref, npc.getRole(), role, false, store);
        save(world, town);
        return true;
    }

    private static void save(World world, TownRecord town) {
        var manager = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (manager != null) {
            manager.updateTown(town);
            manager.rebuildPostingIndex();
            TownSaveCoordinator.requestImmediateSave(manager);
        }
    }
}
