package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.landmark.LandmarkState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The load time reconcile of design 8.4. A claim lives in two files that save at different times: the town's
 * {@code outposts} list is the authority, the landmark's {@code CLAIMED} state and {@code claimedBy} mirror it. This
 * works out, purely, what to change on the landmarks so the mirror agrees again.
 *
 * <p>A town row whose landmark is not in the registry is left alone: the land stays protected and the owner can still
 * lower the standard. Only landmarks are changed here, never town rows.
 */
public final class OutpostReconcile {
    private OutpostReconcile() {}

    /** One outpost row of a town. */
    public record Row(@Nonnull UUID townId, @Nonnull String outpostId, @Nullable UUID landmarkId) {}

    /** What the reconcile needs of one landmark. */
    public record LandmarkView(@Nonnull UUID id, @Nonnull LandmarkState state, @Nullable UUID claimedBy) {}

    public enum Kind {
        /** The town has a row but the landmark is not marked as that town's: mark it claimed. */
        MARK_CLAIMED,
        /** The landmark says claimed but no town has a row for it: back to cleared, or abandoned if it was repaired. */
        RELEASE
    }

    /**
     * One change to a landmark.
     *
     * @param townId the town to mirror for MARK_CLAIMED; null for RELEASE
     * @param state the state to set
     */
    public record Action(@Nonnull Kind kind, @Nonnull UUID landmarkId, @Nullable UUID townId, @Nonnull LandmarkState state) {}

    /**
     * @param rows every outpost row of every town of the world
     * @param landmarks every landmark of the world
     * @param repaired whether any repair happened at a landmark (decides abandoned or cleared on release)
     */
    @Nonnull
    public static List<Action> plan(
        @Nonnull Collection<Row> rows,
        @Nonnull Collection<LandmarkView> landmarks,
        @Nonnull java.util.function.Predicate<UUID> repaired
    ) {
        Map<UUID, UUID> ownerByLandmark = new HashMap<>();
        for (Row row : rows) {
            if (row.landmarkId() != null) {
                ownerByLandmark.putIfAbsent(row.landmarkId(), row.townId());
            }
        }
        List<Action> out = new ArrayList<>();
        for (LandmarkView l : landmarks) {
            UUID owner = ownerByLandmark.get(l.id());
            if (owner != null) {
                if (l.state() != LandmarkState.CLAIMED || !owner.equals(l.claimedBy())) {
                    out.add(new Action(Kind.MARK_CLAIMED, l.id(), owner, LandmarkState.CLAIMED));
                }
            } else if (l.state() == LandmarkState.CLAIMED) {
                out.add(new Action(Kind.RELEASE, l.id(), null,
                    repaired.test(l.id()) ? LandmarkState.ABANDONED : LandmarkState.CLEARED));
            }
        }
        return out;
    }
}
