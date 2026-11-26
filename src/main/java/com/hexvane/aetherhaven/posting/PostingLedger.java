package com.hexvane.aetherhaven.posting;

import com.hexvane.aetherhaven.town.TownRecord;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One world's postings, across all its towns, as an immutable index that any thread may read.
 *
 * <p>The postings themselves are saved on each town and only changed on the world thread. After every change the
 * world thread calls {@link #rebuild}, which swaps in a new index. Readers (the guards in tick systems, some of
 * which run on worker threads) see either the old index or the new one, never a half built one, and never touch a
 * {@link NpcPosting} that is being edited: the index holds copies.
 */
public final class PostingLedger {
    /** How far from its place a posted NPC may be teleported, and how far a copy may stand and still be "there". */
    public static final double PLACE_RADIUS = 64.0;

    /** A read-only view of one posting at the time of the last {@link #rebuild}. */
    public static final class Entry {
        @Nonnull
        private final UUID townId;
        @Nonnull
        private final NpcPosting posting;
        @Nullable
        private final PostingPlace place;
        @Nullable
        private final UUID entityUuid;

        Entry(@Nonnull UUID townId, @Nonnull NpcPosting copy) {
            this.townId = townId;
            this.posting = copy;
            this.place = copy.getPlace();
            this.entityUuid = copy.getEntityUuid();
        }

        @Nonnull
        public UUID townId() {
            return townId;
        }

        @Nonnull
        public String npcKey() {
            return posting.getNpcKey();
        }

        /** Null when the saved place is of a kind this build does not know. */
        @Nullable
        public PostingPlace place() {
            return place;
        }

        @Nullable
        public UUID entityUuid() {
            return entityUuid;
        }

        public boolean inTransit() {
            return posting.inTransit();
        }

        /** False while the change that tombstoned the old copy has not reached disk yet. */
        public boolean armed() {
            return posting.isArmed();
        }

        /** True when this posting leaves the NPC to the town's own systems: in town and not on the move. */
        public boolean settledInTown() {
            return place != null && place.isTown() && !posting.inTransit();
        }

        /** A detached copy of the posting. */
        @Nonnull
        public NpcPosting posting() {
            return posting.copy();
        }
    }

    /** Why the sanitiser may remove an entity. */
    public record Removal(@Nonnull String npcKey, @Nonnull UUID entityUuid, @Nonnull String reason) {}

    private static final class Index {
        final Map<UUID, Entry> byCanonical = new HashMap<>();
        final Map<UUID, Entry> byTombstone = new HashMap<>();
        final Map<String, Entry> byTownKey = new HashMap<>();
        final Map<String, List<Entry>> byKey = new HashMap<>();
        final List<Entry> all = new ArrayList<>();
        boolean anyTransit;
    }

    private static final Index EMPTY = new Index();

    private volatile Index index = EMPTY;
    /** Last resolved position of each posting's place, by town and key. Written by the reconciler. */
    private final ConcurrentHashMap<String, double[]> anchors = new ConcurrentHashMap<>();

    /** Replaces the index from the towns' saved postings. World thread only. */
    public void rebuild(@Nonnull Collection<TownRecord> towns) {
        Index next = new Index();
        for (TownRecord town : towns) {
            Map<String, NpcPosting> postings = town.getPostingsOrNull();
            if (postings == null || postings.isEmpty()) {
                continue;
            }
            UUID townId = town.getTownId();
            if (townId == null) {
                continue;
            }
            for (NpcPosting live : postings.values()) {
                if (live == null || live.getNpcKey().isBlank()) {
                    continue;
                }
                Entry entry = new Entry(townId, live.copy());
                next.all.add(entry);
                String norm = Postings.normalizeKey(entry.npcKey());
                next.byTownKey.put(townKey(townId, norm), entry);
                next.byKey.computeIfAbsent(norm, k -> new ArrayList<>()).add(entry);
                if (entry.entityUuid() != null) {
                    next.byCanonical.put(entry.entityUuid(), entry);
                }
                for (UUID tombstone : live.getTombstones()) {
                    next.byTombstone.put(tombstone, entry);
                }
                if (entry.inTransit()) {
                    next.anyTransit = true;
                }
            }
        }
        if (next.all.isEmpty()) {
            index = EMPTY;
            anchors.clear();
            return;
        }
        anchors.keySet().removeIf(k -> !next.byTownKey.containsKey(k));
        index = next;
    }

