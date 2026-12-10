package com.hexvane.aetherhaven.landmark.roster;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One guardian spawn marker of a landmark, keyed by the marker entity's UUID (stacked vanilla markers share a type and
 * a position, spike S8, so neither identifies a slot). A marker this mod removes and recreates gets a new UUID: the
 * key is rewritten and the old one kept in {@link #formerKeys()}.
 *
 * <p>Holds the mod's own counts: which NPCs the marker spawned this cycle, which of them died (any death counts,
 * design 7.4) and which left without dying (a despawn). Also the marker's id, exact position and rotation, so a removed
 * marker can be put back.
 */
public final class RosterSlot {
    private UUID key;
    private final List<UUID> formerKeys = new ArrayList<>();
    private final String markerId;
    private double x;
    private double y;
    private double z;
    private float pitch;
    private float yaw;
    private float roll;
    /** This mod removed the marker (landmark cleared); its data stays for recreation. */
    private boolean removed;
    /** The marker has spawned at least once this cycle, as far as the mod has seen. */
    private boolean spawnedOnce;
    /** Native validation permanently rejected this empty post. Unloading or despawning cannot set this. */
    private boolean validationFailed;

    boolean terminallyEmpty() {
        return validationFailed && lastSpawnCount == 0 && !holding && aliveOrStoredCount() == 0;
    }

    void noteValidationFailure() {
        if (lastSpawnCount == 0 && !holding && aliveOrStoredCount() == 0) validationFailed = true;
    }

    /** The marker's spawn count when last seen loaded. */
    private int lastSpawnCount;
    /** The marker held stored NPCs (deactivated by distance) when last seen loaded. */
    private boolean holding;
    private final Set<UUID> spawned = new LinkedHashSet<>();
    private final Set<UUID> killed = new LinkedHashSet<>();
    private final Set<UUID> gone = new LinkedHashSet<>();
    /** Every kill at this slot over the landmark's life. */
    private int lifetimeKills;
    /** In memory only: whether the marker entity is loaded right now. */
    private transient boolean loaded;

    public RosterSlot(@Nonnull UUID key, @Nonnull String markerId, double x, double y, double z, float pitch, float yaw, float roll) {
        this.key = key;
        this.markerId = markerId;
        setPose(x, y, z, pitch, yaw, roll);
    }

