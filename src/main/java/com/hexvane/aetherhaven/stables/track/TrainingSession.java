package com.hexvane.aetherhaven.stables.track;

import com.hexvane.aetherhaven.stables.mount.MountStat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A player's training lesson in progress: which track, which world, where they are along it. Kept in memory only:
 * a lesson that is cut short (a logout, a crash, a restart) is simply over, and the lesson's credit on the horse
 * record makes the next try free.
 */
public final class TrainingSession {
    public enum State { ARRIVING, WAITING, RUNNING, ENDING }

    private static final Map<UUID, TrainingSession> BY_PLAYER = new ConcurrentHashMap<>();

    final UUID player;
    final MountStat stat;
    final int level;
    final HorseTrack track;
    final List<double[]> route;
    final String homeWorld;
    final long createdMs;
    volatile String world;
    volatile State state = State.ARRIVING;
    long startMs;
    long endAtMs;
    boolean passed;
    String endKey;
    /** Index into {@link #route} of the next checkpoint. */
    int next;
    /** Where a fall puts the rider back: the last line crossed (x, y, z, yaw degrees), track-local. */
    double[] safe;
    double peakRiddenHeight;
    long lastHudMs;
    String lastHudKey;
    /** Whether the course music is on for this rider (see {@link HorseTrackMusic}). */
    volatile boolean music;

    TrainingSession(@Nonnull UUID player, @Nonnull MountStat stat, int level, @Nonnull HorseTrack track, @Nonnull String homeWorld) {
        this.player = player;
        this.stat = stat;
        this.level = level;
        this.track = track;
        this.route = track.route();
        this.homeWorld = homeWorld;
        this.createdMs = System.currentTimeMillis();
        this.safe = track.start().clone();
    }

    @Nullable
    public static TrainingSession of(@Nonnull UUID player) {
        return BY_PLAYER.get(player);
    }

    /** Whether this player is riding a course with its music on, so other music should leave them alone. */
    public static boolean playingMusic(@Nonnull UUID player) {
        TrainingSession session = BY_PLAYER.get(player);
        return session != null && session.music;
    }

    static boolean begin(@Nonnull TrainingSession session) {
        return BY_PLAYER.putIfAbsent(session.player, session) == null;
    }

    static void end(@Nonnull UUID player) {
        BY_PLAYER.remove(player);
    }

    @Nonnull
    static Iterable<TrainingSession> all() {
        return BY_PLAYER.values();
    }

    public static void clearAllForShutdown() {
        BY_PLAYER.clear();
    }

    /** Seconds on the clock since the start line, or 0 before it. */
    double elapsedSeconds(long now) {
        return startMs == 0 ? 0 : (now - startMs) / 1000.0;
    }

    int lap() {
        int per = Math.max(1, track.checkpointsPerLap());
        return Math.min(track.laps(), next / per + 1);
    }
}
