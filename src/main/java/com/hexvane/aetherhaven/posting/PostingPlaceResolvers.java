package com.hexvane.aetherhaven.posting;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.entity.EntityChunkUtil;
import com.hexvane.aetherhaven.tourist.TouristPortalBlockUtil;
import com.hexvane.aetherhaven.tourist.TouristPortalRecord;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The resolvers that ship with postings: the town itself and the debug point. */
public final class PostingPlaceResolvers {
    private PostingPlaceResolvers() {}

    /** Registers the built in resolvers. Outposts and landmarks register their own in later stages. */
    public static void registerDefaults() {
        PostingPlaceResolver.register(PostingPlace.Kind.TOWN, new TownResolver());
        PostingPlaceResolver.register(PostingPlace.Kind.POINT, new PointResolver());
    }

    /**
     * Back in town an NPC appears at the town's visitor portal, on the spot visitors arrive at; a town with no
     * portal uses its charter.
     */
    static final class TownResolver implements PostingPlaceResolver {
        @Nullable
        @Override
        public Vector3d position(@Nonnull World world, @Nonnull TownRecord town, @Nonnull PostingPlace place) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (plugin != null && town.getTownId() != null) {
                List<TouristPortalRecord> portals =
                    AetherhavenWorldRegistries.getOrCreateTouristPortalRegistry(world, plugin).recordsForTown(town.getTownId());
                if (!portals.isEmpty()) {
                    Vector3i block = portals.get(0).getBlockPosition();
                    if (EntityChunkUtil.isBlockChunkInMemory(world, block.x, block.z)) {
                        return TouristPortalBlockUtil.spawnFeetPosition(world, block);
                    }
                    // Not loaded: the block itself is close enough to answer "is it loaded, is anyone near".
                    return new Vector3d(block.x + 0.5, block.y + 1.0, block.z + 0.5);
                }
            }
            return new Vector3d(town.getCharterX() + 2.5, town.getCharterY(), town.getCharterZ() + 0.5);
        }
    }

    /** Raw coordinates, as given. */
    static final class PointResolver implements PostingPlaceResolver {
        @Nullable
        @Override
        public Vector3d position(@Nonnull World world, @Nonnull TownRecord town, @Nonnull PostingPlace place) {
            return new Vector3d(place.x(), place.y(), place.z());
        }
    }
}
