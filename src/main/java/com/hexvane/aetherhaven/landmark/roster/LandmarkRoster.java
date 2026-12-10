package com.hexvane.aetherhaven.landmark.roster;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A landmark's guardians: one {@link RosterSlot} per spawn marker found inside its footprint, and the mod's own kill
 * counts (design 7.1). Engine free; {@link LandmarkRosterService} feeds it what the world shows.
 *
 * <p><b>Built late and in pieces.</b> Markers only exist as entities while a player is near, so the roster grows as
 * they load. It is <b>complete</b> once every 32 block chunk column of the footprint has been seen ticking with a
 * player close by on two passes in a row ({@link #noteColumns}); only a complete roster can clear.
 *
 * <p>Saved as the record's opaque roster array (one object per slot) plus a small meta object in the record's addon
 * data under {@link #META_NAMESPACE}.
 */
public final class LandmarkRoster {
    public static final String META_NAMESPACE = "aetherhaven.roster";
    static final int SCHEMA = 1;
    static final int CHUNK = 32;

    private final List<RosterSlot> slots = new ArrayList<>();
    private final Set<Long> scannedColumns = new LinkedHashSet<>();
    private int totalKills;
    /** Clearing cycles: 0 for the first, plus one each refill. */
    private int cycle;
    /** Game seconds a player was last inside while the landmark waited to refill, or null. */
    @Nullable
    private Long lastInsideAt;
    /** Game seconds the roster first saw the landmark cleared (when the record has no clearedAt), or null. */
    @Nullable
    private Long clearedSeenAt;
    /** A new guardian appeared after the landmark was seen cleared (an {@code Always} refill). */
    private boolean refillSeen;
    /** In memory: columns seen on the last pass, for the two pass rule. */
    private transient Set<Long> seenLastPass = new LinkedHashSet<>();
    /** In memory: the player whose kill came last, for the cleared event. */
    @Nullable
    private transient UUID lastKiller;

    /** One spawn marker as the world shows it. */
    public record MarkerFact(
        @Nonnull UUID uuid,
        @Nonnull String markerId,
        double x, double y, double z,
        float pitch, float yaw, float roll,
        int spawnCount,
        boolean storedNpcs,
        boolean manualTrigger,
        @Nonnull Collection<UUID> npcReferences
    ) {}

    @Nonnull
    public List<RosterSlot> slots() {
        return List.copyOf(slots);
    }

    public int totalKills() {
        return totalKills;
    }

    public int cycle() {
        return cycle;
    }

    @Nullable
    public Long lastInsideAt() {
        return lastInsideAt;
    }

    @Nullable
    public Long clearedSeenAt() {
        return clearedSeenAt;
    }

    @Nullable
    public UUID lastKiller() {
        return lastKiller;
    }

    public boolean refillSeen() {
        return refillSeen;
    }

    /** Notes a new spawn while the landmark is cleared. */
    private void noteSpawnWhileCleared(boolean newSpawn) {
        if (newSpawn && clearedSeenAt != null) {
            refillSeen = true;
        }
    }

    @Nullable
    public RosterSlot slot(@Nonnull UUID markerKey) {
        for (RosterSlot s : slots) {
            if (s.key().equals(markerKey)) {
                return s;
            }
        }
        return null;
    }

    @Nullable
    public RosterSlot slotOfNpc(@Nonnull UUID npc) {
        for (RosterSlot s : slots) {
            if (s.hasSpawned(npc)) {
                return s;
            }
        }
        return null;
    }

    public boolean hasMarker(@Nonnull UUID markerKey) {
        return slot(markerKey) != null;
    }

    // ---- building ----

    /**
     * Records a marker seen loaded inside the footprint: adds a slot for a marker not seen before, updates the
     * counts of a known one. Manual trigger markers never spawn on their own and are never part of a roster.
     *
     * @return whether anything saved changed
     */
    public boolean observeMarker(@Nonnull MarkerFact f) {
        if (f.manualTrigger()) {
            return false;
        }
        boolean changed = false;
        RosterSlot s = slot(f.uuid());
        if (s == null) {
            s = new RosterSlot(f.uuid(), f.markerId(), f.x(), f.y(), f.z(), f.pitch(), f.yaw(), f.roll());
            slots.add(s);
            changed = true;
        }
        s.setLoaded(true);
        if (s.removed()) {
            // A marker this roster had counted as removed is in the world after all (a restart before the removal
            // reached the disk). It stands again; the policy removes it again if it should.
            s.rewriteKey(s.key());
            changed = true;
        }
        int before = s.lastSpawnCount();
        int spawnedBefore = s.spawned().size();
        boolean wasRefill = refillSeen;
        changed |= s.observe(f.spawnCount(), f.storedNpcs(), f.npcReferences());
        noteSpawnWhileCleared((before == 0 && s.lastSpawnCount() > 0) || s.spawned().size() > spawnedBefore);
        return changed || refillSeen != wasRefill;
    }

    /**
     * One pass's markers, all at once. Known markers are matched by UUID first. A marker with an unknown UUID then
     * takes over a slot of the same marker id at the same spot (within {@link #SAME_SPOT} blocks) whose own marker is
     * not loaded: the server can bring a world generated marker back with a new UUID after a restart (seen at a real
     * outpost on three boots in a row), and that is the same guardian post, not a new one. Stacked markers that are
     * loaded together keep a slot each. The adopted slot's old NPCs that were never seen dead are counted as gone:
     * they belonged to a marker that no longer exists. Every slot not seen is marked not loaded.
     *
     * @return whether anything saved changed
     */
    public boolean observeMarkers(@Nonnull Collection<MarkerFact> facts) {
        boolean changed = false;
        Set<UUID> seen = new LinkedHashSet<>();
        List<MarkerFact> unknown = new ArrayList<>();
        for (MarkerFact f : facts) {
            if (f.manualTrigger()) {
                continue;
            }
            if (slot(f.uuid()) != null) {
                changed |= observeMarker(f);
                seen.add(f.uuid());
            } else {
                unknown.add(f);
            }
        }
        for (MarkerFact f : unknown) {
            RosterSlot adopt = null;
            for (RosterSlot s : slots) {
                if (!seen.contains(s.key()) && s.markerId().equals(f.markerId())
                    && Math.abs(s.x() - f.x()) <= SAME_SPOT && Math.abs(s.y() - f.y()) <= SAME_SPOT && Math.abs(s.z() - f.z()) <= SAME_SPOT) {
                    // A stacked marker may share an already defeated sibling's exact position.
                    // Restore the standing slot before reviving a removed one.
                    if (adopt == null || adopt.removed()) adopt = s;
                    if (!adopt.removed()) break;
                }
            }
            if (adopt != null) {
                UUID old = adopt.key();
                adopt.rewriteKey(f.uuid());
                for (UUID npc : adopt.spawned()) {
                    adopt.leave(npc);
                }
                adoptions.add(new UUID[] {old, f.uuid()});
                changed = true;
            }
            changed |= observeMarker(f);
            seen.add(f.uuid());
        }
        retainLoaded(seen);
        return changed;
    }

    /** Within this many blocks on each axis, a marker of the same id is at the same spot. */
    static final double SAME_SPOT = 0.75;

    /** In memory: (old key, new key) pairs adopted since the last {@link #takeAdoptions}. */
    private transient List<UUID[]> adoptions = new ArrayList<>();

    /** The adoptions since the last call, for the log. */
    @Nonnull
    public List<UUID[]> takeAdoptions() {
        List<UUID[]> out = adoptions;
        adoptions = new ArrayList<>();
        return out;
    }

    /** Marks every slot not in {@code loadedKeys} as not loaded (in memory only). */
    public void retainLoaded(@Nonnull Set<UUID> loadedKeys) {
        for (RosterSlot s : slots) {
            if (!loadedKeys.contains(s.key())) {
                s.setLoaded(false);
            }
        }
    }

    /** An NPC whose spawn marker reference names {@code markerKey}. Returns whether it was new to the roster. */
    public boolean attachMember(@Nonnull UUID markerKey, @Nonnull UUID npc) {
        RosterSlot s = slot(markerKey);
        if (s == null || !s.attach(npc)) {
            return false;
        }
        noteSpawnWhileCleared(true);
        return true;
    }

    /**
     * A death of an NPC this roster spawned, or of one whose marker is a roster marker. Any cause counts.
     *
     * @param killer the player who dealt the blow, or null
     * @return whether it was a new kill for this roster
     */
    public boolean recordKill(@Nonnull UUID npc, @Nullable UUID markerKey, @Nullable UUID killer) {
        RosterSlot s = slotOfNpc(npc);
        if (s == null && markerKey != null) {
            s = slot(markerKey);
        }
        if (s == null || !s.kill(npc)) {
            return false;
        }
        totalKills++;
        if (killer != null) {
            lastKiller = killer;
        }
        return true;
    }

    /** An NPC of this roster removed without dying (a despawn). Unload and storage are not this. */
    public boolean recordLeave(@Nonnull UUID npc) {
        RosterSlot s = slotOfNpc(npc);
        return s != null && s.leave(npc);
    }

    /**
     * The two pass column survey. {@code ticking} are the footprint's columns that are ticking with a player close by
     * right now. A column counts as scanned when it was so on this pass and the last.
     *
     * @return whether the saved scanned set grew
     */
    public boolean noteColumns(@Nonnull Set<Long> ticking) {
        boolean changed = false;
        for (Long c : ticking) {
            if (seenLastPass.contains(c) && scannedColumns.add(c)) {
                changed = true;
            }
        }
        seenLastPass = new LinkedHashSet<>(ticking);
        return changed;
    }

    /** Whether every column of {@code bounds} has been scanned. */
    public boolean complete(@Nonnull LandmarkBox bounds) {
        return scannedColumns.containsAll(columns(bounds));
    }

    public int scannedColumnCount() {
        return scannedColumns.size();
    }

    /** The chunk columns a world box touches, as {@link #column} keys. */
    @Nonnull
    public static List<Long> columns(@Nonnull LandmarkBox bounds) {
        List<Long> out = new ArrayList<>();
        for (int cx = Math.floorDiv(bounds.minX(), CHUNK); cx <= Math.floorDiv(bounds.maxX(), CHUNK); cx++) {
            for (int cz = Math.floorDiv(bounds.minZ(), CHUNK); cz <= Math.floorDiv(bounds.maxZ(), CHUNK); cz++) {
                out.add(column(cx, cz));
            }
        }
        return out;
    }

    public static long column(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    public static int columnX(long column) {
        return (int) (column >> 32);
    }

    public static int columnZ(long column) {
        return (int) column;
    }

    // ---- decisions ----

    /**
     * Whether every guardian is accounted for (design 7.2): at least one slot, every slot clear, and at least one kill
     * this cycle (so a roster whose only NPCs despawned does not clear itself). Completeness is checked separately.
     */
    public boolean allClear() {
        if (slots.isEmpty()) {
            return false;
        }
        boolean anyKill = false;
        for (RosterSlot s : slots) {
            if (!s.isClear()) {
                return false;
            }
            anyKill |= !s.killed().isEmpty() || s.terminallyEmpty();
        }
        return anyKill;
    }

    /** Whether any marker still holds or has spawned a living or stored guardian (a refill, for {@code Always}). */
    public boolean hasLiveGuardian() {
        for (RosterSlot s : slots) {
            if (s.removed()) {
                continue;
            }
            if (s.lastSpawnCount() > 0 || s.holding() || s.aliveOrStoredCount() > 0) {
                return true;
            }
        }
        return false;
    }

    /** Slots whose marker is still in the world (not removed by this roster). */
    @Nonnull
    public List<RosterSlot> standingSlots() {
        List<RosterSlot> out = new ArrayList<>();
        for (RosterSlot s : slots) {
            if (!s.removed()) {
                out.add(s);
            }
        }
        return out;
    }

    /** Slots whose marker this roster removed and could put back. */
    @Nonnull
    public List<RosterSlot> removedSlots() {
        List<RosterSlot> out = new ArrayList<>();
        for (RosterSlot s : slots) {
            if (s.removed()) {
                out.add(s);
            }
        }
        return out;
    }

    // ---- changes from the policy ----

    public boolean markRemoved(@Nonnull UUID markerKey) {
        RosterSlot s = slot(markerKey);
        return s != null && s.markRemoved();
    }

    /** A recreated marker: the slot takes the new marker's UUID. */
    public boolean rewriteKey(@Nonnull UUID oldKey, @Nonnull UUID newKey) {
        RosterSlot s = slot(oldKey);
        if (s == null) {
            return false;
        }
        s.rewriteKey(newKey);
        return true;
    }

    /** Starts a new clearing cycle (a refill). {@code keepLive} keeps NPCs that are still alive or stored. */
    public void resetCycle(boolean keepLive) {
        for (RosterSlot s : slots) {
            s.resetCycle(keepLive);
        }
        cycle++;
        lastInsideAt = null;
        clearedSeenAt = null;
        refillSeen = false;
        lastKiller = null;
    }

    public void setLastInsideAt(@Nullable Long gameSeconds) {
        lastInsideAt = gameSeconds;
    }

    public void setClearedSeenAt(@Nullable Long gameSeconds) {
        clearedSeenAt = gameSeconds;
    }

    // ---- JSON ----

    @Nonnull
    public JsonArray slotsJson() {
        JsonArray a = new JsonArray();
        for (RosterSlot s : slots) {
            a.add(s.toJson());
        }
        return a;
    }

    @Nonnull
    public JsonObject metaJson() {
        JsonObject o = new JsonObject();
        o.addProperty("schema", SCHEMA);
        JsonArray cols = new JsonArray();
        for (Long c : scannedColumns) {
            JsonArray xz = new JsonArray();
            xz.add(columnX(c));
            xz.add(columnZ(c));
            cols.add(xz);
        }
        o.add("scannedColumns", cols);
        o.addProperty("totalKills", totalKills);
        o.addProperty("cycle", cycle);
        if (lastInsideAt != null) {
            o.addProperty("lastInsideAt", lastInsideAt);
        }
        if (clearedSeenAt != null) {
            o.addProperty("clearedSeenAt", clearedSeenAt);
        }
        if (refillSeen) {
            o.addProperty("refillSeen", true);
        }
        return o;
    }

    /** Reads a roster back; broken rows are skipped. Null inputs give an empty roster. */
    @Nonnull
    public static LandmarkRoster fromJson(@Nullable JsonArray slotRows, @Nullable JsonObject meta) {
        LandmarkRoster r = new LandmarkRoster();
        if (slotRows != null) {
            for (JsonElement e : slotRows) {
                RosterSlot s = RosterSlot.fromJson(e);
                if (s != null && r.slot(s.key()) == null) {
                    r.slots.add(s);
                }
            }
        }
        if (meta != null) {
            try {
                if (meta.has("scannedColumns") && meta.get("scannedColumns").isJsonArray()) {
                    for (JsonElement e : meta.getAsJsonArray("scannedColumns")) {
                        if (e.isJsonArray() && e.getAsJsonArray().size() == 2) {
                            r.scannedColumns.add(column(e.getAsJsonArray().get(0).getAsInt(), e.getAsJsonArray().get(1).getAsInt()));
                        }
                    }
                }
                r.totalKills = meta.has("totalKills") ? Math.max(0, meta.get("totalKills").getAsInt()) : 0;
                r.cycle = meta.has("cycle") ? Math.max(0, meta.get("cycle").getAsInt()) : 0;
                r.lastInsideAt = meta.has("lastInsideAt") ? meta.get("lastInsideAt").getAsLong() : null;
                r.clearedSeenAt = meta.has("clearedSeenAt") ? meta.get("clearedSeenAt").getAsLong() : null;
                r.refillSeen = meta.has("refillSeen") && meta.get("refillSeen").getAsBoolean();
            } catch (RuntimeException bad) {
                // Keep what was read; the meta is rebuilt as the world is seen again.
            }
        }
        return r;
    }

    /** A deep copy through JSON (for tests and before/after comparison). */
    @Nonnull
    public LandmarkRoster copy() {
        LandmarkRoster c = fromJson(slotsJson(), metaJson());
        c.seenLastPass = new LinkedHashSet<>(seenLastPass);
        c.lastKiller = lastKiller;
        for (RosterSlot s : slots) {
            RosterSlot cs = c.slot(s.key());
            if (cs != null) {
                cs.setLoaded(s.loaded());
            }
        }
        return c;
    }
}
