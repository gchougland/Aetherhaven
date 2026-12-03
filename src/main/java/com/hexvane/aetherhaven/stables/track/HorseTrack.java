package com.hexvane.aetherhaven.stables.track;

import com.google.gson.annotations.SerializedName;
import com.hexvane.aetherhaven.stables.mount.MountStat;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One training track, read from {@code Server/Aetherhaven/HorseTracks/<stat>_<level>.json}: the lesson that raises a
 * stat to {@link #level()}. Positions are offsets from where the track's prefab is pasted (the ground surface is
 * y = -1, a rider stands at y = 0). The rider crosses the start line to start the clock, then rides through every
 * checkpoint in order, {@link #laps()} times; the last checkpoint of a lap is the finish.
 */
public final class HorseTrack {
    @SerializedName("Stat")
    private String stat;
    @SerializedName("Level")
    private int level;
    @SerializedName("NameKey")
    private String nameKey;
    @SerializedName("Prefab")
    private String prefab;
    @SerializedName("Start")
    private double[] start;
    @SerializedName("StartLine")
    private double[] startLine;
    @SerializedName("Checkpoints")
    private List<double[]> checkpoints;
    @SerializedName("Laps")
    private int laps = 1;
    @SerializedName("Radius")
    private double radius = 4.5;
    @SerializedName("TimeLimitSeconds")
    private int timeLimitSeconds = 60;
    @SerializedName("FallY")
    private double fallY = -1.6;
    @SerializedName("Trees")
    private List<Tree> trees;

    /** A tree of the game's own, pasted on the track after it: where its trunk stands, which prefab, and a quarter turn. */
    public static final class Tree {
        @SerializedName("At")
        private int[] at;
        @SerializedName("Prefab")
        private String prefab;
        @SerializedName("Turn")
        private int turn;

        @Nonnull
        public int[] at() {
            return at != null && at.length >= 3 ? at : new int[] {0, 0, 0};
        }

        @Nonnull
        public String prefab() {
            return prefab == null ? "" : prefab;
        }

        public int turn() {
            return Math.floorMod(turn, 4);
        }
    }

    public HorseTrack() {}

    @Nullable
    public MountStat stat() {
        return MountStat.parse(stat);
    }

    public int level() {
        return level;
    }

    @Nonnull
    public String nameKey() {
        return nameKey == null ? "aetherhaven_stables.track.unnamed" : nameKey;
    }

    @Nonnull
    public String prefab() {
        return prefab == null ? "" : prefab;
    }

    /** Where the rider arrives: x, y, z and the yaw in degrees. */
    @Nonnull
    public double[] start() {
        return start != null && start.length >= 4 ? start : new double[] {0, 0, 0, 0};
    }

    @Nonnull
    public double[] startLine() {
        return startLine != null && startLine.length >= 3 ? startLine : start();
    }

    /** Every point the rider must pass after the start line, in order, all laps included. */
    @Nonnull
    public List<double[]> route() {
        List<double[]> route = new ArrayList<>();
        List<double[]> lap = checkpoints == null ? List.of() : checkpoints;
        for (int i = 0; i < Math.max(1, laps); i++) {
            route.addAll(lap);
        }
        return route;
    }

    public int checkpointsPerLap() {
        return checkpoints == null ? 0 : checkpoints.size();
    }

    public int laps() {
        return Math.max(1, laps);
    }

    public double radius() {
        return radius <= 0 ? 4.5 : radius;
    }

    public int timeLimitSeconds() {
        return Math.max(10, timeLimitSeconds);
    }

    public double fallY() {
        return fallY;
    }

    @Nonnull
    public List<Tree> trees() {
        return trees == null ? List.of() : trees;
    }

    public boolean isComplete() {
        return stat() != null && level > 0 && !prefab().isEmpty() && checkpoints != null && !checkpoints.isEmpty() && start != null;
    }
}
