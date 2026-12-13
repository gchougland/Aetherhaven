package com.hexvane.aetherhaven.museum;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hexvane.aetherhaven.museum.show.ShowHabitat;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        @Nonnull String signature,
        @Nonnull List<Room> spine
    ) {
        public static final Plan EMPTY = new Plan(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), "");

        /** A plan with no spine pieces (the checks' stub plans): spine ids then resolve through the layout's modules. */
        public Plan(
            @Nonnull List<Room> rooms, @Nonnull List<MuseumMount> mounts, @Nonnull List<MuseumHabitat> habitats, @Nonnull List<MuseumSetPiece> setPieces,
            @Nonnull List<String> refusals, @Nonnull List<String> inStorage, @Nonnull String signature
        ) {
            this(rooms, mounts, habitats, setPieces, refusals, inStorage, signature, List.of());
        }

        public Plan {
            spine = List.copyOf(spine);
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

        /**
         * A spine piece as pasted (m2-glue): {@code rotunda} (the hub when the spine is a hub), {@code hall} (the first
         * bay of the MAIN arm) and {@code end} (that arm's end wall); with several arms also {@code hall:<arm>} and
         * {@code end:<arm>} for each arm. The main arm is the one that is not turned (north, "arms"), else the first.
         * Origin, turn and box are in interior world cells, like a room's. Null when the plan carries no spine.
         */
        @Nullable
        public Room spine(@Nonnull String id) {
            for (Room piece : spine) {
                if (piece.id().equals(id)) {
                    return piece;
                }
            }
            return null;
        }

        /** A room or, failing that, a spine piece: whatever a set piece's {@code room} may name. */
        @Nullable
        public Room place(@Nonnull String id) {
            Room room = room(id);
            return room != null ? room : spine(id);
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
            Room room = place(roomId);
            if (room == null) {
                return null;
            }
            int[] turned = turnCell(room.rotation(), x, z);
            return new int[] {room.originX() + turned[0], room.originY() + y, room.originZ() + turned[1]};
        }

        /** A facing written in a room's own coordinates as it stands in the world. */
        @Nonnull
        public String toWorldFacing(@Nonnull String roomId, @Nonnull String facing) {
            Room room = place(roomId);
            return room == null ? facing : turnFacing(room.rotation(), facing);
        }
    }

    /** The plan of this server as last generated. Never null. */
    @Nonnull
    public static Plan current() {
        Generated forced = override;
        if (forced != null) {
            return forced.plan();
        }
        if (cached == null) {
            // Nobody asked for the layout yet: make the plan now if the game's items are there (never in a boot hook).
            try {
                generated();
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Museum plan: could not be generated");
            }
        }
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

    // ------------------------------------------------------------------------------------------- the generator

    /** The layout version every generated plan carries (the first museum ended at 4). */
    public static final int LAYOUT_VERSION = 5;
    /** Contract 4.2: the largest room, along its hall, away from it and tall. */
    static final int MAX_ALONG = 13, MAX_AWAY = 15, MAX_HEIGHT = 8;
    /** A room's {@code placement}: on a hall bay (the default), or at the far end of its arm's hall. */
    static final String PLACEMENT_BAY = "bay", PLACEMENT_END = "end";
    /**
     * An end room stands where the arm's end wall would, so its doorway wall must close the hall's mouth (8 wide and 11
     * high on the shipped hall, under a stepped vault): at least 10 along its doorway wall and 13 tall, at most 33 along,
     * 33 away and 24 tall. Its doorway wall may stand open anywhere within 4 cells either side of the doorway's centre and
     * up to y 11, where it looks into the hall and not the void.
     */
    static final int END_MIN_ALONG = 10, END_MAX_ALONG = 33, END_MAX_AWAY = 33, END_MIN_HEIGHT = 13, END_MAX_HEIGHT = 24,
        END_MOUTH_HALF = 4, END_MOUTH_TOP = 11;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Object LOCK = new Object();
    private static final Set<String> LEGACY_KINDS = Set.of("plinth", "case", "wall", "tank", "shelf");
    private static volatile ClassLoader source;
    private static volatile boolean noRooms;
    @Nullable
    private static volatile Generated cached;
    /** A plan forced by a check command for this server run. Never set by play. */
    @Nullable
    private static volatile Generated override;

    /** One arm of the hub: its id, how many quarter turns it is from the north arm, and plain bays before its first door. */
    record Arm(@Nonnull String id, int turn, int neck) {}

    /**
     * {@code Interior/spine.json}. Every arm is laid out as the proved straight hall running north of the rotunda
     * and then turned about the rotunda's centre: cell (x, z) goes to (z, pivot - x) for one quarter turn.
     */
    record Spine(
        int layoutVersion, @Nonnull String template, @Nonnull int[] origin, @Nonnull String shape, @Nonnull String rotunda, @Nonnull String hub,
        @Nonnull String bay, @Nonnull String end, @Nonnull String plug, int bayLength, int bayDoor, int hallMinX, int hallMaxX, int pivot,
        int maxBays, int overflowCopies, @Nonnull List<Arm> arms, @Nonnull int[] arrival, float arrivalYaw,
        @Nullable int[] exitDoor, @Nullable int[] ledger, @Nullable int[] crate, @Nullable int[] fossil
    ) {
        static final Spine STRAIGHT = new Spine(LAYOUT_VERSION, MuseumInteriorLayout.DEFAULT_TEMPLATE, new int[] {0, 128, 0}, "straight",
            "Museum/Gallery_Rotunda.prefab.json", "Museum/Gallery_Hub.prefab.json", "Museum/Gallery_Hall_Bay.prefab.json",
            "Museum/Gallery_Hall_End.prefab.json", "Museum/Gallery_Hall_Plug.prefab.json", 13, 6, 5, 12, 17, 6, 1,
            List.of(new Arm("life", 1, 0), new Arm("arms", 0, 1), new Arm("town", 3, 0)),
            new int[] {8, 1, 15}, 0f, new int[] {8, 1, 17}, new int[] {11, 1, 16}, new int[] {6, 1, 16}, new int[] {8, 2, 8});

        boolean isHub() {
            return "hub".equals(shape) && !arms.isEmpty();
        }

        @Nonnull
        Spine withShape(@Nonnull String other) {
            return new Spine(layoutVersion, template, origin, other, rotunda, hub, bay, end, plug, bayLength, bayDoor, hallMinX, hallMaxX, pivot,
                maxBays, overflowCopies, arms, arrival, arrivalYaw, exitDoor, ledger, crate, fossil);
        }

        /** The same spine with every arm's neck set to {@code neck}: with 0 the corner rooms of two arms collide. */
        @Nonnull
        Spine withNecks(int neck) {
            List<Arm> changed = new ArrayList<>();
            for (Arm arm : arms) {
                changed.add(new Arm(arm.id(), arm.turn(), neck));
            }
            return new Spine(layoutVersion, template, origin, shape, rotunda, hub, bay, end, plug, bayLength, bayDoor, hallMinX, hallMaxX, pivot,
                maxBays, overflowCopies, changed, arrival, arrivalYaw, exitDoor, ledger, crate, fossil);
        }
    }

    record SeatLine(int seat, @Nullable String itemId, double scale, double turn, double lift) {}

    record MountSpec(@Nonnull String id, int x, int y, int z, @Nonnull String kind, @Nonnull String facing, @Nonnull List<int[]> use,
        @Nullable String pose, @Nullable String poseComplete, int spareSeats, @Nonnull List<SeatLine> seats) {}

    record HabitatSpec(@Nonnull String id, @Nonnull String tag, @Nonnull String mode, int capacity, @Nonnull List<int[]> boxes, int fillAt,
        @Nullable int[] useCell, @Nullable String useKind, @Nullable String useFacing, @Nullable int[] boardCell, @Nullable String boardFacing,
        @Nonnull Map<String, double[]> homes, @Nullable String nameLangKey) {
        /** The shape before hkmuseum's {@code nameLangKey}. */
        HabitatSpec(@Nonnull String id, @Nonnull String tag, @Nonnull String mode, int capacity, @Nonnull List<int[]> boxes, int fillAt,
            @Nullable int[] useCell, @Nullable String useKind, @Nullable String useFacing, @Nullable int[] boardCell, @Nullable String boardFacing,
            @Nonnull Map<String, double[]> homes) {
            this(id, tag, mode, capacity, boxes, fillAt, useCell, useKind, useFacing, boardCell, boardFacing, homes, null);
        }
    }

    /** One {@code Rooms/<id>.json} as written, in the room's own coordinates. {@code pack} is null for this mod's own. */
    record RoomFile(@Nonnull String id, @Nonnull String wing, int order, @Nullable String arm, @Nonnull String nameLangKey, @Nullable String pack,
        boolean repeatable, @Nonnull String prefab, int sizeX, int sizeY, int sizeZ, @Nonnull String doorSide, int doorOffset,
        @Nonnull List<MountSpec> mounts, @Nonnull List<HabitatSpec> habitats, @Nonnull List<String> setPieces, @Nonnull List<int[]> patrons,
        @Nonnull String source, @Nonnull String placement) {
        /** The shape before end rooms: every room opens on a hall bay. */
        RoomFile(@Nonnull String id, @Nonnull String wing, int order, @Nullable String arm, @Nonnull String nameLangKey, @Nullable String pack,
            boolean repeatable, @Nonnull String prefab, int sizeX, int sizeY, int sizeZ, @Nonnull String doorSide, int doorOffset,
            @Nonnull List<MountSpec> mounts, @Nonnull List<HabitatSpec> habitats, @Nonnull List<String> setPieces, @Nonnull List<int[]> patrons,
            @Nonnull String source) {
            this(id, wing, order, arm, nameLangKey, pack, repeatable, prefab, sizeX, sizeY, sizeZ, doorSide, doorOffset, mounts, habitats, setPieces,
                patrons, source, PLACEMENT_BAY);
        }

        boolean core() {
            return pack == null;
        }

        /** Whether the room stands at the far end of its arm's hall, in place of the end wall ({@code "placement": "end"}). */
        boolean atEnd() {
            return PLACEMENT_END.equals(placement);
        }

        @Nonnull
        RoomFile as(@Nonnull String newId) {
            return new RoomFile(newId, wing, order, arm, nameLangKey, pack, repeatable, prefab, sizeX, sizeY, sizeZ, doorSide, doorOffset, mounts,
                habitats, setPieces, patrons, source, placement);
        }
    }

    /** One cell of a prefab as written (unturned): the block's name, its turn index, its filler and whether it holds a fluid. */
    record PrefabCell(int x, int y, int z, @Nonnull String block, int turn, int filler, boolean fluid) {}

    /** Reads a prefab's cells, or null when no pack here has it. The server reads the engine's buffer, a test the JSON. */
    interface Prefabs {
        @Nullable
        List<PrefabCell> cells(@Nonnull String prefab);
    }

    /**
     * Everything one generation made: the plan the new code reads, and the modules and old-kit slots the interior
     * service and the first museum's display code read. {@code checked} is false when the rooms could not be read
     * back against their prefabs (the game's items or packs were not there yet): such a result is never kept.
     */
    record Generated(@Nonnull Spine spine, @Nonnull Plan plan, @Nonnull List<MuseumInteriorLayout.Module> modules,
        @Nonnull List<MuseumInteriorLayout.Slot> legacySlots, @Nonnull List<String> placed, int roomFiles, boolean checked,
        @Nonnull Map<String, int[]> doors) {}

    /**
     * The plan this server would have with a changed spine (the hub, the straight hall, no necks). For the checks.
     */
    @Nonnull
    static Generated variant(@Nonnull java.util.function.UnaryOperator<Spine> change) {
        ClassLoader loader = loader();
        List<String> refusals = new ArrayList<>();
        List<RoomFile> rooms = readRooms(loader, refusals);
        List<MuseumWing> wings = new ArrayList<>();
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            if (wing.valid()) {
                wings.add(wing);
            }
        }
        return generate(change.apply(readSpine(loader, refusals)), rooms, wings, MuseumFixtures.setPieces(), serverPrefabs(), MuseumSettings.maxRooms(),
            MuseumFixtureKinds.posedFixtures(), refusals);
    }

    /**
     * m2-fix-packs: the plan this server would have with this mod's own room files only (same catalogue, spine and
     * set pieces), for the check that a pack's refused room leaves no hole and moves no core seat.
     */
    @Nonnull
    static Generated coreOnly() {
        ClassLoader loader = loader();
        List<String> refusals = new ArrayList<>();
        List<RoomFile> rooms = new ArrayList<>();
        for (RoomFile room : readRooms(loader, refusals)) {
            if (room.core()) {
                rooms.add(room);
            }
        }
        List<MuseumWing> wings = new ArrayList<>();
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            if (wing.valid()) {
                wings.add(wing);
            }
        }
        return generate(readSpine(loader, refusals), rooms, wings, MuseumFixtures.setPieces(), serverPrefabs(), MuseumSettings.maxRooms(),
            MuseumFixtureKinds.posedFixtures(), new ArrayList<>());
    }

    /** The plan of this server with its modules, or null when no pack ships a room. Never cached before it was checked. */
    @Nullable
    static Generated generated() {
        Generated forced = override;
        if (forced != null) {
            return forced;
        }
        Generated made = cached;
        if (made != null) {
            return made;
        }
        synchronized (LOCK) {
            if (cached != null) {
                return cached;
            }
            ClassLoader loader = source == null ? MuseumPlanGenerator.class.getClassLoader() : source;
            List<String> refusals = new ArrayList<>();
            if (noRooms) {
                return null;
            }
            List<RoomFile> rooms = readRooms(loader, refusals);
            if (rooms.isEmpty()) {
                // No pack ships a room: the first museum's fixed layout runs the interior. Remembered until a reload.
                noRooms = true;
                return null;
            }
            MuseumCatalog catalog = MuseumCatalog.current();
            boolean resolved = !catalog.wings().isEmpty();
            List<MuseumWing> wings = new ArrayList<>();
            for (MuseumWing wing : resolved ? catalog.wings() : MuseumCatalog.written()) {
                if (wing.valid()) {
                    wings.add(wing);
                }
            }
            if (wings.isEmpty()) {
                return null; // no catalogue at all yet: there is nothing to plan
            }
            Prefabs prefabs = resolved ? serverPrefabs() : null;
            made = generate(readSpine(loader, refusals), rooms, wings, MuseumFixtures.setPieces(), prefabs, MuseumSettings.maxRooms(),
                MuseumFixtureKinds.posedFixtures(), refusals);
            if (!made.checked()) {
                return made;
            }
            for (String line : made.plan().refusals()) {
                LOG.atWarning().log("%s", line);
            }
            LOG.atInfo().log("Museum plan: %s spine, %s room files, %s rooms placed %s, %s modules, %s mounts, %s seats, %s habitats, %s in storage, signature %s",
                made.spine().isHub() ? "hub" : "straight", made.roomFiles(), made.plan().rooms().size(), made.placed(), made.modules().size(),
                made.plan().mounts().size(), made.plan().seats().size(), made.plan().habitats().size(), made.plan().inStorage().size(),
                made.plan().signature());
            cached = made;
            current = made.plan();
            return made;
        }
    }

    /** Check commands only: force a plan for this server run, or null to go back to the server's own. */
    static void force(@Nullable Generated plan) {
        override = plan;
    }

    @Nonnull
    static ClassLoader loader() {
        return source == null ? MuseumPlanGenerator.class.getClassLoader() : source;
    }

    /** The engine's own view of a prefab. Null when the packs are not mounted yet. */
    @Nullable
    static Prefabs serverPrefabs() {
        try {
            if (!com.hexvane.aetherhaven.prefab.PrefabResolveUtil.assetPacksMounted()) {
                return null;
            }
        } catch (RuntimeException | LinkageError notOnAServer) {
            return null;
        }
        Map<String, List<PrefabCell>> seen = new HashMap<>();
        return prefab -> {
            if (seen.containsKey(prefab)) {
                return seen.get(prefab);
            }
            List<PrefabCell> cells = null;
            try {
                var buffer = com.hexvane.aetherhaven.prefab.PrefabResolveUtil.resolvePrefabBuffer(prefab);
                if (buffer != null) {
                    var sequence = com.hexvane.aetherhaven.construction.ConstructionPasteOps.buildSequence(
                        buffer, com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None);
                    var types = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap();
                    cells = new ArrayList<>();
                    for (var block : sequence.pendingBlocks()) {
                        var type = block.blockId() == 0 ? null : types.getAsset(block.blockId());
                        if (type == null && block.fluidId() == 0) {
                            continue;
                        }
                        cells.add(new PrefabCell(block.x(), block.y(), block.z(), type == null ? "" : type.getId(), block.blockRotation(),
                            block.filler(), block.fluidId() != 0));
                    }
                }
            } catch (RuntimeException e) {
                LOG.atWarning().log("Museum plan: prefab %s could not be read (%s)", prefab, e.toString());
            }
            seen.put(prefab, cells);
            return cells;
        };
    }

    // ---------------------------------------------------------------------------------------------------- reading

    /** {@code Interior/spine.json} of this mod, or the straight spine when it is missing or cannot be read. */
    @Nonnull
    static Spine readSpine(@Nonnull ClassLoader loader, @Nonnull List<String> refusals) {
        try (InputStream in = loader.getResourceAsStream(SPINE_PATH)) {
            if (in == null) {
                return Spine.STRAIGHT;
            }
            return parseSpine(new InputStreamReader(in, StandardCharsets.UTF_8), SPINE_PATH, refusals);
        } catch (Exception e) {
            refusals.add("Museum: " + SPINE_PATH + " could not be read (" + e + "); the straight hall is used");
            return Spine.STRAIGHT;
        }
    }

    @Nonnull
    static Spine parseSpine(@Nonnull Reader reader, @Nonnull String name, @Nonnull List<String> refusals) {
        JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
        Spine d = Spine.STRAIGHT;
        if (schemaOf(root) > SCHEMA) {
            refusals.add("Museum: " + name + " is schema " + schemaOf(root) + ", this Aetherhaven reads up to " + SCHEMA + "; left out");
            return d;
        }
        List<Arm> arms = new ArrayList<>();
        if (root.has("arms") && root.get("arms").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("arms")) {
                JsonObject arm = element.getAsJsonObject();
                String id = text(arm, "id", "");
                if (!id.isBlank()) {
                    arms.add(new Arm(id, Math.floorMod(integer(arm, "turn", 0), 4), Math.max(0, integer(arm, "neck", 0))));
                }
            }
        }
        float yaw = d.arrivalYaw();
        int[] arrival = d.arrival();
        if (root.has("arrival") && root.get("arrival").isJsonObject()) {
            JsonObject at = root.getAsJsonObject("arrival");
            arrival = cell(at.get("cell"), arrival);
            yaw = at.has("yawDegrees") ? at.get("yawDegrees").getAsFloat() : yaw;
        }
        return new Spine(integer(root, "layoutVersion", d.layoutVersion()), text(root, "template", d.template()), cell(root.get("origin"), d.origin()),
            text(root, "shape", "straight"), text(root, "rotunda", d.rotunda()), text(root, "hub", d.hub()), text(root, "bay", d.bay()),
            text(root, "end", d.end()), text(root, "plug", d.plug()), integer(root, "bayLength", d.bayLength()), integer(root, "bayDoor", d.bayDoor()),
            integer(root, "hallMinX", d.hallMinX()), integer(root, "hallMaxX", d.hallMaxX()), integer(root, "pivot", d.pivot()),
            Math.max(1, integer(root, "maxBaysPerArm", d.maxBays())), Math.max(0, integer(root, "overflowCopies", d.overflowCopies())),
            arms.isEmpty() ? d.arms() : arms, arrival, yaw, cell(root.get("exitDoor"), null), cell(root.get("ledger"), null),
            cell(root.get("donationCrate"), null), cell(root.get("fossilDais"), null));
    }

    /**
     * The rooms every pack ships, this mod's own first. A second room with an id already read is left out with one
     * line (the first one read wins). This mod's jar is on the classpath and is also a registered pack, so a file
     * with the same name and the same id read a second time is the same file and is skipped without a line.
     */
    @Nonnull
    static List<RoomFile> readRooms(@Nonnull ClassLoader loader, @Nonnull List<String> refusals) {
        Map<String, RoomFile> byId = new LinkedHashMap<>();
        Set<String> coreFiles = new HashSet<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, ROOMS_PATH + "/")) {
            String file = path.substring(path.lastIndexOf('/') + 1);
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    RoomFile room = parseRoom(new InputStreamReader(in, StandardCharsets.UTF_8), null, file, refusals);
                    coreFiles.add(file);
                    keep(byId, room, refusals);
                }
            } catch (Exception e) {
                refusals.add("Museum: room file " + file + " could not be read and is left out (" + e + ")");
            }
        }
        try {
            // m2-fix-packs (hunt2_saves 5): packs by name, then file, so the first of two claims is the same every boot.
            List<AetherhavenPackAssetScanner.PackJsonFile> packFiles = new ArrayList<>(AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(ROOMS_PATH));
            packFiles.sort(Comparator.comparing(AetherhavenPackAssetScanner.PackJsonFile::packName)
                .thenComparing(file -> file.absolutePath().getFileName().toString()));
            for (var file : packFiles) {
                String name = file.absolutePath().getFileName().toString();
                if (coreFiles.contains(name)) {
                    // This mod's jar is also a registered pack: its own copy is the same bytes and is skipped quietly.
                    // Another pack's file under a core file's name is left out with one line (hunt2_saves 9).
                    if (!sameBytes(loader, ROOMS_PATH + "/" + name, file.absolutePath())) {
                        refusals.add(sameNameLine(ROOMS_PATH + "/" + name, file.packName()));
                    }
                    continue;
                }
                try (InputStream in = Files.newInputStream(file.absolutePath())) {
                    keep(byId, parseRoom(new InputStreamReader(in, StandardCharsets.UTF_8), file.packName(), name, refusals), refusals);
                } catch (Exception e) {
                    refusals.add("Museum: room file " + name + " of pack " + file.packName() + " could not be read and is left out (" + e + ")");
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.atFine().log("Museum plan: the packs could not be listed for rooms (%s)", e.toString());
        }
        return new ArrayList<>(byId.values());
    }

    /** The one line for a pack file that has the path of one of this mod's files (the pack checker's words). */
    @Nonnull
    static String sameNameLine(@Nonnull String path, @Nonnull String pack) {
        return "Museum: " + path + " of pack " + pack + " has the same path as a file of Aetherhaven and would replace it; rename it (left out)";
    }

    /** Whether a pack's file holds exactly the bytes of this mod's resource of that path (the mod's own pack). */
    static boolean sameBytes(@Nonnull ClassLoader loader, @Nonnull String resource, @Nonnull java.nio.file.Path file) {
        try (InputStream in = loader.getResourceAsStream(resource)) {
            return in != null && java.util.Arrays.equals(in.readAllBytes(), Files.readAllBytes(file));
        } catch (Exception e) {
            return false;
        }
    }

    private static void keep(@Nonnull Map<String, RoomFile> byId, @Nullable RoomFile room, @Nonnull List<String> refusals) {
        if (room == null) {
            return;
        }
        RoomFile first = byId.putIfAbsent(room.id(), room);
        if (first != null) {
            refusals.add("Museum: room " + room.id() + " of " + (room.pack() == null ? "the core" : "pack " + room.pack()) + " (" + room.source()
                + ") is left out, a room with that id was already read from " + (first.pack() == null ? "the core" : "pack " + first.pack()));
        }
    }

    /** One room file. Null (with one line) when it has no id, wing or prefab, or its schema is newer than this mod reads. */
    @Nullable
    static RoomFile parseRoom(@Nonnull Reader reader, @Nullable String pack, @Nonnull String source, @Nonnull List<String> refusals) {
        JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
        if (schemaOf(root) > SCHEMA) {
            refusals.add("Museum: " + source + " is schema " + schemaOf(root) + ", this Aetherhaven reads up to " + SCHEMA + "; left out");
            return null;
        }
        String id = text(root, "id", "");
        String wing = text(root, "wing", "");
        String prefab = text(root, "prefab", "");
        if (id.isBlank() || wing.isBlank() || prefab.isBlank()) {
            refusals.add("Museum: room file " + source + " has no id, wing or prefab and is left out");
            return null;
        }
        int[] size = cell(root.get("size"), new int[] {15, 8, 13});
        String side = "east";
        int offset = 6;
        if (root.has("doorway") && root.get("doorway").isJsonObject()) {
            JsonObject door = root.getAsJsonObject("doorway");
            side = text(door, "side", "east");
            offset = integer(door, "offset", offset);
        }
        // Slot lines to mounts: the first line of a mount carries the cell; later lines of the same mount add seats.
        Map<String, MountSpec> mounts = new LinkedHashMap<>();
        Map<String, List<SeatLine>> seats = new HashMap<>();
        int line = 0;
        if (root.has("slots") && root.get("slots").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("slots")) {
                line++;
                try {
                    JsonObject slot = element.getAsJsonObject();
                    String mountId = text(slot, "mount", "slot" + line);
                    String itemId = text(slot, "itemId", "");
                    MountSpec known = mounts.get(mountId);
                    if (known == null) {
                        int[] at = cell(slot.get("cell"), null);
                        if (at == null) {
                            refusals.add("Museum: room " + id + " slot line " + line + " (" + mountId + ") has no cell and is left out");
                            continue;
                        }
                        List<int[]> use = new ArrayList<>();
                        if (slot.has("use") && slot.get("use").isJsonArray()) {
                            for (JsonElement cell : slot.getAsJsonArray("use")) {
                                int[] c = cell(cell, null);
                                if (c != null) {
                                    use.add(c);
                                }
                            }
                        }
                        List<SeatLine> own = new ArrayList<>();
                        seats.put(mountId, own);
                        known = new MountSpec(mountId, at[0], at[1], at[2], text(slot, "kind", "plinth"), text(slot, "facing", "south"), use,
                            textOrNull(slot, "pose"), textOrNull(slot, "poseComplete"), Math.max(0, integer(slot, "seats", 0)), own);
                        mounts.put(mountId, known);
                    }
                    if (!itemId.isBlank()) {
                        List<SeatLine> own = seats.get(mountId);
                        own.add(new SeatLine(integer(slot, "seat", own.size()), itemId, number(slot, "scale"), number(slot, "turn"), number(slot, "lift")));
                    }
                } catch (RuntimeException bad) {
                    refusals.add("Museum: room " + id + " slot line " + line + " could not be read and is left out (" + bad + ")");
                }
            }
        }
        // m2-fix-packs (hunt2_saves 4): a mount's bound seats are numbered 0, 1, 2 ... with no number twice and no
        // gap, or two items fight over one seat key and one of them can never be placed. Same words as the checker.
        String seatRule = seatNumbering(seats, mounts.keySet());
        if (seatRule != null) {
            refusals.add("Museum: room " + id + " refused: " + seatRule);
            return null;
        }
        List<HabitatSpec> habitats = new ArrayList<>();
        if (root.has("habitats") && root.get("habitats").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("habitats")) {
                try {
                    JsonObject h = element.getAsJsonObject();
                    List<int[]> boxes = new ArrayList<>();
                    if (h.has("boxes") && h.get("boxes").isJsonArray()) {
                        for (JsonElement box : h.getAsJsonArray("boxes")) {
                            JsonArray pair = box.getAsJsonArray();
                            int[] a = cell(pair.get(0), null);
                            int[] b = cell(pair.get(1), null);
                            if (a != null && b != null) {
                                boxes.add(new int[] {Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
                                    Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])});
                            }
                        }
                    }
                    JsonObject use = h.has("use") && h.get("use").isJsonObject() ? h.getAsJsonObject("use") : null;
                    JsonObject board = h.has("board") && h.get("board").isJsonObject() ? h.getAsJsonObject("board") : null;
                    Map<String, double[]> homes = new LinkedHashMap<>();
                    if (h.has("homes") && h.get("homes").isJsonObject()) {
                        for (var home : h.getAsJsonObject("homes").entrySet()) {
                            JsonArray p = home.getValue().getAsJsonArray();
                            homes.put(home.getKey(), new double[] {p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble()});
                        }
                    }
                    String habitatId = text(h, "id", "");
                    if (habitatId.isBlank() || boxes.isEmpty()) {
                        refusals.add("Museum: room " + id + " has a habitat with no id or no box; it is left out");
                        continue;
                    }
                    habitats.add(new HabitatSpec(habitatId, text(h, "tag", habitatId), text(h, "mode", MuseumHabitat.SWIM),
                        Math.max(1, integer(h, "capacity", 1)), boxes, Math.max(0, integer(h, "fillAt", 0)),
                        use == null ? null : cell(use.get("cell"), null), use == null ? null : text(use, "kind", "keepers_hatch"),
                        use == null ? null : text(use, "facing", "south"), board == null ? null : cell(board.get("cell"), null),
                        board == null ? null : text(board, "facing", "south"), homes, textOrNull(h, "nameLangKey")));
                } catch (RuntimeException bad) {
                    refusals.add("Museum: room " + id + " has a habitat that could not be read; it is left out (" + bad + ")");
                }
            }
        }
        List<String> pieces = new ArrayList<>();
        if (root.has("setPieces") && root.get("setPieces").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("setPieces")) {
                pieces.add(element.getAsString());
            }
        }
        List<int[]> patrons = new ArrayList<>();
        if (root.has("patrons") && root.get("patrons").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("patrons")) {
                int[] c = cell(element, null);
                if (c != null) {
                    patrons.add(c);
                }
            }
        }
        return new RoomFile(id, wing, integer(root, "order", 1000), textOrNull(root, "arm"), text(root, "nameLangKey", ""), pack,
            root.has("repeatable") && root.get("repeatable").getAsBoolean(), prefab, size[0], size[1], size[2], side, offset,
            new ArrayList<>(mounts.values()), habitats, pieces, patrons, source, text(root, "placement", PLACEMENT_BAY));
    }

    /** The first mount whose bound seat numbers are not exactly 0 to n-1, as the refusal reason, or null. */
    @Nullable
    static String seatNumbering(@Nonnull Map<String, List<SeatLine>> seats, @Nonnull java.util.Collection<String> order) {
        for (String mountId : order) {
            List<SeatLine> own = seats.getOrDefault(mountId, List.of());
            Set<Integer> used = new HashSet<>();
            List<Integer> numbers = new ArrayList<>();
            for (SeatLine seat : own) {
                if (!used.add(seat.seat())) {
                    return "mount " + mountId + " uses seat " + seat.seat() + " twice";
                }
                numbers.add(seat.seat());
            }
            for (int n = 0; n < own.size(); n++) {
                if (!used.contains(n)) {
                    numbers.sort(Comparator.naturalOrder());
                    return "mount " + mountId + " has seats " + numbers + "; seat numbers go 0, 1, 2 with no gap";
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------- plan-time readback

    /** The outward step of a doorway wall as {dx, dz}. */
    @Nonnull
    private static int[] outward(@Nonnull String side) {
        return switch (side) {
            case "west" -> new int[] {-1, 0};
            case "north" -> new int[] {0, -1};
            case "south" -> new int[] {0, 1};
            default -> new int[] {1, 0};
        };
    }

    /** The doorway's centre cell in its wall, at floor level, as {x, z} in the room's own coordinates. */
    @Nonnull
    private static int[] doorCell(@Nonnull RoomFile room) {
        return switch (room.doorSide()) {
            case "west" -> new int[] {0, room.doorOffset()};
            case "north" -> new int[] {room.doorOffset(), 0};
            case "south" -> new int[] {room.doorOffset(), room.sizeZ() - 1};
            default -> new int[] {room.sizeX() - 1, room.doorOffset()};
        };
    }

    /**
     * DESIGN 4.2 step 2: a room checked against its own prefab. Returns the reason it is refused, or null. A room
     * that lies is refused whole; the line names the slot, the cell, what is there and what was wanted.
     */
    @Nullable
    static String refusalOf(@Nonnull RoomFile room, @Nullable List<PrefabCell> cells) {
        if (cells == null) {
            return "its prefab " + room.prefab() + " is in no pack here";
        }
        if (!List.of("east", "west", "north", "south").contains(room.doorSide())) {
            return "doorway side " + room.doorSide() + " is not east, west, north or south";
        }
        if (!PLACEMENT_BAY.equals(room.placement()) && !PLACEMENT_END.equals(room.placement())) {
            return "placement " + room.placement() + " is not bay or end";
        }
        // Contract 4.2: a room is at most 13 along its hall, 15 away from it and 8 tall. Only rooms are checked for
        // overlap when placed, never hall bays, so a bigger room could stand inside another arm's hall.
        boolean sideways = "north".equals(room.doorSide()) || "south".equals(room.doorSide());
        int lengthAlong = sideways ? room.sizeX() : room.sizeZ();
        int away = sideways ? room.sizeZ() : room.sizeX();
        if (room.atEnd()) {
            if (lengthAlong > END_MAX_ALONG || away > END_MAX_AWAY || room.sizeY() > END_MAX_HEIGHT || lengthAlong < END_MIN_ALONG || away < 5
                || room.sizeY() < END_MIN_HEIGHT) {
                return "size " + room.sizeX() + "," + room.sizeY() + "," + room.sizeZ() + " is " + lengthAlong + " along its doorway wall, " + away
                    + " away from it and " + room.sizeY() + " tall; an end room is " + END_MIN_ALONG + " to " + END_MAX_ALONG + " along, 5 to "
                    + END_MAX_AWAY + " away and " + END_MIN_HEIGHT + " to " + END_MAX_HEIGHT + " tall";
            }
            if (room.doorOffset() < END_MOUTH_HALF + 1 || room.doorOffset() > lengthAlong - END_MOUTH_HALF - 2) {
                return "doorway offset " + room.doorOffset() + " leaves no room for the hall's mouth (an end room's is " + (END_MOUTH_HALF + 1) + " to "
                    + (lengthAlong - END_MOUTH_HALF - 2) + " for a wall " + lengthAlong + " long)";
            }
        } else if (lengthAlong > MAX_ALONG || away > MAX_AWAY || room.sizeY() > MAX_HEIGHT || lengthAlong < 3 || away < 2 || room.sizeY() < 5) {
            return "size " + room.sizeX() + "," + room.sizeY() + "," + room.sizeZ() + " is " + lengthAlong + " along the hall, " + away + " away from it and "
                + room.sizeY() + " tall; a room is 3 to " + MAX_ALONG + " along, 2 to " + MAX_AWAY + " away and 5 to " + MAX_HEIGHT + " tall";
        }
        // A doorway off the wall would read as open (no prefab cell there) and pass: it must sit inside the wall,
        // its three cells clear of the corners.
        if (!room.atEnd() && (room.doorOffset() < 2 || room.doorOffset() > lengthAlong - 3)) {
            return "doorway offset " + room.doorOffset() + " is not inside its " + room.doorSide() + " wall (2 to " + (lengthAlong - 3) + " for a wall " + lengthAlong + " long)";
        }
        Map<Long, PrefabCell> at = new HashMap<>();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (PrefabCell cell : cells) {
            if (cell.block().isEmpty()) {
                continue; // a cell that holds only a fluid is not a block (the old rooms carry their own water)
            }
            at.put(key(cell.x(), cell.y(), cell.z()), cell);
            minX = Math.min(minX, cell.x());
            minY = Math.min(minY, cell.y());
            minZ = Math.min(minZ, cell.z());
            maxX = Math.max(maxX, cell.x());
            maxY = Math.max(maxY, cell.y());
            maxZ = Math.max(maxZ, cell.z());
        }
        if (cells.isEmpty() || minX != 0 || minY != 0 || minZ != 0 || maxX != room.sizeX() - 1 || maxY != room.sizeY() - 1 || maxZ != room.sizeZ() - 1) {
            return "size says " + room.sizeX() + "," + room.sizeY() + "," + room.sizeZ() + " but its prefab covers " + minX + "," + minY + "," + minZ
                + " to " + maxX + "," + maxY + "," + maxZ + " (it must start at 0,0,0 and be exactly that size)";
        }
        // m2-fix-packs (hunt2_saves 3): every rule below is one the pack checker refuses, in the checker's own words
        // (tools/museum_pack_check.py prints "room <id> refused: <the same reason>").
        int wet = 0;
        for (PrefabCell cell : cells) {
            wet += cell.fluid() ? 1 : 0;
        }
        if (wet > 0) {
            return "it holds " + wet + " fluid cells; water is written by code from a habitat's boxes, never by the prefab";
        }
        for (PrefabCell cell : cells) {
            if (cell.block().startsWith("Water") || cell.block().startsWith("Lava") || cell.block().startsWith("Fluid")) {
                return cell.block() + " at " + cell.x() + "," + cell.y() + "," + cell.z() + ": no water or lava in a room prefab";
            }
        }
        int[] door = doorCell(room);
        int[] out = outward(room.doorSide());
        // The doorway's wall cells and the layer just inside them: a visitor walks through both.
        for (int depth = 0; depth <= 1; depth++) {
            for (int along = -1; along <= 1; along++) {
                for (int y = 1; y <= 3; y++) {
                    int x = door[0] + (out[0] == 0 ? along : 0) - out[0] * depth;
                    int z = door[1] + (out[1] == 0 ? along : 0) - out[1] * depth;
                    PrefabCell block = at.get(key(x, y, z));
                    if (block != null) {
                        return "doorway cell " + x + "," + y + "," + z + " holds " + block.block() + ", it must be open (3 wide, 3 high from y 1, centred on offset "
                            + room.doorOffset() + " of the " + room.doorSide() + " wall)";
                    }
                }
            }
        }
        String holes = shellHoles(room, at, door, out);
        if (holes != null) {
            return holes;
        }
        Map<Long, String> owner = new HashMap<>();
        for (MountSpec mount : room.mounts()) {
            MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
            if (kind == null) {
                return "slot " + mount.id() + " at " + mount.x() + "," + mount.y() + "," + mount.z() + " names kind " + mount.kind() + ", which no pack here has";
            }
            if (FACINGS.indexOf(mount.facing()) < 0) {
                return "slot " + mount.id() + " at " + mount.x() + "," + mount.y() + "," + mount.z() + " faces " + mount.facing() + ", which is no direction";
            }
            PrefabCell block = at.get(key(mount.x(), mount.y(), mount.z()));
            String holds = block == null ? "nothing" : block.block();
            if (block == null || !kind.blocks().contains(block.block())) {
                return "slot " + mount.id() + " at " + mount.x() + "," + mount.y() + "," + mount.z() + " holds " + holds + ", wanted " + kind.block();
            }
            if (block.filler() != 0 || block.turn() != FACINGS.indexOf(mount.facing())) {
                return "slot " + mount.id() + " at " + mount.x() + "," + mount.y() + "," + mount.z() + " holds " + holds + " turned "
                    + (block.turn() >= 0 && block.turn() < 4 ? FACINGS.get(block.turn()) : "turn " + block.turn()) + (block.filler() != 0 ? " (not its anchor cell)" : "")
                    + ", wanted " + kind.block() + " facing " + mount.facing();
            }
            String fixture = fixtureRefusal(room, mount, kind, at, owner);
            if (fixture != null) {
                return fixture;
            }
        }
        for (HabitatSpec spec : room.habitats()) {
            for (int[] box : spec.boxes()) {
                int[] size = {room.sizeX(), room.sizeY(), room.sizeZ()};
                for (int axis = 0; axis < 3; axis++) {
                    if (box[axis] < 1 || box[axis + 3] > size[axis] - 2) {
                        return "habitat " + spec.id() + " box [" + box[0] + ", " + box[1] + ", " + box[2] + "] to [" + box[3] + ", " + box[4] + ", " + box[5]
                            + "] is not inside the room's walls";
                    }
                }
            }
        }
        for (HabitatSpec spec : room.habitats()) {
            MuseumHabitat local = new MuseumHabitat(room.id(), spec.id(), room.wing(), spec.tag(), spec.mode(), spec.capacity(), spec.boxes(), spec.fillAt(),
                spec.useCell() == null ? null : new MuseumHabitat.Use(spec.useCell()[0], spec.useCell()[1], spec.useCell()[2],
                    spec.useKind() == null ? "keepers_hatch" : spec.useKind(), spec.useFacing() == null ? "south" : spec.useFacing()),
                spec.boardCell() == null ? null : new MuseumHabitat.Board(spec.boardCell()[0], spec.boardCell()[1], spec.boardCell()[2],
                    spec.boardFacing() == null ? "south" : spec.boardFacing()),
                spec.homes(), List.of());
            String reason = ShowHabitat.refusal(local, c -> c != null && c.length == 3 && at.containsKey(key(c[0], c[1], c[2])));
            if (reason != null) {
                return "habitat " + spec.id() + ": " + reason;
            }
            if (spec.useCell() != null) {
                MuseumFixtureKind kind = MuseumFixtureKinds.of(spec.useKind());
                PrefabCell block = at.get(key(spec.useCell()[0], spec.useCell()[1], spec.useCell()[2]));
                if (kind != null && (block == null || !kind.blocks().contains(block.block()))) {
                    return "habitat " + spec.id() + " use at " + spec.useCell()[0] + "," + spec.useCell()[1] + "," + spec.useCell()[2] + " holds "
                        + (block == null ? "nothing" : block.block()) + ", wanted " + kind.block();
                }
            }
        }
        return null;
    }

    /**
     * The shell must be closed but for the doorway (a room stands in a void): every cell of the floor, the ceiling and
     * the four walls holds a block. Cells are walked in the checker's order so its "first" cells are the same.
     */
    @Nullable
    private static String shellHoles(@Nonnull RoomFile room, @Nonnull Map<Long, PrefabCell> at, @Nonnull int[] door, @Nonnull int[] out) {
        int sx = room.sizeX(), sy = room.sizeY(), sz = room.sizeZ();
        Set<Long> doorway = new HashSet<>();
        // An end room's doorway wall faces the hall's mouth: open cells there look into the hall, never the void.
        int half = room.atEnd() ? END_MOUTH_HALF : 1;
        int top = room.atEnd() ? END_MOUTH_TOP : 3;
        for (int along = -half; along <= half; along++) {
            for (int y = 1; y <= top; y++) {
                doorway.add(key(door[0] + (out[0] == 0 ? along : 0), y, door[1] + (out[1] == 0 ? along : 0)));
            }
        }
        List<int[]> holes = new ArrayList<>();
        java.util.function.BiConsumer<int[], Boolean> look = (c, skip) -> {
            if (!at.containsKey(key(c[0], c[1], c[2])) && !doorway.contains(key(c[0], c[1], c[2]))) {
                holes.add(c);
            }
        };
        for (int x = 0; x < sx; x++) {
            for (int z = 0; z < sz; z++) {
                look.accept(new int[] {x, 0, z}, false);
                look.accept(new int[] {x, sy - 1, z}, false);
            }
        }
        for (int y = 1; y < sy - 1; y++) {
            for (int x = 0; x < sx; x++) {
                look.accept(new int[] {x, y, 0}, false);
                look.accept(new int[] {x, y, sz - 1}, false);
            }
            for (int z = 1; z < sz - 1; z++) {
                look.accept(new int[] {0, y, z}, false);
                look.accept(new int[] {sx - 1, y, z}, false);
            }
        }
        if (holes.isEmpty()) {
            return null;
        }
        List<String> first = new ArrayList<>();
        for (int[] c : holes.subList(0, Math.min(4, holes.size()))) {
            first.add(c[0] + "," + c[1] + "," + c[2]);
        }
        return holes.size() + " holes in the shell, first " + String.join(", ", first);
    }

    /**
     * One mount's fixture against its prefab (m2-fix-packs, hunt2_saves 3): every cell of the fixture inside the room
     * and free of other blocks, no cell shared with another mount, a block show's exhibit cell air (the generator's
     * own seat point, as ShowBlock writes it), a figure's two cells free, every use cell a block, and no more seats
     * than the kind holds. Null when it is sound.
     */
    @Nullable
    private static String fixtureRefusal(
        @Nonnull RoomFile room, @Nonnull MountSpec mount, @Nonnull MuseumFixtureKind kind, @Nonnull Map<Long, PrefabCell> at, @Nonnull Map<Long, String> owner
    ) {
        String id = mount.id();
        int x = mount.x(), y = mount.y(), z = mount.z();
        int[] right = rightOf(mount.facing());
        int[] front = frontOf(mount.facing());
        List<int[]> cells = new ArrayList<>();
        if (LEGACY_KINDS.contains(mount.kind())) {
            cells.addAll(new MuseumInteriorLayout.Slot(room.wing(), "", x, y, z, mount.kind(), mount.facing()).cells());
        } else {
            cells.add(new int[] {x, y, z});
            for (int[] c : kind.cells()) {
                if (c[0] != 0 || c[1] != 0 || c[2] != 0) {
                    cells.add(new int[] {x + c[0] * right[0] + c[2] * front[0], y + c[1], z + c[0] * right[1] + c[2] * front[1]});
                }
            }
        }
        for (int i = 0; i < cells.size(); i++) {
            int[] c = cells.get(i);
            String where = c[0] + "," + c[1] + "," + c[2];
            String first = owner.putIfAbsent(key(c[0], c[1], c[2]), id);
            if (first != null && !first.equals(id)) {
                return "mount " + id + " and mount " + first + " share the cell " + where;
            }
            if (i > 0) {
                PrefabCell held = at.get(key(c[0], c[1], c[2]));
                if (held != null && !kind.blocks().contains(held.block())) {
                    return "mount " + id + " needs " + where + " free for its fixture, it holds " + held.block();
                }
            }
            if (c[0] < 0 || c[0] >= room.sizeX() || c[1] < 0 || c[1] >= room.sizeY() || c[2] < 0 || c[2] >= room.sizeZ()) {
                return "mount " + id + " reaches outside the room at " + where;
            }
        }
        if (MuseumShows.BLOCK.equals(kind.show())) {
            double[] p = kind.seats().isEmpty() ? new double[] {0, 1.0, 0} : kind.seats().get(0).point();
            int ex = (int) Math.floor(x + 0.5 + p[0] * right[0] + p[2] * front[0]);
            int ey = (int) Math.floor(y + p[1]);
            int ez = (int) Math.floor(z + 0.5 + p[0] * right[1] + p[2] * front[1]);
            PrefabCell held = at.get(key(ex, ey, ez));
            if (held != null) {
                return "mount " + id + " shows a real block at " + ex + "," + ey + "," + ez + ", which must be air; it holds " + held.block();
            }
            if (p[2] >= 1) {
                // A block shown in FRONT (the Picture Frame): every cell in front of the fixture stays air.
                for (int[] c : kind.cells()) {
                    int fx = x + c[0] * right[0] + (c[2] + 1) * front[0];
                    int fy = y + c[1];
                    int fz = z + c[0] * right[1] + (c[2] + 1) * front[1];
                    PrefabCell ahead = at.get(key(fx, fy, fz));
                    if ((fx != ex || fy != ey || fz != ez) && ahead != null) {
                        return "mount " + id + " needs the cell " + fx + "," + fy + "," + fz + " in front of it free, it holds " + ahead.block();
                    }
                }
            }
        }
        if (MuseumShows.FIGURE.equals(kind.show())) {
            for (int up = 1; up <= 2; up++) {
                if (at.containsKey(key(x, y + up, z))) {
                    return "the figure on mount " + id + " needs " + x + "," + (y + up) + "," + z + " free";
                }
            }
        }
        for (int[] use : mount.use()) {
            if (!at.containsKey(key(use[0], use[1], use[2]))) {
                return "mount " + id + ": use cell " + java.util.Arrays.toString(use) + " holds no block";
            }
        }
        int seats = mount.seats().size() + mount.spareSeats();
        int holdsSeats = Math.max(1, kind.seats().size());
        if (seats > holdsSeats) {
            return "mount " + id + " has " + seats + " seats, kind " + mount.kind() + " holds " + holdsSeats;
        }
        return null;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 4096) << 20) | (z + 4096);
    }

    /** The cell a visitor lands on just inside the doorway, in the room's own coordinates: a floor with two cells of air. */
    @Nullable
    private static int[] landing(@Nonnull RoomFile room, @Nullable List<PrefabCell> cells) {
        int[] door = doorCell(room);
        int[] out = outward(room.doorSide());
        if (cells == null) {
            return new int[] {door[0] - out[0], 1, door[1] - out[1]};
        }
        Set<Long> at = new HashSet<>();
        for (PrefabCell cell : cells) {
            if (!cell.block().isEmpty()) {
                at.add(key(cell.x(), cell.y(), cell.z()));
            }
        }
        for (int step = 1; step <= 4; step++) {
            int x = door[0] - out[0] * step;
            int z = door[1] - out[1] * step;
            for (int y = 1; y <= 3; y++) {
                if (at.contains(key(x, y - 1, z)) && !at.contains(key(x, y, z)) && !at.contains(key(x, y + 1, z))) {
                    return new int[] {x, y, z};
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------ generating

    /** A cell {x, z} of the north arm turned {@code quarter} quarter turns about the rotunda's centre. */
    @Nonnull
    static int[] aboutPivot(int quarter, int pivot, int x, int z) {
        return switch (Math.floorMod(quarter, 4)) {
            case 1 -> new int[] {z, pivot - x};
            case 2 -> new int[] {pivot - x, pivot - z};
            case 3 -> new int[] {pivot - z, x};
            default -> new int[] {x, z};
        };
    }

    /** m2-hall7: the box of a spine prefab's real blocks pasted unturned at {@code o}, or {@code fallback} when unread. */
    @Nonnull
    static int[] cellBox(@Nullable Prefabs prefabs, @Nonnull String prefab, @Nonnull int[] o, @Nonnull int[] fallback) {
        List<PrefabCell> cells = prefabs == null ? null : prefabs.cells(prefab);
        if (cells == null || cells.isEmpty()) {
            return fallback;
        }
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (PrefabCell cell : cells) {
            if (cell.block().isEmpty() && !cell.fluid()) {
                continue;
            }
            int[] at = {o[0] + cell.x(), o[1] + cell.y(), o[2] + cell.z()};
            for (int i = 0; i < 3; i++) {
                box[i] = Math.min(box[i], at[i]);
                box[i + 3] = Math.max(box[i + 3], at[i]);
            }
        }
        return box[0] == Integer.MAX_VALUE ? fallback : box;
    }

    /** m2-hall7: how many cells tall a spine prefab is (from y 0), or {@code fallback} when it is not read. */
    static int cellHeight(@Nullable Prefabs prefabs, @Nonnull String prefab, int fallback) {
        List<PrefabCell> cells = prefabs == null ? null : prefabs.cells(prefab);
        if (cells == null || cells.isEmpty()) {
            return fallback;
        }
        int top = 0;
        for (PrefabCell cell : cells) {
            top = Math.max(top, cell.y());
        }
        return top + 1;
    }

    /**
     * The hall's mouth, read from the bay prefab's cross-section at its far end: {centre x, lowest open x, highest open
     * x, highest open y} in hall-local cells, the centre being where an end room's doorway stands. Open means no block
     * below the first full row above the floor. Null when the prefab is not read or has no opening.
     */
    @Nullable
    static int[] hallMouth(@Nullable Prefabs prefabs, @Nonnull String bay) {
        List<PrefabCell> cells = prefabs == null ? null : prefabs.cells(bay);
        if (cells == null || cells.isEmpty()) {
            return null;
        }
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxY = 0;
        for (PrefabCell cell : cells) {
            minX = Math.min(minX, cell.x());
            maxX = Math.max(maxX, cell.x());
            minZ = Math.min(minZ, cell.z());
            maxY = Math.max(maxY, cell.y());
        }
        Set<Long> solid = new HashSet<>();
        for (PrefabCell cell : cells) {
            if (cell.z() == minZ && !cell.block().isEmpty()) {
                solid.add(key(cell.x(), cell.y(), 0));
            }
        }
        int roof = maxY;
        for (int y = 1; y <= maxY && roof == maxY; y++) {
            boolean full = true;
            for (int x = minX; x <= maxX && full; x++) {
                full = solid.contains(key(x, y, 0));
            }
            if (full) {
                roof = y;
            }
        }
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, top = 0;
        for (int y = 1; y < roof; y++) {
            for (int x = minX; x <= maxX; x++) {
                if (!solid.contains(key(x, y, 0))) {
                    low = Math.min(low, x);
                    high = Math.max(high, x);
                    top = Math.max(top, y);
                }
            }
        }
        if (low > high) {
            return null;
        }
        return new int[] {(low + high + 1) / 2, low, high, top};
    }

    /** The tight box of a prefab of this size pasted at {@code anchor} with {@code rotation}: {minX, minY, minZ, maxX, maxY, maxZ}. */
    @Nonnull
    static int[] boxOf(int anchorX, int anchorY, int anchorZ, int rotation, int sizeX, int sizeY, int sizeZ) {
        int[] far = turnCell(rotation, sizeX - 1, sizeZ - 1);
        return new int[] {anchorX + Math.min(0, far[0]), anchorY, anchorZ + Math.min(0, far[1]),
            anchorX + Math.max(0, far[0]), anchorY + sizeY - 1, anchorZ + Math.max(0, far[1])};
    }

    static boolean overlap(@Nonnull int[] a, @Nonnull int[] b) {
        return a[0] <= b[3] && b[0] <= a[3] && a[1] <= b[4] && b[1] <= a[4] && a[2] <= b[5] && b[2] <= a[5];
    }

    private record Placed(RoomFile room, String armId, int quarter, int bay, boolean west, int rotation, int x, int y, int z, int[] box) {}

    /**
     * The plan for these rooms and these wings (DESIGN 4.2). {@code wings} is the catalogue this server can really
     * show. With {@code prefabs} every room is first read back against its prefab and a room that lies is refused;
     * without (null) nothing is checked and the result says so.
     */
    @Nonnull
    static Generated generate(
        @Nonnull Spine spine, @Nonnull List<RoomFile> allRooms, @Nonnull List<MuseumWing> wings, @Nonnull List<MuseumSetPiece> setPieces,
        @Nullable Prefabs prefabs, int maxRooms, boolean posed, @Nonnull List<String> refusals
    ) {
        return generate(spine, allRooms, wings, setPieces, MuseumFixtures.piecePacks(), prefabs, maxRooms, posed, refusals);
    }

    /** The same, with the pack of each set piece given ({@code id -> pack name}; a piece not in it is the core's). */
    @Nonnull
    static Generated generate(
        @Nonnull Spine spine, @Nonnull List<RoomFile> allRooms, @Nonnull List<MuseumWing> wings, @Nonnull List<MuseumSetPiece> setPieces,
        @Nonnull Map<String, String> piecePacks, @Nullable Prefabs prefabs, int maxRooms, boolean posed, @Nonnull List<String> refusals
    ) {
        refusals = new ArrayList<>(refusals);
        Map<String, MuseumWing> wingById = new LinkedHashMap<>();
        for (MuseumWing wing : wings) {
            wingById.putIfAbsent(wing.id(), wing);
        }
        // 1. Which rooms are in: the wing exists here, and the room does not lie about its prefab.
        List<RoomFile> rooms = new ArrayList<>();
        RoomFile annex = null;
        Map<String, List<PrefabCell>> cellsOf = new HashMap<>();
        for (RoomFile room : allRooms) {
            boolean overflow = "*".equals(room.wing());
            if (!overflow && !wingById.containsKey(room.wing())) {
                refusals.add("Museum: room " + room.id() + " is left out, its wing " + room.wing() + " is not in the catalogue here");
                continue;
            }
            if (prefabs != null) {
                List<PrefabCell> cells = prefabs.cells(room.prefab());
                String reason = refusalOf(room, cells);
                if (reason != null) {
                    refusals.add("Museum: room " + room.id() + " refused: " + reason);
                    continue;
                }
                // (A prefab holding any fluid is refused inside refusalOf, in the checker's words.)
                cellsOf.put(room.id(), cells);
            }
            if (overflow) {
                annex = annex == null && room.core() ? room : annex;
            } else {
                rooms.add(room);
            }
        }
        // This mod's rooms first and in their own order, so a pack coming or going only changes the tail of an arm.
        rooms.sort(Comparator.comparing((RoomFile room) -> !room.core()).thenComparingInt(RoomFile::order).thenComparing(RoomFile::id));
        if (rooms.size() > maxRooms) {
            for (RoomFile room : rooms.subList(maxRooms, rooms.size())) {
                refusals.add("Museum: room " + room.id() + " is left out, the museum holds at most " + maxRooms + " rooms (museum.maxRooms); its exhibits are in storage");
            }
            rooms = new ArrayList<>(rooms.subList(0, maxRooms));
        }

        // 2. Seats. Bound seats first, then habitats by tag, then spare seats in the wing's rooms, then the overflow room.
        Map<String, MuseumWing.Exhibit> wanted = new LinkedHashMap<>();
        for (MuseumWing wing : wings) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                wanted.putIfAbsent(MuseumSeat.key(wing.id(), exhibit.itemId()), exhibit);
            }
        }
        Set<String> seated = new HashSet<>();
        // roomId/mountId#seat -> {wingId, itemId}
        Map<String, String[]> given = new HashMap<>();
        for (RoomFile room : rooms) {
            for (MountSpec mount : room.mounts()) {
                for (SeatLine seat : mount.seats()) {
                    String key = MuseumSeat.key(room.wing(), seat.itemId());
                    if (!wanted.containsKey(key)) {
                        continue; // an exhibit for an item that does not exist here, or of another wing: the seat stays empty
                    }
                    // hkmuseum: a reserved seat of the fixture kind never takes an exhibit it does not accept.
                    if (!MuseumSeatAccepts.takes(MuseumFixtureKinds.of(mount.kind()), seat.seat(), seat.itemId())) {
                        refusals.add("Museum: room " + room.id() + " slot " + mount.id() + " seat " + seat.seat() + " names " + key
                            + ", which that seat of " + mount.kind() + " does not accept; the seat stays empty");
                        continue;
                    }
                    if (!seated.add(key)) {
                        refusals.add("Museum: room " + room.id() + " slot " + mount.id() + " names " + key + ", which already has a place; the second one is left out");
                        continue;
                    }
                    given.put(room.id() + "/" + mount.id() + "#" + seat.seat(), new String[] {room.wing(), seat.itemId()});
                }
            }
        }
        // roomId/habitatId -> item ids living there
        Map<String, List<String>> residents = new LinkedHashMap<>();
        for (RoomFile room : rooms) {
            MuseumWing wing = wingById.get(room.wing());
            for (HabitatSpec habitat : room.habitats()) {
                List<String> living = new ArrayList<>();
                for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                    String key = MuseumSeat.key(wing.id(), exhibit.itemId());
                    if (living.size() < habitat.capacity() && habitat.tag().equals(exhibit.habitat()) && !seated.contains(key)) {
                        seated.add(key);
                        living.add(exhibit.itemId());
                    }
                }
                residents.put(room.id() + "/" + habitat.id(), living);
            }
        }
        // Spare seats: seat numbers after a mount's own bound seats. hkmuseum: the seat numbers taken, not a count, so
        // a reserved seat can be passed over; with no reserved seat the first free number is the old count.
        Map<String, Set<Integer>> spareUsed = new HashMap<>();
        List<String[]> homeless = new ArrayList<>();
        for (MuseumWing wing : wings) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                String key = MuseumSeat.key(wing.id(), exhibit.itemId());
                if (seated.contains(key)) {
                    continue;
                }
                boolean placed = false;
                for (int pass = 0; pass < 2 && !placed; pass++) {
                    for (RoomFile room : rooms) {
                        if (placed || !room.wing().equals(wing.id())) {
                            continue;
                        }
                        for (MountSpec mount : room.mounts()) {
                            // First pass: a spare of the kind the exhibit asks for. Second pass: any spare of its wing.
                            boolean fits = pass == 1 || exhibit.fixture() == null || exhibit.fixture().equals(mount.kind());
                            String mountKey = room.id() + "/" + mount.id();
                            Set<Integer> used = spareUsed.computeIfAbsent(mountKey, k -> new HashSet<>());
                            MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
                            int free = !fits ? -1 : MuseumSeatAccepts.firstFree(mount.seats().size(), mount.spareSeats(), used,
                                number -> MuseumSeatAccepts.takes(kind, number, exhibit.itemId()));
                            if (free >= 0) {
                                used.add(free);
                                given.put(mountKey + "#" + free, new String[] {wing.id(), exhibit.itemId()});
                                seated.add(key);
                                placed = true;
                                break;
                            }
                        }
                    }
                }
                if (!placed) {
                    homeless.add(new String[] {wing.id(), exhibit.itemId()});
                }
            }
        }
        // m2-fix-packs: the core's homeless exhibits take the Receiving Room's seats first (stable sort), so a pack wing
        // (a refused pack room's exhibits, or a pack wing ordered before a core wing) never moves a core seat there.
        Set<String> coreWings = MuseumCatalog.coreWingIds();
        homeless.sort(Comparator.comparing((String[] h) -> !coreWings.isEmpty() && !coreWings.contains(h[0])));
        List<RoomFile> placedRooms = new ArrayList<>(rooms);
        List<String> inStorage = new ArrayList<>();
        int perRoom = 0;
        if (annex != null) {
            for (MountSpec mount : annex.mounts()) {
                perRoom += mount.spareSeats();
            }
        }
        int copies = perRoom == 0 ? 0 : Math.min(annex.repeatable() ? spine.overflowCopies() : 1, (homeless.size() + perRoom - 1) / perRoom);
        copies = Math.max(0, Math.min(copies, maxRooms - placedRooms.size()));
        int next = 0;
        for (int copy = 0; copy < copies; copy++) {
            RoomFile room = annex.as(copies == 1 && !annex.repeatable() ? annex.id() : annex.id() + "#" + (copy + 1));
            cellsOf.put(room.id(), cellsOf.get(annex.id()));
            placedRooms.add(room);
            for (MountSpec mount : room.mounts()) {
                MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
                for (int spare = 0; spare < mount.spareSeats() && next < homeless.size(); spare++) {
                    // hkmuseum: a reserved seat of the Receiving Room stays empty rather than take what it does not accept.
                    if (!MuseumSeatAccepts.takes(kind, mount.seats().size() + spare, homeless.get(next)[1])) {
                        continue;
                    }
                    given.put(room.id() + "/" + mount.id() + "#" + (mount.seats().size() + spare), homeless.get(next++));
                }
            }
        }
        for (; next < homeless.size(); next++) {
            inStorage.add(MuseumSeat.key(homeless.get(next)[0], homeless.get(next)[1]));
        }
        // m2-fix-packs: the Receiving Room is the core's, so it takes its doorway before any pack room on its arm; a
        // pack coming or going then never moves it (stable sort: core rooms, the Receiving Room, then pack rooms).
        placedRooms.sort(Comparator.comparing((RoomFile room) -> !room.core()));
        if (!inStorage.isEmpty()) {
            refusals.add("Museum: " + inStorage.size() + " exhibits have no place in this plan and are in storage (their gallery is not built here): first "
                + inStorage.subList(0, Math.min(6, inStorage.size())));
        }

        // 3. Place. Every arm is the straight hall north of the rotunda, then turned about the rotunda's centre.
        int[] o = spine.origin();
        List<Arm> arms = spine.isHub() ? spine.arms() : List.of(new Arm("hall", 0, 0));
        Map<String, List<RoomFile>> byArm = new LinkedHashMap<>();
        for (Arm arm : arms) {
            byArm.put(arm.id(), new ArrayList<>());
        }
        String fallbackArm = byArm.containsKey(MuseumWing.DEFAULT_ARM) ? MuseumWing.DEFAULT_ARM : arms.get(arms.size() - 1).id();
        for (RoomFile room : placedRooms) {
            MuseumWing wing = wingById.get(room.wing());
            String arm = room.arm() != null ? room.arm() : wing != null ? wing.armOrDefault() : fallbackArm;
            byArm.get(byArm.containsKey(arm) ? arm : fallbackArm).add(room);
        }
        List<MuseumInteriorLayout.Module> modules = new ArrayList<>();
        List<Placed> placed = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        modules.add(new MuseumInteriorLayout.Module(ROTUNDA, spine.isHub() ? spine.hub() : spine.rotunda(), o[0], o[1], o[2], null, 0));
        // m2-hall7: the central hall's box is its prefab's own cells (it is 26 across and 25 high, with a pocket behind
        // the Door); the old fixed size (pivot square, 10 high) is only the fallback when no prefab is read.
        int[] rotundaBox = cellBox(prefabs, spine.isHub() ? spine.hub() : spine.rotunda(), o,
            new int[] {o[0], o[1], o[2], o[0] + spine.pivot(), o[1] + 9, o[2] + spine.pivot() + 1});
        int hallTall = cellHeight(prefabs, spine.bay(), 10);
        int endTall = cellHeight(prefabs, spine.end(), 10);
        // The spine pieces as pasted, for set pieces that name "rotunda", "hall" or "end" (m2-glue).
        List<Room> spinePieces = new ArrayList<>();
        spinePieces.add(new Room(ROTUNDA, "*", "", null, 0, "", spine.isHub() ? spine.hub() : spine.rotunda(), 0, true, 0, o[0], o[1], o[2], rotundaBox, null, List.of()));
        Arm mainArm = arms.get(0);
        for (Arm arm : arms) {
            if (arm.turn() == 0) {
                mainArm = arm;
                break;
            }
        }
        int cap = spine.isHub() ? spine.maxBays() : Integer.MAX_VALUE / 4;
        // A room left out after its seats were given: its exhibits go to storage.
        java.util.function.Consumer<RoomFile> toStorage = room -> {
            String prefix = room.id() + "/";
            for (var entry : new ArrayList<>(given.entrySet())) {
                if (entry.getKey().startsWith(prefix)) {
                    given.remove(entry.getKey());
                    inStorage.add(MuseumSeat.key(entry.getValue()[0], entry.getValue()[1]));
                }
            }
            for (HabitatSpec habitat : room.habitats()) {
                for (String itemId : residents.getOrDefault(prefix + habitat.id(), List.of())) {
                    inStorage.add(MuseumSeat.key(room.wing(), itemId));
                }
            }
        };
        // End rooms: the hall's mouth (hall-local x and top y of the bay's open cross-section) and where a doorway
        // is centred on it. Every hall bay laid so far, so an end room never stands inside a hall.
        int[] mouth = hallMouth(prefabs, spine.bay());
        List<int[]> hallBoxes = new ArrayList<>();
        int hallWideAll = spine.hallMaxX() - spine.hallMinX() + 1;
        boolean mainEnd = false;
        // 3a. Every arm's side rooms first, so an end room only takes what they leave and never moves one of them.
        Map<String, Set<Integer>> takenOf = new HashMap<>();
        Map<String, Integer> baysOf = new HashMap<>();
        Map<String, List<RoomFile>> endRoomsOf = new HashMap<>();
        for (Arm arm : arms) {
            String tag = spine.isHub() ? arm.id() + "_" : "";
            int q = arm.turn();
            // sockets taken on this arm: index = bay * 2 + (west ? 0 : 1)
            Set<Integer> taken = new HashSet<>();
            int socket = arm.neck() * 2;
            int lastBay = arm.neck() - 1;
            List<RoomFile> endRooms = new ArrayList<>();
            for (RoomFile room : byArm.get(arm.id())) {
                if (room.atEnd()) {
                    endRooms.add(room);
                    continue;
                }
                Placed at = null;
                while (at == null && socket / 2 < cap + arm.neck()) {
                    int bay = socket / 2;
                    boolean west = socket % 2 == 0;
                    int bayZ = -spine.bayLength() * (bay + 1);
                    // The doorway must look at the hall: east for a west room, west for an east room.
                    int rotation = Math.floorMod(FACINGS.indexOf(west ? "east" : "west") - FACINGS.indexOf(room.doorSide()), 4);
                    int[] door = doorCell(room);
                    int[] turned = turnCell(rotation, door[0], door[1]);
                    int localX = (west ? spine.hallMinX() - 1 : spine.hallMaxX() + 1) - turned[0];
                    int localZ = bayZ + spine.bayDoor() - turned[1];
                    int[] world = aboutPivot(q, spine.pivot(), localX, localZ);
                    int total = Math.floorMod(rotation + q, 4);
                    int[] box = boxOf(o[0] + world[0], o[1], o[2] + world[1], total, room.sizeX(), room.sizeY(), room.sizeZ());
                    String hit = overlap(box, rotundaBox) ? "the rotunda" : null;
                    for (Placed other : placed) {
                        if (hit == null && overlap(box, other.box())) {
                            hit = "room " + other.room().id();
                        }
                    }
                    if (hit != null) {
                        refusals.add("Museum: room " + room.id() + " does not fit bay " + (bay + 1) + (west ? " west" : " east") + " of the " + arm.id()
                            + " arm, it would overlap " + hit + "; it goes to the next doorway");
                        socket++;
                        continue;
                    }
                    at = new Placed(room, arm.id(), q, bay, west, total, o[0] + world[0], o[1], o[2] + world[1], box);
                    taken.add(socket);
                    lastBay = Math.max(lastBay, bay);
                    socket++;
                }
                if (at == null) {
                    refusals.add("Museum: room " + room.id() + " is left out, the " + arm.id() + " arm holds at most " + cap + " bays; its exhibits are in storage");
                    toStorage.accept(room);
                    continue;
                }
                placed.add(at);
                lines.add(room.id() + "=" + tag + "bay" + (at.bay() + 1) + (at.west() ? "W" : "E") + (at.rotation() == 0 ? "" : "*r" + at.rotation()));
            }
            int bays = spine.isHub() ? lastBay + 1 : Math.max(1, lastBay + 1);
            for (int bay = 0; bay < bays; bay++) {
                int[] world = aboutPivot(q, spine.pivot(), spine.hallMinX(), -spine.bayLength() * (bay + 1));
                hallBoxes.add(boxOf(o[0] + world[0], o[1], o[2] + world[1], q, hallWideAll, hallTall, spine.bayLength()));
            }
            takenOf.put(arm.id(), taken);
            baysOf.put(arm.id(), bays);
            endRoomsOf.put(arm.id(), endRooms);
        }
        // 3b. Each arm's end room, then its hall: bays, plugs and the end wall, unless a room stands there.
        for (Arm arm : arms) {
            String tag = spine.isHub() ? arm.id() + "_" : "";
            int q = arm.turn();
            Set<Integer> taken = takenOf.get(arm.id());
            int bays = baysOf.get(arm.id());
            // The end room, if the arm has one: past the last bay, its doorway facing back down the hall (south before
            // the arm's turn), centred on the hall's mouth. Only the first end room of an arm is built.
            Placed endAt = null;
            for (RoomFile room : endRoomsOf.get(arm.id())) {
                String why = null;
                if (endAt != null) {
                    why = "the " + arm.id() + " arm already ends in room " + endAt.room().id();
                } else if (mouth == null) {
                    why = "the hall's bay prefab " + spine.bay() + " cannot be read, so its mouth is not known";
                } else if (mouth[2] - mouth[0] > END_MOUTH_HALF || mouth[0] - mouth[1] > END_MOUTH_HALF || mouth[3] > END_MOUTH_TOP) {
                    why = "the hall's mouth is wider or taller than an end room's doorway wall may open";
                }
                Placed at = null;
                if (why == null) {
                    int rotation = Math.floorMod(FACINGS.indexOf("south") - FACINGS.indexOf(room.doorSide()), 4);
                    int[] door = doorCell(room);
                    int[] turned = turnCell(rotation, door[0], door[1]);
                    int localX = spine.hallMinX() + mouth[0] - turned[0];
                    int localZ = -spine.bayLength() * bays - 1 - turned[1];
                    int[] world = aboutPivot(q, spine.pivot(), localX, localZ);
                    int total = Math.floorMod(rotation + q, 4);
                    int[] box = boxOf(o[0] + world[0], o[1], o[2] + world[1], total, room.sizeX(), room.sizeY(), room.sizeZ());
                    String hit = overlap(box, rotundaBox) ? "the rotunda" : null;
                    for (Placed other : placed) {
                        if (hit == null && overlap(box, other.box())) {
                            hit = "room " + other.room().id();
                        }
                    }
                    for (int[] hall : hallBoxes) {
                        if (hit == null && overlap(box, hall)) {
                            hit = "a hall";
                        }
                    }
                    if (hit != null) {
                        why = "it does not fit the end of the " + arm.id() + " arm, it would overlap " + hit;
                    } else {
                        at = new Placed(room, arm.id(), q, bays, true, total, o[0] + world[0], o[1], o[2] + world[1], box);
                    }
                }
                if (at == null) {
                    refusals.add("Museum: room " + room.id() + " is left out, " + why + "; its exhibits are in storage");
                    toStorage.accept(room);
                    continue;
                }
                endAt = at;
                placed.add(at);
                lines.add(room.id() + "=" + tag + "end" + (at.rotation() == 0 ? "" : "*r" + at.rotation()));
            }
            for (int bay = 0; bay < bays; bay++) {
                int[] world = aboutPivot(q, spine.pivot(), spine.hallMinX(), -spine.bayLength() * (bay + 1));
                modules.add(new MuseumInteriorLayout.Module("hall_" + tag + "bay_" + (bay + 1), spine.bay(), o[0] + world[0], o[1], o[2] + world[1], null, q));
                for (int side = 0; side < 2; side++) {
                    if (!taken.contains(bay * 2 + side)) {
                        // A doorway with no room behind it is walled up, or it opens on the void.
                        int[] plug = aboutPivot(q, spine.pivot(), side == 0 ? spine.hallMinX() : spine.hallMaxX(),
                            -spine.bayLength() * (bay + 1) + spine.bayDoor() - 1);
                        modules.add(new MuseumInteriorLayout.Module("hall_" + tag + "plug_" + (bay + 1) + (side == 0 ? "w" : "e"), spine.plug(),
                            o[0] + plug[0], o[1], o[2] + plug[1], null, q));
                    }
                }
            }
            int[] end = aboutPivot(q, spine.pivot(), spine.hallMinX(), -spine.bayLength() * bays - 1);
            if (endAt == null) {
                modules.add(new MuseumInteriorLayout.Module("hall_" + tag + "end", spine.end(), o[0] + end[0], o[1], o[2] + end[1], null, q));
            }
            int hallWide = spine.hallMaxX() - spine.hallMinX() + 1;
            int[] first = aboutPivot(q, spine.pivot(), spine.hallMinX(), -spine.bayLength());
            Room hallPiece = new Room(HALL + ":" + arm.id(), "*", "", null, 0, arm.id(), spine.bay(), 1, true, q, o[0] + first[0], o[1], o[2] + first[1],
                boxOf(o[0] + first[0], o[1], o[2] + first[1], q, hallWide, hallTall, spine.bayLength()), null, List.of());
            Room endPiece = new Room(END + ":" + arm.id(), "*", "", null, 0, arm.id(), spine.end(), bays, true, q, o[0] + end[0], o[1], o[2] + end[1],
                boxOf(o[0] + end[0], o[1], o[2] + end[1], q, hallWide, endTall, 1), null, List.of());
            // An arm that ends in a room has no end wall, so set pieces on "end" (its alcove) skip it.
            if (spine.isHub()) {
                spinePieces.add(hallPiece);
                if (endAt == null) {
                    spinePieces.add(endPiece);
                }
            }
            if (arm == mainArm) {
                spinePieces.add(new Room(HALL, "*", "", null, 0, arm.id(), spine.bay(), 1, true, q, hallPiece.originX(), hallPiece.originY(), hallPiece.originZ(),
                    hallPiece.box(), null, List.of()));
                if (endAt == null) {
                    spinePieces.add(new Room(END, "*", "", null, 0, arm.id(), spine.end(), bays, true, q, endPiece.originX(), endPiece.originY(),
                        endPiece.originZ(), endPiece.box(), null, List.of()));
                    mainEnd = true;
                }
            }
        }
        // The main arm ends in a room: "end" names the first arm that still has its end wall.
        if (!mainEnd) {
            for (Room piece : new ArrayList<>(spinePieces)) {
                if (piece.id().startsWith(END + ":")) {
                    spinePieces.add(new Room(END, "*", "", null, 0, piece.arm(), piece.prefab(), piece.bay(), true, piece.rotation(), piece.originX(),
                        piece.originY(), piece.originZ(), piece.box(), null, List.of()));
                    break;
                }
            }
        }

        // 4. Rooms, mounts, seats and habitats in interior world cells, turned with their room.
        List<Room> planRooms = new ArrayList<>();
        List<MuseumMount> mounts = new ArrayList<>();
        List<MuseumHabitat> habitats = new ArrayList<>();
        List<MuseumInteriorLayout.Slot> legacy = new ArrayList<>();
        Set<String> roomIds = new HashSet<>(List.of(ROTUNDA, HALL, END));
        Map<String, int[]> doors = new LinkedHashMap<>();
        for (Placed at : placed) {
            RoomFile room = at.room();
            int r = at.rotation();
            roomIds.add(room.id());
            int[] doorAt = doorCell(room);
            int[] outwardLocal = outward(room.doorSide());
            if (room.atEnd()) {
                // A side room's door entry is its own wall cell, with the hall's two-thick wall beyond it, and the hall
                // sign hangs two cells out, in the frame on the hall's face. An end room has no hall wall: its own
                // doorway wall (two thick, the outer layer carrying the frame) faces the hall. So its door entry is
                // two cells in from the outer layer: the doorway check walks the two layers inside it, the outer
                // layer being open by the room's own check, and the sign hangs in the frame on the outer layer.
                doorAt = new int[] {doorAt[0] - 2 * outwardLocal[0], doorAt[1] - 2 * outwardLocal[1]};
            }
            int[] doorTurned = turnCell(r, doorAt[0], doorAt[1]);
            int[] outwardTurned = turnCell(r, outwardLocal[0], outwardLocal[1]);
            doors.put(room.id(), new int[] {at.x() + doorTurned[0], at.y(), at.z() + doorTurned[1], outwardTurned[0], outwardTurned[1]});
            MuseumWing wing = wingById.get(room.wing());
            modules.add(new MuseumInteriorLayout.Module("room_" + room.id(), room.prefab(), at.x(), at.y(), at.z(), "*".equals(room.wing()) ? null : room.wing(), r));
            int[] land = landing(room, cellsOf.get(room.id()));
            int[] landWorld = null;
            if (land != null) {
                int[] t = turnCell(r, land[0], land[2]);
                landWorld = new int[] {at.x() + t[0], at.y() + land[1], at.z() + t[1]};
            } else {
                refusals.add("Museum: room " + room.id() + " has no floor cell with headroom inside its doorway; travel cannot land there");
            }
            List<int[]> patrons = new ArrayList<>();
            for (int[] cell : room.patrons()) {
                int[] t = turnCell(r, cell[0], cell[2]);
                patrons.add(new int[] {at.x() + t[0], at.y() + cell[1], at.z() + t[1]});
            }
            String name = !room.nameLangKey().isBlank() ? room.nameLangKey() : wing != null ? wing.nameLangKey() : "";
            planRooms.add(new Room(room.id(), room.wing(), name, room.pack(), room.order(), at.armId(), room.prefab(), at.bay() + 1, at.west(), r,
                at.x(), at.y(), at.z(), at.box(), landWorld, patrons));
            for (MountSpec spec : room.mounts()) {
                MuseumFixtureKind kind = MuseumFixtureKinds.of(spec.kind());
                String facing = turnFacing(r, spec.facing());
                int[] t = turnCell(r, spec.x(), spec.z());
                int mx = at.x() + t[0], my = at.y() + spec.y(), mz = at.z() + t[1];
                int[] right = rightOf(facing);
                int[] front = frontOf(facing);
                List<int[]> cells = new ArrayList<>();
                cells.add(new int[] {mx, my, mz});
                if (LEGACY_KINDS.contains(spec.kind())) {
                    // The old kit's cells are the first museum's own, proved in the world: a case is two tall, a
                    // shelf two wide and two tall, a plinth, a wall mount and a tank one cell.
                    List<int[]> old = new MuseumInteriorLayout.Slot(room.wing(), "", mx, my, mz, spec.kind(), facing).cells();
                    cells.addAll(old.subList(1, old.size()));
                } else if (kind != null) {
                    for (int[] c : kind.cells()) {
                        if (c[0] != 0 || c[1] != 0 || c[2] != 0) {
                            cells.add(new int[] {mx + c[0] * right[0] + c[2] * front[0], my + c[1], mz + c[0] * right[1] + c[2] * front[1]});
                        }
                    }
                }
                List<int[]> use = new ArrayList<>();
                for (int[] c : spec.use()) {
                    int[] u = turnCell(r, c[0], c[2]);
                    use.add(new int[] {at.x() + u[0], at.y() + c[1], at.z() + u[1]});
                }
                boolean fallback = kind != null && MuseumShows.POSED.equals(kind.show()) && !posed && kind.fallbackShow() != null;
                String show = kind == null ? MuseumShows.ITEM : fallback ? kind.fallbackShow() : kind.show();
                List<MuseumFixtureKind.Seat> points = kind == null ? List.of() : fallback && !kind.fallbackSeats().isEmpty() ? kind.fallbackSeats() : kind.seats();
                List<MuseumSeat> seats = new ArrayList<>();
                int total = spec.seats().size() + spec.spareSeats();
                for (int index = 0; index < total; index++) {
                    SeatLine line = index < spec.seats().size() ? spec.seats().get(index) : new SeatLine(index, null, 0, 0, 0);
                    String[] who = given.get(room.id() + "/" + spec.id() + "#" + line.seat());
                    MuseumWing.Exhibit exhibit = who == null ? null : wanted.get(MuseumSeat.key(who[0], who[1]));
                    double[] p = points.isEmpty() ? new double[] {0, 1.0, 0} : points.get(Math.min(line.seat(), points.size() - 1)).point();
                    double[] off = exhibit == null ? null : exhibit.seatOffset();
                    if (off != null) {
                        // m2-glue: the exhibit's own offset, in the fixture's {right, up, front}, turned with it.
                        p = new double[] {p[0] + off[0], p[1] + off[1], p[2] + off[2]};
                    }
                    MuseumPoses.Entry level2 = who == null || !MuseumPoses.offsetsSeat(show) ? null : MuseumPoses.entry(spec.kind(), who[1]);
                    if (level2 != null) {
                        // m2-poses: the exhibit editor's Level 2 offset for this item on this kind, ADDED like the
                        // exhibit's own (editor DESIGN 4.4). Its yaw is applied once, by the way, never here.
                        double[] e = level2.offset();
                        p = new double[] {p[0] + e[0], p[1] + e[1], p[2] + e[2]};
                    }
                    double sx = mx + 0.5 + p[0] * right[0] + p[2] * front[0];
                    double sz = mz + 0.5 + p[0] * right[1] + p[2] * front[1];
                    seats.add(new MuseumSeat(room.id(), spec.id(), null, line.seat(), who == null ? room.wing() : who[0], who == null ? null : who[1],
                        exhibit == null ? List.of() : exhibit.alsoAccepts(), exhibit == null ? null : exhibit.set(), show, sx, my + p[1] + line.lift(), sz,
                        yawDegrees(facing, line.turn() + (exhibit == null ? 0 : exhibit.yawOffset())), line.scale()));
                    if (who != null && LEGACY_KINDS.contains(spec.kind())) {
                        legacy.add(new MuseumInteriorLayout.Slot(who[0], who[1], mx, my, mz, spec.kind(), facing, line.scale(), line.turn(), line.lift()));
                    }
                }
                int spare = 0;
                for (MuseumSeat seat : seats) {
                    spare += seat.spare() ? 1 : 0;
                }
                mounts.add(new MuseumMount(room.id(), spec.id(), room.wing(), mx, my, mz, spec.kind(), facing, cells, use, spare,
                    spec.pose(), spec.poseComplete(), seats));
            }
            for (HabitatSpec spec : room.habitats()) {
                List<int[]> boxes = new ArrayList<>();
                for (int[] box : spec.boxes()) {
                    int[] a = turnCell(r, box[0], box[2]);
                    int[] b = turnCell(r, box[3], box[5]);
                    boxes.add(new int[] {at.x() + Math.min(a[0], b[0]), at.y() + box[1], at.z() + Math.min(a[1], b[1]),
                        at.x() + Math.max(a[0], b[0]), at.y() + box[4], at.z() + Math.max(a[1], b[1])});
                }
                Map<String, double[]> homes = new LinkedHashMap<>();
                for (var home : spec.homes().entrySet()) {
                    double[] t = turnPoint(r, home.getValue()[0], home.getValue()[2]);
                    homes.put(home.getKey(), new double[] {at.x() + t[0], at.y() + home.getValue()[1], at.z() + t[1]});
                }
                int[] first = boxes.get(0);
                List<MuseumSeat> living = new ArrayList<>();
                int number = 0;
                for (String itemId : residents.getOrDefault(room.id() + "/" + spec.id(), List.of())) {
                    MuseumWing.Exhibit exhibit = wanted.get(MuseumSeat.key(room.wing(), itemId));
                    double[] home = homes.get(itemId);
                    if (home == null) {
                        home = new double[] {(first[0] + first[3] + 1) / 2.0, (first[1] + first[4] + 1) / 2.0, (first[2] + first[5] + 1) / 2.0};
                    }
                    living.add(new MuseumSeat(room.id(), null, spec.id(), number++, room.wing(), itemId, exhibit == null ? List.of() : exhibit.alsoAccepts(),
                        exhibit == null ? null : exhibit.set(), MuseumShows.HABITAT, home[0], home[1], home[2], 0f, 0));
                }
                MuseumHabitat.Use use = null;
                if (spec.useCell() != null) {
                    int[] t = turnCell(r, spec.useCell()[0], spec.useCell()[2]);
                    use = new MuseumHabitat.Use(at.x() + t[0], at.y() + spec.useCell()[1], at.z() + t[1], spec.useKind() == null ? "keepers_hatch" : spec.useKind(),
                        turnFacing(r, spec.useFacing() == null ? "south" : spec.useFacing()));
                }
                MuseumHabitat.Board board = null;
                if (spec.boardCell() != null) {
                    int[] t = turnCell(r, spec.boardCell()[0], spec.boardCell()[2]);
                    board = new MuseumHabitat.Board(at.x() + t[0], at.y() + spec.boardCell()[1], at.z() + t[1],
                        turnFacing(r, spec.boardFacing() == null ? "south" : spec.boardFacing()));
                }
                habitats.add(new MuseumHabitat(room.id(), spec.id(), room.wing(), spec.tag(), spec.mode(), spec.capacity(), boxes, spec.fillAt(), use, board, homes, living,
                    spec.nameLangKey()));
            }
        }
        List<MuseumSetPiece> pieces = new ArrayList<>();
        Plan placedPlan = new Plan(planRooms, mounts, habitats, List.of(), List.of(), List.of(), "", spinePieces);
        for (MuseumSetPiece piece : setPieces) {
            if (piece == null || piece.room() == null) {
                continue;
            }
            // m2-fix-packs (hunt2_saves 3): a pack's piece stands only in that pack's own rooms or the spine, and a
            // write outside its room's box is dropped. The engine (MuseumFixtures) applies the same rule.
            String pack = piecePacks.get(piece.id());
            if (pack != null) {
                String refused = MuseumFixtures.packPieceRefusal(piece, pack, placedPlan);
                if (refused != null) {
                    refusals.add("Museum: set piece " + piece.id() + " of pack " + pack + " is left out: " + refused);
                    continue;
                }
                for (String dropped : MuseumFixtures.packPieceDrops(piece, placedPlan)) {
                    refusals.add("Museum: set piece " + piece.id() + " of pack " + pack + ": " + dropped);
                }
            }
            if (roomIds.contains(piece.room())) {
                pieces.add(piece);
            }
        }
        String signature = "";
        boolean checked = prefabs != null;
        if (checked) {
            signature = signatureOf(modules, prefabs);
        }
        Plan plan = new Plan(planRooms, mounts, habitats, pieces, refusals, inStorage, signature, spinePieces);
        return new Generated(spine, plan, modules, legacy, lines, allRooms.size(), checked, doors);
    }

    /**
     * The identity of what a plan pastes: every module's id, prefab, place and turn, and every prefab's cells (block
     * NAMES, turns, fillers, fluids, so it is the same on every boot and an edited prefab under the same name counts).
     * Seats are left out on purpose: a seat that goes to another exhibit needs a reconcile, never a repaste.
     */
    @Nonnull
    static String signatureOf(@Nonnull List<MuseumInteriorLayout.Module> modules, @Nonnull Prefabs prefabs) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            List<MuseumInteriorLayout.Module> sorted = new ArrayList<>(modules);
            sorted.sort(Comparator.comparing(MuseumInteriorLayout.Module::id));
            for (MuseumInteriorLayout.Module m : sorted) {
                digest.update((m.id() + "|" + m.prefab() + "|" + m.x() + "," + m.y() + "," + m.z() + "|" + m.rotation() + ";").getBytes(StandardCharsets.UTF_8));
                List<PrefabCell> cells = prefabs.cells(m.prefab());
                StringBuilder text = new StringBuilder();
                if (cells == null) {
                    text.append("missing;");
                } else {
                    List<PrefabCell> ordered = new ArrayList<>(cells);
                    ordered.sort(Comparator.comparingInt(PrefabCell::y).thenComparingInt(PrefabCell::z).thenComparingInt(PrefabCell::x));
                    for (PrefabCell cell : ordered) {
                        text.append(cell.x()).append(',').append(cell.y()).append(',').append(cell.z()).append(':').append(cell.block()).append(':')
                            .append(cell.turn()).append(':').append(cell.filler()).append(':').append(cell.fluid() ? 1 : 0).append(';');
                    }
                }
                digest.update(text.toString().getBytes(StandardCharsets.UTF_8));
            }
            return java.util.HexFormat.of().formatHex(digest.digest()).substring(0, 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A point {x, z} inside a room after {@code rotation} quarter turns about the room's anchor cell. */
    @Nonnull
    static double[] turnPoint(int rotation, double x, double z) {
        return switch (Math.floorMod(rotation, 4)) {
            case 1 -> new double[] {z, 1 - x};
            case 2 -> new double[] {1 - x, 1 - z};
            case 3 -> new double[] {1 - z, x};
            default -> new double[] {x, z};
        };
    }

    /**
     * m2-game2: the world shift {dx, dy, dz} the seat loop added to a seat's point for its Level 2 entry (the entry's
     * offset in the fixture's {right, up, front}, turned with the mount), or zeros when it added none.
     */
    @Nonnull
    public static double[] level2Shift(@Nonnull Plan plan, @Nonnull MuseumSeat seat) {
        MuseumMount mount = seat.mountId() == null ? null : plan.mount(seat.roomId(), seat.mountId());
        MuseumPoses.Entry entry = mount == null || !MuseumPoses.offsetsSeat(seat.show()) ? null : MuseumPoses.entry(mount.kind(), seat.itemId());
        if (entry == null) {
            return new double[] {0, 0, 0};
        }
        double[] e = entry.offset();
        int[] right = rightOf(mount.facing());
        int[] front = frontOf(mount.facing());
        return new double[] {e[0] * right[0] + e[2] * front[0], e[1], e[0] * right[1] + e[2] * front[1]};
    }

    /** The way a fixture's front looks, as {dx, dz}: south +Z, north -Z, east +X, west -X. */
    @Nonnull
    static int[] frontOf(@Nonnull String facing) {
        return switch (facing) {
            case "north" -> new int[] {0, -1};
            case "east" -> new int[] {1, 0};
            case "west" -> new int[] {-1, 0};
            default -> new int[] {0, 1};
        };
    }

    /** The right-hand side of someone looking at a fixture's front (the model's +X turned with it), as {dx, dz}. */
    @Nonnull
    static int[] rightOf(@Nonnull String facing) {
        return switch (facing) {
            case "north" -> new int[] {-1, 0};
            case "east" -> new int[] {0, -1};
            case "west" -> new int[] {0, 1};
            default -> new int[] {1, 0};
        };
    }

    /**
     * Whether someone can walk from {@code start} to each of {@code targets} (standing cells, the cell the feet are
     * in): a standing cell is open and has an open cell above and something to stand on below; a step goes to a
     * neighbour at the same height, one up or one down. Returns the targets that cannot be reached.
     */
    @Nonnull
    static List<int[]> unreachable(@Nonnull java.util.function.Predicate<int[]> solid, @Nonnull int[] start, @Nonnull List<int[]> targets, int limit) {
        Set<Long> seen = new HashSet<>();
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        if (stands(solid, start[0], start[1], start[2])) {
            queue.add(start);
            seen.add(key(start[0], start[1], start[2]));
        }
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty() && seen.size() < limit) {
            int[] at = queue.poll();
            for (int[] step : steps) {
                for (int dy = -1; dy <= 1; dy++) {
                    int x = at[0] + step[0], y = at[1] + dy, z = at[2] + step[1];
                    if (stands(solid, x, y, z) && seen.add(key(x, y, z))) {
                        queue.add(new int[] {x, y, z});
                    }
                }
            }
        }
        List<int[]> missed = new ArrayList<>();
        for (int[] target : targets) {
            if (!seen.contains(key(target[0], target[1], target[2]))) {
                missed.add(target);
            }
        }
        return missed;
    }

    private static boolean stands(@Nonnull java.util.function.Predicate<int[]> solid, int x, int y, int z) {
        return !solid.test(new int[] {x, y, z}) && !solid.test(new int[] {x, y + 1, z}) && solid.test(new int[] {x, y - 1, z});
    }

    // ------------------------------------------------------------------------------------------------ json helpers

    private static int schemaOf(@Nonnull JsonObject root) {
        return integer(root, "schema", 1);
    }

    @Nullable
    private static int[] cell(@Nullable JsonElement element, @Nullable int[] fallback) {
        if (element == null || !element.isJsonArray()) {
            return fallback;
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() < 3) {
            return fallback;
        }
        return new int[] {(int) Math.floor(array.get(0).getAsDouble()), (int) Math.floor(array.get(1).getAsDouble()), (int) Math.floor(array.get(2).getAsDouble())};
    }

    private static int integer(@Nonnull JsonObject object, @Nonnull String name, int fallback) {
        try {
            return object.has(name) && object.get(name).isJsonPrimitive() ? object.get(name).getAsInt() : fallback;
        } catch (RuntimeException notANumber) {
            return fallback;
        }
    }

    private static double number(@Nonnull JsonObject object, @Nonnull String name) {
        try {
            return object.has(name) && object.get(name).isJsonPrimitive() ? object.get(name).getAsDouble() : 0;
        } catch (RuntimeException notANumber) {
            return 0;
        }
    }

    @Nonnull
    private static String text(@Nonnull JsonObject object, @Nonnull String name, @Nonnull String fallback) {
        return object.has(name) && object.get(name).isJsonPrimitive() ? object.get(name).getAsString() : fallback;
    }

    @Nullable
    private static String textOrNull(@Nonnull JsonObject object, @Nonnull String name) {
        String value = text(object, name, "");
        return value.isBlank() ? null : value;
    }

    /**
     * Runs on every asset catalog reload (called from MuseumBootstrap.reloadCatalogs, after MuseumCatalog,
     * MuseumFixtureKinds and the set pieces were reloaded). m2-plan: remember the loader here; generate lazily at the
     * first museum access after the game's items are loaded, never in a boot hook (DESIGN 4.2 step 1).
     */
    public static void reload(@Nonnull ClassLoader loader) {
        synchronized (LOCK) {
            source = loader;
            noRooms = false;
            cached = null;
            current = Plan.EMPTY;
        }
    }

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
