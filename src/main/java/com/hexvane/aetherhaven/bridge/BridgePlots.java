package com.hexvane.aetherhaven.bridge;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Where a confirmed bridge meets the town's ordinary building flow: its sign takes any wood or any stone, and once the
 * bill is in, the Building Staff raises it like any building. This is everything the plot code asks of a bridge.
 */
public final class BridgePlots {
    /** The hidden construction every bridge plot is filed under. */
    public static final String CONSTRUCTION_ID = "aetherhaven_bridge";

    private BridgePlots() {}

    /** The bridge as a prefab the assembly can read, or null when the plot is not a bridge. */
    @Nullable
    public static IPrefabBuffer bufferFor(@Nullable PlotInstance plot, @Nonnull Vector3i anchor) {
        BridgeSite site = plot == null ? null : plot.getBridgeSite();
        return site == null ? null : BridgePrefabBuffer.of(site, anchor.x, anchor.y, anchor.z);
    }

    /**
     * Why the bridge cannot be started now, or null. The world may have changed since it was confirmed: a chest set
     * down on the deck line or a town block put there is never built through.
     */
    @Nullable
    public static Message blockerAtBuild(@Nonnull World world, @Nonnull PlotInstance plot) {
        BridgeSite site = plot.getBridgeSite();
        if (site == null) {
            return null;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager towns = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        BridgeBuildService.Blocker blocker = BridgeBuildService.firstBlocker(world, towns, site.cells(), plot.getPlotId());
        return blocker == null ? null : blocker.message();
    }

    /** After the last block is in: railings join up and the town hears of it. */
    public static void onBuilt(@Nonnull World world, @Nonnull TownRecord town, @Nonnull PlotInstance plot, @Nonnull UUID builder) {
        BridgeSite site = plot.getBridgeSite();
        if (site == null) {
            return;
        }
        List<BridgePlan.Cell> cells = site.cells();
        BridgeBuildService.joinRails(world, cells);
        // The town hears of it when the bridge stands on its land.
        UUID townId = null;
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin != null && !cells.isEmpty()) {
            TownRecord land = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin)
                .findTownContainingBlock(world.getName(), cells.getFirst().x(), cells.getFirst().z());
            townId = land == null ? null : land.getTownId();
        }
        CuriosityEvents.post(
            CuriosityEvents.BRIDGE_BUILT,
            townId,
            builder,
            Map.of("length", Integer.toString(site.length()))
        );
    }
}
