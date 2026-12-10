package com.hexvane.aetherhaven.landmark.map;

import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hypixel.hytale.math.util.ChunkUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Which map marker one viewer sees for each landmark (design 6.1, 6.2). Engine free: the world thread turns records
 * into {@link Site}s and the viewer into a {@link Viewer}; the map thread only filters by range and caps.
 *
 * <ul>
 *   <li>Inside a town, or a type no pack defines: no marker.</li>
 *   <li>Claimed by one of the viewer's towns: the outpost icon, always shown at any distance.</li>
 *   <li>Not entered by this viewer: the question mark, untitled by name. At most {@link #QUESTION_MARK_CAP} of them,
 *       the nearest that are in map range.</li>
 *   <li>Entered: the type's known icon while wild, its cleared icon once cleared or abandoned, the outpost icon when
 *       another town holds it.</li>
 *   <li>Every marker but the viewer's own outposts needs its landmark in the viewer's own loaded range: the chunk
 *       column has been sent to that player ({@link Viewer#inRange}). A chunk that is merely in memory is not enough:
 *       the world map loads far chunks for a moment to draw its tiles, and a marker gated on that alone flickers on
 *       hundreds of blocks away and goes again before the player gets there (design 6.2, "only while in loaded
 *       range").</li>
 *   <li>Bound to an active quest of one of the viewer's towns: the quest marker, shown at any distance, loaded or
 *       not, entered or not, and never counted in the question mark cap (design 14.6). It wins over every other
 *       marker for that landmark, so a landmark never shows twice.</li>
 * </ul>
 */
public final class LandmarkMarkerRules {
    public static final String ICON_UNKNOWN = "Aetherhaven_Landmark_Unknown.png";
    public static final String ICON_RUIN = "Aetherhaven_Landmark_Ruin.png";
    public static final String ICON_RUIN_CLEARED = "Aetherhaven_Landmark_Ruin_Cleared.png";
    public static final String ICON_OUTPOST = "Aetherhaven_Landmark_Outpost.png";
    public static final String ICON_QUEST = "Aetherhaven_Landmark_Quest.png";
    public static final String MARKER_ID_PREFIX = "aetherhaven-landmark-";
    public static final int QUESTION_MARK_CAP = 6;

    private LandmarkMarkerRules() {}

    /** What the marker's hover name says. */
    public enum Title {
        /** "Unexplored landmark". */
        UNKNOWN,
        /** The type's name. */
        NAME,
        /** The name, then "Cleared". */
        CLEARED,
        /** The name, then "Abandoned". */
        ABANDONED,
        /** The viewer's own outpost: its name. */
        OWN_OUTPOST,
        /** A found house whose resident left, or that never had one: the name, then "Vacant". */
        VACANT,
        /** "Outpost of" the holding town. */
        OTHER_OUTPOST,
        /** A quest target: the type's name under a quest heading. */
        QUEST
    }

    /** One landmark as the map sees it, built on the world thread. */
    public record Site(
        @Nonnull UUID id,
        @Nonnull String nameKey,
        @Nullable String knownIcon,
        @Nullable String clearedIcon,
        @Nonnull LandmarkState state,
        @Nullable UUID claimedBy,
        boolean insideTown,
        boolean typeKnown,
        boolean loaded,
        double x,
        double y,
        double z,
        boolean vacant
    ) {
        /** A site that is not a found house standing empty. */
        public Site(
            @Nonnull UUID id, @Nonnull String nameKey, @Nullable String knownIcon, @Nullable String clearedIcon,
            @Nonnull LandmarkState state, @Nullable UUID claimedBy, boolean insideTown, boolean typeKnown, boolean loaded,
            double x, double y, double z
        ) {
            this(id, nameKey, knownIcon, clearedIcon, state, claimedBy, insideTown, typeKnown, loaded, x, y, z, false);
        }
    }

    /**
     * One viewer: the landmarks they entered, their towns, where they stand, the landmarks bound to their towns'
     * active quests, and the landmarks inside this viewer's own loaded range ({@link #inLoadedRange}). A null
     * {@code inRange} means only the site's own {@code loaded} flag is asked (engine-free callers and older tests).
     */
    public record Viewer(
        @Nonnull Set<UUID> known, @Nonnull Set<UUID> towns, double x, double z, @Nonnull Set<UUID> questTargets,
        @Nullable Set<UUID> inRange
    ) {
        public Viewer(@Nonnull Set<UUID> known, @Nonnull Set<UUID> towns, double x, double z, @Nonnull Set<UUID> questTargets) {
            this(known, towns, x, z, questTargets, null);
        }

        public Viewer(@Nonnull Set<UUID> known, @Nonnull Set<UUID> towns, double x, double z) {
            this(known, towns, x, z, Set.of(), null);
        }

        /** Whether this viewer has the site's chunk loaded: in memory, and sent to this viewer when that is known. */
        boolean hasLoaded(@Nonnull Site s) {
            return s.loaded() && (inRange == null || inRange.contains(s.id()));
        }
    }

    /**
     * The sites whose marker position lies in a chunk column this viewer has loaded. {@code viewerHasColumn} answers
     * for a chunk index ({@link ChunkUtil#indexChunkFromBlock}); in game it is the player's {@code ChunkTracker}.
     */
    @Nonnull
    public static Set<UUID> inLoadedRange(@Nonnull List<Site> sites, @Nonnull LongPredicate viewerHasColumn) {
        Set<UUID> out = new HashSet<>();
        for (Site s : sites) {
            if (viewerHasColumn.test(ChunkUtil.indexChunkFromBlock((int) Math.floor(s.x()), (int) Math.floor(s.z())))) {
                out.add(s.id());
            }
        }
        return out;
    }

    /** The marker one viewer gets for one landmark. */
    public record Choice(
        @Nonnull UUID landmarkId,
        @Nonnull String image,
        @Nonnull Title title,
        @Nonnull String nameKey,
        @Nullable UUID town,
        boolean always,
        boolean questionMark,
        double distanceSq,
        double x,
        double y,
        double z
    ) {
        @Nonnull
        public String markerId() {
            return LandmarkMarkerRules.markerId(landmarkId);
        }
    }

    @Nonnull
    public static String markerId(@Nonnull UUID landmarkId) {
        return MARKER_ID_PREFIX + landmarkId;
    }

    /** The marker for one site and viewer, or null when none shows. */
    @Nullable
    public static Choice choose(@Nonnull Site s, @Nonnull Viewer v) {
        if (s.insideTown() || !s.typeKnown()) {
            return null;
        }
        double dx = s.x() - v.x();
        double dz = s.z() - v.z();
        double d = dx * dx + dz * dz;
        if (v.questTargets().contains(s.id())) {
            return new Choice(s.id(), ICON_QUEST, Title.QUEST, s.nameKey(), null, true, false, d, s.x(), s.y(), s.z());
        }
        boolean claimed = s.state() == LandmarkState.CLAIMED && s.claimedBy() != null;
        if (claimed && v.towns().contains(s.claimedBy())) {
            return new Choice(s.id(), ICON_OUTPOST, Title.OWN_OUTPOST, s.nameKey(), s.claimedBy(), true, false, d,
                s.x(), s.y(), s.z());
        }
        if (!v.hasLoaded(s)) {
            return null;
        }
        if (!v.known().contains(s.id())) {
            return new Choice(s.id(), ICON_UNKNOWN, Title.UNKNOWN, s.nameKey(), null, false, true, d, s.x(), s.y(), s.z());
        }
        String known = s.knownIcon() != null ? s.knownIcon() : ICON_RUIN;
        String cleared = s.clearedIcon() != null ? s.clearedIcon() : known;
        if (s.vacant() && s.state() == LandmarkState.WILD) {
            // A found house standing empty: its vacant icon (the type's cleared icon), never "Cleared".
            return new Choice(s.id(), cleared, Title.VACANT, s.nameKey(), null, false, false, d, s.x(), s.y(), s.z());
        }
        return switch (s.state()) {
            case WILD -> new Choice(s.id(), known, Title.NAME, s.nameKey(), null, false, false, d, s.x(), s.y(), s.z());
            case CLEARED -> new Choice(s.id(), cleared, Title.CLEARED, s.nameKey(), null, false, false, d, s.x(), s.y(), s.z());
            case ABANDONED -> new Choice(s.id(), cleared, Title.ABANDONED, s.nameKey(), null, false, false, d, s.x(), s.y(), s.z());
            case CLAIMED -> claimed
                ? new Choice(s.id(), ICON_OUTPOST, Title.OTHER_OUTPOST, s.nameKey(), s.claimedBy(), false, false, d, s.x(), s.y(), s.z())
                : new Choice(s.id(), cleared, Title.CLEARED, s.nameKey(), null, false, false, d, s.x(), s.y(), s.z());
        };
    }

    /** Every marker one viewer may get, question marks nearest first; the cap is applied by {@link #emit}. */
    @Nonnull
    public static List<Choice> chooseAll(@Nonnull List<Site> sites, @Nonnull Viewer v) {
        List<Choice> out = new ArrayList<>();
        for (Site s : sites) {
            Choice c = choose(s, v);
            if (c != null) {
                out.add(c);
            }
        }
        out.sort(Comparator.comparing(Choice::questionMark).thenComparingDouble(Choice::distanceSq));
        return out;
    }

    /**
     * What is sent this tick: every non question mark choice, and of the question marks that are {@code inRange},
     * the nearest {@link #QUESTION_MARK_CAP}. {@code choices} must be in {@link #chooseAll} order.
     */
    @Nonnull
    public static List<Choice> emit(@Nonnull List<Choice> choices, @Nonnull Predicate<Choice> inRange) {
        return emit(choices, Choice::questionMark, inRange);
    }

    /** {@link #emit} over any marker type, so the map thread applies the very same rule to built markers. */
    @Nonnull
    public static <T> List<T> emit(@Nonnull List<T> ordered, @Nonnull Predicate<T> questionMark, @Nonnull Predicate<T> inRange) {
        List<T> out = new ArrayList<>();
        int questionMarks = 0;
        for (T c : ordered) {
            if (!questionMark.test(c)) {
                out.add(c);
            } else if (questionMarks < QUESTION_MARK_CAP && inRange.test(c)) {
                out.add(c);
                questionMarks++;
            }
        }
        return out;
    }
}
