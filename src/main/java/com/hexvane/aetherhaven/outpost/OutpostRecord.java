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
