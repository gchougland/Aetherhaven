package com.hexvane.aetherhaven.landmark.homestead;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.posting.NpcPosting;
import com.hexvane.aetherhaven.posting.PostingDuty;
import com.hexvane.aetherhaven.posting.PostingEngine;
import com.hexvane.aetherhaven.posting.PostingPlace;
import com.hexvane.aetherhaven.posting.PostingReconciler;
import com.hexvane.aetherhaven.posting.Postings;
import com.hexvane.aetherhaven.questboard.RescueCampService;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentKinds;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterAvailability;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolCheckoutRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolPersistence;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolState;
import com.hexvane.aetherhaven.townsfolk.TownsfolkSpawnService;
import com.hexvane.aetherhaven.townsfolk.data.TownsfolkCharacterDefinition;
import com.hexvane.aetherhaven.villager.NpcModelSpawnUtil;
import com.hexvane.aetherhaven.villager.NpcSpawnOriginUtil;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hexvane.aetherhaven.world.PersistentWorldSupport;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentDisplayName;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.Role;
import com.hypixel.hytale.server.npc.asset.builder.Builder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Found houses in the running game (design 18): who lives in each, keeping them standing in their house while a
 * player is near, the favour, and the move to a town.
 *
 * <p>A landmark type is a homestead when its {@code hosts} carry a {@value #HOST_KEY} block:
 * {@code {"kind": "stone", "favour": {"item": "...", "count": n}, "stand": [x, y, z]}}, {@code stand} in the prefab's
 * local frame. Everything here runs on the world's thread, outside any tick system.
 *
 * <p><b>Before the invitation the homesteader is no town's NPC.</b> Its entity has its own role
 * ({@value #ROLE_ID}), the character's model and name, and a {@link HomesteaderTag}; no town record, pool checkout
 * or posting names it, so no town system touches it. The character is held for the homestead in the pool
 * ({@link TownsfolkPoolState#setHeldOutsideTowns}), so no town draws them meanwhile.
 *
 * <p><b>The move.</b> Once a town can take them: the town's own townsfolk is made on the spot the homesteader stands
 * on (checked out, a citizen with its house quest, as a rescued townsfolk is), the homestead is marked as left and
 * the wild copy removed, all in one world task. Then the new citizen gets a posting at that spot and is posted back
 * to town, so the posting reconciler takes them away with the portal burst and makes them at the town's portal
 * (with the burst) when someone is there.
 */
public final class HomesteadService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final String HOST_KEY = "homestead";
    public static final String ROLE_ID = "Aetherhaven_Homesteader";
    public static final String DIALOGUE_ID = "aetherhaven_homesteader";
    static final String LANG = "aetherhaven_homestead.";
    /** The resident is made only with a player this close: the rescue camp's arrival radius. */
    static final double STAND_RADIUS = 40.0;
    static final long TICK_MS = 1_000L;
    /** A resident out of sight this long, at a house a player stands near, is made again. */
    static final long MISSING_GRACE_MS = 8_000L;
    /**
     * Townsfolk always left for the towns to draw (75 ship today): a player who walks past many cottages never empties
     * the pool. Past this the next cottage found stands empty.
     */
    static final int KEEP_FREE_FOR_TOWNS = 30;

    private static final Map<String, ScheduledFuture<?>> TASKS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> MISSING_SINCE = new ConcurrentHashMap<>();

    private HomesteadService() {}

    // ------------------------------------------------------------------------------------------------------------
    // Types

    /** The homestead block of a type's hosts, or null when the type is not a homestead. */
    @Nullable
    public static JsonObject config(@Nullable LandmarkType type) {
        JsonObject hosts = type == null ? null : type.hosts();
        JsonElement e = hosts == null ? null : hosts.get(HOST_KEY);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    public static boolean isHomestead(@Nullable LandmarkType type) {
        return config(type) != null;
    }

    /** The favour item and count of a homestead type, or null. */
    @Nullable
    public static Favour favour(@Nullable LandmarkType type) {
        JsonObject c = config(type);
        JsonElement f = c == null ? null : c.get("favour");
        if (f == null || !f.isJsonObject()) {
            return null;
        }
        JsonObject o = f.getAsJsonObject();
        if (!o.has("item")) {
            return null;
        }
        return new Favour(o.get("item").getAsString(), o.has("count") ? Math.max(1, o.get("count").getAsInt()) : 1);
    }

    public record Favour(@Nonnull String item, int count) {}

    @Nonnull
    static String kind(@Nullable LandmarkType type) {
        JsonObject c = config(type);
        return c != null && c.has("kind") ? c.get("kind").getAsString() : "";
    }

    /** Where the resident stands, at the middle of the cell, in world blocks. */
    @Nonnull
    static Vector3d standPoint(@Nonnull LandmarkRecord r, @Nonnull LandmarkType type) {
        JsonObject c = config(type);
        int[] local = {0, 1, 0};
        JsonElement s = c == null ? null : c.get("stand");
        if (s != null && s.isJsonArray() && s.getAsJsonArray().size() == 3) {
            JsonArray a = s.getAsJsonArray();
            local = new int[] {a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()};
        }
        int[] w = LandmarkRotation.toWorld(r.originX(), r.originY(), r.originZ(), r.rotation(), local[0], local[1], local[2]);
        return new Vector3d(w[0] + 0.5, w[1], w[2] + 0.5);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Lifecycle

    static void worldStarted(@Nonnull World world) {
        if (!LandmarksFeature.enabled() || PersistentWorldSupport.isTemporaryInstance(world)) {
            return;
        }
        TASKS.computeIfAbsent(world.getName(), name -> ModScheduler.scheduleAtFixedRate(() -> {
            if (!world.isAlive()) {
                worldStopped(world);
                return;
            }
            world.execute(() -> tick(world));
        }, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS));
    }

    static void worldStopped(@Nonnull World world) {
        ScheduledFuture<?> t = TASKS.remove(world.getName());
        if (t != null) {
            t.cancel(false);
        }
    }

    static void shutdown() {
        for (ScheduledFuture<?> t : TASKS.values()) {
            if (t != null) {
                t.cancel(false);
            }
        }
        TASKS.clear();
        MISSING_SINCE.clear();
    }

    /** A landmark registered: a new homestead gets its resident. World thread. */
    static void registered(@Nonnull World world, @Nonnull UUID landmarkId) {
        LandmarkRecord r = LandmarkRegistry.get(world, landmarkId);
        if (r != null) {
            assignResident(world, r);
        }
    }

    /** Gives a homestead that has none its one resident (or marks it vacant). Never touches one that has a block. */
    static void assignResident(@Nonnull World world, @Nonnull LandmarkRecord r) {
        LandmarkType type = Landmarks.typeOf(r);
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !isHomestead(type) || r.homestead() != null || r.insideTown()) {
            return;
        }
        TownsfolkPoolState pool = TownsfolkPoolPersistence.getOrLoad(world, plugin);
        Set<String> checkedOut = new HashSet<>();
        for (TownsfolkPoolCheckoutRecord c : pool.getCheckouts().values()) {
            checkedOut.add(HomesteadRules.norm(c.getCharacterId()));
        }
        String character = HomesteadRules.pickResident(eligible(plugin), checkedOut, held(world), KEEP_FREE_FOR_TOWNS,
            ThreadLocalRandom.current());
        JsonObject block = HomesteadRules.fresh(character);
        LandmarkRegistry.edit(world, r.id(), e -> e.homestead(block));
        LOG.atInfo().log("Homestead %s: %s", r, character == null ? "no townsfolk is free, the house stands empty" : character + " lives here");
        refreshHeld(world);
    }

    /** Characters a homestead may hold: drawable, and able to visit and to settle as a townsfolk. */
    @Nonnull
    static List<String> eligible(@Nonnull AetherhavenPlugin plugin) {
        List<String> out = new ArrayList<>();
        for (TownsfolkCharacterDefinition def : plugin.getTownsfolkCharacterCatalog().allById().values()) {
            if (TownsfolkCharacterAvailability.isEligibleForPoolDraw(def)
                && def.supportsAssignment(TownsfolkAssignmentKinds.IDLE)
                && def.supportsAssignment(TownsfolkAssignmentKinds.TOURIST)) {
                out.add(def.getId());
            }
        }
        return out;
    }

    @Nonnull
    private static Set<String> held(@Nonnull World world) {
        List<JsonObject> blocks = new ArrayList<>();
        for (LandmarkRecord r : LandmarkRegistry.all(world)) {
            JsonObject h = r.homestead();
            if (HomesteadRules.holds(h, r.insideTown())) {
                blocks.add(h);
            }
        }
        return HomesteadRules.held(blocks);
    }

    /** Tells the pool which characters the homesteads of this world hold. */
    static void refreshHeld(@Nonnull World world) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin != null) {
            TownsfolkPoolPersistence.getOrLoad(world, plugin).setHeldOutsideTowns(held(world));
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Keeping the resident at home

    static void tick(@Nonnull World world) {
        if (!LandmarksFeature.enabled() || world.getPlayerRefs().isEmpty()) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Map<UUID, LandmarkRecord> homesteads = new HashMap<>();
        for (LandmarkRecord r : LandmarkRegistry.all(world)) {
            LandmarkType type = Landmarks.typeOf(r);
            if (!isHomestead(type) || r.insideTown()) {
                continue;
            }
            if (r.homestead() == null) {
                assignResident(world, r);
                r = LandmarkRegistry.get(world, r.id());
                if (r == null) {
                    continue;
                }
            }
            homesteads.put(r.id(), r);
        }
        if (homesteads.isEmpty()) {
            return;
        }
        refreshHeld(world);
        removeStrays(world, store, homesteads);
        long now = System.currentTimeMillis();
        for (LandmarkRecord r : homesteads.values()) {
            JsonObject h = r.homestead();
            if (!HomesteadRules.shouldStand(h)) {
                continue;
            }
            LandmarkType type = Landmarks.typeOf(r);
            Vector3d at = standPoint(r, type);
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, (int) Math.floor(at.x), (int) Math.floor(at.z))
                || !playerWithin(world, at, STAND_RADIUS)) {
                MISSING_SINCE.remove(r.id());
                continue;
            }
            UUID entity = HomesteadRules.entity(h);
            Ref<EntityStore> ref = entity == null ? null : store.getExternalData().getRefFromUUID(entity);
            if (ref != null && ref.isValid()) {
                MISSING_SINCE.remove(r.id());
                continue;
            }
            if (entity != null) {
                // Placed before: it may only be in a chunk that is not loaded yet. Give it a moment.
                Long since = MISSING_SINCE.putIfAbsent(r.id(), now);
                if (since == null || now - since < MISSING_GRACE_MS) {
                    continue;
                }
            }
            MISSING_SINCE.remove(r.id());
            UUID made = spawnResident(world, plugin, store, r, type, at);
            if (made != null) {
                JsonObject next = HomesteadRules.withEntity(h, made);
                LandmarkRegistry.edit(world, r.id(), e -> e.homestead(next));
            }
        }
    }

    /** Removes every homesteader entity that is not its homestead's one resident (an old copy, or one who left). */
    private static void removeStrays(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull Map<UUID, LandmarkRecord> homesteads) {
        var tagType = HomesteaderTag.typeOrNull();
        if (tagType == null) {
            return;
        }
        List<Ref<EntityStore>> strays = new ArrayList<>();
        store.forEachChunk(Query.and(tagType, UUIDComponent.getComponentType()), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                HomesteaderTag tag = chunk.getComponent(i, tagType);
                UUIDComponent id = chunk.getComponent(i, UUIDComponent.getComponentType());
                if (tag == null || id == null) {
                    continue;
                }
                LandmarkRecord r = null;
                try {
                    r = homesteads.get(UUID.fromString(tag.landmark()));
                } catch (IllegalArgumentException ignored) {
                    // a hand-edited tag
                }
                if (r == null) {
                    // A homestead that is not loaded yet keeps its resident: only a known homestead's strays go.
                    if (LandmarkRegistry.get(world, safeUuid(tag.landmark())) != null || safeUuid(tag.landmark()) == null) {
                        strays.add(chunk.getReferenceTo(i));
                    }
                    continue;
                }
                JsonObject h = r.homestead();
                if (!HomesteadRules.shouldStand(h) || !id.getUuid().equals(HomesteadRules.entity(h))) {
                    strays.add(chunk.getReferenceTo(i));
                }
            }
        });
        for (Ref<EntityStore> ref : strays) {
            if (ref != null && ref.isValid()) {
                LOG.atInfo().log("Homestead: removing a homesteader copy that does not belong");
                store.removeEntity(ref, RemoveReason.REMOVE);
            }
        }
    }

    @Nullable
    private static UUID safeUuid(@Nonnull String s) {
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static boolean playerWithin(@Nonnull World world, @Nonnull Vector3d at, double radius) {
        double r2 = radius * radius;
        for (PlayerRef pr : world.getPlayerRefs()) {
            Ref<EntityStore> ref = pr.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent t = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (t != null && t.getPosition().distanceSquared(at) <= r2) {
                return true;
            }
        }
        return false;
    }

    /** Makes the homesteader: the homestead role with the character's look and name. */
    @Nullable
    private static UUID spawnResident(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull LandmarkRecord r,
        @Nonnull LandmarkType type, @Nonnull Vector3d at
    ) {
        String characterId = HomesteadRules.character(r.homestead());
        TownsfolkCharacterDefinition def = characterId == null ? null : plugin.getTownsfolkCharacterCatalog().byId(characterId);
        NPCPlugin npcPlugin = NPCPlugin.get();
        if (def == null || npcPlugin == null) {
            return null;
        }
        int roleIndex = npcPlugin.getIndex(ROLE_ID);
        Builder<Role> role = roleIndex < 0 ? null : npcPlugin.tryGetCachedValidRole(roleIndex);
        Model model = NpcModelSpawnUtil.buildScaledModel(def.getModelAssetId(), def.getModelScale());
        if (role == null || model == null) {
            LOG.atWarning().log("Homestead %s: cannot make %s (role %s valid %s, model %s)", r, characterId, ROLE_ID, role != null,
                def.getModelAssetId());
            return null;
        }
        float scale = model.getScale();
        Vector3d feet = VillagerBlockUtil.snapNpcFeetToStand(world, at);
        var pair = npcPlugin.spawnEntity(store, roleIndex, feet, new Rotation3f(0f, (float) Math.toRadians(-90.0 * r.rotation()), 0f), model,
            (npc, holder, st) -> npc.setInitialModelScale(scale), null);
        if (pair == null) {
            LOG.atWarning().log("Homestead %s: the spawn of %s was refused at %s", r, characterId, feet);
            return null;
        }
        Ref<EntityStore> ref = pair.first();
        if (def.getDisplayName() != null) {
            store.putComponent(ref, PersistentDisplayName.getComponentType(), new PersistentDisplayName(Message.raw(def.getDisplayName())));
        }
        store.putComponent(ref, HomesteaderTag.getComponentType(), new HomesteaderTag(r.id().toString(), def.getId()));
        store.putComponent(ref, Invulnerable.getComponentType(), Invulnerable.INSTANCE);
        NpcSpawnOriginUtil.attach(store, ref, "HOMESTEAD", "landmark=" + r.id() + ",characterId=" + def.getId(), world, feet);
        NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
        if (npc != null) {
            npc.setLeashPoint(new Vector3d(feet));
        }
        UUIDComponent id = store.getComponent(ref, UUIDComponent.getComponentType());
        if (id == null) {
            return null;
        }
        LOG.atInfo().log("Homestead %s: %s stands at home (%.1f, %.1f, %.1f) as %s", r, def.getId(), feet.x, feet.y, feet.z, id.getUuid());
        return id.getUuid();
    }

    // ------------------------------------------------------------------------------------------------------------
    // Lookups for dialogue

    /** The homestead whose resident this NPC is, or null. World thread. */
    @Nullable
    public static LandmarkRecord ofNpc(@Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> npc) {
        if (npc == null || !npc.isValid() || HomesteaderTag.typeOrNull() == null) {
            return null;
        }
        HomesteaderTag tag = store.getComponent(npc, HomesteaderTag.getComponentType());
        UUID id = tag == null ? null : safeUuid(tag.landmark());
        if (id == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        LandmarkRecord r = LandmarkRegistry.get(world, id);
        return r != null && HomesteadRules.waiting(r.homestead()) ? r : null;
    }

    // ------------------------------------------------------------------------------------------------------------
    // The favour

    /** What doing the favour came to. */
    public enum FavourResult { DONE, ALREADY, SHORT, GONE }

    /** The player hands over the favour's items. World thread. */
    @Nonnull
    public static FavourResult doFavour(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nullable Ref<EntityStore> npc) {
        LandmarkRecord r = ofNpc(store, npc);
        LandmarkType type = r == null ? null : Landmarks.typeOf(r);
        Favour favour = favour(type);
        UUIDComponent pu = store.getComponent(player, UUIDComponent.getComponentType());
        if (r == null || favour == null || pu == null) {
            return FavourResult.GONE;
        }
        if (HomesteadRules.favourDone(r.homestead())) {
            return FavourResult.ALREADY;
        }
        var inv = com.hypixel.hytale.server.core.inventory.InventoryComponent.getCombined(store, player,
            com.hypixel.hytale.server.core.inventory.InventoryComponent.EVERYTHING);
        var need = List.of(com.hexvane.aetherhaven.construction.MaterialRequirement.ofItem(favour.item(), favour.count()));
        if (inv == null || !com.hexvane.aetherhaven.inventory.InventoryMaterials.hasAll(inv, need)) {
            return FavourResult.SHORT;
        }
        com.hexvane.aetherhaven.inventory.InventoryMaterials.removeAll(inv, need);
        World world = store.getExternalData().getWorld();
        JsonObject next = HomesteadRules.favourDone(r.homestead(), pu.getUuid());
        LandmarkRegistry.edit(world, r.id(), e -> e.homestead(next));
        LOG.atInfo().log("Homestead %s: favour done by %s (%d %s)", r, pu.getUuid(), favour.count(), favour.item());
        return FavourResult.DONE;
    }

    // ------------------------------------------------------------------------------------------------------------
    // The invitation

    /** An invitation's answer and, when refused for room, the town's own reason. */
    public record InviteCheck(@Nonnull HomesteadRules.Invite result, @Nullable TownRecord town, @Nullable String reason) {}

    /** The invitation's checks, changing nothing. World thread. */
    @Nonnull
    public static InviteCheck checkInvite(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nullable Ref<EntityStore> npc) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        LandmarkRecord r = ofNpc(store, npc);
        UUIDComponent pu = store.getComponent(player, UUIDComponent.getComponentType());
        if (plugin == null || pu == null) {
            return new InviteCheck(HomesteadRules.Invite.NOBODY_HERE, null, null);
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = VillagerReputationService.findTownForPlayer(player, store, tm);
        JsonObject h = r == null ? null : r.homestead();
        UUID uuid = pu.getUuid();
        boolean may = town != null && town.hasMemberOrOwner(uuid) && town.playerCanManageConstructions(uuid) && town.playerCanAcceptQuests(uuid);
        String character = HomesteadRules.character(h);
        boolean has = town != null && character != null
            && TownsfolkPoolPersistence.getOrLoad(world, plugin).isCheckedOut(town.getTownId(), character);
        String issue = town == null ? null : RescueCampService.admissionIssue(plugin, town);
        HomesteadRules.Invite result = HomesteadRules.invite(h, town != null, may, has, issue);
        return new InviteCheck(result, town, issue);
    }

    /**
     * Moves the homesteader to the town. Call after the dialogue closed, on the world thread, outside any tick system.
     *
     * @return null on success, otherwise what to tell the player
     */
    @Nullable
    public static Message moveToTown(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nonnull Ref<EntityStore> npc) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        InviteCheck check = checkInvite(store, player, npc);
        LandmarkRecord r = ofNpc(store, npc);
        if (plugin == null || check.result() != HomesteadRules.Invite.OK || check.town() == null || r == null) {
            return refusal(check);
        }
        World world = store.getExternalData().getWorld();
        TownRecord town = check.town();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        String character = HomesteadRules.character(r.homestead());
        TransformComponent t = store.getComponent(npc, TransformComponent.getComponentType());
        Vector3d spot = t != null ? new Vector3d(t.getPosition()) : standPoint(r, Landmarks.typeOf(r));
        // 1. The town's own townsfolk, made where the homesteader stands (the pool hold is lifted for this draw).
        Optional<TownsfolkSpawnService.SpawnedTownsfolk> made = TownsfolkSpawnService.trySpawn(world, plugin, town, store, spot,
            TownsfolkAssignmentKinds.IDLE, character, new Random());
        Ref<EntityStore> citizen = made.isEmpty() ? null : store.getExternalData().getRefFromUUID(made.get().entityUuid());
        if (citizen == null || !citizen.isValid()) {
            LOG.atWarning().log("Homestead %s: could not make %s for town %s", r, character, town.getTownId());
            return Message.translation(LANG + "invite.failed");
        }
        // 2. The homestead is left for good, and the wild copy goes, in this same task.
        JsonObject left = HomesteadRules.moved(r.homestead(), town.getTownId(), System.currentTimeMillis());
        LandmarkRegistry.edit(world, r.id(), e -> e.homestead(left));
        // The town saves at once; save the house now too, so a stop in between can never offer this resident twice.
        LandmarkRegistry.saveAll();
        refreshHeld(world);
        if (npc.isValid()) {
            store.removeEntity(npc, RemoveReason.REMOVE);
        }
        // 3. A citizen with a house quest, as a rescued townsfolk is (no move in gift: the favour was the gift).
        Message refused = com.hexvane.aetherhaven.guild.GuildResidentInvitation.welcomeRescued(store, town, tm, plugin, player, citizen);
        if (refused != null) {
            LOG.atWarning().log("Homestead %s: %s was made but not welcomed: %s", r, character, refused.getRawText());
        }
        // 4. Posted at the homestead, then home: the reconciler takes them away with the burst and makes them at the
        //    town's portal when someone is there.
        String key = Postings.townsfolkKey(character);
        NpcPosting here = new NpcPosting(key, PostingPlace.point(spot.x, spot.y, spot.z), PostingDuty.HOMESTEADER, gameTimeMs(store));
        here.setEntityUuid(made.get().entityUuid());
        town.getOrCreatePostings().put(key, here);
        tm.updateTown(town);
        tm.rebuildPostingIndex();
        PostingReconciler.AssignResult home = PostingEngine.assign(world, plugin, town, key, PostingPlace.TOWN, PostingDuty.RESIDENT);
        LOG.atInfo().log("Homestead %s: %s moves to town %s (posting home: %s)", r, character, town.getTownId(), home);
        return null;
    }

    private static long gameTimeMs(@Nonnull Store<EntityStore> store) {
        WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
        return time != null && time.getGameTime() != null ? time.getGameTime().toEpochMilli() : 0L;
    }

    /** What to tell a player whose invitation was refused. */
    @Nonnull
    static Message refusal(@Nonnull InviteCheck check) {
        return switch (check.result()) {
            case NO_ROOM -> check.reason() != null ? Message.raw(check.reason()) : Message.translation(LANG + "invite.noRoom");
            case NO_TOWN -> Message.translation(LANG + "invite.noTown");
            case NO_PERMISSION -> Message.translation(LANG + "invite.noPermission");
            case ALREADY_IN_TOWN -> Message.translation(LANG + "invite.alreadyInTown");
            case FAVOUR_FIRST -> Message.translation(LANG + "invite.favourFirst");
            case NOBODY_HERE, OK -> Message.translation(LANG + "invite.gone");
        };
    }
}
