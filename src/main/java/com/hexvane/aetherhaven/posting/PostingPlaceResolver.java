package com.hexvane.aetherhaven.posting;

import com.hexvane.aetherhaven.entity.EntityChunkUtil;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.EnumMap;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Turns a {@link PostingPlace} into a spot in the world: where an NPC posted there appears, whether that spot is
 * loaded, and whether a player is near it.
 *
 * <p>One resolver is registered per place kind. A kind with no resolver, or a place its resolver cannot find,
 * counts as "not loaded": the reconciler then does nothing at all for it, which is the safe answer. Later stages
 * register {@link PostingPlace.Kind#OUTPOST} and {@link PostingPlace.Kind#LANDMARK}.
 *
 * <p>World thread only.
 */
public interface PostingPlaceResolver {
    /** Feet position where an NPC posted at {@code place} appears, or null when the place cannot be found. */
    @Nullable
    Vector3d position(@Nonnull World world, @Nonnull TownRecord town, @Nonnull PostingPlace place);

    /** True when the place is found and its chunk is in memory. */
    default boolean isLoaded(@Nonnull World world, @Nonnull TownRecord town, @Nonnull PostingPlace place) {
        Vector3d p = position(world, town, place);
        return p != null && EntityChunkUtil.isPositionChunkInMemory(world, p);
    }

    /** True when the place is found and a player of this world stands within {@code radius} blocks of it. */
    default boolean playerWithin(
        @Nonnull World world,
        @Nonnull TownRecord town,
        @Nonnull PostingPlace place,
        double radius
    ) {
        Vector3d p = position(world, town, place);
        return p != null && anyPlayerWithin(world, p, radius);
    }

    /** True when any player in the world is within {@code radius} blocks of {@code at}, measured as the camp does. */
    static boolean anyPlayerWithin(@Nonnull World world, @Nonnull Vector3dc at, double radius) {
        double r2 = radius * radius;
        for (PlayerRef player : world.getPlayerRefs()) {
            Transform transform = player.getTransform();
            if (transform == null) {
                continue;
            }
            Vector3dc pos = transform.getPosition();
            double dx = pos.x() - at.x();
            double dz = pos.z() - at.z();
            if (dx * dx + dz * dz <= r2 && Math.abs(pos.y() - at.y()) <= radius) {
                return true;
            }
        }
        return false;
    }

    // ---- registry ----

    /** Holder for the registered resolvers. */
    final class Registry {
        private static final Map<PostingPlace.Kind, PostingPlaceResolver> RESOLVERS =
            java.util.Collections.synchronizedMap(new EnumMap<>(PostingPlace.Kind.class));

        private Registry() {}
    }

    /** Registers (or replaces) the resolver for a place kind. */
    static void register(@Nonnull PostingPlace.Kind kind, @Nonnull PostingPlaceResolver resolver) {
        Registry.RESOLVERS.put(kind, resolver);
    }

    static void unregister(@Nonnull PostingPlace.Kind kind) {
        Registry.RESOLVERS.remove(kind);
    }

    /** The resolver for a place kind, or null when nothing can resolve that kind yet. */
    @Nullable
    static PostingPlaceResolver forKind(@Nonnull PostingPlace.Kind kind) {
        return Registry.RESOLVERS.get(kind);
    }
}
