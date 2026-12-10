package com.hexvane.aetherhaven.landmark.roster;

import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.HiddenFromAdventurePlayers;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EntitySection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.flock.StoredFlock;
import com.hypixel.hytale.server.spawning.assets.spawnmarker.config.SpawnMarker;
import com.hypixel.hytale.server.spawning.spawnmarkers.SpawnMarkerEntity;
import com.hypixel.hytale.server.spawning.spawnmarkers.SpawnMarkerValidation;
import com.hypixel.hytale.server.core.entity.reference.InvalidatablePersistentRef;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Runs the rosters on the live world: finds a landmark's spawn markers, counts its guardians' spawns and deaths,
 * decides when it is cleared and applies the respawn policy (design 7.1 to 7.3).
 *
 * <p><b>Threads.</b> The entity systems in {@link RosterSystems} only note what they saw and hand the rest to the
 * world's next task ({@code world.execute}); nothing here writes to the entity store from inside a tick system. A
 * once a second pass, scheduled on the mod's lane, does the rest on each world's thread.
 *
 * <p><b>Cost.</b> Nothing runs until a spawn marker loads with the Landmarks feature on. A world whose registry holds
 * no landmark is skipped after one look, and its systems stop handing work to it.
 */
public final class LandmarkRosterService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final long PASS_MS = 1_000L;
    /** A player this close (blocks, horizontally) to a chunk column counts as keeping its entities loaded. */
    static final double NEAR_BLOCKS = 64.0;

    private static final ConcurrentHashMap<String, WorldState> WORLDS = new ConcurrentHashMap<>();
    private static final AtomicBoolean LOOP = new AtomicBoolean();

    private LandmarkRosterService() {}

    /** One world's live view. World thread only, except {@link #landmarkCount}. */
    static final class WorldState {
        final Map<UUID, Ref<EntityStore>> liveMarkers = new HashMap<>();
        /** NPC UUID to the spawn marker it came from, for NPCs loaded right now. */
        final Map<UUID, UUID> liveMembers = new HashMap<>();
        /** Parsed rosters by landmark id. This class is the only writer of the roster data. */
        final Map<UUID, LandmarkRoster> rosters = new HashMap<>();
        /** Markers this class is removing, so their removal is not taken for someone else's. */
        final Set<UUID> removingByUs = new HashSet<>();
        /** Deaths at markers that no roster holds yet (the landmark registered after the kill). */
        final Map<UUID, List<UUID>> orphanKills = new HashMap<>();
        /** -1 until the first pass has looked; then the world's landmark count. */
        volatile int landmarkCount = -1;
    }

    @Nullable
    static WorldState stateIfAny(@Nonnull World world) {
        return WORLDS.get(world.getName());
    }

    @Nonnull
    static WorldState state(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world.getName(), n -> new WorldState());
    }

    /** Whether the systems should hand work to this world at all. */
    static boolean listening(@Nonnull World world) {
        if (!LandmarksFeature.enabled()) {
            return false;
        }
        WorldState st = stateIfAny(world);
        return st != null && st.landmarkCount != 0;
    }

    static void ensureLoop() {
        if (LOOP.get() || !LOOP.compareAndSet(false, true)) {
            return;
        }
        var scheduled = ModScheduler.scheduleWithFixedDelay(LandmarkRosterService::passAllWorlds, PASS_MS, PASS_MS, TimeUnit.MILLISECONDS);
        if (scheduled == null) {
            LOOP.set(false);
        }
    }

    private static void passAllWorlds() {
        if (!LandmarksFeature.enabled() || WORLDS.isEmpty()) {
            return;
        }
        for (World world : Universe.get().getWorlds().values()) {
            if (WORLDS.containsKey(world.getName())) {
                world.execute(() -> pass(world));
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Reports from the systems (world thread, a task after the tick)

    static void markerLoaded(@Nonnull World world, @Nonnull UUID marker, @Nonnull Ref<EntityStore> ref) {
        state(world).liveMarkers.put(marker, ref);
        ensureLoop();
    }

    @Nullable
    static LandmarkRoster.MarkerFact terminalFailure(Ref<EntityStore> ref, UUID uuid, Store<EntityStore> store) {
        var validation = store.getComponent(ref, SpawnMarkerValidation.getComponentType());
        if (validation == null || !validation.hasFailed()) return null;
        var m = store.getComponent(ref, SpawnMarkerEntity.getComponentType());
        var t = store.getComponent(ref, TransformComponent.getComponentType());
        if (m == null || m.getCachedMarker() == null || t == null || m.getSpawnCount() > 0) return null;
        var f = fact(uuid, m, t);
        return f.storedNpcs() || !f.npcReferences().isEmpty() || f.manualTrigger() ? null : f;
    }

    static void markerUnloaded(@Nonnull World world, @Nonnull UUID marker, @Nonnull RemoveReason reason,
                               @Nullable LandmarkRoster.MarkerFact failed) {
        WorldState st = stateIfAny(world);
        if (st == null) {
            return;
        }
        st.liveMarkers.remove(marker);
        boolean ours = st.removingByUs.remove(marker);
        if (!ours && failed != null) {
            var pos = new Vector3d(failed.x(), failed.y(), failed.z());
            for (var r : LandmarkRegistry.all(world)) {
                var type = Landmarks.typeOf(r);
                if (type == null || type.guardians().isEmpty() || !AuthoredGuardians.accepts(type, r, failed.markerId(), pos)) continue;
                var roster = rosterOf(st, r);
                var slot = roster.slot(marker);
                if (slot == null || slot.aliveOrStoredCount() == 0) {
                    roster.observeMarker(failed);
                    slot = roster.slot(marker);
                }
                if (slot != null) slot.noteValidationFailure();
                roster.markRemoved(marker);
                persist(world, r.id(), roster);
            }
        }
        if (reason == RemoveReason.REMOVE && !ours && st.landmarkCount != 0) {
            // Someone else deleted a roster marker (an admin, another mod): it holds nobody any more.
            loadRosters(world, st);
            for (Map.Entry<UUID, LandmarkRoster> e : st.rosters.entrySet()) {
                if (e.getValue().markRemoved(marker)) {
                    LOG.atInfo().log("Roster marker %s of landmark %s was removed by something else", marker, e.getKey());
                    persist(world, e.getKey(), e.getValue());
                }
            }
        }
    }

    /** An NPC carries a spawn marker reference (fresh spawn read one task late, or loaded with it). */
    static void memberSeen(@Nonnull World world, @Nonnull UUID npc, @Nonnull UUID marker) {
        WorldState st = state(world);
        st.liveMembers.put(npc, marker);
        loadRosters(world, st);
        for (Map.Entry<UUID, LandmarkRoster> e : st.rosters.entrySet()) {
            if (e.getValue().attachMember(marker, npc)) {
                persist(world, e.getKey(), e.getValue());
            }
        }
    }

    /** An NPC left the store. {@code despawned}: removed for good without a death (not unloaded, not stored). */
    static void memberGone(@Nonnull World world, @Nonnull UUID npc, boolean despawned) {
        WorldState st = stateIfAny(world);
        if (st == null) {
            return;
        }
        st.liveMembers.remove(npc);
        if (!despawned) {
            return;
        }
        loadRosters(world, st);
        for (Map.Entry<UUID, LandmarkRoster> e : st.rosters.entrySet()) {
            if (e.getValue().recordLeave(npc)) {
                persist(world, e.getKey(), e.getValue());
            }
        }
    }

    /** A death, seen before the engine drops the marker link. Any cause counts (design 7.4). */
    static void memberDied(@Nonnull World world, @Nonnull UUID npc, @Nullable UUID marker, @Nullable UUID killer) {
        WorldState st = state(world);
        st.liveMembers.remove(npc);
        loadRosters(world, st);
        for (Map.Entry<UUID, LandmarkRoster> e : st.rosters.entrySet()) {
            if (e.getValue().recordKill(npc, marker, killer)) {
                LOG.atInfo().log("Landmark %s guardian %s died (%d killed so far)", e.getKey(), npc, e.getValue().totalKills());
                persist(world, e.getKey(), e.getValue());
                return;
            }
        }
        if (marker != null) {
            List<UUID> pending = st.orphanKills.computeIfAbsent(marker, k -> new ArrayList<>());
            if (pending.size() < 16) {
                pending.add(npc);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // The pass

    /** One look at every clearable landmark of the world. World thread. */
    static void pass(@Nonnull World world) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        WorldState st = state(world);
        List<LandmarkRecord> all = LandmarkRegistry.all(world);
        st.landmarkCount = all.size();
        if (all.isEmpty()) {
            st.rosters.clear();
            st.orphanKills.keySet().retainAll(st.liveMarkers.keySet());
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        prune(st, store);
        List<double[]> players = playerPositions(world);
        Long now = gameSeconds(store);
        Set<UUID> present = new HashSet<>();
        for (LandmarkRecord r : all) {
            present.add(r.id());
            LandmarkType type = Landmarks.typeOf(r);
            if (type == null || !type.clearable() || r.insideTown()) {
                continue;
            }
            try {
                passOne(world, st, store, r, type, players, now);
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Roster pass failed for landmark %s", r);
            }
        }
        st.rosters.keySet().retainAll(present);
    }

    private static void passOne(
        @Nonnull World world, @Nonnull WorldState st, @Nonnull Store<EntityStore> store, @Nonnull LandmarkRecord r,
        @Nonnull LandmarkType type, @Nonnull List<double[]> players, @Nullable Long now
    ) {
        LandmarkRoster roster = rosterOf(st, r);
        String before = fingerprint(roster);
        LandmarkBox bounds = r.bounds();

        // 1. Markers inside the footprint that are loaded now.
        int slotsBefore = roster.slots().size();
        boolean completeBefore = roster.complete(bounds);
        List<LandmarkRoster.MarkerFact> facts = new ArrayList<>();
        for (Map.Entry<UUID, Ref<EntityStore>> e : st.liveMarkers.entrySet()) {
            Ref<EntityStore> ref = e.getValue();
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            SpawnMarkerEntity m = store.getComponent(ref, SpawnMarkerEntity.getComponentType());
            if (t == null || m == null) {
                continue;
            }
            Vector3d p = t.getPosition();
            boolean inside = bounds.contains((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
            if ((inside && AuthoredGuardians.accepts(type, r, m.getSpawnMarkerId(), p)) || roster.hasMarker(e.getKey())) {
                facts.add(fact(e.getKey(), m, t));
            }
        }
        roster.observeMarkers(facts);
        if (!type.guardians().isEmpty() && r.state() == LandmarkState.WILD) {
            for (var f : facts) {
                var ref = st.liveMarkers.get(f.uuid());
                if (ref != null && terminalFailure(ref, f.uuid(), store) != null) roster.slot(f.uuid()).noteValidationFailure();
            }
        }
        for (UUID[] a : roster.takeAdoptions()) {
            LOG.atInfo().log("Landmark %s roster: marker %s came back as %s at the same spot; same slot", r, a[0], a[1]);
        }
        for (LandmarkRoster.MarkerFact f : facts) {
            List<UUID> orphans = st.orphanKills.remove(f.uuid());
            if (orphans != null) {
                for (UUID npc : orphans) {
                    roster.recordKill(npc, f.uuid(), null);
                }
            }
        }
        // A guardian that spawned while this world had no landmark was never reported by the systems (they hand over
        // nothing until a landmark exists): its marker still names it, so take it from there.
        for (LandmarkRoster.MarkerFact f : facts) {
            for (UUID npc : f.npcReferences()) {
                st.liveMembers.putIfAbsent(npc, f.uuid());
            }
        }
        // 2. NPCs loaded now whose marker is a roster marker (a roster built after they spawned).
        for (Map.Entry<UUID, UUID> e : st.liveMembers.entrySet()) {
            roster.attachMember(e.getValue(), e.getKey());
        }
        // 3. The two pass column survey: which footprint columns are ticking with a player close by.
        Set<Long> ticking = new LinkedHashSet<>();
        for (Long c : LandmarkRoster.columns(bounds)) {
            int cx = LandmarkRoster.columnX(c);
            int cz = LandmarkRoster.columnZ(c);
            if (columnLive(world, cx * LandmarkRoster.CHUNK + 16, cz * LandmarkRoster.CHUNK + 16, players, 16)) {
                ticking.add(c);
            }
        }
        roster.noteColumns(ticking);
        if (completeBefore && r.state() == LandmarkState.WILD && !type.guardians().isEmpty()) {
            restoreMissingPosts(world, st, store, r, type, roster, players);
        }
        if (roster.slots().size() != slotsBefore) {
            for (RosterSlot s : roster.slots().subList(slotsBefore, roster.slots().size())) {
                LOG.atInfo().log("Landmark %s roster: added marker %s (%s) at %.1f, %.1f, %.1f", r, s.key(), s.markerId(), s.x(), s.y(), s.z());
            }
        }
        if (!completeBefore && roster.complete(bounds)) {
            LOG.atInfo().log("Landmark %s roster complete: %d guardian markers", r, roster.slots().size());
        }

        // 4. Decide.
        LandmarkBox entry = type.entry().placed(r.originX(), r.originY(), r.originZ(), r.rotation());
        boolean inside = false;
        for (double[] p : players) {
            if (entry.contains((int) Math.floor(p[0]), (int) Math.floor(p[1]), (int) Math.floor(p[2]))) {
                inside = true;
                break;
            }
        }
        boolean canRecreate = !roster.removedSlots().isEmpty();
        for (RosterSlot s : roster.removedSlots()) {
            if (!columnLive(world, (int) Math.floor(s.x()), (int) Math.floor(s.z()), players, 0)) {
                canRecreate = false;
                break;
            }
        }
        LandmarkRespawnPolicy policy = LandmarkRosterSettings.policyFor(type);
        int days = LandmarkRosterSettings.respawnDays();
        RosterRules.Decision d = RosterRules.decide(roster, new RosterRules.Facts(
            r.state(), roster.complete(bounds) && AuthoredGuardians.defeated(type, r, roster), policy, days, now, r.clearedAt(), inside, canRecreate));

        LandmarkState newState = null;
        boolean holdClearedFloors = r.state() == LandmarkState.WILD && !type.guardians().isEmpty()
            && policy != LandmarkRespawnPolicy.ALWAYS;
        if (d.removeMarkers() || holdClearedFloors) {
            removeStanding(st, store, r, roster, holdClearedFloors);
        }
        if (d.recreate()) {
            if (recreate(world, st, store, r, roster)) {
                roster.resetCycle(false);
                newState = LandmarkState.WILD;
                LOG.atInfo().log("Landmark %s refilled after %d game days (%s): its guardians are back", r, days, policy.configName());
            }
        }
        if (d.backToWild()) {
            roster.resetCycle(true);
            newState = LandmarkState.WILD;
            LOG.atInfo().log("Landmark %s has a new guardian (%s): wild again", r, policy.configName());
        }
        if (newState != null || !fingerprint(roster).equals(before)) {
            LandmarkState set = newState;
            LandmarkRegistry.edit(world, r.id(), e -> {
                writeTo(e, roster);
                if (set != null) {
                    e.state(set).clearedAt(null);
                }
            });
        }
        if (d.markCleared()) {
            UUID killer = roster.lastKiller();
            if (LandmarkRegistry.markCleared(world, r.id(), killer)) {
                LOG.atInfo().log("Landmark %s cleared: %d slots, %d guardians killed in all, policy %s", r,
                    roster.slots().size(), roster.totalKills(), policy.configName());
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Policy actions

    /** A world generated before discovery can have already discarded a failed native marker. Re-arm its
     * actual post when a player is within activation range and its section is ticking. Absence never awards a kill. */
    private static void restoreMissingPosts(World world, WorldState st, Store<EntityStore> store, LandmarkRecord record,
                                            LandmarkType type, LandmarkRoster roster, List<double[]> players) {
        if (players.isEmpty()) return;
        for (var guardian : AuthoredGuardians.missing(type, record, roster)) {
            var pos = AuthoredGuardians.generatedPosition(guardian, record);
            var section = world.getChunkStore().getChunkSectionReferenceAtBlock(
                (int) Math.floor(pos.x), (int) Math.floor(pos.y), (int) Math.floor(pos.z));
            if (section == null || !section.isValid() || section.getStore().getArchetype(section)
                .contains(ChunkStore.REGISTRY.getNonTickingComponentType())) continue;
            var entities = section.getStore().getComponent(section, EntitySection.getComponentType());
            if (entities != null && !entities.getEntityHolders().isEmpty()) continue;
            if (players.stream().noneMatch(p -> pos.distanceSquared(p[0], p[1], p[2]) <= 32 * 32)) continue;
            var slot = new RosterSlot(UUID.randomUUID(), guardian.marker(), pos.x, pos.y, pos.z, 0, 0, 0);
            var ref = addMarker(store, slot);
            if (ref == null) continue;
            var uuid = RosterSystems.uuidOf(ref, store);
            if (uuid == null) continue;
            st.liveMarkers.put(uuid, ref);
            roster.observeMarker(new LandmarkRoster.MarkerFact(uuid, guardian.marker(), pos.x, pos.y, pos.z, 0, 0, 0, 0, false, false, List.of()));
        }
    }

    private static void removeStanding(
        @Nonnull WorldState st, @Nonnull Store<EntityStore> store, @Nonnull LandmarkRecord r,
        @Nonnull LandmarkRoster roster, boolean onlyDefeated
    ) {
        for (RosterSlot s : roster.standingSlots()) {
            if (onlyDefeated && (!s.isClear() || (s.killed().isEmpty() && !s.terminallyEmpty()))) continue;
            Ref<EntityStore> ref = st.liveMarkers.get(s.key());
            if (ref == null || !ref.isValid()) {
                continue; // in an unloaded chunk: removed when it loads
            }
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t != null) {
                // Keep the exact pose for recreation, whatever the policy.
                Rotation3f rot = t.getRotation();
                s.setPose(t.getPosition().x, t.getPosition().y, t.getPosition().z, rot.pitch(), rot.yaw(), rot.roll());
            }
            st.removingByUs.add(s.key());
            st.liveMarkers.remove(s.key());
            store.removeEntity(ref, RemoveReason.REMOVE);
            roster.markRemoved(s.key());
            LOG.atInfo().log("Removed guardian marker %s (%s) of cleared landmark %s", s.key(), s.markerId(), r);
        }
    }

    /** Puts back every removed marker. False (nothing changed) when an asset is missing. */
    private static boolean recreate(
        @Nonnull World world, @Nonnull WorldState st, @Nonnull Store<EntityStore> store, @Nonnull LandmarkRecord r,
        @Nonnull LandmarkRoster roster
    ) {
        for (RosterSlot s : roster.removedSlots()) {
            if (SpawnMarker.getAssetMap().getAsset(s.markerId()) == null) {
                LOG.atWarning().log("Cannot refill landmark %s: spawn marker %s is not loaded", r, s.markerId());
                return false;
            }
        }
        for (RosterSlot s : roster.removedSlots()) {
            Ref<EntityStore> ref = addMarker(store, s);
            UUIDComponent u = ref == null ? null : store.getComponent(ref, UUIDComponent.getComponentType());
            if (u == null) {
                LOG.atWarning().log("Could not put back marker %s of landmark %s", s.markerId(), r);
                continue;
            }
            UUID old = s.key();
            roster.rewriteKey(old, u.getUuid());
            st.liveMarkers.put(u.getUuid(), ref);
            LOG.atInfo().log("Put back guardian marker %s of landmark %s (was %s, now %s)", s.markerId(), r, old, u.getUuid());
        }
        return true;
    }

    /** The holder vanilla {@code /spawning markers add} builds (SpawnMarkersCommand), at the saved pose. */
    @Nullable
    static Ref<EntityStore> addMarker(@Nonnull Store<EntityStore> store, @Nonnull RosterSlot s) {
        SpawnMarker asset = SpawnMarker.getAssetMap().getAsset(s.markerId());
        if (asset == null) {
            return null;
        }
        SpawnMarkerEntity marker = new SpawnMarkerEntity();
        marker.setSpawnMarker(asset);
        var holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(SpawnMarkerEntity.getComponentType(), marker);
        holder.addComponent(TransformComponent.getComponentType(),
            new TransformComponent(new Vector3d(s.x(), s.y(), s.z()), new Rotation3f(s.pitch(), s.yaw(), s.roll())));
        holder.addComponent(Nameplate.getComponentType(), new Nameplate(asset.getId()));
        holder.ensureComponent(UUIDComponent.getComponentType());
        holder.ensureComponent(HiddenFromAdventurePlayers.getComponentType());
        var model = SpawnMarkerEntity.getModel(asset);
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        holder.addComponent(PersistentModel.getComponentType(), new PersistentModel(model.toReference()));
        return store.addEntity(holder, AddReason.SPAWN);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Rosters and saving

    @Nonnull
    static LandmarkRoster rosterOf(@Nonnull WorldState st, @Nonnull LandmarkRecord r) {
        return st.rosters.computeIfAbsent(r.id(), id -> LandmarkRoster.fromJson(r.roster(), r.addonDataView().get(LandmarkRoster.META_NAMESPACE)));
    }

    /** Parses every clearable record's roster not parsed yet (after a restart, before the first pass). */
    static void loadRosters(@Nonnull World world, @Nonnull WorldState st) {
        if (st.landmarkCount == 0) {
            return;
        }
        for (LandmarkRecord r : LandmarkRegistry.all(world)) {
            LandmarkType type = Landmarks.typeOf(r);
            if (type != null && type.clearable() && !r.insideTown()) {
                rosterOf(st, r);
            }
        }
    }

    static void persist(@Nonnull World world, @Nonnull UUID landmarkId, @Nonnull LandmarkRoster roster) {
        LandmarkRegistry.edit(world, landmarkId, e -> writeTo(e, roster));
    }

    private static void writeTo(@Nonnull com.hexvane.aetherhaven.landmark.LandmarkEdit e, @Nonnull LandmarkRoster roster) {
        e.roster(roster.slotsJson());
        JsonObject meta = e.addonData(LandmarkRoster.META_NAMESPACE);
        for (String k : new ArrayList<>(meta.keySet())) {
            meta.remove(k);
        }
        for (Map.Entry<String, com.google.gson.JsonElement> kv : roster.metaJson().entrySet()) {
            meta.add(kv.getKey(), kv.getValue());
        }
    }

    @Nonnull
    private static String fingerprint(@Nonnull LandmarkRoster roster) {
        return roster.slotsJson().toString() + roster.metaJson();
    }

    /** The roster of a landmark as the mod holds it now (for the admin command). World thread. */
    @Nonnull
    public static LandmarkRoster rosterFor(@Nonnull World world, @Nonnull LandmarkRecord r) {
        return rosterOf(state(world), r);
    }

    /** The live NPCs of a roster: loaded NPC refs whose marker is a roster marker. World thread. */
    @Nonnull
    static List<Ref<EntityStore>> liveGuardians(@Nonnull World world, @Nonnull LandmarkRoster roster) {
        WorldState st = state(world);
        List<Ref<EntityStore>> out = new ArrayList<>();
        for (Map.Entry<UUID, UUID> e : st.liveMembers.entrySet()) {
            if (!roster.hasMarker(e.getValue())) {
                continue;
            }
            Ref<EntityStore> ref = world.getEntityStore().getRefFromUUID(e.getKey());
            if (ref != null && ref.isValid()) {
                out.add(ref);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------
    // World reads

    @Nonnull
    static LandmarkRoster.MarkerFact fact(@Nonnull UUID uuid, @Nonnull SpawnMarkerEntity m, @Nonnull TransformComponent t) {
        StoredFlock flock = m.getStoredFlock();
        boolean stored = flock != null && flock.hasStoredNPCs();
        List<UUID> refs = new ArrayList<>();
        InvalidatablePersistentRef[] npcRefs = m.getNpcReferences();
        if (npcRefs != null) {
            for (InvalidatablePersistentRef ref : npcRefs) {
                if (ref != null && ref.getUuid() != null) {
                    refs.add(ref.getUuid());
                }
            }
        }
        Vector3d p = t.getPosition();
        Rotation3f rot = t.getRotation();
        String id = m.getSpawnMarkerId();
        return new LandmarkRoster.MarkerFact(uuid, id == null ? "" : id, p.x, p.y, p.z, rot.pitch(), rot.yaw(), rot.roll(),
            m.getSpawnCount(), stored, m.isManualTrigger(), refs);
    }

    private static void prune(@Nonnull WorldState st, @Nonnull Store<EntityStore> store) {
        for (Iterator<Map.Entry<UUID, Ref<EntityStore>>> it = st.liveMarkers.entrySet().iterator(); it.hasNext(); ) {
            if (!it.next().getValue().isValid()) {
                it.remove();
            }
        }
        st.orphanKills.keySet().retainAll(st.liveMarkers.keySet());
    }

    /**
     * Whether the column holding block (x, z) is ticking with a player within {@link #NEAR_BLOCKS} plus
     * {@code slack} blocks horizontally, so the entities in it are loaded and live.
     */
    private static boolean columnLive(@Nonnull World world, int x, int z, @Nonnull List<double[]> players, double slack) {
        if (ChunkSectionBlockUtil.worldChunkIfTicking(world, ChunkUtil.indexChunkFromBlock(x, z)) == null) {
            return false;
        }
        double reach = NEAR_BLOCKS + slack;
        for (double[] p : players) {
            double dx = p[0] - x;
            double dz = p[2] - z;
            if (dx * dx + dz * dz <= reach * reach) {
                return true;
            }
        }
        return false;
    }

    @Nonnull
    private static List<double[]> playerPositions(@Nonnull World world) {
        List<double[]> out = new ArrayList<>();
        for (PlayerRef pr : world.getPlayerRefs()) {
            Ref<EntityStore> ref = pr.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent t = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (t != null) {
                Vector3d p = t.getPosition();
                out.add(new double[] {p.x, p.y, p.z});
            }
        }
        return out;
    }

    @Nullable
    static Long gameSeconds(@Nonnull Store<EntityStore> store) {
        WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
        return time == null ? null : time.getGameTime().getEpochSecond();
    }

    /** Tests and shutdown: forget every world's live view. */
    static void clearAll() {
        WORLDS.clear();
    }
}
