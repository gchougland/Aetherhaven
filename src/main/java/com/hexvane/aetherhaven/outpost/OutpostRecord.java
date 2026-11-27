package com.hexvane.aetherhaven.outpost;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One outpost of a town, saved in the town's {@code outposts} list (design 9.1). The town's list is the ownership
 * record; the landmark's {@code claimedBy} and {@code CLAIMED} state mirror it (design 8.4).
 *
 * <p>The land is a ring of block columns around {@link #centreX()}, {@link #centreZ()}: a column is inside when its
 * distance from the centre is at most {@link #radius()} (design 9.4). It is never part of the town's claimed chunks.
 */
public final class OutpostRecord {
    /** The stage a freshly claimed ruin is in. Repair and upgrades come in later build stages. */
    public static final String STAGE_RUIN = "RUIN";

    @SerializedName("id")
    private String id;
    @SerializedName("landmarkId")
    private String landmarkId;
    @SerializedName("centreX")
    private int centreX;
    @SerializedName("centreZ")
    private int centreZ;
    @SerializedName("radius")
    private int radius;
    /** The widest ring this outpost can ever reach (its last stage), so later claims keep clear of it. */
    @SerializedName("maxRadius")
    private int maxRadius;
    @SerializedName("stage")
    private String stage = STAGE_RUIN;
    /** The cell the raised standard stands in: the landmark's socket cell. */
    @SerializedName("standardPos")
    private int[] standardPos;
    /** What stood in the socket cell before the standard, put back when it is lowered. */
    @SerializedName("replacedBlock")
    private String replacedBlock;
    @SerializedName("replacedRotation")
    private int replacedRotation;
    /** Cells holding a boundary post. */
    @SerializedName("posts")
    private List<int[]> posts;
    /** Columns (x, z) still waiting for a post because their chunk was not loaded. */
    @SerializedName("pendingPosts")
    private List<int[]> pendingPosts;
    /** Game time (epoch seconds of the world clock) of the claim, or null. */
    @SerializedName("claimedAt")
    private Long claimedAt;
    @SerializedName("claimedBy")
    private String claimedBy;

    /** The town plot that is this outpost's repair and, once finished, its building (design 10.2). */
    @SerializedName("plotId")
    private String plotId;
    /** The repair's saved progress; null on outposts claimed before repairs existed, until first use. */
    @SerializedName("repair")
    private Repair repair;

    /** A repaired outpost at its first stage. Later stages come with upgrades. */
    public static final String STAGE_CAMP = "CAMP";

    /** Saved progress of a repair (design 10.4). Changed only on the world thread; save the town afterwards. */
    public static final class Repair {
        /** Nothing placed yet: materials, keystone or crew still missing. */
        public static final String WAITING = "WAITING";
        public static final String WORKING = "WORKING";
        public static final String DONE = "DONE";

        @SerializedName("phase")
        public String phase = WAITING;
        /** The bill of materials, worked out once from the ruin as it stood (or taken from the plan). */
        @SerializedName("bill")
        public java.util.ArrayList<com.hexvane.aetherhaven.construction.MaterialRequirement> bill;
        /** True when the bill is the plan's own list, not counted from the blocks the repair places. */
        @SerializedName("billFromPlan")
        public Boolean billFromPlan;
        /** Blocks the repair had to clear or place when the bill was worked out. */
        @SerializedName("workTotal")
        public int workTotal;
        /** Blocks the crew has earned so far (the design's placedTarget). A number, not blocks in the world. */
        @SerializedName("earned")
        public double earned;
        /** Earned blocks already cleared or placed in the world. */
        @SerializedName("spent")
        public int spent;
        /** Deposited materials already built into the walls, by item id: never refunded. */
        @SerializedName("used")
        public java.util.LinkedHashMap<String, Integer> used;
        /** Refund or salvage that found no room in a crate yet, by item id. */
        @SerializedName("owedItems")
        public java.util.LinkedHashMap<String, Integer> owedItems;

        @Nonnull
        public String phase() {
            return phase == null || phase.isBlank() ? WAITING : phase;
        }
    }

    /** What a repaired outpost makes and holds (design 12.3, 12.4); null until a specialty is first chosen. */
    @SerializedName("production")
    private Production production;

    /**
     * Saved production of a repaired outpost. Changed only on the world thread; save the town afterwards. The rules
     * are {@link OutpostProduction}; the service is {@link OutpostResidentsService}.
     */
    public static final class Production {
        /** The chosen specialty id from the plan's list (or its fixed product), or null before one is chosen. */
        @SerializedName("specialty")
        public String specialty;
        /** Game time (world clock epoch seconds) up to which production has been counted. */
        @SerializedName("cursor")
        public Long cursor;
        /** After a change of specialty nothing is made before this game time (design 12.3: a day of output). */
        @SerializedName("idleUntil")
        public Long idleUntil;
        /** Whole goods in the stockpile, by item id. */
        @SerializedName("stock")
        public java.util.LinkedHashMap<String, Integer> stock;
        /** Part made goods, by item id: below one each, kept so nothing earned is lost between counts. */
        @SerializedName("part")
        public java.util.LinkedHashMap<String, Double> part;
        /** The game day (counted from dawn) whose dawn was last handled. */
        @SerializedName("dawnDay")
        public Long dawnDay;
        /** Goods carried home at the last dawn carry, and the dawn it happened. */
        @SerializedName("lastCarried")
        public Integer lastCarried;
        @SerializedName("lastCarriedDay")
        public Long lastCarriedDay;

        @Nonnull
        public java.util.LinkedHashMap<String, Integer> stock() {
            if (stock == null) {
                stock = new java.util.LinkedHashMap<>();
            }
            return stock;
        }

        @Nonnull
        public java.util.LinkedHashMap<String, Double> part() {
            if (part == null) {
                part = new java.util.LinkedHashMap<>();
            }
            return part;
        }

        /** Whole goods held, of every kind. */
        public int total() {
            int n = 0;
            if (stock != null) {
                for (int v : stock.values()) {
                    n += Math.max(0, v);
                }
            }
            return n;
        }
    }

    /** The outpost's production, or null when none was ever set up. */
    @Nullable
    public Production productionOrNull() {
        return production;
    }

    @Nonnull
    public Production production() {
        if (production == null) {
            production = new Production();
        }
        return production;
    }

    @Nullable
    public UUID plotId() {
        try {
            return plotId == null ? null : UUID.fromString(plotId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void setPlotId(@Nullable UUID id) {
        this.plotId = id == null ? null : id.toString();
    }

    /** The repair's progress, or null when none was ever begun for this outpost. */
    @Nullable
    public Repair repairOrNull() {
        return repair;
    }

    @Nonnull
    public Repair repair() {
        if (repair == null) {
            repair = new Repair();
        }
        return repair;
    }

    public void setStage(@Nonnull String stage) {
        this.stage = stage;
    }

    /** True once the repair is finished: residents, specialties, the stockpile and upgrades may then be used. */
    public boolean isRepaired() {
        return !STAGE_RUIN.equals(stage());
    }

    /** For Gson. */
    public OutpostRecord() {}

    public OutpostRecord(@Nonnull UUID id, @Nonnull UUID landmarkId, int centreX, int centreZ, int radius, int maxRadius) {
        this.id = id.toString();
        this.landmarkId = landmarkId.toString();
        this.centreX = centreX;
        this.centreZ = centreZ;
        this.radius = Math.max(1, radius);
        this.maxRadius = Math.max(this.radius, maxRadius);
    }

    @Nonnull
    public String id() {
        return id == null ? "" : id;
    }

    /** The landmark it was claimed from, or null when the row is damaged. */
    @Nullable
    public UUID landmarkId() {
        try {
            return landmarkId == null ? null : UUID.fromString(landmarkId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public int centreX() {
        return centreX;
    }

    public int centreZ() {
        return centreZ;
    }

    public int radius() {
        return radius;
    }

    /** Never below {@link #radius()}. */
    public int maxRadius() {
        return Math.max(radius, maxRadius);
    }

    @Nonnull
    public String stage() {
        return stage == null || stage.isBlank() ? STAGE_RUIN : stage;
    }

    @Nullable
    public int[] standardPos() {
        return standardPos != null && standardPos.length == 3 ? standardPos.clone() : null;
    }

    public void setStandard(int x, int y, int z, @Nullable String replacedBlock, int replacedRotation) {
        this.standardPos = new int[] {x, y, z};
        this.replacedBlock = replacedBlock;
        this.replacedRotation = replacedRotation;
    }

    @Nullable
    public String replacedBlock() {
        return replacedBlock;
    }

    public int replacedRotation() {
        return replacedRotation;
    }

    /** The cells that hold a post, live: change it only on the world thread, then save the town. */
    @Nonnull
    public List<int[]> posts() {
        if (posts == null) {
            posts = new ArrayList<>();
        }
        return posts;
    }

    /** The columns still waiting for a post, live. */
    @Nonnull
    public List<int[]> pendingPosts() {
        if (pendingPosts == null) {
            pendingPosts = new ArrayList<>();
        }
        return pendingPosts;
    }

    public boolean hasPendingPosts() {
        return pendingPosts != null && !pendingPosts.isEmpty();
    }

    /** Drops the empty lists so they stay out of the save. */
    public void trim() {
        if (posts != null && posts.isEmpty()) {
            posts = null;
        }
        if (pendingPosts != null && pendingPosts.isEmpty()) {
            pendingPosts = null;
        }
    }

    @Nullable
    public Long claimedAt() {
        return claimedAt;
    }

    @Nullable
    public UUID claimedBy() {
        try {
            return claimedBy == null ? null : UUID.fromString(claimedBy);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void setClaimed(@Nullable Long gameSeconds, @Nullable UUID player) {
        this.claimedAt = gameSeconds;
        this.claimedBy = player == null ? null : player.toString();
    }

    /** True when the block column lies inside the ring. */
    public boolean containsColumn(int blockX, int blockZ) {
        return OutpostTerritory.inRing(centreX, centreZ, radius, blockX, blockZ);
    }

    /** True when any column of the chunk lies inside the ring. */
    public boolean touchesChunk(int chunkX, int chunkZ) {
        return OutpostTerritory.ringTouchesChunk(centreX, centreZ, radius, chunkX, chunkZ);
    }

    @Override
    public String toString() {
        return "outpost " + id() + " at " + centreX + "," + centreZ + " r" + radius;
    }
}
