package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One habitat of a generated plan: a shared volume whose seats are made on demand up to {@code capacity}; any exhibit
 * of the wing with the same {@code tag} joins it (DESIGN 4.1). In INTERIOR WORLD coordinates and already turned with
 * its room. OWNER: the coordinator; frozen with the B0 seams, change it only through a REQUEST.
 *
 * @param roomId    the room's id
 * @param id        the habitat's id, unique in its room: {@code river_pool}
 * @param wingId    the room's wing
 * @param tag       {@code brook}, {@code river}, {@code jungle}, {@code tidepool}, {@code reef}, {@code jelly},
 *                  {@code deep}, {@code vent}, {@code pond}, {@code burrow}, {@code rockery}, {@code frost},
 *                  {@code tub}, {@code lawn}, or a pack's own
 * @param mode      {@link #SWIM}, {@link #WALK} or {@link #LEASH}
 * @param capacity  the most residents it takes
 * @param boxes     the volume as one or more boxes, each {minX, minY, minZ, maxX, maxY, maxZ}, inclusive cells
 * @param fillAt    a swim habitat's water is written by code once this many residents are in (0: from the start)
 * @param use       its Keeper's Hatch or Release Gate, or null
 * @param board     its Resident Board, or null
 * @param homes     item id to that resident's home point {x, y, z}; a resident with none gets a point from the planner
 * @param residents the seats given out so far by the planner, one per exhibit that lives here
 * @param nameLangKey hkmuseum: the room file's own name for the habitat (its placard title), or null for the name of
 *                  its tag ({@code aetherhaven_museum_ui.habitat.name.<tag>})
 */
public record MuseumHabitat(
    @Nonnull String roomId,
    @Nonnull String id,
    @Nonnull String wingId,
    @Nonnull String tag,
    @Nonnull String mode,
    int capacity,
    @Nonnull List<int[]> boxes,
    int fillAt,
    @Nullable Use use,
    @Nullable Board board,
    @Nonnull Map<String, double[]> homes,
    @Nonnull List<MuseumSeat> residents,
    @Nullable String nameLangKey
) {
    public static final String SWIM = "swim";
    public static final String WALK = "walk";
    public static final String LEASH = "leash";
    /** A leash home point closer than this to the box edge refuses the habitat (DESIGN 4.1). */
    public static final double LEASH_MARGIN = 1.5;
    /** A walk habitat needs a solid wall this high on every edge cell (DESIGN 4.1). */
    public static final int WALK_WALL_HEIGHT = 2;

    /** The habitat's Use block: the anchor cell of a {@code keepers_hatch} or {@code release_gate}. */
    public record Use(int x, int y, int z, @Nonnull String kind, @Nonnull String facing) {}

    /** The habitat's Resident Board: its anchor cell. */
    public record Board(int x, int y, int z, @Nonnull String facing) {}

    public MuseumHabitat {
        List<int[]> kept = new ArrayList<>();
        if (boxes != null) {
            for (int[] box : boxes) {
                if (box != null && box.length == 6) {
                    kept.add(box.clone());
                }
            }
        }
        boxes = List.copyOf(kept);
        homes = homes == null ? Map.of() : new LinkedHashMap<>(homes);
        residents = residents == null ? List.of() : List.copyOf(residents);
        nameLangKey = nameLangKey == null || nameLangKey.isBlank() ? null : nameLangKey.trim();
    }

    /** The shape before hkmuseum's {@code nameLangKey}: named by its tag. */
    public MuseumHabitat(
        @Nonnull String roomId, @Nonnull String id, @Nonnull String wingId, @Nonnull String tag, @Nonnull String mode, int capacity,
        @Nonnull List<int[]> boxes, int fillAt, @Nullable Use use, @Nullable Board board, @Nonnull Map<String, double[]> homes,
        @Nonnull List<MuseumSeat> residents
    ) {
        this(roomId, id, wingId, tag, mode, capacity, boxes, fillAt, use, board, homes, residents, null);
    }

    /** The lang key of the habitat's name on its placard: its own, else the name of its tag. */
    @Nonnull
    public String titleLangKey() {
        return nameLangKey != null ? nameLangKey : "aetherhaven_museum_ui.habitat.name." + tag;
    }

    /** Unique in a plan: {@code roomId/habitatId}. */
    @Nonnull
    public String key() {
        return roomId + "/" + id;
    }

    /** Whether a cell is inside the union of the boxes. */
    public boolean contains(int cellX, int cellY, int cellZ) {
        for (int[] box : boxes) {
            if (cellX >= box[0] && cellX <= box[3] && cellY >= box[1] && cellY <= box[4] && cellZ >= box[2] && cellZ <= box[5]) {
                return true;
            }
        }
        return false;
    }

    /** Whether this cell belongs to the habitat's registered fixture or its two-cell resident board. */
    public boolean usedAt(int cellX, int cellY, int cellZ) {
        if (board != null && cellX == board.x() && cellZ == board.z() && (cellY == board.y() || cellY == board.y() + 1)) {
            return true;
        }
        if (use == null) return false;
        int dx = cellX - use.x(), dy = cellY - use.y(), dz = cellZ - use.z();
        if (dx == 0 && dy == 0 && dz == 0) return true;
        var kind = MuseumFixtureKinds.of(use.kind());
        // The core hatch has always been usable above its anchor despite occupying one physical cell.
        if ("keepers_hatch".equals(use.kind()) && dx == 0 && dz == 0 && dy == 1) return true;
        // Retain the original hit area for plans whose content pack is unavailable.
        if (kind == null) return dx == 0 && dz == 0 && dy == 1;
        int[] right = MuseumPlanGenerator.rightOf(use.facing());
        int[] front = MuseumPlanGenerator.frontOf(use.facing());
        int localX = dx * right[0] + dz * right[1], localZ = dx * front[0] + dz * front[1];
        for (int[] cell : kind.cells()) {
            if (cell[0] == localX && cell[1] == dy && cell[2] == localZ) return true;
        }
        return false;
    }

    /** The resident seat a held item fills, or null. */
    @Nullable
    public MuseumSeat seatFor(@Nonnull String heldItemId) {
        for (MuseumSeat seat : residents) {
            if (seat.takes(heldItemId)) {
                return seat;
            }
        }
        return null;
    }
}
