package com.hexvane.aetherhaven.communitycenter;

import com.google.gson.Gson;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Where each room of the Community Center lies in the building prefab, its two overlay prefabs and its station spots.
 * All coordinates are prefab-local, in the frame of the full building prefab; the overlays use that same frame, so an
 * overlay pasted at the plot's anchor and turn fills exactly its room's box.
 */
public final class CommunityCenterLayout {
    public static final class Box {
        public int[] min;
        public int[] max;

        public boolean contains(int x, int y, int z) {
            return x >= min[0] && x <= max[0] && y >= min[1] && y <= max[1] && z >= min[2] && z <= max[2];
        }

        boolean valid() {
            return min != null && max != null && min.length == 3 && max.length == 3
                && min[0] <= max[0] && min[1] <= max[1] && min[2] <= max[2];
        }

        boolean overlaps(@Nonnull Box o) {
            for (int i = 0; i < 3; i++) if (max[i] < o.min[i] || o.max[i] < min[i]) return false;
            return true;
        }
    }

    public static final class Station {
        /** The first air cell above the floor at the corner of the 2 x 2 spot with the lowest x and z. */
        public int[] at;
        public String facing;

        /** True when a prefab-local cell is on this station's 2 x 2 spot (the cell itself or the block below it). */
        public boolean covers(int x, int y, int z) {
            return x >= at[0] && x <= at[0] + 1 && z >= at[2] && z <= at[2] + 1 && (y == at[1] || y == at[1] + 1);
        }

        /** Quarter turns from north (0 north, 1 east, 2 south, 3 west), before the plot's own turn. */
        public int quarterTurns() {
            return switch (facing == null ? "" : facing.toLowerCase(Locale.ROOT)) {
                case "east" -> 1;
                case "south" -> 2;
                case "west" -> 3;
                default -> 0;
            };
        }
    }

    public static final class Room {
        public String id;
        public Box box;
        public String ruined;
        public String repaired;
        public List<Station> stations;

        @Nonnull
        public List<Station> stations() {
            if (stations == null) stations = new ArrayList<>();
            return stations;
        }
    }

    public String prefabFolder;
    public String anchor;
    public int[] size;
    public List<Room> rooms;

    @Nonnull
    public List<Room> rooms() {
        if (rooms == null) rooms = new ArrayList<>();
        return rooms;
    }

    @Nullable
    public Room room(@Nullable String id) {
        for (Room r : rooms()) if (r.id != null && r.id.equals(id)) return r;
        return null;
    }

    @Nonnull
    public static CommunityCenterLayout parse(@Nonnull Reader in) {
        return new Gson().fromJson(in, CommunityCenterLayout.class);
    }

    @Nullable
    public String problem() {
        List<Room> list = rooms();
        if (list.isEmpty()) return "no rooms";
        for (int i = 0; i < list.size(); i++) {
            Room r = list.get(i);
            if (r.id == null || r.box == null || !r.box.valid()) return "room " + i + " has no id or box";
            if (r.ruined == null || r.repaired == null) return "room " + r.id + " lacks a prefab";
            for (Station s : r.stations()) {
                if (s.at == null || s.at.length != 3 || !r.box.contains(s.at[0], s.at[1], s.at[2])) {
                    return "a station of " + r.id + " is outside its box";
                }
            }
            for (int j = 0; j < i; j++) {
                if (list.get(j).box.overlaps(r.box)) return "boxes of " + list.get(j).id + " and " + r.id + " overlap";
            }
        }
        return null;
    }
}
