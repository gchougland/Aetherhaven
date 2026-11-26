package com.hexvane.aetherhaven.map;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;

import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.NetworkChannel;
import com.hypixel.hytale.protocol.packets.worldmap.MapMarker;
import com.hypixel.hytale.protocol.packets.worldmap.UpdateWorldMap;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapManager;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MapMarkerBuilder;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;
import com.hypixel.hytale.component.Ref;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * World-map waypoints for towns; Y is surface height so map teleport lands on the ground.
 * {@link #MARKER_ICON} is a map-only asset (cropped from the memories category art), not the UI page texture.
 */
public final class TownMapMarkerProvider implements WorldMapManager.MarkerProvider {
    public static final String MARKER_ICON = "Aetherhaven_Town.png";
    public static final TownMapMarkerProvider INSTANCE = new TownMapMarkerProvider();
    private static final String MARKER_ID_PREFIX = "aetherhaven-town-";

    private TownMapMarkerProvider() {}

    @Override
    public void update(@Nonnull World world, @Nonnull Player player, @Nonnull MarkersCollector collector) {
        for (MapMarker marker : TownMapMarkerCache.markersForWorld(world.getName())) {
            collector.addIgnoreViewDistance(marker);
        }
    }

    @Nonnull
    public static MapMarker buildMarker(@Nonnull World world, @Nonnull TownRecord town) {
        double x = town.getCharterX() + 0.5;
        double z = town.getCharterZ() + 0.5;
        double y = standingY(world, town);
        return new MapMarkerBuilder(markerId(town.getTownId()), MARKER_ICON, MapMarkerTransforms.at(x, y, z))
            .withCustomName(town.getDisplayName())
            .build();
    }

    /** Block Y for the player's feet (air above the heightmap sample). */
    static double standingY(@Nonnull World world, @Nonnull TownRecord town) {
        int bx = town.getCharterX();
        int bz = town.getCharterZ();
        WorldChunk chunk = ChunkSectionBlockUtil.worldChunkIfNonTicking(world, ChunkUtil.indexChunkFromBlock(bx, bz));
        int surfaceY = chunk != null ? ChunkSectionBlockUtil.surfaceHeightIfInMemory(world, bx, bz) : ChunkSectionBlockUtil.NO_SURFACE;
        if (surfaceY != ChunkSectionBlockUtil.NO_SURFACE) {
            return surfaceY + 1.0;
        }
        return town.getCharterY() + 1.0;
    }

    @Nonnull
    public static String markerId(@Nonnull UUID townId) {
        return MARKER_ID_PREFIX + townId;
    }

    public static boolean isTownMarkerId(@Nonnull String id) {
        return id.startsWith(MARKER_ID_PREFIX);
    }

    /** Removes a dissolved town's map waypoint from every online player immediately. Must run on the world thread. */
    public static void removeTownMarkerFromAllPlayers(@Nonnull World world, @Nonnull UUID townId) {
        String markerId = markerId(townId);
        String[] removed = new String[] {markerId};
        for (PlayerRef pref : world.getPlayerRefs()) {
            Ref<EntityStore> ref = pref.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            Player player = ref.getStore().getComponent(ref, Player.getComponentType());
            PlayerRef playerRef = ref.getStore().getComponent(ref, PlayerRef.getComponentType());
            if (player == null || playerRef == null) {
                continue;
            }
            if (playerRef.getWorldMapTracker().getSentMarkers().remove(markerId) == null) {
                continue;
            }
            if (!playerRef.getPacketHandler().getChannel(NetworkChannel.WorldMap).isWritable()) {
                continue;
            }
            playerRef.getPacketHandler().writeNoCache(new UpdateWorldMap(null, null, removed));
        }
    }
}
