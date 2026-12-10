package com.hexvane.aetherhaven.communitycenter;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.placement.PlotBuildingRelocation;
import com.hexvane.aetherhaven.placement.PrefabFootprintClearUtil;
import com.hexvane.aetherhaven.prefab.ConstructionAnimator;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.prop.PropPlotTeardown;
import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.TownProjects;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintChunkUtil;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Turns a ruined room of the Community Center into its repaired one, and keeps the stations in place.
 *
 * <p>A room is decided repaired in the town's progress first; the swap follows and is recorded in
 * {@link TownProjects#appliedRooms()} only once the paste has finished. Anything that interrupts it (a crash, an
 * unloaded area, the building not finished) leaves the room unrecorded, and the next pass does it again: the swap
 * clears the room's box and pastes the whole repaired overlay, so doing it twice gives the same room.
 */
public final class RoomRepairService {
    public static final String CONSTRUCTION = "plot_civic_center";
    public static final String CRATE_BLOCK = "Aetherhaven_Community_Crate";
    public static final String COFFER_BLOCK = "Aetherhaven_Community_Coffer";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final int BLOCKS_PER_BATCH = 400_000;
    /** Swaps under way, by town and room, so a second pass does not start the same one. */
    private static final Set<String> RUNNING = ConcurrentHashMap.newKeySet();

    private RoomRepairService() {}

    /** The town's finished Community Center plot, or null. */
    @Nullable
    public static PlotInstance plot(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town) {
        return town.findCompletePlotWithConstruction(plugin.getConstructionCatalog(), CONSTRUCTION);
    }

    /** Prefab-local cell to world cell, the way the building itself was pasted. */
    @Nonnull
    public static Vector3i toWorld(@Nonnull Vector3i anchor, @Nonnull Rotation yaw, int x, int y, int z) {
        Vector3i local = new Vector3i(x, y, z);
        PrefabRotation.fromRotation(yaw).rotate(local);
        return local.add(anchor);
    }

    /** World box covering a room's prefab-local box. */
    @Nonnull
    static PlotFootprintRecord worldBox(@Nonnull Vector3i anchor, @Nonnull Rotation yaw, @Nonnull CommunityCenterLayout.Box box) {
        Vector3i a = toWorld(anchor, yaw, box.min[0], box.min[1], box.min[2]);
        Vector3i b = toWorld(anchor, yaw, box.max[0], box.max[1], box.max[2]);
        return new PlotFootprintRecord(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.min(a.z, b.z),
            Math.max(a.x, b.x), Math.max(a.y, b.y), Math.max(a.z, b.z));
    }

    /**
     * Where a room's overlay is for this building: the overlay's file name in the building's own prefab folder. A
     * Community Center in another town style keeps its repaired rooms beside its shell, on the core frame; the core
     * building's folder is the layout's own, so it is unchanged. Callers fall back to the core overlay when the style
     * has none.
     */
    @Nonnull
    static String overlayFor(@Nullable String buildingPrefab, @Nonnull String coreOverlay) {
        if (buildingPrefab == null) return coreOverlay;
        int cut = buildingPrefab.replace('\\', '/').lastIndexOf('/');
        if (cut < 0) return coreOverlay;
        String name = coreOverlay.substring(coreOverlay.replace('\\', '/').lastIndexOf('/') + 1);
        return buildingPrefab.substring(0, cut + 1) + name;
    }

    /** The block a station shows: a coffer for a bundle of gold only, a crate otherwise. */
    @Nonnull
    public static String stationBlock(@Nullable ProjectDefinition bundle) {
        return bundle != null && bundle.requirements().isEmpty() && bundle.goldCoins > 0 ? COFFER_BLOCK : CRATE_BLOCK;
    }

    /** Starts every swap the town still owes, on the world thread. Safe to call often. */
    public static void applyPending(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull UUID townId) {
        world.execute(() -> {
            CommunityCenterCatalog catalog = CommunityCenterCatalog.get();
            CommunityCenterLayout layout = catalog.layout();
            if (layout == null) return;
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            TownRecord town = tm.getTown(townId);
            if (town == null) return;
            PlotInstance plot = plot(plugin, town);
            if (plot == null) return;
            for (CommunityRoom room : catalog.rooms()) {
                if (!CommunityCenterRules.needsSwap(town.peekProjects(), room)) continue;
                CommunityCenterLayout.Room spot = layout.room(room.id);
                if (spot != null) swap(world, plugin, town, plot, room, spot);
            }
        });
    }

