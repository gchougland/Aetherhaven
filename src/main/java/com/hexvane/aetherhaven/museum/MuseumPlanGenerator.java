package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * {@code plan = generate(Wings + Exhibits + Rooms + Fixtures + SetPieces + spine)} over every installed pack
 * (DESIGN 4). OWNER: m2-plan. Until that role fills {@link #reload} and {@link #current}, the plan is
 * {@link Plan#EMPTY} and the first museum (MuseumInteriorLayout) keeps running the interior.
 *
 * <p>The nested records {@link Room} and {@link Plan} and the two turn functions are the SEAM every other role reads:
 * m2-plan fills how a plan is made, but does not change their components or the meaning of their methods without a
 * REQUEST to the coordinator.
 */
public final class MuseumPlanGenerator {
    /** {@code Server/Aetherhaven/Museum/Rooms} in the jar and in every pack. */
    public static final String ROOMS_PATH = "Server/Aetherhaven/Museum/Rooms";
    /** {@code Server/Aetherhaven/Museum/Exhibits}: more exhibits for a wing that exists. */
    public static final String EXHIBITS_PATH = "Server/Aetherhaven/Museum/Exhibits";
    /** {@code Server/Aetherhaven/Museum/Interior/spine.json}, core only. */
    public static final String SPINE_PATH = "Server/Aetherhaven/Museum/Interior/spine.json";
    /** The highest {@code "schema"} this Aetherhaven reads; a file with a higher number is left out with a log line. */
    public static final int SCHEMA = 1;
    /** Room ids of the spine, usable as {@code MuseumSetPiece.room}. */
    public static final String ROTUNDA = "rotunda";
    public static final String HALL = "hall";
    public static final String END = "end";

    private static final List<String> FACINGS = List.of("south", "east", "north", "west");
    private static volatile Plan current = Plan.EMPTY;

    private MuseumPlanGenerator() {}

    /**
     * A room as placed. Coordinates are INTERIOR WORLD cells.
     *
     * @param id            the room's id ({@code core_forge_line})
     * @param wingId        its wing, or {@code *} for the Receiving Room
     * @param nameLangKey   the room's own name ("The Forge Line"), for signs, the HUD line and the Directory
     * @param pack          the pack that brought it, or null for the core
     * @param order         its order in the walk
     * @param arm           {@code life}, {@code arms} or {@code town}
     * @param prefab        its prefab path
     * @param bay           the hall bay it opens on, 1 first
     * @param west          whether it is on the west side (as built) or turned for the east side
     * @param rotation      quarter turns the prefab was pasted with, 0 to 3
     * @param originX       the world cell the room's own {0, 0, 0} landed on
     * @param box           what the room covers: {minX, minY, minZ, maxX, maxY, maxZ}
     * @param doorwayInside the floor cell just inside its doorway, where travel lands (proof P15), or null
     * @param patrons       the room file's {@code patrons} cells as interior world cells, turned (DESIGN 5.4, m2-extras)
     */
    public record Room(
        @Nonnull String id,
        @Nonnull String wingId,
        @Nonnull String nameLangKey,
        @Nullable String pack,
        int order,
        @Nonnull String arm,
        @Nonnull String prefab,
        int bay,
        boolean west,
        int rotation,
        int originX,
        int originY,
        int originZ,
        @Nonnull int[] box,
        @Nullable int[] doorwayInside,
        @Nonnull List<int[]> patrons
    ) {
        public Room {
            List<int[]> kept = new ArrayList<>();
            if (patrons != null) {
                for (int[] cell : patrons) {
                    if (cell != null && cell.length == 3) {
                        kept.add(cell.clone());
                    }
                }
            }
            patrons = List.copyOf(kept);
        }
    }

    /**
     * The generated plan every role reads. Never null; empty until m2-plan generates one.
     *
     * @param rooms     every placed room, in walking order
     * @param mounts    every mount of every room
     * @param habitats  every habitat of every room, residents already given their seats
     * @param setPieces every set piece of the plan (cells still in room coordinates, see {@link #toWorld})
     * @param refusals  one line per file, room, slot or exhibit that was left out, as logged
     * @param inStorage slot keys ({@code wing:itemId}) of records whose exhibit has no place in this plan
     * @param signature SHA-256 over modules and prefab cells; a build is due when it differs from the town's
     */
    public record Plan(
        @Nonnull List<Room> rooms,
        @Nonnull List<MuseumMount> mounts,
        @Nonnull List<MuseumHabitat> habitats,
        @Nonnull List<MuseumSetPiece> setPieces,
        @Nonnull List<String> refusals,
        @Nonnull List<String> inStorage,
        @Nonnull String signature
    ) {
        public static final Plan EMPTY = new Plan(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), "");

        public Plan {
            rooms = List.copyOf(rooms);
            mounts = List.copyOf(mounts);
            habitats = List.copyOf(habitats);
            setPieces = List.copyOf(setPieces);
            refusals = List.copyOf(refusals);
            inStorage = List.copyOf(inStorage);
        }

        public boolean isEmpty() {
            return rooms.isEmpty();
        }

        @Nullable
        public Room room(@Nonnull String roomId) {
            for (Room room : rooms) {
                if (room.id().equals(roomId)) {
                    return room;
                }
            }
            return null;
        }

        /** The room whose box holds this cell, or null (the rotunda and the hall are not rooms). */
        @Nullable
        public Room roomAt(int x, int y, int z) {
            for (Room room : rooms) {
                int[] box = room.box();
                if (x >= box[0] && x <= box[3] && y >= box[1] && y <= box[4] && z >= box[2] && z <= box[5]) {
                    return room;
                }
            }
            return null;
        }

        /** The mount a Use on this cell means, or null. */
        @Nullable
        public MuseumMount mountAt(int x, int y, int z) {
            for (MuseumMount mount : mounts) {
                if (mount.usedAt(x, y, z)) {
                    return mount;
                }
            }
            return null;
        }

        @Nullable
        public MuseumMount mount(@Nonnull String roomId, @Nonnull String mountId) {
            for (MuseumMount mount : mounts) {
                if (mount.roomId().equals(roomId) && mount.id().equals(mountId)) {
                    return mount;
                }
            }
            return null;
        }

        /** The habitat a Use on this cell means (its hatch, gate or board), or null. */
        @Nullable
        public MuseumHabitat habitatAt(int x, int y, int z) {
            for (MuseumHabitat habitat : habitats) {
                if (habitat.usedAt(x, y, z)) {
                    return habitat;
                }
            }
            return null;
        }

        @Nullable
        public MuseumHabitat habitat(@Nonnull String roomId, @Nonnull String habitatId) {
            for (MuseumHabitat habitat : habitats) {
                if (habitat.roomId().equals(roomId) && habitat.id().equals(habitatId)) {
                    return habitat;
                }
            }
            return null;
        }

        /** DESIGN 4.4 {@code slotsAt(cell)}: every seat a Use on this cell could fill; the held item picks one. */
        @Nonnull
        public List<MuseumSeat> seatsAt(int x, int y, int z) {
            MuseumMount mount = mountAt(x, y, z);
            if (mount != null) {
                return mount.seats();
            }
            MuseumHabitat habitat = habitatAt(x, y, z);
            return habitat == null ? List.of() : habitat.residents();
        }

        /** Every seat of the plan: mounts first, then habitat residents. */
        @Nonnull
        public List<MuseumSeat> seats() {
            List<MuseumSeat> all = new ArrayList<>();
            for (MuseumMount mount : mounts) {
                all.addAll(mount.seats());
            }
            for (MuseumHabitat habitat : habitats) {
                all.addAll(habitat.residents());
            }
            return all;
        }

        /** The seat of an exhibit (by its own id, not an alias), or null when it has no place in this plan. */
        @Nullable
        public MuseumSeat seatFor(@Nonnull String wingId, @Nonnull String itemId) {
            for (MuseumSeat seat : seats()) {
                if (wingId.equals(seat.wingId()) && itemId.equals(seat.itemId())) {
                    return seat;
                }
            }
            return null;
        }

        /** The floor cell just inside a room's doorway, where travel lands, or null. */
        @Nullable
        public int[] travelCell(@Nonnull String roomId) {
            Room room = room(roomId);
            return room == null || room.doorwayInside() == null ? null : room.doorwayInside().clone();
        }

        /** A cell in a room's own coordinates as an interior world cell, or null when the room is not in the plan. */
        @Nullable
        public int[] toWorld(@Nonnull String roomId, int x, int y, int z) {
            Room room = room(roomId);
            if (room == null) {
                return null;
            }
            int[] turned = turnCell(room.rotation(), x, z);
            return new int[] {room.originX() + turned[0], room.originY() + y, room.originZ() + turned[1]};
        }

        /** A facing written in a room's own coordinates as it stands in the world. */
        @Nonnull
        public String toWorldFacing(@Nonnull String roomId, @Nonnull String facing) {
            Room room = room(roomId);
            return room == null ? facing : turnFacing(room.rotation(), facing);
        }
    }

    /** The plan of this server as last generated. Never null. */
    @Nonnull
    public static Plan current() {
        return current;
    }

    /**
     * Called once from MuseumBootstrap.register during plugin setup. m2-plan: register any system, component or
     * codec the generator and the interior service need here. Empty in B0.
     */
    static void register(@Nonnull com.hexvane.aetherhaven.AetherhavenPlugin core, @Nonnull com.hypixel.hytale.server.core.plugin.JavaPlugin host) {}

    /** m2-plan: called by its own generator once a plan is ready. */
    static void publish(@Nonnull Plan plan) {
        current = plan;
    }

    /**
     * Runs on every asset catalog reload (called from MuseumBootstrap.reloadCatalogs, after MuseumCatalog,
     * MuseumFixtureKinds and the set pieces were reloaded). m2-plan: remember the loader here; generate lazily at the
     * first museum access after the game's items are loaded, never in a boot hook (DESIGN 4.2 step 1).
     */
    public static void reload(@Nonnull ClassLoader loader) {}

    /** A room cell after {@code rotation} quarter turns about the room's anchor, as {x, z}. Measured by the spike. */
    @Nonnull
    public static int[] turnCell(int rotation, int x, int z) {
        return switch (Math.floorMod(rotation, 4)) {
            case 1 -> new int[] {z, -x};
            case 2 -> new int[] {-x, -z};
            case 3 -> new int[] {-z, x};
            default -> new int[] {x, z};
        };
    }

    /**
     * The ONE turn function of DESIGN 4.1: a facing after {@code rotation} quarter turns. Cells, facings, figure yaw,
     * posed yaw and specimen yaw are all turned through this and {@link #turnCell}.
     */
    @Nonnull
    public static String turnFacing(int rotation, @Nonnull String facing) {
        int index = FACINGS.indexOf(facing);
        return index < 0 ? facing : FACINGS.get(Math.floorMod(index + rotation, 4));
    }

    /**
     * Entity yaw in degrees for something whose front looks the way {@code facing} does: the rule of the first museum
     * ({@code MuseumInteriorLayout.Slot.yawRadians}: an entity at yaw 0 looks north), plus its own turn.
     */
    public static float yawDegrees(@Nonnull String facing, double turnDegrees) {
        double base = switch (facing) {
            case "west" -> 90;
            case "south" -> 180;
            case "east" -> 270;
            default -> 0;
        };
        return (float) ((base + turnDegrees) % 360.0);
    }
}
