package com.hexvane.aetherhaven.landmark;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The one query surface for landmarks (design 14.1). Every method runs on the world's own thread; for another
 * thread use {@link LandmarkRegistry#snapshot}.
 *
 * <pre>{@code
 * Landmarks.in(world)
 *     .tag("ruin")
 *     .state(LandmarkState.WILD, LandmarkState.CLEARED)
 *     .within(townCentre, 400)
 *     .knownTo(playerUuid)
 *     .unclaimed()
 *     .nearest(townCentre);   // Optional<LandmarkRecord>; or .list(), .count()
 * }</pre>
 *
 * <p>With the feature off every answer is empty. Landmarks inside towns and those whose type is no longer in the
 * catalog are never returned by {@link #in}; {@link #get} returns any stored record.
 */
public final class Landmarks {
    private Landmarks() {}

    @Nonnull
    public static LandmarkQuery in(@Nonnull World world) {
        LandmarkRegistry.requireWorldThread(world);
        LandmarkRegistry.WorldLandmarks h = LandmarkRegistry.holderOrNull(world);
        if (h == null) {
            return LandmarkQuery.empty();
        }
        LandmarkTypeCatalog catalog = LandmarkTypeCatalog.get();
        return new LandmarkQuery(List.copyOf(h.index.all()), catalog::byId, player -> LandmarkDiscovery.knownIn(world, player));
    }

    /** The stored record with this id, whatever its state or type. */
    @Nonnull
    public static Optional<LandmarkRecord> get(@Nonnull World world, @Nonnull UUID id) {
        return Optional.ofNullable(LandmarkRegistry.get(world, id));
    }

    /**
     * The landmark whose footprint holds this block ("which landmark am I standing in"), leaving out those inside
     * towns and of unknown types. The smallest footprint wins where two overlap.
     */
    @Nonnull
    public static Optional<LandmarkRecord> at(@Nonnull World world, int x, int y, int z) {
        LandmarkTypeCatalog catalog = LandmarkTypeCatalog.get();
        LandmarkRecord best = null;
        long bestVolume = Long.MAX_VALUE;
        for (LandmarkRecord r : LandmarkRegistry.at(world, x, y, z)) {
            if (r.insideTown() || catalog.byId(r.type()) == null) {
                continue;
            }
            LandmarkBox b = r.bounds();
            long volume = (long) (b.maxX() - b.minX() + 1) * (b.maxY() - b.minY() + 1) * (b.maxZ() - b.minZ() + 1);
            if (volume < bestVolume) {
                best = r;
                bestVolume = volume;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * A detached copy of the record with this id in the named world, from the last published snapshot. Safe from
     * any thread, for readers that are not on that world's thread (quest progress read from a HUD or a journal, a
     * town in another world). Empty when the feature is off, the world's landmarks are not loaded or there is no
     * such record.
     */
    @Nonnull
    public static Optional<LandmarkRecord> snapshotOf(@Nonnull String worldName, @Nonnull UUID id) {
        for (LandmarkRecord r : LandmarkRegistry.snapshot(worldName)) {
            if (id.equals(r.id())) {
                return Optional.of(r);
            }
        }
        return Optional.empty();
    }

    /** The landmark type of a record, or null when its pack is gone. */
    @Nullable
    public static LandmarkType typeOf(@Nonnull LandmarkRecord record) {
        return LandmarkTypeCatalog.get().byId(record.type());
    }

    /** Marks a wild landmark cleared. See {@link LandmarkRegistry#markCleared}. */
    public static boolean markCleared(@Nonnull World world, @Nonnull UUID id, @Nullable UUID playerUuid) {
        return LandmarkRegistry.markCleared(world, id, playerUuid);
    }
}
