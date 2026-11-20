package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One mount of a generated plan: one fixture, one Use target, one or more seats. In INTERIOR WORLD coordinates and
 * already turned with its room. OWNER: the coordinator; frozen with the B0 seams, change it only through a REQUEST.
 *
 * <p>In a room file a mount is the {@code slots} lines that share one {@code mount} name: the first carries
 * {@code cell}, {@code kind}, {@code facing} (and {@code use}, {@code pose}, {@code poseComplete}, {@code seats});
 * later lines name a {@code seat} and an {@code itemId}.
 *
 * @param roomId       the room's id
 * @param id           the mount's name, unique in its room
 * @param wingId       the room's wing
 * @param x            the anchor cell (the fixture block itself)
 * @param kind         the fixture kind's id
 * @param facing       {@code south}, {@code east}, {@code north} or {@code west}, turned
 * @param cells        every cell the fixture fills, the anchor first
 * @param use          extra cells that are Use targets of this mount (a Set_Plaque), besides its own cells
 * @param spareSeats   how many of its seats are spare (room file field {@code seats} on a mount with no item)
 * @param pose         a figure's pose model suffix while incomplete ({@code Rest}, {@code Tailor}), or null
 * @param poseComplete a figure's pose with its last piece ({@code Proud}, {@code Bow}), or null
 * @param seats        every seat, seat 0 first
 */
public record MuseumMount(
    @Nonnull String roomId,
    @Nonnull String id,
    @Nonnull String wingId,
    int x,
    int y,
    int z,
    @Nonnull String kind,
    @Nonnull String facing,
    @Nonnull List<int[]> cells,
    @Nonnull List<int[]> use,
    int spareSeats,
    @Nullable String pose,
    @Nullable String poseComplete,
    @Nonnull List<MuseumSeat> seats
) {
    public MuseumMount {
        cells = copy(cells);
        use = copy(use);
        seats = seats == null ? List.of() : List.copyOf(seats);
    }

    private static List<int[]> copy(@Nullable List<int[]> cells) {
        List<int[]> kept = new ArrayList<>();
        if (cells != null) {
            for (int[] cell : cells) {
                if (cell != null && cell.length == 3) {
                    kept.add(cell.clone());
                }
            }
        }
        return List.copyOf(kept);
    }

    /** Unique in a plan: {@code roomId/mountId}. */
    @Nonnull
    public String key() {
        return roomId + "/" + id;
    }

    /** Whether a Use on this cell means this mount: one of its own cells or one of its extra Use cells. */
    public boolean usedAt(int cellX, int cellY, int cellZ) {
        if (cellX == x && cellY == y && cellZ == z) {
            return true;
        }
        for (int[] cell : cells) {
            if (cell[0] == cellX && cell[1] == cellY && cell[2] == cellZ) {
                return true;
            }
        }
        for (int[] cell : use) {
            if (cell[0] == cellX && cell[1] == cellY && cell[2] == cellZ) {
                return true;
            }
        }
        return false;
    }

    /** The seat a held item fills: the seat bound to it (or to an alias), or null. Spare seats are the planner's. */
    @Nullable
    public MuseumSeat seatFor(@Nonnull String heldItemId) {
        for (MuseumSeat seat : seats) {
            if (seat.takes(heldItemId)) {
                return seat;
            }
        }
        return null;
    }
}
