package com.hexvane.aetherhaven.posting;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.entity.EntityPresenceUtil.EntityPresence;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownWorldFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A small stand-in for the running game, for {@link PostingReconciler}: entities that sit in loaded or unloaded
 * terrain, players, a town file that is only on "disk" once {@link #landSave()} runs, and a restart that keeps the
 * entities and re-reads the town from that disk.
 */
final class FakePostingWorld implements PostingReconciler.Env {
    static final double[] TOWN_SPOT = {0.0, 64.0, 0.0};

    static final class Ent {
        final String key;
        final double x;
        final double y;
        final double z;

        Ent(String key, double x, double y, double z) {
            this.key = key;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    TownRecord town;
    long now = 1_000_000L;
    final Map<UUID, Ent> entities = new LinkedHashMap<>();
    final List<double[]> players = new ArrayList<>();
    /** Loaded terrain: {x, z, radius}. */
    final List<double[]> loaded = new ArrayList<>();
    /** The town's own records of which entity each NPC is: saved with the town. */
    Map<String, UUID> records = new HashMap<>();
    final Set<UUID> dead = new HashSet<>();
    final Map<String, double[]> outposts = new HashMap<>();
    final List<String> events = new ArrayList<>();
    final PostingLedger ledger = new PostingLedger();
    boolean spawnFails;

    private long snapshotSeq;
    private long landedSeq;
    boolean saveRequested;
    private byte[] disk;
    private Map<String, UUID> diskRecords = new HashMap<>();

    FakePostingWorld() {
        town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), "default", 0, 64, 0, 1, 4, 1_700_000_000_000L);
        landSave();
    }

    // ---- building the scene ----

    UUID addNpc(String key, double x, double z) {
        UUID id = UUID.randomUUID();
        entities.put(id, new Ent(key, x, 64.0, z));
        records.put(key, id);
        return id;
    }

    void load(double x, double z) {
        loaded.add(new double[] {x, z, 100.0});
    }

    void unloadAll() {
        loaded.clear();
    }

    void playerAt(double x, double z) {
        players.add(new double[] {x, 64.0, z});
    }

    void noPlayers() {
        players.clear();
    }

    boolean isLoaded(double x, double z) {
        for (double[] area : loaded) {
            double dx = x - area[0];
            double dz = z - area[1];
            if (dx * dx + dz * dz <= area[2] * area[2]) {
                return true;
            }
        }
        return false;
    }

    /** How many entities of this NPC exist anywhere, loaded or not. */
    int copies(String key) {
        int n = 0;
        for (Ent e : entities.values()) {
            if (e.key.equals(key)) {
                n++;
            }
        }
        return n;
    }

    int copiesNear(String key, double x, double z, double radius) {
        int n = 0;
        for (Ent e : entities.values()) {
            double dx = e.x - x;
            double dz = e.z - z;
            if (e.key.equals(key) && dx * dx + dz * dz <= radius * radius) {
                n++;
            }
        }
        return n;
    }

    int count(String eventPrefix) {
        int n = 0;
        for (String e : events) {
            if (e.startsWith(eventPrefix)) {
                n++;
            }
        }
        return n;
    }

    void tick() {
        PostingReconciler.tick(this, List.of(town));
    }

    /** The pending town save reaches disk. */
    void landSave() {
        snapshotSeq++;
        disk = TownWorldFile.toJsonBytes(List.of(town));
        diskRecords = new HashMap<>(records);
        landedSeq = snapshotSeq;
        saveRequested = false;
    }

    String diskJson() {
        return new String(disk, StandardCharsets.UTF_8);
    }

    /** The server stops and starts: entities stay where their chunks saved them, the town is whatever was on disk. */
    void restart() {
        TownWorldFile file = new Gson().fromJson(diskJson(), TownWorldFile.class);
        town = file.getTowns().get(0);
        records = new HashMap<>(diskRecords);
        saveRequested = false;
        ledger.rebuild(List.of(town));
    }

    // ---- Env ----

    @Override
    public long nowMs() {
        return now;
    }

    @Override
    public long gameTimeMs() {
        return 42L;
    }

    @Override
    public PostingReconciler.PlaceStatus place(TownRecord t, NpcPosting posting, PostingPlace place, double radius) {
        double[] at;
        switch (place.kind()) {
            case TOWN -> at = TOWN_SPOT;
            case POINT -> at = new double[] {place.x(), place.y(), place.z()};
            case OUTPOST -> at = outposts.get(place.id());
            default -> at = null;
        }
        if (at == null) {
            return PostingReconciler.PlaceStatus.UNKNOWN;
        }
        boolean isLoaded = isLoaded(at[0], at[2]);
        return new PostingReconciler.PlaceStatus(
            true, at[0], at[1], at[2], isLoaded, isLoaded && playerWithin(at[0], at[1], at[2], radius));
    }

    @Override
    public EntityPresence presence(UUID entityUuid) {
        Ent e = entities.get(entityUuid);
        return e != null && isLoaded(e.x, e.z) ? EntityPresence.LOADED_LIVE : EntityPresence.UNKNOWN_UNLOADED;
    }

    @Override
    public double[] positionOf(UUID entityUuid) {
        Ent e = entities.get(entityUuid);
        return e != null && isLoaded(e.x, e.z) ? new double[] {e.x, e.y, e.z} : null;
    }

    @Override
    public boolean playerWithin(double x, double y, double z, double radius) {
        for (double[] p : players) {
            double dx = p[0] - x;
            double dz = p[2] - z;
            if (dx * dx + dz * dz <= radius * radius) {
                return true;
            }
        }
        return false;
    }

    @Override
    public List<PostingReconciler.LiveCopy> liveCopies(TownRecord t, String npcKey) {
        List<PostingReconciler.LiveCopy> out = new ArrayList<>();
        for (Map.Entry<UUID, Ent> e : entities.entrySet()) {
            Ent ent = e.getValue();
            if (ent.key.equalsIgnoreCase(npcKey) && isLoaded(ent.x, ent.z)) {
                out.add(new PostingReconciler.LiveCopy(e.getKey(), ent.x, ent.y, ent.z));
            }
        }
        return out;
    }

    @Override
    public UUID currentEntityUuid(TownRecord t, String npcKey) {
        return records.get(npcKey);
    }

    @Override
    public boolean canMake(TownRecord t, String npcKey) {
        return records.containsKey(npcKey);
    }

    @Override
    public boolean isConfirmedDead(TownRecord t, UUID entityUuid) {
        return dead.contains(entityUuid);
    }

    @Override
    public UUID spawn(TownRecord t, NpcPosting posting, double x, double y, double z) {
        if (spawnFails) {
            events.add("spawn-failed " + posting.getNpcKey());
            return null;
        }
        if (posting.getAwaitingSaveSeq() != null) {
            throw new AssertionError("an entity was made before the posting was on disk");
        }
        UUID id = UUID.randomUUID();
        entities.put(id, new Ent(posting.getNpcKey(), x, y, z));
        records.put(posting.getNpcKey(), id);
        events.add("spawn " + posting.getNpcKey() + " at " + (long) x + "," + (long) z);
        return id;
    }

    @Override
    public void adopt(TownRecord t, NpcPosting posting, UUID adopted) {
        records.put(posting.getNpcKey(), adopted);
        events.add("adopt " + adopted);
    }

    @Override
    public void remove(TownRecord t, String npcKey, UUID entityUuid, String reason) {
        NpcPosting posting = t.findPosting(npcKey);
        if (posting != null && posting.getAwaitingSaveSeq() != null) {
            throw new AssertionError("an entity was removed before the posting was on disk");
        }
        entities.remove(entityUuid);
        events.add("remove " + entityUuid + " " + reason);
    }

    @Override
    public void burst(TownRecord t, double x, double y, double z) {
        events.add("burst " + (long) x + "," + (long) z);
    }

    @Override
    public void markSuperseded(TownRecord t, UUID entityUuid) {
        t.markEntityUuidSuperseded(entityUuid);
    }

    @Override
    public long saveSeq(TownRecord t) {
        return snapshotSeq;
    }

    @Override
    public boolean saveLanded(TownRecord t, long seqAtChange) {
        return landedSeq > seqAtChange;
    }

    @Override
    public void requestImmediateSave(TownRecord t) {
        saveRequested = true;
    }

    @Override
    public void changed(TownRecord t) {
        ledger.rebuild(List.of(t));
    }
}
