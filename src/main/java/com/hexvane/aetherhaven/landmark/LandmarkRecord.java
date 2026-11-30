package com.hexvane.aetherhaven.landmark;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One placed landmark, saved per world in {@code landmarks.json} (design 4.3). Change it only on the world thread,
 * through {@link LandmarkRegistry} (which saves and posts events), never directly.
 *
 * <p>Its identity is {@link #id()}: a UUID for life. The registry also finds it by type plus origin, so registering
 * the same ruin again (a second socket, a regenerated chunk, a repeated call) returns this record. The roster is kept
 * as an opaque list here: a roster slot is not identified by marker id plus position (stacked markers share both,
 * spike S8), so that key is left to the roster stage.
 */
public final class LandmarkRecord {
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private String id;
    private String type;
    private int[] origin;
    private int rotation;
    private int[] boundsMin;
    private int[] boundsMax;
    private String state;
    private JsonArray roster;
    private Long clearedAt;
    private String claimedBy;
    private JsonObject hosts;
    private boolean insideTown;
    private JsonObject homestead;
    private Map<String, JsonObject> addonData;
    private long registeredAt;
    private String source;

    /** For Gson. */
    LandmarkRecord() {}

    LandmarkRecord(
        @Nonnull UUID id,
        @Nonnull String type,
        int x, int y, int z,
        int rotation,
        @Nonnull LandmarkBox bounds,
        boolean insideTown,
        long registeredAt,
        @Nonnull String source
    ) {
        this.id = id.toString();
        this.type = type;
        this.origin = new int[] {x, y, z};
        this.rotation = LandmarkRotation.normalize(rotation);
        setBounds(bounds);
        this.state = LandmarkState.WILD.name();
        this.insideTown = insideTown;
        this.registeredAt = registeredAt;
        this.source = source;
    }

    /** Whether a row read from disk has what every record needs; incomplete rows are skipped on load. */
    boolean isComplete() {
        if (id == null || type == null || type.isBlank() || origin == null || origin.length != 3) {
            return false;
        }
        try {
            UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return true;
    }

    /** Fills what older or hand-edited rows may lack. */
    void normalize() {
        rotation = LandmarkRotation.normalize(rotation);
        if (LandmarkState.parse(state) == null) {
            state = LandmarkState.WILD.name();
        }
        if (boundsMin == null || boundsMax == null || boundsMin.length != 3 || boundsMax.length != 3) {
            boundsMin = origin.clone();
            boundsMax = origin.clone();
        }
        if (source == null) {
            source = "unknown";
        }
    }

    @Nonnull
    public UUID id() {
        return UUID.fromString(id);
    }

    /** The {@link LandmarkType} id. The type may be missing from the catalog (a removed pack); the record is kept. */
    @Nonnull
    public String type() {
        return type;
    }

    public int originX() {
        return origin[0];
    }

    public int originY() {
        return origin[1];
    }

    public int originZ() {
        return origin[2];
    }

    /** Quarter turns, 0 to 3. */
    public int rotation() {
        return rotation;
    }

    /** The footprint in world blocks (rotated). */
    @Nonnull
    public LandmarkBox bounds() {
        return new LandmarkBox(
            Math.min(boundsMin[0], boundsMax[0]), Math.min(boundsMin[1], boundsMax[1]), Math.min(boundsMin[2], boundsMax[2]),
            Math.max(boundsMin[0], boundsMax[0]), Math.max(boundsMin[1], boundsMax[1]), Math.max(boundsMin[2], boundsMax[2]));
    }

    void setBounds(@Nonnull LandmarkBox box) {
        boundsMin = new int[] {box.minX(), box.minY(), box.minZ()};
        boundsMax = new int[] {box.maxX(), box.maxY(), box.maxZ()};
    }

    @Nonnull
    public LandmarkState state() {
        LandmarkState s = LandmarkState.parse(state);
        return s != null ? s : LandmarkState.WILD;
    }

    void setState(@Nonnull LandmarkState state) {
        this.state = state.name();
    }

    /** Game time (epoch seconds of the world clock) of clearing, or null. */
    @Nullable
    public Long clearedAt() {
        return clearedAt;
    }

    void setClearedAt(@Nullable Long clearedAt) {
        this.clearedAt = clearedAt;
    }

    /** The town that claimed it, or null. */
    @Nullable
    public UUID claimedBy() {
        if (claimedBy == null || claimedBy.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(claimedBy);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    void setClaimedBy(@Nullable UUID town) {
        this.claimedBy = town == null ? null : town.toString();
    }

    /** True when it lies in a town's land: it then never shows, never answers lookups and cannot be claimed. */
    public boolean insideTown() {
        return insideTown;
    }

    void setInsideTown(boolean insideTown) {
        this.insideTown = insideTown;
    }

    /** Wall clock time of registration, in epoch milliseconds. */
    public long registeredAt() {
        return registeredAt;
    }

    /** What registered it: {@code command}, {@code socket}, {@code recognised} and so on. */
    @Nonnull
    public String source() {
        return source;
    }

    /** A copy of the saved roster rows (empty until the roster stage fills it). */
    @Nonnull
    public JsonArray roster() {
        return roster == null ? new JsonArray() : roster.deepCopy();
    }

    void setRoster(@Nullable JsonArray roster) {
        this.roster = roster == null ? null : roster.deepCopy();
    }

    /** A copy of what was rolled at first discovery, or an empty object. */
    @Nonnull
    public JsonObject hosts() {
        return hosts == null ? new JsonObject() : hosts.deepCopy();
    }

    void setHosts(@Nullable JsonObject hosts) {
        this.hosts = hosts == null ? null : hosts.deepCopy();
    }

    /** A copy of the found house's data, or null. */
    @Nullable
    public JsonObject homestead() {
        return homestead == null ? null : homestead.deepCopy();
    }

    void setHomestead(@Nullable JsonObject homestead) {
        this.homestead = homestead == null ? null : homestead.deepCopy();
    }

    /**
     * One namespace's own data, created on first use, like {@code TownRecord.getAddonData}. Change it on the world
     * thread and then call {@link LandmarkRegistry#changed} so it is saved.
     */
    @Nonnull
    public JsonObject getAddonData(@Nonnull String namespace) {
        if (addonData == null) {
            addonData = new LinkedHashMap<>();
        }
        return addonData.computeIfAbsent(namespace, ignored -> new JsonObject());
    }

    /** One namespace's own data, or null when it has none. Never creates it (like {@code TownRecord.peekAddonData}). */
    @Nullable
    public JsonObject peekAddonData(@Nonnull String namespace) {
        return addonData == null ? null : addonData.get(namespace);
    }

    /** Every namespace with data, read only. */
    @Nonnull
    public Map<String, JsonObject> addonDataView() {
        return addonData == null ? Map.of() : Collections.unmodifiableMap(addonData);
    }

    /** A deep copy, for snapshots and saving. */
    @Nonnull
    public LandmarkRecord copy() {
        return GSON.fromJson(GSON.toJsonTree(this), LandmarkRecord.class);
    }

    @Override
    public String toString() {
        return type + "@" + origin[0] + "," + origin[1] + "," + origin[2] + "#" + id;
    }
}
