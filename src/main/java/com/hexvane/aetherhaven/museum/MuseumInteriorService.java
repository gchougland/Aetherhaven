package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.ConstructionPrefabSequence;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.builtin.instances.InstancesPlugin;
import com.hypixel.hytale.builtin.instances.config.InstanceWorldConfig;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.spawn.GlobalSpawnProvider;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * A town's walk-in Museum: one kept interior world per town, made from the {@code Aetherhaven_Museum} template and
 * named {@code instance-aetherhaven_museum-<townId>}. The interior holds only blocks and display entities; what is
 * donated stays in {@link TownMuseum} on the town's own world, and the displays are made to match it here.
 */
public final class MuseumInteriorService {
    public static final String WORLD_PREFIX = "instance-aetherhaven_museum-";
    private static final String STAND_IN_FLOOR = "Rock_Stone";
    private static final String PLINTH_BLOCK = "Aetherhaven_Museum_Plinth";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** Opens under way, per town. Only touched on the town's home world thread and by the completion below. */
    private static final java.util.Map<UUID, CompletableFuture<World>> OPENING = new java.util.concurrent.ConcurrentHashMap<>();

    private MuseumInteriorService() {}

    @Nonnull
    public static String worldName(@Nonnull UUID townId) {
        return WORLD_PREFIX + townId;
    }

    /** The town an interior world belongs to, read from its name. Null for any other world. */
    @Nullable
    public static UUID townIdOf(@Nonnull World world) {
        String name = world.getName();
        if (name == null || !name.toLowerCase(Locale.ROOT).startsWith(WORLD_PREFIX)) {
            return null;
        }
        try {
            return UUID.fromString(name.substring(WORLD_PREFIX.length()));
        } catch (IllegalArgumentException notATown) {
            return null;
        }
    }

    public static boolean isInterior(@Nonnull World world) {
        if (townIdOf(world) == null) {
            return false;
        }
        InstanceWorldConfig instance = InstanceWorldConfig.get(world.getWorldConfig());
        return instance != null;
    }

    /** The loaded interior of a town, or null when it was never made or is not loaded. */
    @Nullable
    public static World loadedInterior(@Nonnull UUID townId) {
        return Universe.get().getWorld(worldName(townId));
    }

    /**
     * The world a town's record lives in. Works cold after a restart: the town is looked up by id across the loaded
     * town managers. Null when no loaded world knows the town.
     */
    @Nullable
    public static World homeOf(@Nonnull UUID townId) {
        TownRecord town = AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
        if (town == null || town.getWorldName() == null) {
            return null;
        }
        return Universe.get().getWorld(town.getWorldName());
    }

    /** What the town record shows, as slot keys. Any thread; the record is read on the home world's thread. */
    @Nonnull
    public static CompletableFuture<Set<String>> shownKeys(@Nonnull World home, @Nonnull UUID townId) {
        return CompletableFuture.supplyAsync(() -> shownKeysNow(home, townId), home);
    }

