package com.hexvane.aetherhaven.posting;

import com.hexvane.aetherhaven.entity.EntityPresenceUtil.EntityPresence;
import com.hexvane.aetherhaven.town.TownRecord;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The one place that makes and removes posted NPCs.
 *
 * <p>This class holds the decisions only. Everything it needs from the running game (is this entity loaded, is the
 * place loaded, spawn, remove, has the save landed) comes through {@link Env}, so each row of the assignment table
 * can be tested without a server. {@link PostingEngine} is the real {@link Env}.
 *
 * <p><b>The order that keeps an NPC from being lost or doubled.</b>
 * <ol>
 *   <li>{@link #assign} writes the posting: new place, the old entity UUID moved to the tombstones, no canonical
 *       entity, transit {@code REMOVING}. It asks for an immediate town save and touches no entity.
 *   <li>{@link #tick} waits until that save is on disk. Only then is the old copy removed (if it is loaded; if not,
 *       its saved tombstone removes it whenever its chunk loads) and the transit becomes {@code ARRIVING}.
 *   <li>When the new place is loaded with a player within {@link #MAKE_RADIUS}, the NPC is made there, its records
 *       are moved to the new UUID, and the result is saved at once.
 * </ol>
 * A stop at any point leaves a state that one of these steps picks up again after the next start: the transit step
 * is saved, and a copy made but not yet recorded is adopted rather than made twice.
 *
 * <p>Unloaded is unknown, never absent. An entity is made only at a loaded place with a player near, and only while
 * the posting names no canonical entity; a canonical entity that cannot be seen is first retired to the tombstones,
 * and that is saved, before another is made.
 */
public final class PostingReconciler {
    /** A posted NPC is made only with a player this close to its place. The rescue camp's arrival radius. */
    public static final double MAKE_RADIUS = 40.0;
    /** The vanish burst plays only with a player this close. */
    public static final double BURST_RADIUS = 32.0;
    /** A loaded copy this close to the place, when the posting names no canonical entity, is adopted. */
    public static final double ADOPT_RADIUS = 24.0;
    /** How long a canonical entity may be out of sight at a loaded, visited place before it is replaced. */
    public static final long UNSEEN_GRACE_MS = 8_000L;
    /** Wait after a failed spawn before trying again. */
    public static final long SPAWN_RETRY_MS = 5_000L;

    /** Where a place is and whether an NPC may be made there now. */
    public record PlaceStatus(boolean found, double x, double y, double z, boolean loaded, boolean playerNear) {
        public static final PlaceStatus UNKNOWN = new PlaceStatus(false, 0.0, 0.0, 0.0, false, false);
    }

    /** A loaded entity of this town and key. */
    public record LiveCopy(@Nonnull UUID uuid, double x, double y, double z) {}

    public enum AssignResult {
        /** The posting was written; the move is under way. */
        OK,
        /** The NPC is already posted there. */
        UNCHANGED,
        /** The town has no such NPC, or nothing is saved that it could be made again from. */
        UNKNOWN_NPC,
        /** The key is malformed, is a core villager (not posted in this stage), or its saved place is unreadable. */
        UNSUPPORTED
    }

    /** What the reconciler needs from the running game. World thread only. */
    public interface Env {
        long nowMs();

        /** Game time, epoch milliseconds. */
        long gameTimeMs();

        /** Resolves a place. {@code playerNear} is measured with {@code radius}. Unresolvable is {@code UNKNOWN}. */
        @Nonnull
        PlaceStatus place(@Nonnull TownRecord town, @Nonnull NpcPosting posting, @Nonnull PostingPlace place, double radius);

        @Nonnull
        EntityPresence presence(@Nonnull UUID entityUuid);

        /** Position of a loaded entity, or null. */
        @Nullable
        double[] positionOf(@Nonnull UUID entityUuid);

        boolean playerWithin(double x, double y, double z, double radius);

        /** Every loaded entity of this town with this key. */
        @Nonnull
        List<LiveCopy> liveCopies(@Nonnull TownRecord town, @Nonnull String npcKey);

        /** The entity the town's own records name for this NPC, or null when the town has no such NPC. */
        @Nullable
        UUID currentEntityUuid(@Nonnull TownRecord town, @Nonnull String npcKey);

        /** True when enough is saved about this NPC to make its entity again. */
        boolean canMake(@Nonnull TownRecord town, @Nonnull String npcKey);

        /** True when the town has recorded this entity's death; such an NPC is revived, never quietly remade. */
        boolean isConfirmedDead(@Nonnull TownRecord town, @Nonnull UUID entityUuid);

        /**
         * Makes the entity at a position and moves the town's records from {@link NpcPosting#lastTombstone()} to the
         * new UUID.
         *
         * @return the new entity UUID, or null when it could not be made
         */
        @Nullable
        UUID spawn(@Nonnull TownRecord town, @Nonnull NpcPosting posting, double x, double y, double z);

        /** Moves the town's records from {@link NpcPosting#lastTombstone()} to an entity that already exists. */
        void adopt(@Nonnull TownRecord town, @Nonnull NpcPosting posting, @Nonnull UUID adopted);

        /** Removes a loaded entity and logs it with key, UUID and reason. */
        void remove(@Nonnull TownRecord town, @Nonnull String npcKey, @Nonnull UUID entityUuid, @Nonnull String reason);

        void burst(@Nonnull TownRecord town, double x, double y, double z);

        /** Feeds the town's in-memory list of superseded UUIDs, which older code reads. */
        void markSuperseded(@Nonnull TownRecord town, @Nonnull UUID entityUuid);

        /** The town save counter now. A change made now is on disk once {@link #saveLanded} is true for it. */
        long saveSeq(@Nonnull TownRecord town);

        boolean saveLanded(@Nonnull TownRecord town, long seqAtChange);

        void requestImmediateSave(@Nonnull TownRecord town);

        /** A posting of this town changed: mark the town for saving and rebuild the index. */
        void changed(@Nonnull TownRecord town);
    }

    private PostingReconciler() {}

    /**
     * Step 1 of a move: write the posting and ask for it to be saved. No entity is touched here.
     *
     * <p>Posting an NPC back to {@link PostingPlace#TOWN} is the same sequence in the other direction.
     */
    @Nonnull
    public static AssignResult assign(
        @Nonnull Env env,
        @Nonnull TownRecord town,
        @Nonnull String npcKey,
        @Nonnull PostingPlace to,
        @Nonnull PostingDuty duty
    ) {
        String kind = Postings.kindOf(npcKey);
        if (duty == PostingDuty.REPAIR_CREW && com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity.isKweebec(Postings.idOf(npcKey))) return AssignResult.UNSUPPORTED;
        if (kind == null || Postings.idOf(npcKey).isEmpty() || Postings.KIND_VILLAGER.equals(kind)) {
            return AssignResult.UNSUPPORTED;
        }
        NpcPosting p = town.findPosting(npcKey);
        PostingPlace from = p == null ? PostingPlace.TOWN : p.getPlace();
        if (from == null) {
            return AssignResult.UNSUPPORTED;
        }
        if (p != null && !p.inTransit() && to.equals(from)) {
            if (p.getDuty() != duty) {
                p.setDuty(duty);
                env.changed(town);
            }
            return AssignResult.UNCHANGED;
        }
        if (p == null && to.isTown()) {
            return AssignResult.UNCHANGED;
        }
        UUID old = p != null ? p.getEntityUuid() : null;
        if (old == null && from.isTown() && (p == null || !p.inTransit())) {
            old = env.currentEntityUuid(town, npcKey);
        }
        if ((p == null && old == null) || !env.canMake(town, npcKey)) {
            return AssignResult.UNKNOWN_NPC;
        }
        if (p == null) {
            p = new NpcPosting(npcKey.trim(), to, duty, env.gameTimeMs());
            town.getOrCreatePostings().put(p.getNpcKey(), p);
        } else {
            p.setPlace(to);
            p.setDuty(duty);
            p.setSince(env.gameTimeMs());
        }
        p.setUntil(null);
        if (old != null) {
            p.addTombstone(old);
        }
        p.setEntityUuid(null);
        p.setTransit(new NpcPosting.Transit(from.encode(), to.encode(), NpcPosting.STEP_REMOVING));
        p.setUnseenSinceMs(0L);
        p.setRetryAtMs(0L);
        p.setAwaitingSaveSeq(env.saveSeq(town));
        env.changed(town);
        env.requestImmediateSave(town);
        return AssignResult.OK;
    }

    /**
     * Ends a posting outright, for a caller that is about to remove or respawn the NPC itself (an admin reset, a
     * release). The posting's canonical entity becomes a tombstone, the NPC counts as in town again, and nothing is
     * made by the reconciler. The row and its tombstones are kept.
     *
     * @return true when there was a posting away from town, or a move under way, to end
     */
    public static boolean end(@Nonnull Env env, @Nonnull TownRecord town, @Nonnull String npcKey) {
        NpcPosting p = town.findPosting(npcKey);
        if (p == null) {
            return false;
        }
        PostingPlace place = p.getPlace();
        UUID canonical = p.getEntityUuid();
        if (place != null && place.isTown() && !p.inTransit() && canonical == null) {
            return false;
        }
        if (canonical != null) {
            p.addTombstone(canonical);
        }
        p.setEntityUuid(null);
        p.setPlace(PostingPlace.TOWN);
        p.setUntil(null);
        p.setTransit(null);
        p.setUnseenSinceMs(0L);
        p.setRetryAtMs(0L);
        p.setAwaitingSaveSeq(env.saveSeq(town));
        env.changed(town);
        env.requestImmediateSave(town);
        return true;
    }

    /**
     * Makes a posted NPC again at its own place, for an admin reset. Every copy of it now loaded, and its canonical
     * entity, becomes a tombstone; once that is saved, {@link #tick} removes them and makes a fresh one at the place,
     * exactly as it does for a canonical entity that was out of sight too long. Touches no entity itself.
     *
     * <p>The entity the town's records name stays the newest tombstone, so the new copy takes over its records.
     *
     * @return true when the NPC is posted to a place away from town where it has an entity
     */
    public static boolean remakeAtPlace(@Nonnull Env env, @Nonnull TownRecord town, @Nonnull String npcKey) {
        NpcPosting p = town.findPosting(npcKey);
        if (p == null) {
            return false;
        }
        PostingPlace place = p.getPlace();
        if (place == null || place.isTown() || place.hasNoEntity()) {
            return false;
        }
        if (p.getEntityUuid() != null && env.isConfirmedDead(town, p.getEntityUuid())) {
            // A dead NPC is revived, never quietly remade.
            return false;
        }
        UUID records = p.getEntityUuid() != null ? p.getEntityUuid() : p.lastTombstone();
        for (LiveCopy copy : env.liveCopies(town, p.getNpcKey())) {
            if (!copy.uuid().equals(records)) {
                p.addTombstone(copy.uuid());
            }
        }
        if (records != null) {
            p.addTombstone(records);
        }
        p.setEntityUuid(null);
        p.setTransit(new NpcPosting.Transit(place.encode(), place.encode(), NpcPosting.STEP_ARRIVING));
        p.setUnseenSinceMs(0L);
        p.setRetryAtMs(0L);
        p.setAwaitingSaveSeq(env.saveSeq(town));
        env.changed(town);
        env.requestImmediateSave(town);
        return true;
    }

    /** Ends every posting of a town. See {@link #end}. @return how many were ended */
    public static int endAll(@Nonnull Env env, @Nonnull TownRecord town) {
        Map<String, NpcPosting> postings = town.getPostingsOrNull();
        if (postings == null || postings.isEmpty()) {
            return 0;
        }
        int ended = 0;
        for (NpcPosting p : new ArrayList<>(postings.values())) {
            if (p != null && end(env, town, p.getNpcKey())) {
                ended++;
            }
        }
        return ended;
    }

    /**
     * An older system gave an NPC a new entity (a revival, a reset). If a posting named the old one as canonical,
     * it now names the new one and remembers the old as a tombstone. Does nothing for towns with no postings.
     *
     * @return true when a posting changed; the caller then rebuilds the index
     */
    public static boolean onEntityUuidReplaced(@Nonnull TownRecord town, @Nonnull UUID oldUuid, @Nonnull UUID newUuid) {
        Map<String, NpcPosting> postings = town.getPostingsOrNull();
        if (postings == null || postings.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (NpcPosting p : postings.values()) {
            if (p != null && oldUuid.equals(p.getEntityUuid())) {
                p.setEntityUuid(newUuid);
                p.addTombstone(oldUuid);
                changed = true;
            }
        }
        return changed;
    }

    /** Runs steps 2 and 3 for every posting of these towns. Called about once a second per world. */
    public static void tick(@Nonnull Env env, @Nonnull Collection<TownRecord> towns) {
        for (TownRecord town : towns) {
            Map<String, NpcPosting> postings = town.getPostingsOrNull();
            if (postings == null || postings.isEmpty()) {
                continue;
            }
            boolean changed = false;
            for (NpcPosting p : new ArrayList<>(postings.values())) {
                if (p != null) {
                    changed |= tickOne(env, town, p);
                }
            }
            if (changed) {
                env.changed(town);
            }
        }
    }

    private static boolean tickOne(@Nonnull Env env, @Nonnull TownRecord town, @Nonnull NpcPosting p) {
        PostingPlace place = p.getPlace();
        if (place == null) {
            // A place kind this build does not know. Leave the posting, and its NPC, exactly as they are.
            return false;
        }
        boolean changed = false;
        long now = env.nowMs();

        Long awaiting = p.getAwaitingSaveSeq();
        if (awaiting != null) {
            if (!env.saveLanded(town, awaiting)) {
                env.requestImmediateSave(town);
                return false;
            }
            p.setAwaitingSaveSeq(null);
            changed = true;
            UUID newest = p.lastTombstone();
            if (newest != null) {
                env.markSuperseded(town, newest);
            }
        }

        // Step 2 and every later visit: a superseded copy that is loaded goes.
        for (UUID tombstone : p.getTombstones()) {
            if (env.presence(tombstone) != EntityPresence.LOADED_LIVE) {
                continue;
            }
            double[] at = env.positionOf(tombstone);
            if (at != null && env.playerWithin(at[0], at[1], at[2], BURST_RADIUS)) {
                env.burst(town, at[0], at[1], at[2]);
            }
            env.remove(town, p.getNpcKey(), tombstone, "tombstone");
        }

        NpcPosting.Transit transit = p.getTransit();
        if (transit != null && NpcPosting.STEP_REMOVING.equals(transit.getStep())) {
            if (place.hasNoEntity()) {
                p.setTransit(null);
            } else {
                transit.setStep(NpcPosting.STEP_ARRIVING);
            }
            changed = true;
        }

        // Step 3: make the NPC at its place. In town with no move under way, the town's own systems do that.
        if (place.hasNoEntity() || (place.isTown() && !p.inTransit())) {
            return changed;
        }
        if (p.getRetryAtMs() > now) {
            return changed;
        }
        PlaceStatus at = env.place(town, p, place, MAKE_RADIUS);
        if (!at.found() || !at.loaded() || !at.playerNear()) {
            p.setUnseenSinceMs(0L);
            return changed;
        }

        UUID canonical = p.getEntityUuid();
        if (canonical != null) {
            if (env.presence(canonical) == EntityPresence.LOADED_LIVE) {
                p.setUnseenSinceMs(0L);
                if (p.inTransit()) {
                    p.setTransit(null);
                    changed = true;
                }
                return changed;
            }
            if (env.isConfirmedDead(town, canonical)) {
                return changed;
            }
            if (p.getUnseenSinceMs() == 0L) {
                p.setUnseenSinceMs(now);
                return changed;
            }
            if (now - p.getUnseenSinceMs() < UNSEEN_GRACE_MS) {
                return changed;
            }
            // Out of sight too long at a place that is loaded and visited. Retire it on disk first; the next
            // ticks make another once that save has landed. If it was only unloaded, its tombstone removes it.
            p.addTombstone(canonical);
            p.setEntityUuid(null);
            p.setTransit(new NpcPosting.Transit(place.encode(), place.encode(), NpcPosting.STEP_ARRIVING));
            p.setUnseenSinceMs(0L);
            p.setAwaitingSaveSeq(env.saveSeq(town));
            env.requestImmediateSave(town);
            return true;
        }

        // No canonical entity. One may already stand here, made just before a stop that lost the record of it.
        for (LiveCopy copy : env.liveCopies(town, p.getNpcKey())) {
            if (p.isTombstoned(copy.uuid())) {
                continue;
            }
            double dx = copy.x() - at.x();
            double dz = copy.z() - at.z();
            if (dx * dx + dz * dz <= ADOPT_RADIUS * ADOPT_RADIUS) {
                env.adopt(town, p, copy.uuid());
                settle(p, place, copy.uuid());
                env.requestImmediateSave(town);
                return true;
            }
        }

        env.burst(town, at.x(), at.y(), at.z());
        UUID made = env.spawn(town, p, at.x(), at.y(), at.z());
        if (made == null) {
            p.setRetryAtMs(now + SPAWN_RETRY_MS);
            return changed;
        }
        settle(p, place, made);
        env.requestImmediateSave(town);
        return true;
    }

    /**
     * The move is over. Away from town the posting names its canonical entity. Back in town it names none: there
     * the town's own records are the authority again, as they are for every NPC that was never posted.
     */
    private static void settle(@Nonnull NpcPosting p, @Nonnull PostingPlace place, @Nonnull UUID entityUuid) {
        p.setTransit(null);
        p.setEntityUuid(place.isTown() ? null : entityUuid);
        p.setUnseenSinceMs(0L);
        p.setRetryAtMs(0L);
    }
}
