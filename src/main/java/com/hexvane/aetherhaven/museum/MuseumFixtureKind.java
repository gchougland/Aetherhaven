package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A fixture kind: the shape of {@code Server/Aetherhaven/Museum/Fixtures/<kind>.json} (DESIGN 4.1) and of the Java
 * constants in {@link MuseumFixtureKinds}. OWNER: the coordinator; frozen with the B0 seams, change it only through a
 * REQUEST. Gson reads it as written; every part may be missing.
 *
 * <p>Everything is in the fixture's own space, the convention the first museum proved
 * ({@code MuseumInteriorLayout.Slot.localPoint}, {@code right()}, {@code front()}): "right" is the model's +X as seen
 * by someone looking at the fixture's front, "front" is the way the fixture faces (out into the room), "up" is +Y.
 * {@code cells} are whole-cell offsets {right, up, front} from the anchor cell (the anchor {0,0,0} first; every core
 * fixture is one cell deep, so front is 0). Seat points are blocks {right, up, front} from the FLOOR CENTRE of the
 * anchor cell, so {0, 1, 0} is the middle of the anchor cell's top and a negative front is towards the wall behind.
 * The plan generator turns cells and points with the mount's facing and the room's turn.
 *
 * @param schema       file schema, 1
 * @param kind         the kind's id as rooms name it, lower snake case: {@code sword_hanger}
 * @param block        the block that stands in the anchor cell while the mount is empty
 * @param cells        every cell the fixture fills
 * @param show         one of the eight words of {@link MuseumShows}
 * @param fallbackShow what a {@code posed} kind becomes when {@code museum.posedFixtures} is off
 * @param seats        one point per seat (seat 0 first)
 * @param fallbackSeats the points used with {@code fallbackShow}
 * @param pose         pitch, yaw, roll in degrees and scale of the exhibit
 * @param poseByFamily overrides of {@code pose} by weapon family (the word after {@code Weapon_} or {@code Tool_})
 * @param states       state name to block id: {@code empty}, {@code full}, {@code open}, {@code 1}..{@code n}
 * @param statesByItem item id to block id, for a {@code stage} kind that depends on the item (the Hide Frame)
 * @param fallbackKind the kind an item goes to when {@code statesByItem} has no entry for it
 * @param accepts      item id patterns ({@code *} wildcard) a SPARE seat of this kind takes
 * @param sound        the placing sound event id
 * @param burst        hkmuseum: the particle system a habitat gate of this kind plays when a resident arrives, or null for
 *                     today's (the leaves at a {@code release_gate}, the splash at any other)
 */
