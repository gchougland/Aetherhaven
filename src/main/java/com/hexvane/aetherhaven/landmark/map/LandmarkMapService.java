package com.hexvane.aetherhaven.landmark.map;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkDiscovery;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.map.MapMarkerTransforms;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hexvane.aetherhaven.world.PersistentWorldSupport;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.interface_.EventTitleStyle;
import com.hypixel.hytale.protocol.packets.worldmap.MapMarker;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MapMarkerBuilder;
import com.hypixel.hytale.server.core.util.EventTitleUtil;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Landmark markers, entry volumes and discovery for each world (design 6). Everything here runs on the world's own
 * thread except {@link #markersFor}, which the map thread reads: it only hands out markers built here.
 *
 * <p>A world starts being watched when it starts (its saved landmarks are loaded then, so markers come back after a
 * restart) or when its first landmark registers. Twice a second it rebuilds each online player's markers, and where
 * the TriggerVolumes plugin is off it runs the proximity check. A landmark event rebuilds at once and reconciles the
 * entry volumes. With the feature off none of it starts.
 */
public final class LandmarkMapService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final long TICK_MS = 500L;
    private static final String LANG = "aetherhaven_landmarkmap.";

    /** One world's built state. Written on its thread, read by the map thread. */
    private static final class WorldState {
        volatile Map<UUID, List<Built>> byPlayer = Map.of();
        /** Entry boxes of the markable landmarks, for the proximity fallback. World thread only. */
        Map<UUID, LandmarkBox> entryBoxes = Map.of();
        volatile boolean volumes;
        ScheduledFuture<?> task;
    }

    /** A marker ready to send, with how the collector must treat it. */
    record Built(@Nonnull MapMarker marker, boolean always, boolean questionMark) {}

    private static final ConcurrentHashMap<String, WorldState> WORLDS = new ConcurrentHashMap<>();

    private LandmarkMapService() {}

    // ------------------------------------------------------------------------------------------------------------
    // Lifecycle

    /** A world started: load its landmarks, reconcile volumes and start watching if it has any. Any thread. */
    static void worldStarted(@Nonnull World world) {
        if (!LandmarksFeature.enabled() || PersistentWorldSupport.isTemporaryInstance(world)) {
            return;
        }
        world.getWorldMapManager().addMarkerProvider(LandmarkMarkerProvider.ID, LandmarkMarkerProvider.INSTANCE);
        world.execute(() -> {
            if (!LandmarkRegistry.all(world).isEmpty()) {
                refresh(world);
            }
        });
    }

    static void worldStopped(@Nonnull World world) {
        WorldState s = WORLDS.remove(world.getName());
        if (s != null && s.task != null) {
            s.task.cancel(false);
        }
    }

    /** Stops every world's task (plugin shutdown). */
    static void shutdown() {
        for (WorldState s : WORLDS.values()) {
            if (s.task != null) {
                s.task.cancel(false);
            }
        }
        WORLDS.clear();
    }

    /** A landmark event: reconcile and rebuild the world it happened in. Called on that world's thread. */
    static void onLandmarkEvent(@Nonnull String type) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        World world = currentWorld();
        if (world != null) {
            // Listeners may run inside a tick system; do the work as a world task.
            world.execute(() -> refresh(world));
            return;
        }
        for (World w : Universe.get().getWorlds().values()) {
            if (WORLDS.containsKey(w.getName())) {
                w.execute(() -> refresh(w));
            }
        }
    }

    @Nullable
    private static World currentWorld() {
        Universe u = Universe.get();
        if (u == null) {
            return null;
        }
        for (World w : u.getWorlds().values()) {
            if (w.isInThread()) {
                return w;
            }
        }
        return null;
    }

    /** Reconciles volumes and rebuilds markers now, starting the world's task if needed. World thread. */
    static void refresh(@Nonnull World world) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        WorldState s = WORLDS.computeIfAbsent(world.getName(), n -> new WorldState());
        if (s.task == null) {
            s.task = ModScheduler.scheduleAtFixedRate(() -> {
                if (!world.isAlive()) {
                    worldStopped(world);
                    return;
                }
                world.execute(() -> tick(world));
            }, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
        }
        reconcileVolumes(world, s);
        tick(world);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Volumes

    private static void reconcileVolumes(@Nonnull World world, @Nonnull WorldState s) {
        LandmarkVolumeBook.Store store = LandmarkTriggerVolumes.store(world, (what, id) ->
            LOG.atInfo().log("Landmark entry volume %s: %s in world %s", what, id, world.getName()));
        s.volumes = store != null;
        if (store == null) {
            return;
        }
        Map<UUID, LandmarkBox> wanted = new HashMap<>();
        for (LandmarkRecord r : LandmarkRegistry.all(world)) {
            LandmarkBox box = entryBox(r);
            if (box != null && !r.insideTown()) {
                wanted.put(r.id(), box);
            }
        }
        LandmarkVolumeBook.Plan plan = LandmarkVolumeBook.reconcile(wanted, store);
        LOG.atInfo().log("Landmark entry volumes in world %s: kept %d, created %d, replaced %d, removed %d",
            world.getName(), plan.kept(), plan.create().size(), plan.replace().size(), plan.remove().size());
    }

    /** The record's entry box in world blocks, or null when its type is gone. */
    @Nullable
    static LandmarkBox entryBox(@Nonnull LandmarkRecord r) {
        LandmarkType type = Landmarks.typeOf(r);
        return type == null ? null : type.entry().placed(r.originX(), r.originY(), r.originZ(), r.rotation());
    }

    // ------------------------------------------------------------------------------------------------------------
    // The tick

    private static void tick(@Nonnull World world) {
        WorldState s = WORLDS.get(world.getName());
        if (s == null || !LandmarksFeature.enabled()) {
            return;
        }
        List<LandmarkRecord> records = LandmarkRegistry.all(world);
        List<LandmarkMarkerRules.Site> sites = new ArrayList<>(records.size());
        Map<UUID, LandmarkBox> boxes = new HashMap<>();
        Map<UUID, String> townNames = new HashMap<>();
        TownManager towns = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        for (LandmarkRecord r : records) {
            LandmarkType type = Landmarks.typeOf(r);
            LandmarkBox box = entryBox(r);
            LandmarkBox at = box != null ? box : r.bounds();
            double x = (at.minX() + at.maxX() + 1) / 2.0;
            double z = (at.minZ() + at.maxZ() + 1) / 2.0;
            double y = at.minY() + 1.0;
            boolean loaded = ChunkSectionBlockUtil.chunkRefIfInMemory(world, (int) Math.floor(x), (int) Math.floor(z)) != null;
            sites.add(new LandmarkMarkerRules.Site(r.id(), type == null ? "" : type.nameKey(),
                type == null ? null : type.knownIcon(), type == null ? null : type.clearedIcon(),
                r.state(), r.claimedBy(), r.insideTown(), type != null, loaded, x, y, z, vacantHomestead(r)));
            if (box != null && !r.insideTown()) {
                boxes.put(r.id(), box);
            }
            if (r.claimedBy() != null && towns != null && !townNames.containsKey(r.claimedBy())) {
                TownRecord t = towns.getTown(r.claimedBy());
                if (t != null) {
                    townNames.put(r.claimedBy(), t.getDisplayName());
                }
            }
        }
        s.entryBoxes = boxes;

        Map<UUID, List<Built>> byPlayer = new HashMap<>();
        for (PlayerRef pr : world.getPlayerRefs()) {
            Ref<EntityStore> ref = pr.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            Store<EntityStore> store = ref.getStore();
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t == null) {
                continue;
            }
            Vector3d pos = t.getPosition();
            UUID uuid = pr.getUuid();
            if (!s.volumes && !sites.isEmpty()) {
                proximityCheck(world, s, ref, uuid, pos);
            }
            Set<UUID> known = LandmarkDiscovery.knownIn(store, ref, world.getName());
            Set<UUID> mine = new HashSet<>();
            if (towns != null) {
                for (TownRecord town : towns.allTowns()) {
                    if (town.hasMemberOrOwner(uuid)) {
                        mine.add(town.getTownId());
                    }
                }
            }
            Set<UUID> questTargets = new HashSet<>();
            if (towns != null) {
                for (UUID townId : mine) {
                    TownRecord town = towns.getTown(townId);
                    if (town != null) {
                        questTargets.addAll(com.hexvane.aetherhaven.quest.QuestLandmarks.activeTargets(town));
                    }
                }
            }
            // Loaded for this player, not merely in memory: the world map pulls far chunks in for a moment to draw
            // its tiles, and gating on that alone showed question marks far away that vanished on the way there.
            ChunkTracker tracker = store.getComponent(ref, ChunkTracker.getComponentType());
            Set<UUID> inRange = tracker == null ? Set.of() : LandmarkMarkerRules.inLoadedRange(sites, tracker::isLoaded);
            LandmarkMarkerRules.Viewer viewer =
                new LandmarkMarkerRules.Viewer(known, mine, pos.x, pos.z, questTargets, inRange);
            List<Built> built = new ArrayList<>();
            for (LandmarkMarkerRules.Choice c : LandmarkMarkerRules.chooseAll(sites, viewer)) {
                built.add(new Built(toMarker(c, townNames), c.always(), c.questionMark()));
            }
            byPlayer.put(uuid, List.copyOf(built));
        }
        s.byPlayer = Map.copyOf(byPlayer);
    }

    /** A found house standing empty: its homestead block says so ({@code "vacant": true}). */
    private static boolean vacantHomestead(@Nonnull LandmarkRecord r) {
        com.google.gson.JsonObject h = r.homestead();
        return h != null && h.has("vacant") && h.get("vacant").getAsBoolean();
    }

    /** The fallback where trigger volumes are off: a player standing in an entry box enters it. */
    private static void proximityCheck(
        @Nonnull World world, @Nonnull WorldState s, @Nonnull Ref<EntityStore> ref, @Nonnull UUID uuid, @Nonnull Vector3d pos
    ) {
        for (Map.Entry<UUID, LandmarkBox> e : s.entryBoxes.entrySet()) {
            if (LandmarkVolumeBook.inside(e.getValue(), pos.x, pos.y, pos.z)) {
                LandmarkRecord r = LandmarkRegistry.get(world, e.getKey());
                if (r != null) {
                    entered(world, ref, uuid, r, "proximity");
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Entry

    /** A trigger volume ENTER of one of ours. Runs in a tick system, so the work waits for a world task. */
    static void onVolumeEnter(@Nonnull String worldName, @Nonnull String volumeId, @Nullable UUID entityUuid) {
        if (entityUuid == null || !LandmarksFeature.enabled()) {
            return;
        }
        World world = Universe.get().getWorld(worldName);
        if (world == null || !WORLDS.containsKey(world.getName())) {
            return;
        }
        world.execute(() -> {
            List<LandmarkRecord> records = LandmarkRegistry.all(world);
            UUID landmarkId = LandmarkVolumeBook.landmarkOfVolume(volumeId, records.stream().map(LandmarkRecord::id).toList());
            LandmarkRecord r = landmarkId == null ? null : LandmarkRegistry.get(world, landmarkId);
            if (r == null) {
                return;
            }
            LOG.atInfo().log("Landmark entry volume ENTER %s (landmark %s) by %s in world %s", volumeId, landmarkId,
                entityUuid, world.getName());
            for (PlayerRef pr : world.getPlayerRefs()) {
                if (entityUuid.equals(pr.getUuid())) {
                    Ref<EntityStore> ref = pr.getReference();
                    if (ref != null && ref.isValid()) {
                        entered(world, ref, entityUuid, r, "volume");
                    }
                    return;
                }
            }
        });
    }

    private static void entered(
        @Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull UUID uuid, @Nonnull LandmarkRecord r, @Nonnull String how
    ) {
        if (r.insideTown()) {
            return;
        }
        LandmarkType type = Landmarks.typeOf(r);
        if (type == null) {
            return;
        }
        // Every entry, known or not: a quest step "go there" must count for a place the player already knew.
        com.hexvane.aetherhaven.landmark.LandmarkEntryHooks.fire(world, ref, uuid, r);
        boolean first = LandmarkDiscovery.discover(world, ref, uuid, r);
        com.hexvane.aetherhaven.api.AddonLandmarks.playerInside(world, r, uuid, "proximity".equals(how));
        if (!first) {
            return;
        }
        LOG.atInfo().log("Landmark %s discovered by %s (%s)", r, uuid, how);
        announce(ref, type);
    }

    /** The title and sting a player gets on first entry. */
    private static void announce(@Nonnull Ref<EntityStore> ref, @Nonnull LandmarkType type) {
        Store<EntityStore> store = ref.getStore();
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        if (pr == null) {
            return;
        }
        EventTitleUtil.showEventTitleToPlayer(
            pr,
            Message.translation(type.nameKey()),
            Message.translation(LANG + "discovered"),
            EventTitleStyle.Major,
            null,
            4.0F,
            0.7F,
            0.9F);
        int sfx = SoundEvent.getAssetMap().getIndex(AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
        if (sfx != Integer.MIN_VALUE) {
            SoundUtil.playSoundEvent2d(ref, sfx, SoundCategory.UI, store);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Markers

    @Nonnull
    static MapMarker toMarker(@Nonnull LandmarkMarkerRules.Choice c, @Nonnull Map<UUID, String> townNames) {
        return new MapMarkerBuilder(c.markerId(), c.image(), MapMarkerTransforms.at(c.x(), c.y(), c.z()))
            .withName(title(c, townNames))
            .withCompassImage(c.image())
            .build();
    }

    @Nonnull
    static Message title(@Nonnull LandmarkMarkerRules.Choice c, @Nonnull Map<UUID, String> townNames) {
        return switch (c.title()) {
            case UNKNOWN -> Message.translation(LANG + "marker.unknown");
            case NAME, OWN_OUTPOST -> Message.translation(c.nameKey());
            case CLEARED -> Message.translation(LANG + "marker.cleared").param("name", Message.translation(c.nameKey()));
            case ABANDONED -> Message.translation(LANG + "marker.abandoned").param("name", Message.translation(c.nameKey()));
            case VACANT -> Message.translation(LANG + "marker.vacant").param("name", Message.translation(c.nameKey()));
            case OTHER_OUTPOST -> Message.translation(LANG + "marker.otherOutpost")
                .param("town", c.town() != null && townNames.containsKey(c.town()) ? townNames.get(c.town()) : "?");
            case QUEST -> Message.translation(com.hexvane.aetherhaven.landmark.LandmarkTokens.LANG + "marker.quest")
                .param(com.hexvane.aetherhaven.landmark.LandmarkTokens.NAME, Message.translation(c.nameKey()));
        };
    }

    /** The markers built for this viewer in this world. Any thread. */
    @Nonnull
    static List<Built> markersFor(@Nonnull String worldName, @Nonnull UUID playerUuid) {
        WorldState s = WORLDS.get(worldName);
        if (s == null) {
            return List.of();
        }
        List<Built> b = s.byPlayer.get(playerUuid);
        return b == null ? List.of() : b;
    }
}
