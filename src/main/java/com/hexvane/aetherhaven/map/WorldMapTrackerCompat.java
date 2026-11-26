package com.hexvane.aetherhaven.map;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.WorldMapTracker;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import javax.annotation.Nonnull;

/**
 * Which map chunks a player's client already holds.
 * <p>
 * Up to 0.7.7 this read the tracker's private {@code loaded} set by reflection. Game 0.8 moved the tracker from
 * {@code Player} to {@link PlayerRef#getWorldMapTracker()} and its images into a separate tracker, and added
 * {@link WorldMapTracker#addTrackedCandidates}: a tile is tracked once it is requested, delivered, being reloaded or
 * given up on. A tile still {@linkplain WorldMapTracker#isImageRequested requested} has not reached the client, so it
 * is left out, which leaves the tiles the client holds (and the few the game gave up rendering).
 */
public final class WorldMapTrackerCompat {

  private WorldMapTrackerCompat() {}

  /** The chunks among {@code candidates} whose map tile this player's client already has. A new set. */
  @Nonnull
  public static LongSet sentAmong(@Nonnull PlayerRef playerRef, @Nonnull LongSet candidates) {
    LongSet sent = new LongOpenHashSet();
    if (candidates.isEmpty()) {
      return sent;
    }
    WorldMapTracker tracker = playerRef.getWorldMapTracker();
    tracker.addTrackedCandidates(candidates, sent);
    for (LongIterator it = sent.iterator(); it.hasNext(); ) {
      if (tracker.isImageRequested(it.nextLong())) {
        it.remove();
      }
    }
    return sent;
  }
}
