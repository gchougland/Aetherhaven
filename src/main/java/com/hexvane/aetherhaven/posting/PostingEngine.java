package com.hexvane.aetherhaven.posting;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.entity.EntityPresenceUtil;
import com.hexvane.aetherhaven.entity.EntityPresenceUtil.EntityPresence;
import com.hexvane.aetherhaven.guild.GuardHireService;
import com.hexvane.aetherhaven.patrol.PatrolRoutePersistence;
import com.hexvane.aetherhaven.patrol.PatrolRouteRegistry;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.tourist.TouristAutonomyState;
import com.hexvane.aetherhaven.tourist.TouristAutonomySystem;
import com.hexvane.aetherhaven.tourist.TouristPortalTickService;
import com.hexvane.aetherhaven.tourist.TouristRecord;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.HiredGuardRecord;
import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.ResidentRegistryService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownSaveCoordinator;
import com.hexvane.aetherhaven.townsfolk.PendingEntityRemovalService;
import com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentKinds;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolCheckoutRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolPersistence;
import com.hexvane.aetherhaven.townsfolk.TownsfolkSpawnService;
import com.hexvane.aetherhaven.townsfolk.data.TownsfolkCharacterDefinition;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * {@link PostingReconciler}'s hands in the running game, and the entry points other code calls. World thread only,
 * and never from inside a tick system: making and removing entities is not allowed while the store is processing.
 */
public final class PostingEngine implements PostingReconciler.Env {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    @Nonnull
    private final World world;
    @Nonnull
    private final AetherhavenPlugin plugin;
    @Nonnull
    private final TownManager tm;
    @Nonnull
    private final Store<EntityStore> store;

    private PostingEngine(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownManager tm,
        @Nonnull Store<EntityStore> store
    ) {
        this.world = world;
        this.plugin = plugin;
        this.tm = tm;
        this.store = store;
    }

