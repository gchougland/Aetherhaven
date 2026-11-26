package com.hexvane.aetherhaven.landmark.map;

import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.packets.worldmap.MapMarker;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapManager;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * Landmark markers on the map and compass (design 6.2). Runs on the world map thread and never reads the entity
 * store: it sends what {@link LandmarkMapService} built for this viewer on the world thread.
 *
 * <p>Question marks go through {@code add()}, which drops them outside the viewer's map radius; of those in range the
 * nearest six are sent. Other markers use {@code add()} too, except the viewer's own outposts, which show at any
 * distance ({@code addIgnoreViewDistance()}). A state change keeps the marker id and changes its image.
 */
public final class LandmarkMarkerProvider implements WorldMapManager.MarkerProvider {
    public static final String ID = "aetherhaven-landmarks";
    public static final LandmarkMarkerProvider INSTANCE = new LandmarkMarkerProvider();

    private LandmarkMarkerProvider() {}

    @Override
    public void update(@Nonnull World world, @Nonnull Player player, @Nonnull MarkersCollector collector) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        UUID viewer = viewerUuid(world, player);
        if (viewer == null) {
            return;
        }
        List<LandmarkMapService.Built> built = LandmarkMapService.markersFor(world.getName(), viewer);
        // Built nearest first, so the first six question marks in range are the nearest six.
        for (LandmarkMapService.Built b : LandmarkMarkerRules.emit(built, LandmarkMapService.Built::questionMark,
            x -> collector.isInViewDistance(x.marker().transform.position.x, x.marker().transform.position.z))) {
            MapMarker m = b.marker();
            if (b.always()) {
                collector.addIgnoreViewDistance(m);
            } else {
                collector.add(m);
            }
        }
    }

    /** The viewer's id, found by entity ref among the world's players (safe off the world thread). */
    private static UUID viewerUuid(@Nonnull World world, @Nonnull Player player) {
        Ref<EntityStore> mine = player.getReference();
        if (mine == null) {
            return null;
        }
        for (PlayerRef ref : world.getPlayerRefs()) {
            if (mine.equals(ref.getReference())) {
                return ref.getUuid();
            }
        }
        return null;
    }
}