    void setPose(double x, double y, double z, float pitch, float yaw, float roll) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.pitch = pitch;
        this.yaw = yaw;
        this.roll = roll;
    }

    @Nonnull
    public UUID key() {
        return key;
    }

    @Nonnull
    public List<UUID> formerKeys() {
        return List.copyOf(formerKeys);
    }

    @Nonnull
    public String markerId() {
        return markerId;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public float pitch() {
        return pitch;
    }

    public float yaw() {
        return yaw;
    }

    public float roll() {
        return roll;
    }

    public boolean removed() {
        return removed;
    }

    public boolean spawnedOnce() {
        return spawnedOnce;
    }

    public int lastSpawnCount() {
        return lastSpawnCount;
    }

    public boolean holding() {
        return holding;
    }

    public boolean loaded() {
        return loaded;
    }

    @Nonnull
    public Set<UUID> spawned() {
        return Set.copyOf(spawned);
    }

    @Nonnull
    public Set<UUID> killed() {
        return Set.copyOf(killed);
    }

    @Nonnull
    public Set<UUID> gone() {
        return Set.copyOf(gone);
    }

    public int lifetimeKills() {
        return lifetimeKills;
    }

    /** NPCs spawned this cycle that have neither died nor left. */
    public int aliveOrStoredCount() {
        int n = 0;
        for (UUID u : spawned) {
            if (!killed.contains(u) && !gone.contains(u)) {
                n++;
            }
        }
        return n;
    }

    public boolean hasSpawned(@Nonnull UUID npc) {
        return spawned.contains(npc);
    }

    /**
     * Whether this slot holds no guardian (design 7.2): it has spawned at least once, every NPC it spawned is dead or
     * gone, and its marker holds no live or stored NPC (spawn count 0). A slot whose marker this mod removed has no
     * marker left, so only its NPCs count.
     */
    public boolean isClear() {
        boolean accounted = aliveOrStoredCount() == 0;
        if (removed) {
            return accounted;
        }
        return (spawnedOnce || validationFailed) && accounted && lastSpawnCount == 0 && !holding;
    }

    // ---- changes (package: only LandmarkRoster changes slots) ----

    void setLoaded(boolean loaded) {
        this.loaded = loaded;
    }

    /** Records what the loaded marker shows now. Returns whether anything saved changed. */
    boolean observe(int spawnCount, boolean storedNpcs, @Nonnull Collection<UUID> npcReferences) {
        boolean changed = false;
        int count = Math.max(0, spawnCount);
        if (validationFailed && (count > 0 || storedNpcs || !npcReferences.isEmpty())) {
            validationFailed = false;
            changed = true;
        }
        if (count != lastSpawnCount) {
            lastSpawnCount = count;
            changed = true;
        }
        if (storedNpcs != holding) {
            holding = storedNpcs;
            changed = true;
        }
        if ((count > 0 || storedNpcs) && !spawnedOnce) {
            spawnedOnce = true;
            changed = true;
        }
        for (UUID npc : npcReferences) {
            changed |= attach(npc);
        }
        if (count == 0 && !storedNpcs) {
            // The marker holds nobody: anyone it spawned that is not counted dead left without a death the mod saw
            // (a despawn, or a death while the mod was not listening). A later death report still turns it into a kill.
            for (UUID npc : spawned) {
                if (!killed.contains(npc) && gone.add(npc)) {
                    changed = true;
                }
            }
        }
        return changed;
    }

    boolean attach(@Nonnull UUID npc) {
        if (killed.contains(npc) || gone.contains(npc)) {
            return false;
        }
        validationFailed = false;
        boolean changed = spawned.add(npc);
        if (!spawnedOnce) {
            spawnedOnce = true;
            changed = true;
        }
        return changed;
    }

    /** Counts a death. Returns true when it was not counted before. */
    boolean kill(@Nonnull UUID npc) {
        spawned.add(npc);
        gone.remove(npc);
        spawnedOnce = true;
        if (killed.add(npc)) {
            lifetimeKills++;
            return true;
        }
        return false;
    }

    boolean leave(@Nonnull UUID npc) {
        if (!spawned.contains(npc) || killed.contains(npc)) {
            return false;
        }
        return gone.add(npc);
    }

    boolean markRemoved() {
        if (removed) {
            return false;
        }
        removed = true;
        lastSpawnCount = 0;
        holding = false;
        loaded = false;
        return true;
    }

    void rewriteKey(@Nonnull UUID newKey) {
        if (!newKey.equals(key)) {
            formerKeys.add(key);
            key = newKey;
        }
        removed = false;
        validationFailed = false;
    }

    /** A new cycle. With {@code keepLive}, NPCs still alive or stored stay as this cycle's spawns. */
    void resetCycle(boolean keepLive) {
        validationFailed = false;
        Set<UUID> live = new LinkedHashSet<>();
        if (keepLive) {
            for (UUID u : spawned) {
                if (!killed.contains(u) && !gone.contains(u)) {
                    live.add(u);
                }
            }
        }
        spawned.clear();
        killed.clear();
        gone.clear();
        spawned.addAll(live);
        spawnedOnce = !live.isEmpty() || (keepLive && (lastSpawnCount > 0 || holding));
        if (!keepLive) {
            lastSpawnCount = 0;
            holding = false;
        }
    }

    // ---- JSON ----

    @Nonnull
    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("key", key.toString());
        if (!formerKeys.isEmpty()) {
            o.add("formerKeys", uuids(formerKeys));
        }
        o.addProperty("marker", markerId);
        JsonArray pos = new JsonArray();
        pos.add(x);
        pos.add(y);
        pos.add(z);
        o.add("pos", pos);
        JsonArray rot = new JsonArray();
        rot.add(pitch);
        rot.add(yaw);
        rot.add(roll);
        o.add("rot", rot);
        o.addProperty("removed", removed);
        if (validationFailed) o.addProperty("validationFailed", true);
        o.addProperty("spawnedOnce", spawnedOnce);
        o.addProperty("spawnCount", lastSpawnCount);
        o.addProperty("holding", holding);
        o.add("spawned", uuids(spawned));
        o.add("killed", uuids(killed));
        o.add("gone", uuids(gone));
        o.addProperty("lifetimeKills", lifetimeKills);
        return o;
    }

    /** A slot read back, or null for a row too broken to use. */
    @Nullable
    static RosterSlot fromJson(@Nonnull JsonElement e) {
        if (!e.isJsonObject()) {
            return null;
        }
        JsonObject o = e.getAsJsonObject();
        UUID key = uuid(o.get("key"));
        String marker = string(o.get("marker"));
        JsonArray pos = o.has("pos") && o.get("pos").isJsonArray() ? o.getAsJsonArray("pos") : null;
        if (key == null || marker == null || pos == null || pos.size() != 3) {
            return null;
        }
        try {
            JsonArray rot = o.has("rot") && o.get("rot").isJsonArray() ? o.getAsJsonArray("rot") : null;
            RosterSlot s = new RosterSlot(key, marker, pos.get(0).getAsDouble(), pos.get(1).getAsDouble(), pos.get(2).getAsDouble(),
                rot != null && rot.size() == 3 ? rot.get(0).getAsFloat() : 0f,
                rot != null && rot.size() == 3 ? rot.get(1).getAsFloat() : 0f,
                rot != null && rot.size() == 3 ? rot.get(2).getAsFloat() : 0f);
            readUuids(o.get("formerKeys"), s.formerKeys);
            s.removed = bool(o.get("removed"));
            s.validationFailed = bool(o.get("validationFailed"));
            s.spawnedOnce = bool(o.get("spawnedOnce"));
            s.lastSpawnCount = o.has("spawnCount") ? Math.max(0, o.get("spawnCount").getAsInt()) : 0;
            s.holding = bool(o.get("holding"));
            readUuids(o.get("spawned"), s.spawned);
            readUuids(o.get("killed"), s.killed);
            readUuids(o.get("gone"), s.gone);
            s.lifetimeKills = o.has("lifetimeKills") ? Math.max(0, o.get("lifetimeKills").getAsInt()) : s.killed.size();
            return s;
        } catch (RuntimeException bad) {
            return null;
        }
    }

    @Nonnull
    private static JsonArray uuids(@Nonnull Collection<UUID> ids) {
        JsonArray a = new JsonArray();
        for (UUID u : ids) {
            a.add(u.toString());
        }
        return a;
    }

    private static void readUuids(@Nullable JsonElement e, @Nonnull Collection<UUID> into) {
        if (e == null || !e.isJsonArray()) {
            return;
        }
        for (JsonElement x : e.getAsJsonArray()) {
            UUID u = uuid(x);
            if (u != null) {
                into.add(u);
            }
        }
    }

    @Nullable
    static UUID uuid(@Nullable JsonElement e) {
        String s = string(e);
        if (s == null) {
            return null;
        }
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    @Nullable
    private static String string(@Nullable JsonElement e) {
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static boolean bool(@Nullable JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }
}
