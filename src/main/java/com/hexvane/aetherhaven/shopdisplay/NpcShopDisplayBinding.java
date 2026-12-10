package com.hexvane.aetherhaven.shopdisplay;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Gives a villager-run shop's displays their stock tables when the building is finished. Only the displays the
 * building's own prefab places are bound, so a display a player sets out as furniture never becomes free stock. A
 * display that already carries a table (an older shop's plate, or one an author set by hand) keeps it.
 */
public final class NpcShopDisplayBinding {
    private NpcShopDisplayBinding() {}

    /** One finished building's binding pass: its stock entry and the cells its prefab puts displays on. */
    public static final class Pass {
        private final NpcShopStock.Entry stock;
        private final Set<Long> prefabCells;

        Pass(@Nonnull NpcShopStock.Entry stock, @Nonnull Set<Long> prefabCells) {
            this.stock = stock;
            this.prefabCells = prefabCells;
        }

        public boolean isPrefabDisplay(@Nonnull Vector3i pos) {
            return prefabCells.contains(key(pos.x, pos.y, pos.z));
        }

        @Nonnull
        public NpcShopStock.Entry stock() {
            return stock;
        }
    }

    /** The pass for a plot, or null when its building is not a villager-run shop with displays. */
    @Nullable
    public static Pass begin(@Nonnull AetherhavenPlugin plugin, @Nonnull PlotInstance plot, @Nullable ConstructionDefinition def) {
        if (def == null) {
            return null;
        }
        NpcShopStock.Entry stock = NpcShopStock.forConstruction(plugin, def.getId());
        if (stock == null) {
            return null;
        }
        return new Pass(stock, prefabDisplayCells(plot, def));
    }

    /**
     * Gives a villager stall on a display its table when it has none: the next table its shop's row hands out, given
     * what the plot's other displays of that block already carry.
     *
     * @return true when the record was given a table
     */
    /**
     * Whether this cell is one of the building's own displays that its stock list fills. Such a display pastes with the
     * fixture item's default block data (player-run, blank ids), which must not make it a player's stall.
     */
    public static boolean claims(@Nullable Pass pass, @Nonnull Vector3i pos, @Nonnull String blockId) {
        return pass != null && ShopFixtureCatalog.isDisplay(blockId) && pass.isPrefabDisplay(pos)
            && pass.stock().row(ShopFixtureCatalog.get(blockId).blockId()) != null;
    }

    public static boolean bind(
        @Nullable Pass pass,
        @Nonnull World world,
        @Nonnull ShopSpotRegistry registry,
        @Nonnull UUID plotId,
        @Nonnull Vector3i pos,
        @Nonnull String blockId,
        @Nonnull ShopSpotRecord record
    ) {
        if (pass == null || record.isPlayerControlled()
            || !ShopFixtureCatalog.isDisplay(blockId) || !pass.isPrefabDisplay(pos)) {
            return false;
        }
        String display = ShopFixtureCatalog.get(blockId).blockId();
        NpcShopStock.Row row = pass.stock().row(display);
        // A row that already sells one of this display's tables keeps it; one left from an old shop plate does not.
        if (row == null || row.tables().contains(record.getLootTableId().trim())) {
            return false;
        }
        List<String> carried = new ArrayList<>();
        for (ShopSpotRecord other : registry.listForPlot(plotId)) {
            if (other == record || other.isPlayerControlled() || other.getLootTableId().isBlank()) {
                continue;
            }
            BlockType at = ChunkSectionBlockUtil.blockType(world, other.getBlockX(), other.getBlockY(), other.getBlockZ());
            ShopFixtureCatalog.Fixture there = at == null ? null : ShopFixtureCatalog.get(at.getId());
            if (there != null && display.equals(there.blockId())) {
                carried.add(other.getLootTableId());
            }
        }
        String table = NpcShopStock.nextTable(row, carried);
        if (table == null) {
            return false;
        }
        record.setLootTableId(table);
        return true;
    }

    /** World cells where the building's prefab, as pasted on this plot, places a display's main block. */
    @Nonnull
    static Set<Long> prefabDisplayCells(@Nonnull PlotInstance plot, @Nonnull ConstructionDefinition def) {
        Set<Long> out = new HashSet<>();
        String path = def.getPrefabPath();
        if (path == null || path.isBlank()) {
            return out;
        }
        IPrefabBuffer buffer = PrefabResolveUtil.resolvePrefabBuffer(path.trim());
        if (buffer == null) {
            return out;
        }
        Vector3i anchor = plot.resolvePrefabAnchorWorld(def);
        var seq = ConstructionPasteOps.buildSequence(buffer, plot.resolvePrefabYaw(), plot.getBlockPaletteSelections());
        var blocks = BlockType.getAssetMap();
        for (var pb : seq.pendingBlocks()) {
            if (pb.filler() != FillerBlockUtil.NO_FILLER || pb.blockId() == 0) {
                continue;
            }
            BlockType type = blocks.getAsset(pb.blockId());
            if (type != null && ShopFixtureCatalog.isDisplay(type.getId())) {
                out.add(key(anchor.x + pb.x(), anchor.y + pb.y(), anchor.z + pb.z()));
            }
        }
        return out;
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }
}