    public boolean isEmpty() {
        return index.all.isEmpty();
    }

    /** True while any posting is mid move, so the reconciler should look more often. */
    public boolean anyTransit() {
        return index.anyTransit;
    }

    @Nonnull
    public List<Entry> entries() {
        return List.copyOf(index.all);
    }

    @Nullable
    public Entry entry(@Nonnull UUID townId, @Nonnull String npcKey) {
        return index.byTownKey.get(townKey(townId, Postings.normalizeKey(npcKey)));
    }

    /** Every town's posting for this key. More than one only when several towns in the world share the key. */
    @Nonnull
    public List<Entry> entries(@Nonnull String npcKey) {
        List<Entry> list = index.byKey.get(Postings.normalizeKey(npcKey));
        return list == null ? List.of() : List.copyOf(list);
    }

    /** The posting that names this entity as its canonical copy, or null. */
    @Nullable
    public Entry entryForCanonical(@Nonnull UUID entityUuid) {
        return index.byCanonical.get(entityUuid);
    }

    /** The posting that lists this entity as superseded, or null. */
    @Nullable
    public Entry entryForTombstone(@Nonnull UUID entityUuid) {
        return index.byTombstone.get(entityUuid);
    }

    /**
     * May a system act on this entity at all? False for a superseded copy (from the moment the posting is written,
     * before it is removed) and for a canonical copy that is mid move. True for anything no posting mentions.
     */
    public boolean mayActOn(@Nonnull UUID entityUuid) {
        Index i = index;
        if (i.all.isEmpty()) {
            return true;
        }
        if (i.byTombstone.containsKey(entityUuid)) {
            return false;
        }
        Entry e = i.byCanonical.get(entityUuid);
        return e == null || !e.inTransit();
    }

    /** May one of the town's own systems (autonomy, work, schedules, recovery) act on this entity? */
    public boolean townMayActOn(@Nonnull UUID entityUuid) {
        Index i = index;
        if (i.all.isEmpty()) {
            return true;
        }
        if (i.byTombstone.containsKey(entityUuid)) {
            return false;
        }
        Entry e = i.byCanonical.get(entityUuid);
        return e == null || e.settledInTown();
    }

    /**
     * Does this NPC of this town belong at {@code place} right now? With no posting it belongs in town. While a move
     * is under way it belongs nowhere, so that neither the old place's systems nor the new one's make a second copy.
     */
    public boolean belongsHere(@Nonnull UUID townId, @Nonnull String npcKey, @Nonnull PostingPlace place) {
        Index i = index;
        if (i.all.isEmpty()) {
            return place.isTown();
        }
        Entry e = i.byTownKey.get(townKey(townId, Postings.normalizeKey(npcKey)));
        if (e == null) {
            return place.isTown();
        }
        return !e.inTransit() && place.equals(e.place());
    }

    /**
     * The same question without a town. Exact when the key is posted by at most one town in this world. When several
     * towns post the same key the answer is true if any of them puts the NPC at {@code place}; a caller that knows
     * its town must use {@link #belongsHere(UUID, String, PostingPlace)}.
     */
    public boolean belongsHere(@Nonnull String npcKey, @Nonnull PostingPlace place) {
        Index i = index;
        if (i.all.isEmpty()) {
            return place.isTown();
        }
        List<Entry> list = i.byKey.get(Postings.normalizeKey(npcKey));
        if (list == null || list.isEmpty()) {
            return place.isTown();
        }
        for (Entry e : list) {
            if (!e.inTransit() && place.equals(e.place())) {
                return true;
            }
        }
        return false;
    }