    /** Clears the room's box and pastes its repaired overlay; records it applied and puts the stations back when done. */
    static void swap(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull PlotInstance plot,
        @Nonnull CommunityRoom room, @Nonnull CommunityCenterLayout.Room spot
    ) {
        String key = town.getTownId() + "/" + room.id;
        if (!RUNNING.add(key)) return;
        boolean started = false;
        try {
            ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
            String overlay = def != null ? overlayFor(def.getPrefabPath(), spot.repaired) : spot.repaired;
            IPrefabBuffer buffer = PrefabResolveUtil.resolvePrefabBuffer(overlay);
            if (buffer == null && !overlay.equals(spot.repaired)) {
                buffer = PrefabResolveUtil.resolvePrefabBuffer(spot.repaired);
            }
            if (def == null || buffer == null) {
                LOG.atWarning().log("Community Center room %s cannot be restored: missing %s", room.id, def == null ? "construction" : spot.repaired);
                return;
            }
            Store<EntityStore> store = world.getEntityStore().getStore();
            Rotation yaw = plot.resolvePrefabYaw();
            Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
            PlotFootprintRecord box = worldBox(anchor, yaw, spot.box);
            PlotFootprintChunkUtil.ensureFootprintChunksLoaded(world, box);
            PropPlotTeardown.packageIntersecting(world, plugin, box, null, store);
            PlotBuildingRelocation.relocateTownNpcsOutOfFootprint(store, town, box);
            PrefabFootprintClearUtil.removePrefabOnlyEntitiesInFootprint(store, box, town);
            // Containers a player left in the room spill their items on the floor rather than vanish.
            PrefabFootprintClearUtil.clearFootprint(world, box, false);
            UUID townId = town.getTownId();
            ConstructionAnimator.start(plugin, world, anchor, yaw, true, def.isPreserveWater(), buffer, store, BLOCKS_PER_BATCH, 1L, () -> {
                RUNNING.remove(key);
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                TownRecord live = tm.getTown(townId);
                if (live == null) return;
                if (!live.getProjects().appliedRooms().contains(room.id)) live.getProjects().appliedRooms().add(room.id);
                tm.updateTown(live);
                PlotInstance livePlot = plot(plugin, live);
                if (livePlot != null) placeStations(world, plugin, live, livePlot, room, spot);
                LOG.atInfo().log("Community Center room %s restored in town %s", room.id, townId);
            }, plot.getBlockPaletteSelections());
            started = true;
        } finally {
            if (!started) RUNNING.remove(key);
        }
    }

    /** Puts every station of every room of the town's Community Center where it belongs. World thread. */
    public static void placeAllStations(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town) {
        CommunityCenterLayout layout = CommunityCenterCatalog.get().layout();
        PlotInstance plot = plot(plugin, town);
        if (layout == null || plot == null) return;
        for (CommunityRoom room : CommunityCenterCatalog.get().rooms()) {
            CommunityCenterLayout.Room spot = layout.room(room.id);
            if (spot != null && !RUNNING.contains(town.getTownId() + "/" + room.id)) placeStations(world, plugin, town, plot, room, spot);
        }
    }