    @Nullable
    private static PostingEngine of(@Nonnull World world, @Nullable AetherhavenPlugin plugin) {
        if (plugin == null || !world.isAlive() || world.getEntityStore() == null) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        if (store == null) {
            return null;
        }
        return new PostingEngine(world, plugin, AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin), store);
    }

    // ---- entry points ----

    /** Steps 2 and 3 for every posting in this world. Does nothing, at once, when the world has none. */
    public static void reconcile(@Nonnull World world, @Nullable AetherhavenPlugin plugin) {
        PostingLedger ledger = Postings.ledgerIfPresent(world.getName());
        if (ledger == null || ledger.isEmpty()) {
            return;
        }
        PostingEngine env = of(world, plugin);
        if (env == null) {
            return;
        }
        List<TownRecord> towns = new ArrayList<>();
        for (TownRecord town : env.tm.allTowns()) {
            if (world.getName().equals(town.getWorldName()) && town.getPostingsOrNull() != null) {
                towns.add(town);
            }
        }
        try {
            PostingReconciler.tick(env, towns);
        } catch (RuntimeException e) {
            LOGGER.atWarning().withCause(e).log("Posting reconcile failed in world %s", world.getName());
        }
    }

    /** Posts an NPC of this town somewhere. See {@link PostingReconciler#assign}. */
    @Nonnull
    public static PostingReconciler.AssignResult assign(
        @Nonnull World world,
        @Nullable AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull String npcKey,
        @Nonnull PostingPlace to,
        @Nonnull PostingDuty duty
    ) {
        PostingEngine env = of(world, plugin);
        if (env == null) {
            return PostingReconciler.AssignResult.UNSUPPORTED;
        }
        String key = env.canonicalKey(town, npcKey);
        PostingReconciler.AssignResult result = PostingReconciler.assign(env, town, key, to, duty);
        if (result == PostingReconciler.AssignResult.OK) {
            LOGGER.atInfo().log("Posting written: town=%s npcKey=%s place=%s duty=%s", town.getTownId(), key, to, duty);
        }
        return result;
    }

    /** Ends one NPC's posting because the caller is about to remove or respawn it. See {@link PostingReconciler#end}. */
    public static boolean end(
        @Nonnull World world,
        @Nullable AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull String npcKey,
        @Nonnull String reason
    ) {
        if (town.getPostingsOrNull() == null) {
            return false;
        }
        PostingEngine env = of(world, plugin);
        if (env == null || !PostingReconciler.end(env, town, npcKey)) {
            return false;
        }
        LOGGER.atInfo().log("Posting ended: town=%s npcKey=%s reason=%s", town.getTownId(), npcKey, reason);
        return true;
    }

    /** Ends the posting that names this entity, if any. For callers that hold an entity rather than a key. */
    public static boolean endForEntity(
        @Nonnull World world,
        @Nullable AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull UUID entityUuid,
        @Nonnull String reason
    ) {
        if (town.getPostingsOrNull() == null) {
            return false;
        }
        PostingLedger ledger = Postings.ledgerIfPresent(world.getName());
        PostingLedger.Entry entry = ledger == null ? null : ledger.entryForCanonical(entityUuid);
        return entry != null
            && town.getTownId().equals(entry.townId())
            && end(world, plugin, town, entry.npcKey(), reason);
    }

    /**
     * A character is leaving a town's books altogether (released, dismissed, purged): end whatever posting it has,
     * as a townsfolk or as a guard, so no copy of it is made again anywhere.
     */
    public static void endForCharacter(
        @Nonnull World world,
        @Nullable AetherhavenPlugin plugin,
        @Nonnull UUID townId,
        @Nonnull String characterId,
        @Nonnull String reason
    ) {
        if (!Postings.any() || plugin == null || characterId.isBlank()) {
            return;
        }
        TownManager manager = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        TownRecord town = manager == null ? null : manager.getTown(townId);
        if (town == null || town.getPostingsOrNull() == null) {
            return;
        }
        end(world, plugin, town, Postings.townsfolkKey(characterId), reason);
        end(world, plugin, town, Postings.guardKey(characterId), reason);
    }

    /** Makes a posted NPC again at its own place (an admin reset). See {@link PostingReconciler#remakeAtPlace}. */
    public static boolean remakeAtPlace(
        @Nonnull World world,
        @Nullable AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull String npcKey,
        @Nonnull String reason
    ) {
        if (town.getPostingsOrNull() == null) {
            return false;
        }
        PostingEngine env = of(world, plugin);
        if (env == null || !PostingReconciler.remakeAtPlace(env, town, npcKey)) {
            return false;
        }
        LOGGER.atInfo().log("Posting set to be made again at its place: town=%s npcKey=%s reason=%s",
            town.getTownId(), npcKey, reason);
        return true;
    }

    /** Ends every posting of a town. @return how many were ended */
    public static int endAll(
        @Nonnull World world,
        @Nullable AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull String reason
    ) {
        if (town.getPostingsOrNull() == null) {
            return 0;
        }
        PostingEngine env = of(world, plugin);
        if (env == null) {
            return 0;
        }
        int ended = PostingReconciler.endAll(env, town);
        if (ended > 0) {
            LOGGER.atInfo().log("Ended %s posting(s): town=%s reason=%s", ended, town.getTownId(), reason);
        }
        return ended;
    }

    /** The key in the casing the town's own records use, so later lookups by exact key find it. */
    @Nonnull
    private String canonicalKey(@Nonnull TownRecord town, @Nonnull String npcKey) {
        NpcPosting existing = town.findPosting(npcKey);
        if (existing != null) {
            return existing.getNpcKey();
        }
        String kind = Postings.kindOf(npcKey);
        String id = Postings.idOf(npcKey);
        if (kind == null || id.isEmpty()) {
            return npcKey.trim();
        }
        if (Postings.KIND_GUARD.equals(kind)) {
            HiredGuardRecord guard = findGuard(town, id);
            return guard != null ? Postings.guardKey(guard.getCharacterId()) : Postings.guardKey(id);
        }
        if (Postings.KIND_TOWNSFOLK.equals(kind)) {
            TownsfolkPoolCheckoutRecord checkout =
                TownsfolkPoolPersistence.getOrLoad(world, plugin).checkoutForCharacter(town.getTownId(), id);
            if (checkout != null && !checkout.getCharacterId().isBlank()) {
                return Postings.townsfolkKey(checkout.getCharacterId());
            }
            TownsfolkCharacterDefinition def = plugin.getTownsfolkCharacterCatalog().byId(id);
            return def != null ? Postings.townsfolkKey(def.getId()) : Postings.townsfolkKey(id);
        }
        return kind + ":" + id;
    }

    // ---- Env ----

    @Override
    public long nowMs() {
        return System.currentTimeMillis();
    }

    @Override
    public long gameTimeMs() {
        WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
        return time != null && time.getGameTime() != null ? time.getGameTime().toEpochMilli() : 0L;
    }

    @Nonnull
    @Override
    public PostingReconciler.PlaceStatus place(
        @Nonnull TownRecord town,
        @Nonnull NpcPosting posting,
        @Nonnull PostingPlace place,
        double radius
    ) {
        PostingPlaceResolver resolver = PostingPlaceResolver.forKind(place.kind());
        if (resolver == null) {
            return PostingReconciler.PlaceStatus.UNKNOWN;
        }
        Vector3d at = resolver.position(world, town, place);
        if (at == null) {
            return PostingReconciler.PlaceStatus.UNKNOWN;
        }
        Postings.ledger(world.getName()).setAnchor(town.getTownId(), posting.getNpcKey(), at.x, at.y, at.z);
        boolean loaded = resolver.isLoaded(world, town, place);
        boolean near = loaded && resolver.playerWithin(world, town, place, radius);
        return new PostingReconciler.PlaceStatus(true, at.x, at.y, at.z, loaded, near);
    }

    @Nonnull
    @Override
    public EntityPresence presence(@Nonnull UUID entityUuid) {
        return EntityPresenceUtil.resolve(store, entityUuid);
    }

    @Nullable
    @Override
    public double[] positionOf(@Nonnull UUID entityUuid) {
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(entityUuid);
        if (ref == null || !ref.isValid()) {
            return null;
        }
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (tc == null) {
            return null;
        }
        return new double[] {tc.getPosition().x(), tc.getPosition().y(), tc.getPosition().z()};
    }

    @Override
    public boolean playerWithin(double x, double y, double z, double radius) {
        return PostingPlaceResolver.anyPlayerWithin(world, new Vector3d(x, y, z), radius);
    }

    @Nonnull
    @Override
    public List<PostingReconciler.LiveCopy> liveCopies(@Nonnull TownRecord town, @Nonnull String npcKey) {
        return liveCopies(store, town.getTownId(), npcKey);
    }

    /** Every loaded entity of a town with a key, with its position. World thread. */
    @Nonnull
    public static List<PostingReconciler.LiveCopy> liveCopies(
        @Nonnull Store<EntityStore> store,
        @Nonnull UUID townId,
        @Nonnull String npcKey
    ) {
        String wanted = Postings.normalizeKey(npcKey);
        List<PostingReconciler.LiveCopy> out = new ArrayList<>();
        store.forEachChunk(
            Query.and(
                TownVillagerBinding.getComponentType(),
                NPCComponent.getComponentType(),
                UUIDComponent.getComponentType(),
                TransformComponent.getComponentType()
            ),
            (chunk, commandBuffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    Ref<EntityStore> ref = chunk.getReferenceTo(i);
                    if (ref == null || !ref.isValid()) {
                        continue;
                    }
                    TownVillagerBinding binding = chunk.getComponent(i, TownVillagerBinding.getComponentType());
                    if (binding == null || !townId.equals(binding.getTownId())) {
                        continue;
                    }
                    NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                    String key = Postings.keyOf(
                        binding,
                        chunk.getComponent(i, TownsfolkCharacterBinding.getComponentType()),
                        npc != null ? npc.getRoleName() : null
                    );
                    if (key == null || !wanted.equals(Postings.normalizeKey(key))) {
                        continue;
                    }
                    UUIDComponent uc = chunk.getComponent(i, UUIDComponent.getComponentType());
                    TransformComponent tc = chunk.getComponent(i, TransformComponent.getComponentType());
                    if (uc == null || tc == null) {
                        continue;
                    }
                    out.add(new PostingReconciler.LiveCopy(
                        uc.getUuid(), tc.getPosition().x(), tc.getPosition().y(), tc.getPosition().z()));
                }
            }
        );
        return out;
    }

    @Nullable
    @Override
    public UUID currentEntityUuid(@Nonnull TownRecord town, @Nonnull String npcKey) {
        String kind = Postings.kindOf(npcKey);
        String id = Postings.idOf(npcKey);
        if (kind == null || id.isEmpty()) {
            return null;
        }
        HiredGuardRecord guard = findGuard(town, id);
        if (Postings.KIND_GUARD.equals(kind)) {
            return guard != null ? guard.getEntityUuid() : null;
        }
        if (!Postings.KIND_TOWNSFOLK.equals(kind) || guard != null) {
            // A character hired as a guard is posted under its guard key, not as a townsfolk.
            return null;
        }
        TownsfolkPoolCheckoutRecord checkout =
            TownsfolkPoolPersistence.getOrLoad(world, plugin).checkoutForCharacter(town.getTownId(), id);
        if (checkout != null && !TownsfolkAssignmentKinds.isGuildHallAdventurer(checkout.getAssignmentKind())) {
            UUID fromLedger = parseUuid(checkout.getEntityUuid());
            if (fromLedger != null) {
                return fromLedger;
            }
        }
        ResidentNpcRecord row = findRow(town, npcKey);
        return row != null ? row.getLastEntityUuid() : null;
    }

    @Override
    public boolean canMake(@Nonnull TownRecord town, @Nonnull String npcKey) {
        String kind = Postings.kindOf(npcKey);
        String id = Postings.idOf(npcKey);
        if (kind == null || id.isEmpty() || plugin.getTownsfolkCharacterCatalog().byId(id) == null) {
            return false;
        }
        if (Postings.KIND_GUARD.equals(kind)) {
            return findGuard(town, id) != null;
        }
        if (!Postings.KIND_TOWNSFOLK.equals(kind) || findGuard(town, id) != null) {
            return false;
        }
        TownsfolkPoolCheckoutRecord checkout =
            TownsfolkPoolPersistence.getOrLoad(world, plugin).checkoutForCharacter(town.getTownId(), id);
        if (checkout == null || TownsfolkAssignmentKinds.isGuildHallAdventurer(checkout.getAssignmentKind())) {
            // Not this town's person (yet): a guild hall adventurer on display is not posted anywhere.
            return false;
        }
        return true;
    }

    @Override
    public boolean isConfirmedDead(@Nonnull TownRecord town, @Nonnull UUID entityUuid) {
        return ResidentRegistryService.hasConfirmedDeath(town, entityUuid);
    }

    @Nullable
    @Override
    public UUID spawn(@Nonnull TownRecord town, @Nonnull NpcPosting posting, double x, double y, double z) {
        String npcKey = posting.getNpcKey();
        String kind = Postings.kindOf(npcKey);
        String id = Postings.idOf(npcKey);
        PostingPlace place = posting.getPlace();
        if (kind == null || id.isEmpty() || place == null) {
            return null;
        }
        Vector3d at = new Vector3d(x, y, z);
        ResidentNpcRecord row = findRow(town, npcKey);
        TownsfolkCharacterBinding saved = row != null ? row.getTownsfolkIdentity() : null;
        UUID made;
        if (Postings.KIND_GUARD.equals(kind)) {
            HiredGuardRecord guard = findGuard(town, id);
            if (guard == null) {
                return null;
            }
            TownsfolkCharacterBinding identity =
                saved != null ? saved : GuardHireService.characterBindingFromCatalog(plugin, guard.getCharacterId());
            String profile = guard.getEquipmentProfileId();
            made = GuardHireService.respawnHiredGuardAtPosition(
                world,
                plugin,
                town,
                store,
                guard.getCharacterId(),
                profile == null || profile.isBlank() ? "guard_knight" : profile,
                identity,
                at,
                row != null ? row.getJobPlotId() : null
            );
        } else if (Postings.KIND_TOWNSFOLK.equals(kind)) {
            TownsfolkPoolCheckoutRecord checkout =
                TownsfolkPoolPersistence.getOrLoad(world, plugin).checkoutForCharacter(town.getTownId(), id);
            TownsfolkCharacterDefinition def = plugin.getTownsfolkCharacterCatalog().byId(id);
            if (checkout == null || def == null) {
                return null;
            }
            String assignment = townsfolkAssignment(town, saved, checkout);
            TownsfolkCharacterBinding identity = saved != null
                ? saved
                : new TownsfolkCharacterBinding(
                    checkout.getCharacterId(),
                    checkout.getActivePersonalityId() != null ? checkout.getActivePersonalityId() : "",
                    assignment,
                    def.getModelAssetId(),
                    def.getPersonalityIds()
                );
            made = TownsfolkSpawnService.respawnPoolCharacterAtPosition(
                world,
                plugin,
                town,
                store,
                checkout.getCharacterId(),
                assignment,
                identity,
                at,
                "POSTING",
                "npcKey=" + npcKey + ",place=" + place
            );
        } else {
            return null;
        }
        if (made == null) {
            LOGGER.atWarning().log("Posting could not make %s of town %s at %s", npcKey, town.getTownId(), place);
            return null;
        }
        migrateRecords(town, posting, made);
        Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(made);
        if (ref != null && ref.isValid()) {
            if (place.isTown()) {
                restoreTouristAutonomy(town, id, made, ref);
            } else {
                // Away from town nothing drives this NPC yet: keep it at its place.
                NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
                if (npc != null) {
                    npc.setLeashPoint(new Vector3d(at));
                }
            }
        }
        LOGGER.atInfo().log(
            "Posting made %s of town %s at %s (%.1f, %.1f, %.1f): uuid=%s previous=%s",
            npcKey, town.getTownId(), place, x, y, z, made, posting.lastTombstone());
        return made;
    }

    @Override
    public void adopt(@Nonnull TownRecord town, @Nonnull NpcPosting posting, @Nonnull UUID adopted) {
        migrateRecords(town, posting, adopted);
        LOGGER.atInfo().log(
            "Posting adopted an existing copy of %s of town %s: uuid=%s previous=%s",
            posting.getNpcKey(), town.getTownId(), adopted, posting.lastTombstone());
    }

    /** What a revival does for a townsfolk: reputation, every saved reference, tourist rows, the row's own UUID. */
    private void migrateRecords(@Nonnull TownRecord town, @Nonnull NpcPosting posting, @Nonnull UUID newUuid) {
        UUID oldUuid = posting.lastTombstone();
        if (oldUuid != null && !oldUuid.equals(newUuid)) {
            VillagerReputationService.migrateVillagerEntityUuid(town, tm, oldUuid, newUuid);
            ResidentRegistryService.replaceEntityUuidEverywhere(town, tm, oldUuid, newUuid);
            for (TouristRecord tourist : town.getTouristRecords()) {
                if (oldUuid.equals(tourist.getEntityUuid())) {
                    tourist.setEntityUuid(newUuid);
                }
            }
            if (Postings.KIND_GUARD.equals(Postings.kindOf(posting.getNpcKey()))) {
                PatrolRouteRegistry routes = AetherhavenWorldRegistries.getOrCreatePatrolRouteRegistry(world, plugin);
                if (routes.migrateGuardAssignment(oldUuid, newUuid)) {
                    PatrolRoutePersistence.save(world, plugin, routes);
                }
            }
        }
        ResidentNpcRecord row = findRow(town, posting.getNpcKey());
        if (row != null && !newUuid.equals(row.getLastEntityUuid())) {
            row.setLastEntityUuid(newUuid);
        }
        tm.updateTown(town);
    }

    /** A citizen who came as a visitor walks the town by the visitor routine; give it back on return. */
    private void restoreTouristAutonomy(
        @Nonnull TownRecord town,
        @Nonnull String characterId,
        @Nonnull UUID entityUuid,
        @Nonnull Ref<EntityStore> ref
    ) {
        for (TouristRecord rec : town.getTouristRecords()) {
            if (!entityUuid.equals(rec.getEntityUuid()) && !characterId.equalsIgnoreCase(rec.getCharacterId())) {
                continue;
            }
            TouristAutonomyState autonomy = store.getComponent(ref, TouristAutonomyState.getComponentType());
            if (autonomy == null) {
                autonomy = TouristAutonomyState.fresh(System.currentTimeMillis());
            }
            if (rec.getPortalId() != null && autonomy.getHomePortalId() == null) {
                autonomy.setHomePortalId(rec.getPortalId());
            }
            store.putComponent(ref, TouristAutonomyState.getComponentType(), autonomy);
            NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
            if (npc != null) {
                TouristAutonomySystem.kickInitialVisitOnSpawn(ref, store, plugin, autonomy, town, world);
                store.putComponent(ref, TouristAutonomyState.getComponentType(), autonomy);
                store.putComponent(ref, NPCComponent.getComponentType(), npc);
            }
            return;
        }
    }

    @Override
    public void remove(@Nonnull TownRecord town, @Nonnull String npcKey, @Nonnull UUID entityUuid, @Nonnull String reason) {
        LOGGER.atInfo().log(
            "Posting removed an NPC entity: npcKey=%s uuid=%s town=%s reason=%s", npcKey, entityUuid, town.getTownId(), reason);
        PendingEntityRemovalService.schedule(world, entityUuid, "posting_" + reason);
    }

    @Override
    public void burst(@Nonnull TownRecord town, double x, double y, double z) {
        TouristPortalTickService.playPortalBurstAt(world, store, town, new Vector3d(x, y + 1.0, z));
    }

    @Override
    public void markSuperseded(@Nonnull TownRecord town, @Nonnull UUID entityUuid) {
        town.markEntityUuidSuperseded(entityUuid);
    }

    @Override
    public long saveSeq(@Nonnull TownRecord town) {
        return tm.snapshotSeq();
    }

    @Override
    public boolean saveLanded(@Nonnull TownRecord town, long seqAtChange) {
        return tm.hasSnapshotLandedSince(seqAtChange);
    }

    @Override
    public void requestImmediateSave(@Nonnull TownRecord town) {
        TownSaveCoordinator.requestImmediateSave(tm);
    }

    @Override
    public void changed(@Nonnull TownRecord town) {
        tm.updateTown(town);
        tm.rebuildPostingIndex();
    }

    // ---- lookups in the town's own records ----

    @Nonnull
    private static String townsfolkAssignment(
        @Nonnull TownRecord town,
        @Nullable TownsfolkCharacterBinding saved,
        @Nonnull TownsfolkPoolCheckoutRecord checkout
    ) {
        if (saved != null && !saved.getAssignmentKind().isBlank()
            && !TownsfolkAssignmentKinds.GUARD.equalsIgnoreCase(saved.getAssignmentKind().trim())) {
            return saved.getAssignmentKind().trim();
        }
        String fromLedger = checkout.getAssignmentKind() != null ? checkout.getAssignmentKind().trim() : "";
        // Before the hire-transfer fix a respawned townsfolk's ledger row could read "guard". They are not one.
        if (!fromLedger.isEmpty() && !TownsfolkAssignmentKinds.GUARD.equalsIgnoreCase(fromLedger)) {
            return fromLedger;
        }
        for (TouristRecord rec : town.getTouristRecords()) {
            if (checkout.getCharacterId().equalsIgnoreCase(rec.getCharacterId())) {
                return TownsfolkAssignmentKinds.TOURIST;
            }
        }
        return TownsfolkAssignmentKinds.IDLE;
    }

    @Nullable
    private static HiredGuardRecord findGuard(@Nonnull TownRecord town, @Nonnull String characterId) {
        for (HiredGuardRecord rec : town.getHiredGuardRecords()) {
            if (rec.getCharacterId() != null && characterId.equalsIgnoreCase(rec.getCharacterId().trim())) {
                return rec;
            }
        }
        return null;
    }

    @Nullable
    private static ResidentNpcRecord findRow(@Nonnull TownRecord town, @Nonnull String npcKey) {
        String wanted = Postings.normalizeKey(npcKey);
        for (ResidentNpcRecord row : town.getResidentNpcRecords()) {
            String key = Postings.keyOf(row);
            if (key != null && wanted.equals(Postings.normalizeKey(key))) {
                return row;
            }
        }
        return null;
    }

    @Nullable
    private static UUID parseUuid(@Nullable String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(s.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