    /**
     * May this entity be teleported to a target? An unposted NPC, or one settled in town: yes, as before. A posted
     * one: only to a target within {@link #PLACE_RADIUS} of its place, and not at all while its place is unknown.
     */
    public boolean mayTeleportTo(@Nonnull UUID entityUuid, double x, double z) {
        Index i = index;
        if (i.all.isEmpty()) {
            return true;
        }
        if (i.byTombstone.containsKey(entityUuid)) {
            return false;
        }
        Entry e = i.byCanonical.get(entityUuid);
        if (e == null || e.settledInTown()) {
            return true;
        }
        if (e.inTransit()) {
            return false;
        }
        double[] anchor = anchors.get(townKey(e.townId(), Postings.normalizeKey(e.npcKey())));
        if (anchor == null) {
            return false;
        }
        double dx = x - anchor[0];
        double dz = z - anchor[2];
        return dx * dx + dz * dz <= PLACE_RADIUS * PLACE_RADIUS;
    }

    /**
     * The chunk-load and tick check for one loaded townsfolk, villager or guard entity. Returns a removal only when:
     *
     * <ol>
     *   <li>its UUID is a saved tombstone, exactly, and the change that tombstoned it is on disk; or
     *   <li>its own posting is on disk, is not in town, names a different canonical UUID, and the entity is
     *       positively somewhere else: more than {@link #PLACE_RADIUS} from the place when the place is known,
     *       otherwise standing inside its town's territory.
     * </ol>
     *
     * Anything else, including every entity of an NPC with no posting, is kept.
     */
    @Nullable
    public Removal sanitize(
        @Nonnull UUID townId,
        @Nullable String npcKey,
        @Nonnull UUID entityUuid,
        double x,
        double z,
        boolean insideTownTerritory
    ) {
        Index i = index;
        if (i.all.isEmpty()) {
            return null;
        }
        Entry tomb = i.byTombstone.get(entityUuid);
        if (tomb != null) {
            return tomb.armed() ? new Removal(tomb.npcKey(), entityUuid, "tombstone") : null;
        }
        if (npcKey == null || npcKey.isBlank()) {
            return null;
        }
        Entry e = i.byTownKey.get(townKey(townId, Postings.normalizeKey(npcKey)));
        if (e == null || !e.armed() || e.inTransit()) {
            return null;
        }
        PostingPlace place = e.place();
        UUID canonical = e.entityUuid();
        if (place == null || place.isTown() || canonical == null || canonical.equals(entityUuid)) {
            return null;
        }
        double[] anchor = anchors.get(townKey(townId, Postings.normalizeKey(npcKey)));
        boolean elsewhere;
        if (anchor != null) {
            double dx = x - anchor[0];
            double dz = z - anchor[2];
            elsewhere = dx * dx + dz * dz > PLACE_RADIUS * PLACE_RADIUS;
        } else {
            elsewhere = insideTownTerritory;
        }
        if (!elsewhere) {
            return null;
        }
        return new Removal(e.npcKey(), entityUuid, "posted_elsewhere(place=" + place + ",canonical=" + canonical + ")");
    }

    /** Records where a posting's place is, once the reconciler has resolved it. Any thread. */
    public void setAnchor(@Nonnull UUID townId, @Nonnull String npcKey, double x, double y, double z) {
        anchors.put(townKey(townId, Postings.normalizeKey(npcKey)), new double[] {x, y, z});
    }

    @Nullable
    public double[] anchor(@Nonnull UUID townId, @Nonnull String npcKey) {
        double[] a = anchors.get(townKey(townId, Postings.normalizeKey(npcKey)));
        return a == null ? null : a.clone();
    }

    @Nonnull
    private static String townKey(@Nonnull UUID townId, @Nonnull String normalizedKey) {
        return townId + "|" + normalizedKey;
    }
}
