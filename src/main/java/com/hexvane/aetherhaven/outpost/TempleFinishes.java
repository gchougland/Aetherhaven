package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One idempotent touch-up of a completed overworld entrance, including sites repaired by earlier builds. */
final class TempleFinishes {
    private static final int CELLS_PER_PASS = 2048;
    private static final Map<PlotInstance, TempleFinishes> SCANS = Collections.synchronizedMap(new WeakHashMap<>());

    private final Map<Vector3i, PendingBlock> repaired = new HashMap<>();
    private final Map<Vector3i, String> originalGrowth = new HashMap<>();
    private final PlotFootprintRecord bounds;
    private int cursor;

    private TempleFinishes(PlotFootprintRecord bounds) {
        this.bounds = bounds;
    }

    static boolean isTemple(@Nullable String construction) {
        return construction != null && switch (construction) {
            case "outpost_forgotten_temple_grasslands", "outpost_forgotten_temple_drylands",
                 "outpost_forgotten_temple_snowlands", "outpost_forgotten_temple_firelands" -> true;
            default -> false;
        };
    }

    static boolean isOvergrowth(@Nullable String id) {
        return id != null && (id.startsWith("Plant_Moss_") || id.startsWith("Plant_Roots_")
            || id.equals("Plant_Vine") || id.startsWith("Plant_Vine_"));
    }

    static boolean clearOvergrowth(@Nullable String construction, @Nullable String id) {
        return isTemple(construction) && isOvergrowth(id);
    }

    static boolean oldCapital(String expected, int wantedRotation, String actual, int rotation) {
        return expected.endsWith("_Pillar_Base") && expected.equals(actual) && wantedRotation >= 8 && wantedRotation <= 11
            && rotation == wantedRotation - 8;
    }

    static boolean finish(World world, AetherhavenPlugin plugin, LandmarkRecord marker, PlotInstance plot) {
        TempleFinishes scan = SCANS.get(plot);
        if (scan == null) {
            var type = Landmarks.typeOf(marker);
            var def = plugin.getConstructionCatalog().get(plot.getConstructionId());
            if (type == null || def == null || !plot.hasStoredPrefabWorldAnchor()) return false;
            var overlay = PrefabResolveUtil.resolvePrefabBuffer(def.getPrefabPath());
            if (overlay == null) return false;
            scan = new TempleFinishes(plot.toFootprint());
            var anchor = plot.getStoredPrefabWorldAnchor();
            var rotation = plot.resolvePrefabYaw();
            for (var b : ConstructionPasteOps.buildSequence(overlay, rotation).pendingBlocks()) {
                scan.repaired.put(new Vector3i(anchor).add(b.x(), b.y(), b.z()), b);
            }
            for (String path : type.prefabs()) {
                var source = PrefabResolveUtil.resolvePrefabBuffer(path);
                if (source == null) return false;
                for (var b : ConstructionPasteOps.buildSequence(source, rotation).pendingBlocks()) {
                    BlockType original = BlockType.getAssetMap().getAsset(b.blockId());
                    if (original != null && isOvergrowth(original.getId())) {
                        scan.originalGrowth.put(new Vector3i(anchor).add(b.x(), b.y(), b.z()), original.getId());
                    }
                }
            }
            SCANS.put(plot, scan);
        }
        if (!scan.runPass(world)) return false;
        SCANS.remove(plot);
        return true;
    }

    private boolean runPass(World world) {
        int width = bounds.getMaxX() - bounds.getMinX() + 1;
        int layer = width * (bounds.getMaxZ() - bounds.getMinZ() + 1);
        int top = bounds.getMaxY();
        int count = layer * (top - Math.max(bounds.getMinY(), ChunkSectionBlockUtil.MIN_Y) + 1);
        int stop = Math.min(count, cursor + CELLS_PER_PASS);
        var pos = new Vector3i();
        // Work downwards so a hanging chain loses its upper attachment first.
        for (; cursor < stop; cursor++) {
            int x = bounds.getMinX() + cursor % width;
            int y = top - cursor / layer;
            int z = bounds.getMinZ() + (cursor % layer) / width;
            var ref = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
            if (ref == null) {
                world.getChunkStore().getChunkSectionReferenceAsync(x >> 5, y >> 5, z >> 5, GetChunkFlags.NONE);
                return false;
            }
            BlockType actual = ChunkSectionBlockUtil.blockType(world, x, y, z);
            if (actual == null || actual == BlockType.EMPTY) continue;
            String id = actual.getId();
            pos.set(x, y, z);
            PendingBlock target = repaired.get(pos);
            if (isOvergrowth(id)) {
                if (target != null && ConstructionPasteOps.isPureAirPrefabCell(target) && id.equals(originalGrowth.get(pos))) {
                    if (!ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, ConstructionPasteOps.SET_BLOCK_SETTINGS_CLEAR)) return false;
                } else if (!id.equals(originalGrowth.get(pos)) || target != null && target.blockId() != BlockType.getAssetMap().getIndex(id)) {
                    // Incidental worldgen growth can be marked DECO, so normal block updates ignore it.
                    // Restore native support checking; it handles rotated roots, wall vines, chains and water-supported moss.
                    BlockPhysics.reset(world.getChunkStore().getStore(), ref, x, y, z);
                    ChunkSectionBlockUtil.setTicking(world, x, y, z, true);
                }
            } else if (target != null && id.endsWith("_Pillar_Base")) {
                BlockType wanted = BlockType.getAssetMap().getAsset(target.blockId());
                if (wanted != null && oldCapital(wanted.getId(), target.blockRotation(), id, ChunkSectionBlockUtil.rotationIndex(world, x, y, z))
                    && !ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, id, target.blockRotation(), 0)) return false;
            }
        }
        return cursor >= count;
    }
}