public record MuseumFixtureKind(
    int schema,
    String kind,
    String block,
    List<int[]> cells,
    String show,
    @Nullable String fallbackShow,
    List<Seat> seats,
    List<Seat> fallbackSeats,
    @Nullable Pose pose,
    Map<String, Pose> poseByFamily,
    Map<String, String> states,
    Map<String, String> statesByItem,
    @Nullable String fallbackKind,
    List<String> accepts,
    @Nullable String sound,
    @Nullable String burst
) {
    /**
     * Where one seat's exhibit stands, {right, up, front} in blocks from the floor centre of the anchor cell.
     * hkmuseum: {@code accepts} (item id patterns, {@code *} wildcard) and {@code acceptsTags} (item tags as the engine
     * writes them, {@code Family=CozyBugs} or a bare {@code CozyBugs}) reserve the seat; with both empty it takes any
     * exhibit, as before. With either set, an exhibit matching any pattern or carrying any tag is taken.
     */
    public record Seat(double[] point, List<String> accepts, List<String> acceptsTags) {
        public Seat {
            point = point == null || point.length != 3 ? new double[] {0, 1.0, 0} : point.clone();
            accepts = accepts == null ? List.of() : List.copyOf(accepts);
            acceptsTags = acceptsTags == null ? List.of() : List.copyOf(acceptsTags);
        }

        /** A seat that takes any exhibit: the shape every caller had before hkmuseum. */
        public Seat(double[] point) {
            this(point, null, null);
        }

        /** Whether the seat is reserved for some exhibits only. */
        public boolean reserved() {
            return !accepts.isEmpty() || !acceptsTags.isEmpty();
        }
    }

    /** The shape before hkmuseum's {@code burst}: no burst of its own. */
    public MuseumFixtureKind(
        int schema, String kind, String block, List<int[]> cells, String show, @Nullable String fallbackShow, List<Seat> seats,
        List<Seat> fallbackSeats, @Nullable Pose pose, Map<String, Pose> poseByFamily, Map<String, String> states,
        Map<String, String> statesByItem, @Nullable String fallbackKind, List<String> accepts, @Nullable String sound
    ) {
        this(schema, kind, block, cells, show, fallbackShow, seats, fallbackSeats, pose, poseByFamily, states, statesByItem, fallbackKind,
            accepts, sound, null);
    }

    /** Degrees and scale. A missing scale (0) means the kind's or the item's own. */
    public record Pose(double pitch, double yaw, double roll, double scale) {
        public static final Pose NONE = new Pose(0, 0, 0, 0);
    }

    public MuseumFixtureKind {
        schema = schema <= 0 ? 1 : schema;
        kind = kind == null ? "" : kind.trim();
        block = block == null ? "" : block.trim();
        List<int[]> keptCells = new ArrayList<>();
        if (cells != null) {
            for (int[] cell : cells) {
                if (cell != null && cell.length == 3) {
                    keptCells.add(cell.clone());
                }
            }
        }
        if (keptCells.isEmpty()) {
            keptCells.add(new int[] {0, 0, 0});
        }
        cells = List.copyOf(keptCells);
        show = show == null || show.isBlank() ? MuseumShows.ITEM : show.trim();
        fallbackShow = fallbackShow == null || fallbackShow.isBlank() ? null : fallbackShow.trim();
        seats = seats == null || seats.isEmpty() ? List.of(new Seat(null)) : List.copyOf(seats);
        fallbackSeats = fallbackSeats == null ? List.of() : List.copyOf(fallbackSeats);
        poseByFamily = poseByFamily == null ? Map.of() : Map.copyOf(poseByFamily);
        states = states == null ? Map.of() : new LinkedHashMap<>(states);
        statesByItem = statesByItem == null ? Map.of() : new LinkedHashMap<>(statesByItem);
        fallbackKind = fallbackKind == null || fallbackKind.isBlank() ? null : fallbackKind.trim();
        accepts = accepts == null ? List.of() : List.copyOf(accepts);
        sound = sound == null || sound.isBlank() ? null : sound.trim();
        burst = burst == null || burst.isBlank() ? null : burst.trim();
    }

    /** hkmuseum: the seat of this number in the kind's own list, or null past its end (a spare beyond the points). */
    @Nullable
    public Seat seat(int number) {
        return number >= 0 && number < seats.size() ? seats.get(number) : null;
    }

    /** A kind with one seat per given count and nothing else: what the Java constants of B0 are made of. */
    @Nonnull
    public static MuseumFixtureKind of(@Nonnull String kind, @Nonnull String block, @Nonnull List<int[]> cells, @Nonnull String show, int seatCount) {
        List<Seat> seats = new ArrayList<>();
        for (int index = 0; index < Math.max(1, seatCount); index++) {
            seats.add(new Seat(null));
        }
        return new MuseumFixtureKind(1, kind, block, cells, show, null, seats, null, null, null, null, null, null, null, null);
    }

    public boolean valid() {
        return !kind.isEmpty() && !block.isEmpty() && MuseumShows.known(show);
    }

    /** Every block id that may stand in this kind's anchor cell: the empty block and every state. */
    @Nonnull
    public List<String> blocks() {
        List<String> all = new ArrayList<>();
        all.add(block);
        for (String state : states.values()) {
            if (state != null && !all.contains(state)) {
                all.add(state);
            }
        }
        for (String state : statesByItem.values()) {
            if (state != null && !all.contains(state)) {
                all.add(state);
            }
        }
        return all;
    }

    /** The pose for an item's family, falling back to the kind's own pose, then to none. */
    @Nonnull
    public Pose poseFor(@Nullable String family) {
        Pose own = family == null ? null : poseByFamily.get(family);
        return own != null ? own : pose != null ? pose : Pose.NONE;
    }
}