    /** Home world thread. */
    @Nonnull
    public static Set<String> shownKeysNow(@Nonnull World home, @Nonnull UUID townId) {
        Set<String> keys = new HashSet<>();
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return keys;
        }
        TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
        TownMuseum museum = town == null ? null : town.peekMuseum();
        if (museum == null) {
            return keys;
        }
        for (var wing : museum.wings().entrySet()) {
            for (String itemId : wing.getValue().donated().keySet()) {
                keys.add(wing.getKey() + ":" + itemId);
            }
        }
        return keys;
    }

    /**
     * Home world thread. Gives the town's interior, making it on the first call: creates or loads the world, pastes
     * the gallery modules when the world is new or the layout is newer than the one this town built, then makes the
     * displays match the town record. Safe to call again and again.
     */
    @Nonnull
    public static CompletableFuture<World> open(@Nonnull World home, @Nonnull UUID townId, @Nonnull Transform returnPoint) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        if (plugin == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("Aetherhaven is not loaded"));
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm.getTown(townId);
        if (town == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("No town " + townId + " in " + home.getName()));
        }
        if (!InstancesPlugin.doesInstanceAssetExist(layout.template())) {
            return CompletableFuture.failedFuture(new IllegalStateException("No instance template named " + layout.template()));
        }
        String name = worldName(townId);
        Universe universe = Universe.get();
        World loaded = universe.getWorld(name);
        boolean onDisk = loaded == null && universe.isWorldLoadable(name);
        boolean fresh = loaded == null && !onDisk;
        // A second open while one is under way (two players at the door, a double press) joins it: spawning the same
        // world name twice, or pasting twice at once, must never happen.
        CompletableFuture<World> running = OPENING.get(townId);
        if (running != null && !running.isDone()) {
            return running;
        }
        TownMuseum museum = town.peekMuseum();
        int built = fresh || museum == null ? -1 : museum.builtInteriorLayout();
        CompletableFuture<World> world;
        if (loaded != null) {
            world = CompletableFuture.completedFuture(loaded);
        } else if (onDisk) {
            // Kept from an earlier run but not loaded now: load it as it is, never copy the template over it.
            world = universe.loadWorld(name);
        } else {
            world = InstancesPlugin.get().spawnInstance(layout.template(), name, home, returnPoint, config -> {
                config.setDeleteOnRemove(false);
                config.setSpawnProvider(new GlobalSpawnProvider(arrivalTransform(layout)));
            });
        }
        CompletableFuture<World> opened = world.thenCompose(interior -> prepare(home, interior, townId, layout, built));
        OPENING.put(townId, opened);
        opened.whenComplete((done, error) -> OPENING.remove(townId, opened));
        return opened;
    }

    @Nonnull
    private static Transform arrivalTransform(@Nonnull MuseumInteriorLayout layout) {
        int[] at = layout.arrival();
        return new Transform(
            new Vector3d(at[0] + 0.5, at[1], at[2] + 0.5),
            new Rotation3f(0f, (float) Math.toRadians(layout.arrivalYawDegrees()), 0f));
    }

    private static CompletableFuture<World> prepare(World home, World interior, UUID townId, MuseumInteriorLayout layout, int built) {
        boolean build = built < layout.layoutVersion();
        List<Paste> pastes = build ? resolveModules(layout) : List.of();
        List<int[]> cells = new ArrayList<>(MuseumDisplayService.cellsOf(layout.slots()));
        int[] arrival = layout.arrival();
        cells.add(arrival);
        cells.add(new int[] {arrival[0], arrival[1] - 1, arrival[2]});
        for (Paste paste : pastes) {
            cells.addAll(MuseumDisplayService.sectionCells(paste.minX, paste.minY, paste.minZ, paste.maxX, paste.maxY, paste.maxZ));
        }
        if (build && pastes.isEmpty()) {
            int[] floor = standInFloor(layout);
            cells.addAll(MuseumDisplayService.sectionCells(floor[0], floor[1], floor[2], floor[3], floor[1] + 2, floor[4]));
        }
        CompletableFuture<Void> ready = MuseumDisplayService.wake(interior, cells);
        if (build) {
            ready = ready
                .thenCompose(ignored -> CompletableFuture.runAsync(() -> build(interior, layout, pastes), interior))
                .thenCompose(ignored -> CompletableFuture.runAsync(() -> {
                    AetherhavenPlugin plugin = AetherhavenPlugin.get();
                    if (plugin == null) {
                        return;
                    }
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                    TownRecord town = tm.getTown(townId);
                    if (town != null) {
                        town.getMuseum().markInteriorBuilt(layout.layoutVersion());
                        tm.updateTown(town);
                    }
                }, home));
        }
        return ready
            .thenCompose(ignored -> shownKeys(home, townId))
            .thenCompose(shown -> MuseumDisplayService.reconcile(interior, layout.slots(), slot -> shown.contains(slot.key()), true))
            .thenCompose(result -> MuseumFixtures.refresh(home, interior, townId).thenApply(ignored -> result))
            .thenApply(result -> {
                if (result.spawned() > 0 || result.removed() > 0) {
                    LOG.atInfo().log("Museum interior %s: %s displays spawned, %s removed, %s kept", interior.getName(), result.spawned(), result.removed(), result.kept());
                }
                return interior;
            });
    }

    /** Any thread. Makes the displays of a town's loaded interior match its record again. */
    @Nonnull
    public static CompletableFuture<MuseumDisplayService.Result> reconcile(@Nonnull World home, @Nonnull World interior, @Nonnull UUID townId) {
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        return shownKeys(home, townId)
            .thenCompose(shown -> MuseumDisplayService.reconcile(interior, layout.slots(), slot -> shown.contains(slot.key()), true))
            .thenCompose(result -> MuseumFixtures.refresh(home, interior, townId).thenApply(ignored -> result));
    }

    private record Paste(MuseumInteriorLayout.Module module, IPrefabBuffer prefab, ConstructionPrefabSequence sequence,
        int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {}

    /** The modules whose prefabs this server has, with the cells each one covers. A missing prefab is logged and left out. */
    private static List<Paste> resolveModules(MuseumInteriorLayout layout) {
        List<Paste> pastes = new ArrayList<>();
        for (MuseumInteriorLayout.Module module : layout.modules()) {
            try {
                IPrefabBuffer prefab = PrefabResolveUtil.resolvePrefabBuffer(module.prefab());
                if (prefab == null) {
                    LOG.atWarning().log("Museum interior: module %s has no prefab %s in any pack", module.id(), module.prefab());
                    continue;
                }
                ConstructionPrefabSequence sequence = ConstructionPasteOps.buildSequence(prefab, Rotation.None);
                var blocks = sequence.pendingBlocks();
                if (blocks.isEmpty()) {
                    continue;
                }
                int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
                int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
                for (ConstructionPasteOps.PendingBlock block : blocks) {
                    minX = Math.min(minX, block.x());
                    minY = Math.min(minY, block.y());
                    minZ = Math.min(minZ, block.z());
                    maxX = Math.max(maxX, block.x());
                    maxY = Math.max(maxY, block.y());
                    maxZ = Math.max(maxZ, block.z());
                }
                pastes.add(new Paste(module, prefab, sequence,
                    module.x() + minX - 1, module.y() + minY - 1, module.z() + minZ - 1,
                    module.x() + maxX + 1, module.y() + maxY + 1, module.z() + maxZ + 1));
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Museum interior: module %s could not be read", module.id());
            }
        }
        return pastes;
    }

    /** Interior thread. Pastes the modules the way buildings are pasted; without any, lays the stand-in floor. */
    private static void build(World interior, MuseumInteriorLayout layout, List<Paste> pastes) {
        Store<EntityStore> store = interior.getEntityStore().getStore();
        int index = 0;
        for (Paste paste : pastes) {
            Vector3i origin = new Vector3i(paste.module.x(), paste.module.y(), paste.module.z());
            ConstructionPasteOps.forcePasteAllSolids(interior, origin, Rotation.None, false, paste.prefab);
            ConstructionPasteOps.placeInteractiveBlockEntitiesFromPrefab(interior, origin, Rotation.None, paste.prefab);
            ConstructionPasteOps.finishFluidsAndEntities(
                interior, origin, paste.sequence.prefabRotation(), index++, false, paste.prefab, paste.sequence.prefabEntitiesInOrder(), store);
        }
        if (pastes.isEmpty()) {
            int[] floor = standInFloor(layout);
            for (int x = floor[0]; x <= floor[3]; x++) {
                for (int z = floor[2]; z <= floor[4]; z++) {
                    ChunkSectionBlockUtil.setBlockByKey(interior, x, floor[1], z, STAND_IN_FLOOR, 0);
                }
            }
            if (BlockType.getAssetMap().getAsset(PLINTH_BLOCK) != null) {
                for (MuseumInteriorLayout.Slot slot : layout.slots()) {
                    ChunkSectionBlockUtil.setBlockByKey(interior, slot.x(), slot.y(), slot.z(), PLINTH_BLOCK, 0);
                }
            }
            LOG.atInfo().log("Museum interior %s: no gallery module could be pasted, a bare floor was laid instead", interior.getName());
        }
        interior.getWorldConfig().setSpawnProvider(new GlobalSpawnProvider(arrivalTransform(layout)));
        interior.getWorldConfig().markChanged();
    }

    /** {minX, y, minZ, maxX, maxZ} of a floor under the arrival cell and every slot, two cells wider all round. */
    private static int[] standInFloor(MuseumInteriorLayout layout) {
        int[] arrival = layout.arrival();
        int minX = arrival[0], maxX = arrival[0], minZ = arrival[2], maxZ = arrival[2];
        for (MuseumInteriorLayout.Slot slot : layout.slots()) {
            minX = Math.min(minX, slot.x());
            maxX = Math.max(maxX, slot.x());
            minZ = Math.min(minZ, slot.z());
            maxZ = Math.max(maxZ, slot.z());
        }
        return new int[] {minX - 2, arrival[1] - 1, minZ - 2, maxX + 2, maxZ + 2};
    }

    // ------------------------------------------------------------------------------------------- the way in and out

    /**
     * Thread of the world the player is in. Sends the player into the town's interior; the way back out is where they
     * stand now. Members and visitors alike.
     */
    @Nonnull
    public static CompletableFuture<World> enter(@Nonnull World from, @Nonnull Ref<EntityStore> player, @Nonnull UUID townId) {
        Store<EntityStore> store = from.getEntityStore().getStore();
        TransformComponent transform = store.getComponent(player, TransformComponent.getComponentType());
        if (transform == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("The player has no position"));
        }
        Transform back = new Transform(new Vector3d(transform.getPosition()), new Rotation3f(transform.getRotation()));
        CompletableFuture<World> ready = open(from, townId, back);
        InstancesPlugin.teleportPlayerToLoadingInstance(player, store, ready, back);
        return ready;
    }

    /** Interior thread. Sends the player back to where they stood when they came in. */
    @Nonnull
    public static CompletableFuture<Void> exit(@Nonnull World interior, @Nonnull Ref<EntityStore> player) {
        return InstancesPlugin.exitInstance(player, interior.getEntityStore().getStore());
    }
}
