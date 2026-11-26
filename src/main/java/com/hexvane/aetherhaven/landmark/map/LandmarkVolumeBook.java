package com.hexvane.aetherhaven.landmark.map;

import com.hexvane.aetherhaven.landmark.LandmarkBox;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Bookkeeping for the entry volumes (design 6.3), engine free. Each landmark owns at most one volume. Its id is a
 * UUID made from the landmark's id, because the trigger volume manager gives any volume whose id is not a UUID a fresh
 * random one when the world loads (seen on the restart run). Its display name, {@link #PREFIX} plus the landmark id,
 * marks it as ours and survives that load.
 *
 * <p>On each reconcile the wanted set is compared with every volume named with the prefix: missing ones are made,
 * ones whose box no longer matches are replaced, and ones that are not wanted under their exact id (a forgotten
 * landmark, or a volume re-keyed by an older build) are removed. Volumes without the prefix are never touched.
 */
public final class LandmarkVolumeBook {
    public static final String PREFIX = "aetherhaven_landmark_";
    private static final String ID_SEED = "aetherhaven:landmark-entry-volume:";

    private LandmarkVolumeBook() {}

    /** Where the world keeps volumes; the engine side wraps the trigger volume manager. */
    public interface Store {
        /**
         * Every volume whose name starts with {@link #PREFIX}, by volume id, with its box (null when it is not a plain
         * box this book made).
         */
        @Nonnull
        Map<String, LandmarkBox> ours();

        /** Makes the volume of this landmark: id {@link #volumeId}, name {@link #volumeName}. */
        void create(@Nonnull UUID landmarkId, @Nonnull LandmarkBox box);

        void remove(@Nonnull String volumeId);
    }

    /** What one reconcile does: landmarks whose volume is made or replaced, and volume ids removed. */
    public record Plan(@Nonnull List<UUID> create, @Nonnull List<UUID> replace, @Nonnull List<String> remove, int kept) {
        public boolean isEmpty() {
            return create.isEmpty() && replace.isEmpty() && remove.isEmpty();
        }
    }

    /** The volume id of a landmark: a UUID derived from its id, the same on every run. */
    @Nonnull
    public static String volumeId(@Nonnull UUID landmarkId) {
        return UUID.nameUUIDFromBytes((ID_SEED + landmarkId).getBytes(StandardCharsets.UTF_8)).toString();
    }

    /** The display name that marks a volume as a landmark's. */
    @Nonnull
    public static String volumeName(@Nonnull UUID landmarkId) {
        return PREFIX + landmarkId;
    }

    /** The landmark a volume name belongs to, or null for anyone else's volume. */
    @Nullable
    public static UUID landmarkOfName(@Nullable String volumeName) {
        if (volumeName == null || !volumeName.startsWith(PREFIX)) {
            return null;
        }
        try {
            return UUID.fromString(volumeName.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The landmark among {@code candidates} whose volume has this id, or null. */
    @Nullable
    public static UUID landmarkOfVolume(@Nullable String volumeId, @Nonnull Iterable<UUID> candidates) {
        if (volumeId == null) {
            return null;
        }
        for (UUID id : candidates) {
            if (volumeId.equals(volumeId(id))) {
                return id;
            }
        }
        return null;
    }

    /** The diff between {@code wanted} (landmark id to entry box) and the world's {@code existing} volumes of ours. */
    @Nonnull
    public static Plan plan(@Nonnull Map<UUID, LandmarkBox> wanted, @Nonnull Map<String, LandmarkBox> existing) {
        List<UUID> create = new ArrayList<>();
        List<UUID> replace = new ArrayList<>();
        Set<String> wantedIds = new TreeSet<>();
        int kept = 0;
        for (Map.Entry<UUID, LandmarkBox> e : new TreeMap<>(wanted).entrySet()) {
            String id = volumeId(e.getKey());
            wantedIds.add(id);
            if (!existing.containsKey(id)) {
                create.add(e.getKey());
            } else if (!Objects.equals(existing.get(id), e.getValue())) {
                replace.add(e.getKey());
            } else {
                kept++;
            }
        }
        List<String> remove = new ArrayList<>();
        for (String id : new TreeSet<>(existing.keySet())) {
            if (!wantedIds.contains(id)) {
                remove.add(id);
            }
        }
        return new Plan(List.copyOf(create), List.copyOf(replace), List.copyOf(remove), kept);
    }

    /** Plans and applies; returns the plan for the log. */
    @Nonnull
    public static Plan reconcile(@Nonnull Map<UUID, LandmarkBox> wanted, @Nonnull Store store) {
        Plan plan = plan(wanted, store.ours());
        for (String id : plan.remove()) {
            store.remove(id);
        }
        for (UUID landmark : plan.replace()) {
            store.remove(volumeId(landmark));
            store.create(landmark, wanted.get(landmark));
        }
        for (UUID landmark : plan.create()) {
            store.create(landmark, wanted.get(landmark));
        }
        return plan;
    }

    /** Whether a position lies in the box's block cells: the proximity fallback's test. */
    public static boolean inside(@Nonnull LandmarkBox box, double x, double y, double z) {
        return box.contains((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }
}
