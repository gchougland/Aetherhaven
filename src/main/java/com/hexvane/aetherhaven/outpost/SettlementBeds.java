package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;

/** Reads the assembled village once, while purchase is still reversible. */
final class SettlementBeds {
    record Bed(int x, int y, int z) {}
    private SettlementBeds() {}

    @Nullable
    static List<Bed> survey(World world, LandmarkBox box) {
        var beds = new ArrayList<Bed>();
        boolean complete = true;
        int firstY = Math.max(ChunkSectionBlockUtil.MIN_Y, box.minY());
        for (int sx = box.minX() >> 5; sx <= box.maxX() >> 5; sx++) {
            for (int sz = box.minZ() >> 5; sz <= box.maxZ() >> 5; sz++) {
                for (int sy = firstY >> 5; sy <= box.maxY() >> 5; sy++) {
                    int x0 = sx << 5, y0 = sy << 5, z0 = sz << 5;
                    var section = ChunkSectionBlockUtil.blockSectionAt(world, x0, y0, z0);
                    var ref = world.getChunkStore().getChunkSectionReferenceAtBlock(x0, y0, z0);
                    if (section == null || ref == null || world.getChunkStore().getStore().getArchetype(ref)
                            .contains(ChunkStore.REGISTRY.getNonTickingComponentType())) {
                        // Request all missing sections in one pass. Never price or record a partial survey.
                        world.getChunkStore().getChunkSectionReferenceAsync(sx, sy, sz, GetChunkFlags.SET_TICKING);
                        complete = false;
                        continue;
                    }
                    var bedTypes = new HashSet<Integer>();
                    section.forEachValue(id -> {
                        var type = BlockType.getAssetMap().getAsset(id);
                        if (type != null && type.getBeds() != null) bedTypes.add(id);
                    });
                    if (bedTypes.isEmpty()) continue;
                    for (int x = Math.max(x0, box.minX()); x <= Math.min(x0 + 31, box.maxX()); x++) {
                        for (int z = Math.max(z0, box.minZ()); z <= Math.min(z0 + 31, box.maxZ()); z++) {
                            for (int y = Math.max(y0, firstY); y <= Math.min(y0 + 31, box.maxY()); y++) {
                                int cell = ChunkUtil.indexBlock(x, y, z);
                                if (bedTypes.contains(section.get(cell)) && section.getFiller(cell) == 0) {
                                    beds.add(new Bed(x, y, z));
                                }
                            }
                        }
                    }
                }
            }
        }
        return complete ? List.copyOf(beds) : null;
    }
}