    /** Places a room's stations that are missing. Loaded chunks only; a later pass does the rest. World thread. */
    static void placeStations(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull PlotInstance plot,
        @Nonnull CommunityRoom room, @Nonnull CommunityCenterLayout.Room spot
    ) {
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null) return;
        Rotation yaw = plot.resolvePrefabYaw();
        Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
        List<ProjectDefinition> bundles = CommunityCenterCatalog.get().bundlesOf(room);
        for (int i = 0; i < spot.stations().size() && i < bundles.size(); i++) {
            CommunityCenterLayout.Station s = spot.stations().get(i);
            Vector3i at = toWorld(anchor, yaw, s.at[0], s.at[1], s.at[2]);
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, at.x, at.z)) continue;
            ProjectDefinition bundle = bundles.get(i);
            String want = stationBlock(bundle);
            BlockType there = ChunkSectionBlockUtil.blockType(world, at.x, at.y, at.z);
            int rotation = PrefabRotation.fromRotation(yaw).getRotation(s.quarterTurns());
            boolean matches = there != null && isStation(there.getId(), want);
            if (!matches || ChunkSectionBlockUtil.rotationIndex(world, at.x, at.y, at.z) != rotation) {
                ChunkSectionBlockUtil.setBlockByKey(world, at.x, at.y, at.z, matches ? there.getId() : want, rotation, 0);
                there = ChunkSectionBlockUtil.blockType(world, at.x, at.y, at.z);
            }
            if (there != null) syncFill(world, at, there, fillState(town.peekProjects(), bundle));
        }
    }

    /** For the test command: how many of the town's stations stand in the world, and what is at the first wrong spot. */
    @Nonnull
    static String stationReport(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town) {
        CommunityCenterLayout layout = CommunityCenterCatalog.get().layout();
        PlotInstance plot = plot(plugin, town);
        if (layout == null || plot == null) return "stations: no building";
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null) return "stations: no construction";
        Rotation yaw = plot.resolvePrefabYaw();
        Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
        int ok = 0, total = 0, unloaded = 0;
        String wrong = null;
        for (CommunityRoom room : CommunityCenterCatalog.get().rooms()) {
            CommunityCenterLayout.Room spot = layout.room(room.id);
            if (spot == null) continue;
            List<ProjectDefinition> bundles = CommunityCenterCatalog.get().bundlesOf(room);
            for (int i = 0; i < spot.stations().size() && i < bundles.size(); i++) {
                int[] s = spot.stations().get(i).at;
                Vector3i at = toWorld(anchor, yaw, s[0], s[1], s[2]);
                total++;
                if (!ChunkSectionBlockUtil.isChunkInMemory(world, at.x, at.z)) { unloaded++; continue; }
                BlockType there = ChunkSectionBlockUtil.blockType(world, at.x, at.y, at.z);
                if (there != null && isStation(there.getId(), stationBlock(bundles.get(i)))) ok++;
                else if (wrong == null) wrong = room.id + " " + at + " holds " + (there == null ? "nothing" : there.getId());
            }
        }
        return "stations: " + ok + "/" + total + " standing, " + unloaded + " unloaded" + (wrong == null ? "" : "; first wrong: " + wrong);
    }

    /** True for the station block {@code base} in any of its fill states. */
    static boolean isStation(@Nullable String blockId, @Nonnull String base) {
        return blockId != null && (blockId.equals(base) || blockId.startsWith("*" + base + "_State_Definitions_"));
    }

    /** True for either station block in any state. */
    public static boolean isAnyStation(@Nullable String blockId) {
        return isStation(blockId, CRATE_BLOCK) || isStation(blockId, COFFER_BLOCK);
    }

    /** The look a station should have: empty (the plain block), {@code Part} once anything is given, {@code Full} when done. */
    @Nonnull
    static String fillState(@Nullable TownProjects state, @Nonnull ProjectDefinition bundle) {
        if (state == null) return com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData.NULL_STATE_ID;
        if (state.isCompleted(bundle.id)) return "Full";
        return com.hexvane.aetherhaven.projects.TownProjectRules.fraction(state, bundle) > 0f
            ? "Part" : com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData.NULL_STATE_ID;
    }

    private static void syncFill(@Nonnull World world, @Nonnull Vector3i at, @Nonnull BlockType current, @Nonnull String wanted) {
        BlockType target = current.getBlockForState(wanted);
        if (target == null || target.getId().equals(current.getId())) return;
        var sectionRef = ChunkSectionBlockUtil.sectionRefAt(world, at.x, at.y, at.z);
        if (sectionRef == null) return;
        com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations.setBlockInteractionState(
            world.getChunkStore(), sectionRef, at.x, at.y, at.z, current, wanted, false);
    }

    /**
     * Which bundle a block of the town's Community Center collects: the station whose spot holds that world cell.
     * Null when the cell is no station.
     */
    @Nullable
    public static ProjectDefinition bundleAt(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, int x, int y, int z) {
        CommunityCenterCatalog catalog = CommunityCenterCatalog.get();
        CommunityCenterLayout layout = catalog.layout();
        PlotInstance plot = plot(plugin, town);
        if (layout == null || plot == null) return null;
        ConstructionDefinition def = plugin.getConstructionCatalog().get(plot.getConstructionId());
        if (def == null) return null;
        Rotation yaw = plot.resolvePrefabYaw();
        Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
        for (CommunityRoom room : catalog.rooms()) {
            CommunityCenterLayout.Room spot = layout.room(room.id);
            if (spot == null) continue;
            List<ProjectDefinition> bundles = catalog.bundlesOf(room);
            for (int i = 0; i < spot.stations().size() && i < bundles.size(); i++) {
                int[] at = spot.stations().get(i).at;
                Vector3i w = toWorld(anchor, yaw, at[0], at[1], at[2]);
                if (w.x == x && w.y == y && w.z == z) return bundles.get(i);
            }
        }
        return null;
    }
}
