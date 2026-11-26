package com.hexvane.aetherhaven.posting;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The saved authority on where one NPC should be. Lives in {@code TownRecord.postings}, keyed by {@link #getNpcKey()}.
 *
 * <p>An NPC with no posting is in town as a resident and every older system treats it exactly as before. This object
 * is only ever changed on the world thread; other threads read the copies held by {@link PostingLedger}.
 */
public final class NpcPosting {
    /** Superseded entity UUIDs kept per NPC. The oldest is dropped first. */
    public static final int MAX_TOMBSTONES = 32;

    /** A move under way. {@code step} is {@link #STEP_REMOVING} or {@link #STEP_ARRIVING}. */
    public static final class Transit {
        @SerializedName("from")
        private String from;
        @SerializedName("to")
        private String to;
        @SerializedName("step")
        private String step;

        public Transit() {}

        public Transit(@Nonnull String from, @Nonnull String to, @Nonnull String step) {
            this.from = from;
            this.to = to;
            this.step = step;
        }

        @Nonnull
        public String getFrom() {
            return from != null ? from : "";
        }

        @Nonnull
        public String getTo() {
            return to != null ? to : "";
        }

        @Nonnull
        public String getStep() {
            return step != null ? step : STEP_REMOVING;
        }

        public void setStep(@Nonnull String step) {
            this.step = step;
        }
    }

    /** The posting is written; the copy at the old place has still to be removed. */
    public static final String STEP_REMOVING = "REMOVING";
    /** The old copy is dealt with; the NPC has still to appear at the new place. */
    public static final String STEP_ARRIVING = "ARRIVING";

    @SerializedName("npcKey")
    private String npcKey;
    @SerializedName("place")
    private String place;
    @SerializedName("duty")
    private String duty;
    /** Game time, epoch milliseconds. */
    @SerializedName("since")
    private long since;
    /** Game time, epoch milliseconds; null except for an NPC that is away. */
    @Nullable
    @SerializedName("until")
    private Long until;
    /** The one canonical live entity, or null when none exists (not arrived yet, away, or settled back in town). */
    @Nullable
    @SerializedName("entityUuid")
    private String entityUuid;
    @Nullable
    @SerializedName("tombstones")
    private List<String> tombstones;
    @Nullable
    @SerializedName("transit")
    private Transit transit;

    /**
     * Not saved. Set when this posting was changed in a way that must reach disk before any entity is removed or
     * made: the town save counter at the time of the change. Null once that save has landed, and null after a load,
     * because what was loaded is by definition on disk.
     */
    @Nullable
    private transient Long awaitingSaveSeq;
    /** Not saved. When the canonical entity was first found missing at a loaded place with a player near; 0 if seen. */
    private transient long unseenSinceMs;
    /** Not saved. Do not try to make the entity again before this wall-clock time (after a failed spawn). */
    private transient long retryAtMs;

    public NpcPosting() {}

    public NpcPosting(@Nonnull String npcKey, @Nonnull PostingPlace place, @Nonnull PostingDuty duty, long since) {
        this.npcKey = npcKey;
        this.place = place.encode();
        this.duty = duty.name();
        this.since = since;
    }

    @Nonnull
    public String getNpcKey() {
        return npcKey != null ? npcKey : "";
    }

    /** Null when the saved place is of a kind this build does not know. Such a posting is never acted on. */
    @Nullable
    public PostingPlace getPlace() {
        return PostingPlace.parse(place);
    }

    @Nonnull
    public String getPlaceRaw() {
        return place != null ? place : "";
    }

    public void setPlace(@Nonnull PostingPlace place) {
        this.place = place.encode();
    }

    @Nonnull
    public PostingDuty getDuty() {
        return PostingDuty.parse(duty);
    }

    public void setDuty(@Nonnull PostingDuty duty) {
        this.duty = duty.name();
    }

    public long getSince() {
        return since;
    }

    public void setSince(long since) {
        this.since = since;
    }

    @Nullable
    public Long getUntil() {
        return until;
    }

    public void setUntil(@Nullable Long until) {
        this.until = until;
    }

    @Nullable
    public UUID getEntityUuid() {
        return parseUuid(entityUuid);
    }

    public void setEntityUuid(@Nullable UUID uuid) {
        this.entityUuid = uuid != null ? uuid.toString() : null;
    }

    /** Oldest first. Never null; never contains an unreadable row. */
    @Nonnull
    public List<UUID> getTombstones() {
        List<UUID> out = new ArrayList<>();
        if (tombstones != null) {
            for (String s : tombstones) {
                UUID u = parseUuid(s);
                if (u != null) {
                    out.add(u);
                }
            }
        }
        return out;
    }

    public int tombstoneCount() {
        return tombstones != null ? tombstones.size() : 0;
    }

    public boolean isTombstoned(@Nonnull UUID uuid) {
        if (tombstones == null) {
            return false;
        }
        String key = uuid.toString();
        for (String s : tombstones) {
            if (s != null && key.equalsIgnoreCase(s.trim())) {
                return true;
            }
        }
        return false;
    }

    /** The newest tombstone: the copy this NPC's records pointed at before the last move. Null if there is none. */
    @Nullable
    public UUID lastTombstone() {
        if (tombstones == null) {
            return null;
        }
        for (int i = tombstones.size() - 1; i >= 0; i--) {
            UUID u = parseUuid(tombstones.get(i));
            if (u != null) {
                return u;
            }
        }
        return null;
    }

    /** Adds a superseded UUID as the newest tombstone, dropping the oldest past {@link #MAX_TOMBSTONES}. */
    public void addTombstone(@Nonnull UUID uuid) {
        if (uuid.getLeastSignificantBits() == 0L && uuid.getMostSignificantBits() == 0L) {
            return;
        }
        if (tombstones == null) {
            tombstones = new ArrayList<>();
        }
        String key = uuid.toString();
        tombstones.removeIf(s -> s == null || key.equalsIgnoreCase(s.trim()));
        tombstones.add(key);
        while (tombstones.size() > MAX_TOMBSTONES) {
            tombstones.remove(0);
        }
    }

    @Nullable
    public Transit getTransit() {
        return transit;
    }

    public void setTransit(@Nullable Transit transit) {
        this.transit = transit;
    }

    public boolean inTransit() {
        return transit != null;
    }

    @Nullable
    public Long getAwaitingSaveSeq() {
        return awaitingSaveSeq;
    }

    public void setAwaitingSaveSeq(@Nullable Long awaitingSaveSeq) {
        this.awaitingSaveSeq = awaitingSaveSeq;
    }

    /** True once the last change that removal depends on is on disk. */
    public boolean isArmed() {
        return awaitingSaveSeq == null;
    }

    public long getUnseenSinceMs() {
        return unseenSinceMs;
    }

    public void setUnseenSinceMs(long unseenSinceMs) {
        this.unseenSinceMs = unseenSinceMs;
    }

    public long getRetryAtMs() {
        return retryAtMs;
    }

    public void setRetryAtMs(long retryAtMs) {
        this.retryAtMs = retryAtMs;
    }

    /** A detached copy, safe to hand to another thread. */
    @Nonnull
    public NpcPosting copy() {
        NpcPosting c = new NpcPosting();
        c.npcKey = npcKey;
        c.place = place;
        c.duty = duty;
        c.since = since;
        c.until = until;
        c.entityUuid = entityUuid;
        c.tombstones = tombstones != null ? new ArrayList<>(tombstones) : null;
        c.transit = transit != null ? new Transit(transit.getFrom(), transit.getTo(), transit.getStep()) : null;
        c.awaitingSaveSeq = awaitingSaveSeq;
        return c;
    }

    @Nullable
    private static UUID parseUuid(@Nullable String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(s.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
