package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.ConstructionPrefabSequence;
import com.hexvane.aetherhaven.museum.show.MuseumShow;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The parts of the galleries that follow the collection as a whole rather than one exhibit: the fossil that is
 * assembled on the rotunda's dais and the banners by each wing's doorway. Like the displays, they are made to match
 * the town record; nothing about them is stored anywhere else.
 *
 * <p>Threads: the record is read on the home world's thread, the room's chunk sections are woken, then every block is
 * read and written on the interior world's own thread through {@link World} as an executor, never inside a ticking
 * system.
 */
public final class MuseumFixtures {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final String CONFIG = MuseumInteriorLayout.PATH + "/fixtures.json";
    /** Exact writes: each cell gets its own id, turn and filler; the engine adds or breaks nothing around it. */
    private static final int EXACT = SetBlockSettings.NO_UPDATE_STATE | SetBlockSettings.NO_SET_FILLER | SetBlockSettings.NO_BREAK_FILLER;
    private static final String BURST = "Block_Gem_Sparks";

    private static volatile List<Double> thresholds;
    private static volatile MuseumInteriorLayout bannerLayout;
    private static volatile List<Banner> banners = List.of();
    /** Record reads in the order they were taken (home thread), and per town the newest one applied in its room. */
    private static final MuseumFixturePolicy.PassOrder ORDER = new MuseumFixturePolicy.PassOrder();

    private record Ticketed(long ticket, @Nonnull Want want) {}

    private static final long REFRESH_TIMEOUT_SECONDS = 30;

    private MuseumFixtures() {}

    // ------------------------------------------------------------------ Museum 2 seams (B0, review). OWNER: m2-setpieces.

    /** {@code Server/Aetherhaven/Museum/SetPieces} in the jar and in every pack. */
    public static final String SET_PIECES_PATH = "Server/Aetherhaven/Museum/SetPieces";
    private static volatile List<MuseumSetPiece> setPieces = List.of();

    /**
     * Reads every {@code SetPieces/*.json} of the jar and every pack into {@link MuseumSetPiece} records (DESIGN 4.1:
     * {@code schema}, one log line per file left out). Called from {@code MuseumBootstrap.reloadCatalogs} BEFORE
     * {@code MuseumPlanGenerator.reload}, which puts the pieces of placed rooms into {@code Plan.setPieces}. B0: reads
     * nothing.
     */
    public static void reload(@Nonnull ClassLoader loader) {
        List<String> refusals = new ArrayList<>();
        List<MuseumFixturePolicy.ReadPiece> read = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, SET_PIECES_PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    addAll(read, MuseumFixturePolicy.parseSetPieces(new InputStreamReader(in, StandardCharsets.UTF_8), path, refusals), refusals);
                }
            } catch (Exception e) {
                refusals.add("Museum: " + path + " could not be read; left out");
            }
        }
        java.util.Map<String, String> packs = new java.util.LinkedHashMap<>();
        // m2-fix-packs: packs by name, then file, so the first of two ids is the same every boot (hunt2_saves 5).
        List<AetherhavenPackAssetScanner.PackJsonFile> packFiles = new ArrayList<>(AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(SET_PIECES_PATH));
        packFiles.sort(java.util.Comparator.comparing(AetherhavenPackAssetScanner.PackJsonFile::packName)
            .thenComparing(file -> file.absolutePath().getFileName().toString()));
        java.util.Set<String> coreNames = new java.util.HashSet<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, SET_PIECES_PATH + "/")) {
            coreNames.add(path.substring(path.lastIndexOf('/') + 1));
        }
        for (var file : packFiles) {
            String source = String.valueOf(file.absolutePath());
            String name = file.absolutePath().getFileName().toString();
            if (coreNames.contains(name)) {
                // The mod's own pack (same bytes) is skipped quietly; another pack's file of a core name gets one line.
                if (!MuseumPlanGenerator.sameBytes(loader, SET_PIECES_PATH + "/" + name, file.absolutePath())) {
                    refusals.add(MuseumPlanGenerator.sameNameLine(SET_PIECES_PATH + "/" + name, file.packName()));
                }
                continue;
            }
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                int before = read.size();
                addAll(read, MuseumFixturePolicy.parseSetPieces(new InputStreamReader(in, StandardCharsets.UTF_8), source, refusals), refusals);
                for (MuseumFixturePolicy.ReadPiece piece : read.subList(before, read.size())) {
                    packs.put(piece.piece().id(), file.packName());
                }
            } catch (Exception e) {
                refusals.add("Museum: " + source + " could not be read; left out");
            }
        }
        for (String line : refusals) {
            LOG.atWarning().log("%s", line);
        }
        List<MuseumSetPiece> pieces = new ArrayList<>();
        for (MuseumFixturePolicy.ReadPiece piece : read) {
            pieces.add(piece.piece());
        }
        piecePacks = java.util.Map.copyOf(packs);
        readRefusals = List.copyOf(refusals);
        readPieces = List.copyOf(read);
        setPieces = List.copyOf(pieces);
        scanned.clear();
        LOG.atInfo().log("Museum: %s set pieces read, %s left out", pieces.size(), refusals.size());
    }

    /** First id read wins; this mod's jar is on the classpath and is also a registered pack, so it is seen twice. */
    private static void addAll(
        @Nonnull List<MuseumFixturePolicy.ReadPiece> into, @Nonnull List<MuseumFixturePolicy.ReadPiece> found, @Nonnull List<String> refusals
    ) {
        for (MuseumFixturePolicy.ReadPiece piece : found) {
            MuseumFixturePolicy.ReadPiece first = null;
            for (MuseumFixturePolicy.ReadPiece seen : into) {
                if (seen.piece().id().equals(piece.piece().id())) {
                    first = seen;
                    break;
                }
            }
            if (first == null) {
                into.add(piece);
            } else if (!samePlace(first.source(), piece.source())) {
                refusals.add("Museum: set piece " + piece.piece().id() + " in " + piece.source() + " left out: the id was already read from " + first.source());
            }
        }
    }

    private static boolean samePlace(@Nonnull String a, @Nonnull String b) {
        String x = a.replace('\\', '/');
        String y = b.replace('\\', '/');
        int i = x.indexOf(SET_PIECES_PATH);
        int j = y.indexOf(SET_PIECES_PATH);
        return i >= 0 && j >= 0 && x.substring(i).equals(y.substring(j));
    }

    /** Every set piece as last read, in file order. Never null. m2-plan reads it when it generates a plan. */
    @Nonnull
    public static List<MuseumSetPiece> setPieces() {
        return setPieces;
    }

    private static volatile java.util.Map<String, String> piecePacks = java.util.Map.of();
    private static volatile List<String> readRefusals = List.of();

    /** Set piece id to the pack it came from, for every piece a pack (not this mod) brought. Never null. */
    @Nonnull
    public static java.util.Map<String, String> piecePacks() {
        return piecePacks;
    }

    /** The pack a set piece came from, or null for this mod's own (and for a check's stub pieces). */
    @Nullable
    public static String packOf(@Nonnull String pieceId) {
        return piecePacks.get(pieceId);
    }

    /** One line per set piece file or id the last reload left out, as logged. */
    @Nonnull
    public static List<String> refusals() {
        return readRefusals;
    }

    /**
     * m2-fix-packs (hunt2_saves 3): why a pack's piece may not stand in this plan at all, or null. A pack's piece
     * stands only in that pack's own rooms or on the spine; never in every room ({@code "*"}), never in a room of the
     * core or of another pack; and a piece whose one cell lies outside its room's box has nothing left to show.
     * A room that is not placed is not a refusal (the piece simply waits, as a core piece does).
     */
    @Nullable
    public static String packPieceRefusal(@Nonnull MuseumSetPiece piece, @Nonnull String pack, @Nonnull MuseumPlanGenerator.Plan plan) {
        if (MuseumFixturePolicy.EVERY_ROOM.equals(piece.room())) {
            return "a pack's set piece stands in that pack's own rooms or the spine (rotunda, hall, end), never in every room";
        }
        MuseumPlanGenerator.Room room = plan.room(piece.room());
        if (room != null && !pack.equals(room.pack())) {
            return "room " + piece.room() + " is not a room of that pack (a pack's set piece stands in its own rooms or the spine)";
        }
        MuseumPlanGenerator.Room place = plan.place(piece.room());
        if (place != null && piece.cell() != null && !piece.blocks().isEmpty()) {
            int[] at = plan.toWorld(piece.room(), piece.cell()[0], piece.cell()[1], piece.cell()[2]);
            if (at != null && !inside(place.box(), at)) {
                return "its cell " + piece.cell()[0] + "," + piece.cell()[1] + "," + piece.cell()[2] + " lies outside room " + piece.room();
            }
        }
        return null;
    }

    /** One line per write of a pack's piece that lies outside its room's box (each is dropped by the engine). */
    @Nonnull
    public static List<String> packPieceDrops(@Nonnull MuseumSetPiece piece, @Nonnull MuseumPlanGenerator.Plan plan) {
        List<String> lines = new ArrayList<>();
        MuseumPlanGenerator.Room place = plan.place(piece.room());
        if (place == null) {
            return lines;
        }
        for (List<MuseumSetPiece.Write> stage : piece.writes()) {
            for (MuseumSetPiece.Write write : stage) {
                int[] at = plan.toWorld(piece.room(), write.x(), write.y(), write.z());
                if (at != null && !inside(place.box(), at)) {
                    lines.add("the write of " + write.block() + " at " + write.x() + "," + write.y() + "," + write.z() + " lies outside room " + piece.room()
                        + " and is dropped");
                }
            }
        }
        return lines;
    }

    private static boolean inside(@Nullable int[] box, @Nonnull int[] cell) {
        return box == null || (cell[0] >= box[0] && cell[0] <= box[3] && cell[1] >= box[1] && cell[1] <= box[4] && cell[2] >= box[2] && cell[2] <= box[5]);
    }

    /**
     * Whether the engine writes this cell of this piece at this placement: always for this mod's own pieces and a
     * check's stub pieces; for a pack's piece only inside the placement's box. The fixtures check reads back through
     * this too.
     */
    static boolean writes(@Nonnull MuseumSetPiece piece, @Nonnull Placement place, @Nonnull int[] cell) {
        return packOf(piece.id()) == null || inside(place.box(), cell);
    }

    /** Checks only: replaces the pieces the engine runs and returns the ones it ran before. */
    @Nonnull
    static List<MuseumFixturePolicy.ReadPiece> swapPiecesForCheck(@Nonnull List<MuseumFixturePolicy.ReadPiece> pieces) {
        List<MuseumFixturePolicy.ReadPiece> before = readPieces;
        readPieces = List.copyOf(pieces);
        scanned.clear();
        return before;
    }

    /** Every set piece as last read with what only this reader knows (the scan base). Never null. */
    @Nonnull
    public static List<MuseumFixturePolicy.ReadPiece> readPieces() {
        return readPieces;
    }

    private static volatile List<MuseumFixturePolicy.ReadPiece> readPieces = List.of();
    /** Per interior world, plan signature, room and piece: the origin cells (x, y, z, turn) a scan found. */
    private static final java.util.concurrent.ConcurrentHashMap<String, List<int[]>> scanned = new java.util.concurrent.ConcurrentHashMap<>();

    /** Where a room's own {0, 0, 0} stands and how it is turned. */
    record Placement(@Nonnull String roomId, @Nullable String wingId, int x, int y, int z, int rotation, @Nullable int[] box) {
        @Nonnull
        int[] cell(int rx, int ry, int rz) {
            int[] turned = MuseumPlanGenerator.turnCell(rotation, rx, rz);
            return new int[] {x + turned[0], y + ry, z + turned[1]};
        }
    }

    /**
     * The rooms a piece stands in, as placed: every room of the plan for {@code "*"}; the plan's room; for a spine id
     * the plan's room if it has one, else the first museum's module of that name (rotunda, the first hall, the last
     * hall), unturned. Empty when the piece's room is not placed.
     */
    @Nonnull
    static List<Placement> placements(@Nonnull MuseumSetPiece piece, @Nonnull MuseumPlanGenerator.Plan plan) {
        List<Placement> out = new ArrayList<>();
        String pack = packOf(piece.id());
        if (pack != null && packPieceRefusal(piece, pack, plan) != null) {
            return out; // m2-fix-packs: the plan logged why, once
        }
        if (MuseumFixturePolicy.EVERY_ROOM.equals(piece.room())) {
            for (MuseumPlanGenerator.Room room : plan.rooms()) {
                out.add(new Placement(room.id(), "*".equals(room.wingId()) ? null : room.wingId(), room.originX(), room.originY(), room.originZ(), room.rotation(), room.box()));
            }
            return out;
        }
        MuseumPlanGenerator.Room room = plan.room(piece.room());
        if (room != null) {
            out.add(new Placement(room.id(), piece.wing() != null ? piece.wing() : ("*".equals(room.wingId()) ? null : room.wingId()),
                room.originX(), room.originY(), room.originZ(), room.rotation(), room.box()));
            return out;
        }
        // m2-glue: the plan carries the spine as pasted (origin, turn, box), so the fossil's dais and a hall piece are
        // found in a hub and in a turned arm. Only a plan made by hand (a check's stub plan) has none; then the
        // layout's own modules answer, with their turn.
        MuseumPlanGenerator.Room spine = plan.spine(piece.room());
        if (spine != null) {
            out.add(new Placement(piece.room(), piece.wing(), spine.originX(), spine.originY(), spine.originZ(), spine.rotation(), spine.box()));
            if (MuseumPlanGenerator.END.equals(piece.room())) {
                // m2-glue2 (m2-room-spine REQUEST 3): on the hub "end" is the end wall of EVERY arm, each turned with
                // its arm, so the alcove lights at each of them. The main arm's own end is the one added above.
                for (MuseumPlanGenerator.Room other : plan.spine()) {
                    if (other.id().startsWith(MuseumPlanGenerator.END + ":")
                        && (other.originX() != spine.originX() || other.originZ() != spine.originZ() || other.rotation() != spine.rotation())) {
                        out.add(new Placement(other.id(), piece.wing(), other.originX(), other.originY(), other.originZ(), other.rotation(), other.box()));
                    }
                }
            }
            return out;
        }
        MuseumInteriorLayout.Module module = spineModule(piece.room());
        if (module != null) {
            out.add(new Placement(piece.room(), piece.wing(), module.x(), module.y(), module.z(), module.rotation(), null));
        }
        return out;
    }

    @Nullable
    private static MuseumInteriorLayout.Module spineModule(@Nonnull String roomId) {
        List<MuseumInteriorLayout.Module> modules = MuseumInteriorLayout.current().modules();
        MuseumInteriorLayout.Module found = null;
        for (MuseumInteriorLayout.Module module : modules) {
            if (MuseumPlanGenerator.ROTUNDA.equals(roomId) && MuseumPlanGenerator.ROTUNDA.equals(module.id())) {
                return module;
            }
            if (module.id().startsWith("hall")) {
                if (MuseumPlanGenerator.HALL.equals(roomId)) {
                    return module;
                }
                if (MuseumPlanGenerator.END.equals(roomId) && module.id().endsWith("end")) {
                    // Only an end wall: an arm that ends in a room has none, and "end" never lands in a bay.
                    found = module;
                }
            }
        }
        return found;
    }

    /** The key a piece's highest stage is saved under: its id, or {@code id@roomId} for a piece in every room. */
    @Nonnull
    public static String stageKey(@Nonnull MuseumSetPiece piece, @Nonnull String roomId) {
        return MuseumFixturePolicy.EVERY_ROOM.equals(piece.room()) ? piece.id() + "@" + roomId : piece.id();
    }

    /** The facts of the conditions over a record (live or snapshot), the catalogue as resolved now and a plan. */
    @Nonnull
    public static MuseumFixturePolicy.Facts facts(@Nullable TownMuseum museum, @Nonnull MuseumCatalog catalog, @Nonnull MuseumPlanGenerator.Plan plan) {
        return new MuseumFixturePolicy.Facts() {
            @Override
            public int museumShown() {
                return MuseumPolicy.donatedTotal(museum, catalog.wings());
            }

            @Override
            public int museumTotal() {
                int total = 0;
                for (MuseumWing wing : catalog.wings()) {
                    total += wing.exhibits().size();
                }
                return total;
            }

            @Nullable
            private MuseumWing wing(String id) {
                for (MuseumWing wing : catalog.wings()) {
                    if (wing.id().equals(id)) {
                        return wing;
                    }
                }
                return null;
            }

            @Override
            public int wingShown(@Nonnull String wingId) {
                MuseumWing wing = wing(wingId);
                return wing == null ? 0 : MuseumPolicy.donatedCount(museum, wing);
            }

            @Override
            public int wingTotal(@Nonnull String wingId) {
                MuseumWing wing = wing(wingId);
                return wing == null ? 0 : wing.exhibits().size();
            }

            @Override
            public boolean wingComplete(@Nonnull String wingId) {
                TownMuseum.WingState state = museum == null ? null : museum.peekWing(wingId);
                if (state != null && state.completed()) {
                    return true;
                }
                MuseumWing wing = wing(wingId);
                return wing != null && !wing.exhibits().isEmpty() && MuseumPolicy.complete(museum, wing);
            }

            @Override
            public boolean setComplete(@Nonnull String wingId, @Nonnull String setId) {
                MuseumWing wing = wing(wingId);
                if (wing == null) {
                    return false;
                }
                List<MuseumWing.Exhibit> members = wing.exhibitsOf(setId);
                if (members.isEmpty()) {
                    return false;
                }
                for (MuseumWing.Exhibit exhibit : members) {
                    if (!MuseumPolicy.shown(museum, wing, exhibit.itemId())) {
                        return false;
                    }
                }
                return true;
            }

            @Override
            public boolean mountComplete(@Nonnull String roomId, @Nonnull String mountId) {
                MuseumMount mount = plan.mount(roomId, mountId);
                if (mount == null) {
                    return false;
                }
                int bound = 0;
                for (MuseumSeat seat : mount.seats()) {
                    if (seat.itemId() == null) {
                        continue;
                    }
                    bound++;
                    if (museum == null || museum.donation(seat.wingId(), seat.itemId()) == null) {
                        return false;
                    }
                }
                return bound > 0;
            }

            @Override
            public int habitatCount(@Nonnull String roomId, @Nonnull String habitatId) {
                MuseumHabitat habitat = plan.habitat(roomId, habitatId);
                if (habitat == null || museum == null) {
                    return 0;
                }
                int count = 0;
                for (MuseumSeat seat : habitat.residents()) {
                    if (seat.itemId() != null && museum.donation(seat.wingId(), seat.itemId()) != null) {
                        count++;
                    }
                }
                return count;
            }

            @Override
            public boolean shown(@Nonnull String wingId, @Nonnull String itemId) {
                MuseumWing wing = wing(wingId);
                return wing != null && MuseumPolicy.shown(museum, wing, itemId);
            }

            @Override
            public boolean bossDefeated(@Nonnull String bossId) {
                return museum != null && museum.bossDefeated(bossId);
            }
        };
    }

    /**
     * What one {@link #settle} changed in the live record.
     *
     * @param raised        set piece id to its new highest stage (only pieces whose stored stage rose)
     * @param setsCompleted {@code wing:setId} of every set that became complete now and was marked paid now; the caller
     *                      pays each set's {@code SetReward} to the donor through its own reward path
     */
    public record Settled(@Nonnull java.util.Map<String, Integer> raised, @Nonnull List<String> setsCompleted) {
        public static final Settled NONE = new Settled(java.util.Map.of(), List.of());

        public Settled {
            raised = java.util.Map.copyOf(raised);
            setsCompleted = List.copyOf(setsCompleted);
        }
    }

    /**
     * HOME world thread, on the LIVE record. Brings the record's sticky state up to the collection: raises every sticky
     * set piece's stage ({@code TownMuseum.raiseStage}, never lowers; on an old save this is where the fossil gets its
     * high-water of DESIGN 4.4), marks newly complete sets paid ({@code WingState.markSetPaid}) and posts
     * {@code CuriosityEvents.MUSEUM_COUNT_STEP} and {@code MUSEUM_SET_COMPLETED}. It never touches a world.
     *
     * <p>Callers, each right BEFORE it takes {@code TownMuseum.snapshot()} for {@code MuseumShows.reconcile}: m2-plan
     * ({@code MuseumInteriorService}, every open and wake, {@code donor} null) and m2-mounts ({@code MuseumDonations},
     * after a placing is recorded, with the donor). The caller saves the town afterwards. B0: changes nothing.
     */
    @Nonnull
    public static Settled settle(
        @Nonnull UUID townId, @Nonnull TownMuseum live, @Nonnull MuseumPlanGenerator.Plan plan, @Nullable UUID donor
    ) {
        MuseumCatalog catalog = MuseumCatalog.current();
        MuseumFixturePolicy.Facts facts = facts(live, catalog, plan);
        java.util.Map<String, Integer> raised = new LinkedHashMap<>();
        List<String[]> events = new ArrayList<>();
        for (MuseumFixturePolicy.ReadPiece read : readPieces) {
            MuseumSetPiece piece = read.piece();
            if (!piece.sticky()) {
                continue;
            }
            for (Placement place : placements(piece, plan)) {
                String key = stageKey(piece, place.roomId());
                int now = MuseumFixturePolicy.stage(piece.when(), read.stages(), place.roomId(), place.wingId(), facts);
                boolean known = live.hasStage(key);
                int before = live.stage(key);
                if (!known && FOSSIL_ID.equals(piece.id())) {
                    // DESIGN 4.4: an old save keeps the fossil its count earned against the first museum's catalogue
                    // of 124 exhibits, so growing the catalogue never takes a stage away from a town.
                    now = Math.min(read.stages(), Math.max(now, MuseumFixturePolicy.stage(facts.museumShown(), OLD_CATALOGUE, thresholds())));
                }
                live.raiseStage(key, now);
                if (now > before) {
                    raised.put(key, Math.max(before, now));
                    // The first read of an old save sets its high-water quietly (DESIGN 4.4): no letter for steps
                    // the town reached before Museum 2. Otherwise one event per stage crossed, as letters match by
                    // equality. Review fix: a key never stored is quiet even with a donor, so an old save whose first
                    // settle comes from a placing (before the open calls settle) gets no burst of old letters. The
                    // first open stores 0 for every key, so a new town's later steps are all known and posted.
                    if (known) {
                        for (int stage : MuseumFixturePolicy.crossed(before, now)) {
                            events.add(new String[] {key, String.valueOf(stage)});
                        }
                    }
                }
            }
        }
        List<String> sets = new ArrayList<>();
        // A set is marked paid only with a donor to pay: on an open or a wake nobody is paid, so it waits for the next
        // placing instead of being lost (written down in the notes).
        if (donor != null) {
            for (MuseumWing wing : catalog.wings()) {
                for (MuseumWing.ExhibitSet set : wing.sets()) {
                    if (live.peekWing(wing.id()) != null && live.peekWing(wing.id()).paidSet(set.id())) {
                        continue;
                    }
                    if (facts.setComplete(wing.id(), set.id()) && live.wing(wing.id()).markSetPaid(set.id())) {
                        sets.add(wing.id() + ":" + set.id());
                    }
                }
            }
        }
        World home = null;
        for (String[] event : events) {
            post(com.hexvane.aetherhaven.plugin.CuriosityEvents.MUSEUM_COUNT_STEP, townId, donor, java.util.Map.of("setPiece", event[0], "stage", event[1]));
            if (FOSSIL_ID.equals(event[0]) && Integer.parseInt(event[1]) >= 2) {
                home = home != null ? home : MuseumInteriorService.homeOf(townId);
                if (home != null) {
                    try {
                        logStage(home, townId, Integer.parseInt(event[1]));
                    } catch (RuntimeException e) {
                        LOG.atWarning().withCause(e).log("Museum: the fossil's town log line could not be written");
                    }
                }
            }
        }
        for (String set : sets) {
            int colon = set.indexOf(':');
            post(com.hexvane.aetherhaven.plugin.CuriosityEvents.MUSEUM_SET_COMPLETED, townId, donor,
                java.util.Map.of("wingId", set.substring(0, colon), "setId", set.substring(colon + 1)));
        }
        if (raised.isEmpty() && sets.isEmpty()) {
            return Settled.NONE;
        }
        return new Settled(raised, sets);
    }

    private static void post(@Nonnull String type, @Nonnull UUID townId, @Nullable UUID donor, @Nonnull java.util.Map<String, String> data) {
        try {
            com.hexvane.aetherhaven.plugin.CuriosityEvents.post(type, townId, donor, data);
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: %s could not be posted", type);
        }
    }

    // ------------------------------------------------------------------------------------------------ the step

    /**
     * Reconcile part 3 (registered with {@code MuseumShows.setPieceStep}): every set piece of a placed room shows the
     * stage of the record snapshot, a sticky one at least its stored high-water. Interior thread, synchronous, wakes
     * nothing (the dispatcher already woke the boxes), reads each cell first and writes only what differs. Returns the
     * cells written.
     */
    public static int step(@Nonnull MuseumShow.Context context) {
        MuseumFixturePolicy.Facts facts = facts(context.record(), MuseumCatalog.current(), context.plan());
        int written = 0;
        for (MuseumFixturePolicy.ReadPiece read : readPieces) {
            MuseumSetPiece piece = read.piece();
            for (Placement place : placements(piece, context.plan())) {
                try {
                    int now = MuseumFixturePolicy.stage(piece.when(), read.stages(), place.roomId(), place.wingId(), facts);
                    int stage = MuseumFixturePolicy.shownStage(piece.sticky(), now, context.record().stage(stageKey(piece, place.roomId())));
                    int cells = apply(context, read, place, stage);
                    written += cells;
                    if (cells > 0 && context.placed() != null && stage > 0) {
                        // Review fix: a piece found by scanning (banners, Wing Signs) has no cell of its own; its
                        // moment plays at the first cell the scan found instead of not at all.
                        int[] found = null;
                        if (read.scans()) {
                            List<int[]> at = scan(context.interior(), context.plan().signature(), read, place);
                            found = at.isEmpty() ? null : at.get(0);
                        }
                        celebrate(context.interior(), read, place, stage, found);
                    }
                } catch (RuntimeException e) {
                    LOG.atWarning().withCause(e).log("Museum: set piece %s in %s could not be set", piece.id(), place.roomId());
                }
            }
        }
        try {
            written += hallSigns(context, facts);
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: the hall-side wing signs could not be set");
        }
        try {
            sweepSpecimenStrays(context, facts); // entities, not cells: not counted in what this step wrote
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: stray set-piece specimens could not be swept");
        }
        return written;
    }

    /**
     * m2-fix-packs review: the points where a specimen set piece's still should stand in this plan now (stage reached),
     * as {model, x, y, z}. Empty for any plan that is not the server's own (a check's stub plan).
     */
    @Nonnull
    static List<Object[]> wantedSpecimenPoints(@Nonnull MuseumShow.Context context, @Nonnull MuseumFixturePolicy.Facts facts) {
        List<Object[]> out = new ArrayList<>();
        for (MuseumFixturePolicy.ReadPiece read : readPieces) {
            MuseumSetPiece piece = read.piece();
            if (piece.specimen() == null || piece.specimen().model().isBlank()) {
                continue;
            }
            for (Placement place : placements(piece, context.plan())) {
                int now = MuseumFixturePolicy.stage(piece.when(), read.stages(), place.roomId(), place.wingId(), facts);
                if (MuseumFixturePolicy.shownStage(piece.sticky(), now, context.record().stage(stageKey(piece, place.roomId()))) <= 0) {
                    continue;
                }
                double[] p = specimenPoint(piece.specimen(), place);
                out.add(new Object[] {piece.specimen().model(), p[0], p[1], p[2]});
            }
        }
        return out;
    }

    /**
     * m2-fix-packs review: the still props of a specimen set piece's model in this interior that stand at no point
     * this plan wants (neither a set piece's nor a specimen seat's): the bear left behind when the Field Lodge moved
     * (a spine change, a new room order, fewer rooms allowed) or when a non-sticky piece fell back. ShowSpecimen's
     * sweep leaves set-piece models alone, so this is the only thing that removes them. Interior thread; only stills
     * whose sections are in memory are seen, a parked one is swept when it wakes. Returns how many were removed.
     */
    static int sweepSpecimenStrays(@Nonnull MuseumShow.Context context, @Nonnull MuseumFixturePolicy.Facts facts) {
        MuseumPlanGenerator.Generated made = MuseumPlanGenerator.generated();
        if (context.plan().isEmpty() || made == null || made.plan() != context.plan()) {
            return 0;
        }
        // Only this mod's own pieces name the models swept: a stranger's piece naming a figure's or a posed display's
        // model must never make this remove them (they are non-NPC PersistentModel entities too).
        Set<String> models = new HashSet<>();
        for (MuseumFixturePolicy.ReadPiece read : readPieces) {
            if (packOf(read.piece().id()) == null && read.piece().specimen() != null && !read.piece().specimen().model().isBlank()) {
                models.add(read.piece().specimen().model());
            }
        }
        if (models.isEmpty()) {
            return 0;
        }
        List<Object[]> wanted = new ArrayList<>(wantedSpecimenPoints(context, facts));
        for (com.hexvane.aetherhaven.museum.show.ShowSpecimen.Wanted want : com.hexvane.aetherhaven.museum.show.ShowSpecimen.wanted(context)) {
            wanted.add(new Object[] {want.model(), want.x(), want.y(), want.z()});
        }
        World world = context.interior();
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<com.hypixel.hytale.component.Ref<EntityStore>> strays = new ArrayList<>();
        List<String> where = new ArrayList<>();
        store.forEachChunk(
            com.hypixel.hytale.component.query.Query.and(
                com.hypixel.hytale.server.core.modules.entity.component.PersistentModel.getComponentType(),
                com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType()),
            (com.hypixel.hytale.component.ArchetypeChunk<EntityStore> chunk, com.hypixel.hytale.component.CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    if (chunk.getComponent(index, com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType()) != null) {
                        continue;
                    }
                    var persistent = chunk.getComponent(index, com.hypixel.hytale.server.core.modules.entity.component.PersistentModel.getComponentType());
                    var transform = chunk.getComponent(index, com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType());
                    if (persistent == null || transform == null || persistent.getModelReference() == null) {
                        continue;
                    }
                    String model = persistent.getModelReference().getModelAssetId();
                    if (model == null || !models.contains(model)) {
                        continue;
                    }
                    Vector3d at = transform.getPosition();
                    boolean claimed = false;
                    for (Object[] want : wanted) {
                        claimed |= model.equals(want[0]) && Math.abs(at.x - (double) want[1]) <= 0.6 && Math.abs(at.y - (double) want[2]) <= 0.6
                            && Math.abs(at.z - (double) want[3]) <= 0.6;
                    }
                    if (!claimed) {
                        strays.add(chunk.getReferenceTo(index));
                        where.add(String.format(java.util.Locale.ROOT, "%s at %.2f,%.2f,%.2f", model, at.x, at.y, at.z));
                    }
                }
            });
        int removed = 0;
        for (int i = 0; i < strays.size(); i++) {
            if (strays.get(i).isValid()) {
                store.removeEntity(strays.get(i), com.hypixel.hytale.component.RemoveReason.REMOVE);
                removed++;
                LOG.atInfo().log("Museum: set-piece specimen %s stands at no point this plan wants and is removed", where.get(i));
            }
        }
        return removed;
    }

    // ---------------------------------------------------------------- m2-fix-packs 5a: the Wing Sign seen from the hall

    static final String WING_SIGN = "Aetherhaven_Museum_Wing_Sign";
    static final String SIGNS_PIECE = "core_signs";

    /**
     * Where a room's hall-side sign stands: the free band of air above the doorway's lintel on the HALL side (hall bay
     * cells: the pilaster layer one in from the hall wall, five up from the floor; every bay is the same prefab, turned
     * with its arm), the 3-wide Wing Sign over the doorway's three cells turned to face the hall, and the wing's
     * emblem in the free cell at each end of the band.
     *
     * @param anchor   the sign's anchor cell (its footprint covers the three cells over the doorway)
     * @param cells    the three cells the sign covers
     * @param rotation its block turn (the hall-facing side)
     * @param emblems  the two emblem cells, either side of the sign
     * @param emblem   the wing's emblem block id ({@code Aetherhaven_Museum_Wing_Emblem_<Wing>})
     */
    record HallSign(@Nonnull String roomId, @Nonnull String wingId, @Nonnull int[] anchor, @Nonnull List<int[]> cells, int rotation,
        @Nonnull List<int[]> emblems, @Nonnull String emblem) {}

    /** The hall-side sign of every wing room of the server's own plan; empty for any other plan (a check's stub plan). */
    @Nonnull
    static List<HallSign> hallSignsOf(@Nonnull MuseumPlanGenerator.Plan plan) {
        MuseumPlanGenerator.Generated made = MuseumPlanGenerator.generated();
        if (made == null || made.plan() != plan) {
            return List.of();
        }
        List<HallSign> out = new ArrayList<>();
        List<String> facings = List.of("south", "east", "north", "west");
        for (MuseumPlanGenerator.Room room : plan.rooms()) {
            int[] door = made.doors().get(room.id());
            if (door == null || "*".equals(room.wingId()) || room.wingId().isBlank()) {
                continue;
            }
            int ox = door[3], oz = door[4];
            int ax = ox == 0 ? 1 : 0, az = oz == 0 ? 1 : 0;
            int x = door[0] + 2 * ox, y = door[1] + 5, z = door[2] + 2 * oz;
            String facing = ox > 0 ? "east" : ox < 0 ? "west" : oz > 0 ? "south" : "north";
            int rotation = facings.indexOf(facing);
            List<int[]> cells = List.of(new int[] {x - ax, y, z - az}, new int[] {x, y, z}, new int[] {x + ax, y, z + az});
            java.util.Set<Long> band = new java.util.HashSet<>();
            for (int[] c : cells) {
                band.add(((long) (c[0] + 4096) << 40) | ((long) (c[1] + 4096) << 20) | (c[2] + 4096));
            }
            int[] anchor = null;
            for (int[] candidate : cells) {
                java.util.Set<Long> covered = new java.util.HashSet<>();
                for (MuseumFixturePolicy.Cell cell : footprint(WING_SIGN, rotation, candidate[0], candidate[1], candidate[2])) {
                    covered.add(((long) (cell.x() + 4096) << 40) | ((long) (cell.y() + 4096) << 20) | (cell.z() + 4096));
                }
                if (covered.equals(band)) {
                    anchor = candidate;
                    break;
                }
            }
            if (anchor == null) {
                continue;
            }
            String wing = room.wingId();
            // hkmuseum: a pack wing may name its own emblem block ("emblemBlock" in its Wings file); else the core's name.
            MuseumWing known = MuseumCatalog.current().wing(wing);
            String emblem = known != null ? known.emblemBlockOrDefault() : MuseumWing.coreEmblemBlock(wing);
            out.add(new HallSign(room.id(), wing, anchor, cells, rotation,
                List.of(new int[] {x - 2 * ax, y, z - 2 * az}, new int[] {x + 2 * ax, y, z + 2 * az}), emblem));
        }
        return out;
    }

    /** The sign block a room's hall sign shows now: the stage of {@code core_signs} in that room, as inside it. */
    @Nonnull
    static String hallSignBlock(@Nonnull MuseumShow.Context context, @Nonnull MuseumFixturePolicy.Facts facts, @Nonnull HallSign sign) {
        for (MuseumFixturePolicy.ReadPiece read : readPieces) {
            MuseumSetPiece piece = read.piece();
            if (!SIGNS_PIECE.equals(piece.id()) || piece.blocks().isEmpty()) {
                continue;
            }
            int now = MuseumFixturePolicy.stage(piece.when(), read.stages(), sign.roomId(), sign.wingId(), facts);
            int stage = MuseumFixturePolicy.shownStage(piece.sticky(), now, context.record().stage(stageKey(piece, sign.roomId())));
            return stage <= 0 ? (read.base() != null ? read.base() : WING_SIGN) : piece.blocks().get(Math.min(stage, piece.blocks().size()) - 1);
        }
        return WING_SIGN;
    }

    /** Every block id the hall sign may show (its family), so a stage change replaces the one before. */
    @Nonnull
    static List<String> hallSignFamily() {
        for (MuseumFixturePolicy.ReadPiece read : readPieces) {
            if (SIGNS_PIECE.equals(read.piece().id())) {
                return read.family();
            }
        }
        return List.of(WING_SIGN);
    }

    /**
     * Interior thread. Writes each room's hall-side sign and emblems where the cells are free (air, or already the sign
     * or the emblem); a cell holding anything else is left alone and the sign is not written there. Returns the cells
     * written.
     */
    static int hallSigns(@Nonnull MuseumShow.Context context, @Nonnull MuseumFixturePolicy.Facts facts) {
        World world = context.interior();
        List<String> family = hallSignFamily();
        int written = 0;
        for (HallSign sign : hallSignsOf(context.plan())) {
            boolean free = true;
            for (int[] c : sign.cells()) {
                if (!awake(world, c[0], c[1], c[2])) {
                    free = false;
                    break;
                }
                String standing = blockAt(world, c[0], c[1], c[2]);
                free &= standing == null || family.contains(standing);
            }
            if (!free) {
                continue;
            }
            written += place(world, hallSignBlock(context, facts, sign), sign.rotation(), sign.anchor()[0], sign.anchor()[1], sign.anchor()[2], family);
            if (BlockType.getAssetMap().getIndex(sign.emblem()) < 0) {
                continue; // a pack wing with no emblem block of this name
            }
            for (int[] c : sign.emblems()) {
                String standing = awake(world, c[0], c[1], c[2]) ? blockAt(world, c[0], c[1], c[2]) : "?";
                if (standing == null || sign.emblem().equals(standing)) {
                    written += place(world, sign.emblem(), sign.rotation(), c[0], c[1], c[2], List.of(sign.emblem()));
                }
            }
        }
        return written;
    }

    /** Interior thread. Makes one piece in one room show {@code stage}. Returns the cells written. */
    static int apply(@Nonnull MuseumShow.Context context, @Nonnull MuseumFixturePolicy.ReadPiece read, @Nonnull Placement place, int stage) {
        MuseumSetPiece piece = read.piece();
        World world = context.interior();
        int writes = 0;
        if (read.scans()) {
            String wanted = stage <= 0 ? read.base() : piece.blocks().get(Math.min(stage, piece.blocks().size()) - 1);
            for (int[] at : scan(world, context.plan().signature(), read, place)) {
                writes += place(world, wanted, at[3], at[0], at[1], at[2], read.family());
            }
            return writes;
        }
        if (piece.cell() != null && !piece.blocks().isEmpty() && (stage > 0 || read.base() != null)) {
            // With a base (the block the prefab holds there, a Bay Lamp or a Set Plaque) the piece swaps it and keeps
            // the turn the paste gave it; stage 0 puts the base back.
            List<String> family = read.family();
            int[] cell = place.cell(piece.cell()[0], piece.cell()[1], piece.cell()[2]);
            String wanted = stage <= 0 ? read.base() : piece.blocks().get(Math.min(stage, piece.blocks().size()) - 1);
            int[] state = stateAt(world, cell[0], cell[1], cell[2]);
            String standing = blockAt(world, cell[0], cell[1], cell[2]);
            int rotation = standing != null && family.contains(standing) && state[1] == 0 ? state[0]
                : facingRotation(piece.facing(), place.rotation());
            writes += place(world, wanted, rotation, cell[0], cell[1], cell[2], family);
        }
        for (int s = 0; s < Math.min(stage, piece.writes().size()); s++) {
            for (MuseumSetPiece.Write write : piece.writes().get(s)) {
                int[] cell = place.cell(write.x(), write.y(), write.z());
                if (!writes(piece, place, cell)) {
                    continue; // m2-fix-packs: a pack's write outside its room's box (logged once by the plan)
                }
                if (write.fluid() != null) {
                    // m2-glue2: a basin or a cascade. Written into the fluid section the way a habitat's water is
                    // (it never flows in the void interior); the cell must be awake and hold no block.
                    writes += writeFluid(world, write.fluid(), cell[0], cell[1], cell[2]);
                    continue;
                }
                // A write replaces whatever single block stands there (setBlockByKey, as designed).
                String standing = blockAt(world, cell[0], cell[1], cell[2]);
                List<String> family = standing == null || standing.equals(write.block()) ? List.of(write.block()) : List.of(write.block(), standing);
                writes += place(world, write.block(), writeRotation(write, place.rotation()), cell[0], cell[1], cell[2], family);
            }
        }
        if (piece.specimen() != null && stage > 0) {
            writes += showSpecimen(world, piece, place);
        }
        return writes;
    }

    /** Where a specimen piece's still stands in the world at this placement: {x, y, z}. */
    @Nonnull
    static double[] specimenPoint(@Nonnull MuseumSetPiece.Specimen specimen, @Nonnull Placement place) {
        double[] turned = MuseumPlanGenerator.turnPoint(place.rotation(), specimen.x(), specimen.z());
        return new double[] {place.x() + turned[0], place.y() + specimen.y(), place.z() + turned[1]};
    }

    /** How many still props of this model stand within 0.6 of the point (ShowSpecimen's own nearness). Interior thread. */
    static int stillsNear(@Nonnull World world, @Nonnull String model, double x, double y, double z) {
        int found = 0;
        for (String still : com.hexvane.aetherhaven.museum.show.ShowSpecimen.allStills(world)) {
            int at = still.lastIndexOf('@');
            if (at < 0 || !still.substring(0, at).equals(model)) {
                continue;
            }
            String[] p = still.substring(at + 1).split(",");
            if (p.length == 3 && Math.abs(Double.parseDouble(p[0]) - x) <= 0.6 && Math.abs(Double.parseDouble(p[1]) - y) <= 0.6
                && Math.abs(Double.parseDouble(p[2]) - z) <= 0.6) {
                found++;
            }
        }
        return found;
    }

    /**
     * m2-fix-packs (point 5b): a specimen set piece (the Field Lodge's bear) through ShowSpecimen's public recipe. The
     * point and yaw are the file's, written for a west room, turned with the room. Interior thread. Spawns only when
     * the point's section has its entities in the store (else the next reconcile after a wake does it, and a still
     * parked in a sleeping section is never doubled) and no still of that model already stands within 0.6 of it.
     * ShowSpecimen's sweep leaves a set piece's model alone; {@link #sweepSpecimenStrays} removes one left behind.
     * Returns 1 when it spawned one.
     */
    static int showSpecimen(@Nonnull World world, @Nonnull MuseumSetPiece piece, @Nonnull Placement place) {
        MuseumSetPiece.Specimen specimen = piece.specimen();
        if (specimen == null || specimen.model().isBlank()) {
            return 0;
        }
        double[] point = specimenPoint(specimen, place);
        double x = point[0], y = point[1], z = point[2];
        if (!writes(piece, place, new int[] {(int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)})
            || !MuseumDisplayService.entitiesAwake(world, x, y, z)) {
            return 0;
        }
        // m2-play-code: a mounted beast is a specimen, the static model with no Idle; one an older jar stood with its
        // animation sets is taken away here and stood up again static.
        // A posed statue is meant to play its Idle (its held pose); only a mounted beast is put back static.
        int animated = specimen.posed() ? 0 : com.hexvane.aetherhaven.museum.show.ShowSpecimen.removeAnimatedNear(world, specimen.model(), x, y, z);
        if (animated > 0) {
            LOG.atInfo().log("Museum: set piece %s: %s animated %s replaced by the static model", piece.id(), animated, specimen.model());
        }
        if (stillsNear(world, specimen.model(), x, y, z) > 0) {
            return 0;
        }
        float yaw = (float) ((((specimen.yawDegrees() + 90.0 * place.rotation()) % 360.0) + 360.0) % 360.0);
        float scale = specimen.scale() > 0 ? (float) specimen.scale() : 1f;
        boolean spawned = com.hexvane.aetherhaven.museum.show.ShowSpecimen.spawnStill(world, specimen.model(), x, y, z, 0f, yaw, 0f, scale, !specimen.posed()) != null;
        if (spawned) {
            LOG.atInfo().log("Museum: set piece %s stood %s at %.2f,%.2f,%.2f yaw %.0f scale %.2f", piece.id(), specimen.model(), x, y, z, yaw, scale);
        }
        return spawned ? 1 : 0;
    }

    /**
     * m2-glue2: the turn a written block gets. A block that can be turned about the upright axis (a Tank Lamp, a
     * lantern on a wall) is turned with its room, from the facing its write names (south when it names none); a
     * block that cannot (a cube of stone, a slab, a fire) keeps turn 0.
     */
    static int writeRotation(@Nonnull MuseumSetPiece.Write write, int roomRotation) {
        int id = BlockType.getAssetMap().getIndex(write.block());
        BlockType type = id < 0 ? null : BlockType.getAssetMap().getAsset(id);
        var variant = type == null ? null : type.getVariantRotation();
        // Only a block that may be turned about the upright axis: NESW, UpDownNESW or All. A slab (UpDown), a pipe
        // and a plain cube keep turn 0.
        if (variant != com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation.NESW
            && variant != com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation.UpDownNESW
            && variant != com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation.All) {
            return 0;
        }
        return facingRotation(write.facing() == null ? "south" : write.facing(), roomRotation);
    }

    /** Interior thread. One fluid cell of a set piece; returns 1 when it was written, 0 when it stood or cannot be written. */
    private static int writeFluid(@Nonnull World world, @Nonnull String fluidId, int x, int y, int z) {
        int fluid = com.hypixel.hytale.server.core.asset.type.fluid.Fluid.getAssetMap().getIndex(fluidId);
        if (fluid <= 0 || !awake(world, x, y, z)) {
            return 0;
        }
        Seen seen = seen(world, x, y, z);
        // Water stands in an empty cell or among plants (reeds, moss, seaweed); never inside any other block.
        BlockType standing = seen == null || seen.id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(seen.id);
        if (seen == null || (standing != null && !standing.getId().startsWith("Plant_"))) {
            return 0;
        }
        if (fluidAt(world, x, y, z) == fluid) {
            return 0;
        }
        ConstructionPasteOps.applyPrefabFluidForCell(world, x, y, z, fluid, 1);
        return 1;
    }

    /** Interior thread. The fluid id at a cell, 0 for none or not loaded. For the engine and the checks. */
    public static int fluidAt(@Nonnull World world, int x, int y, int z) {
        var section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null) {
            return 0;
        }
        var fluids = world.getChunkStore().getStore().getComponent(section, com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection.getComponentType());
        return fluids == null ? 0 : fluids.getFluidId(x, y, z);
    }

    /**
     * The block turn of a written facing in a turned room: south 0, east 1, north 2, west 3 plus the room's quarter
     * turns. UNPROVED for a facing that is not null; no core piece names one (the fossil keeps the turn that stands).
     */
    static int facingRotation(@Nullable String facing, int roomRotation) {
        if (facing == null) {
            return Math.floorMod(roomRotation, 4);
        }
        int index = List.of("south", "east", "north", "west").indexOf(facing);
        return Math.floorMod(Math.max(0, index) + roomRotation, 4);
    }

    /** Interior thread. Origin cells (x, y, z, turn) inside a room's box that hold a block of the piece's family. */
    @Nonnull
    private static List<int[]> scan(@Nonnull World world, @Nonnull String signature, @Nonnull MuseumFixturePolicy.ReadPiece read, @Nonnull Placement place) {
        int[] box = place.box();
        if (box == null) {
            return List.of();
        }
        String key = world.getName() + "|" + signature + "|" + place.roomId() + "|" + read.piece().id();
        List<int[]> cached = scanned.get(key);
        if (cached != null) {
            return cached;
        }
        List<String> family = read.family();
        List<int[]> found = new ArrayList<>();
        boolean allLoaded = true;
        for (int x = box[0]; x <= box[3]; x++) {
            for (int y = box[1]; y <= box[4]; y++) {
                for (int z = box[2]; z <= box[5]; z++) {
                    Seen seen = seenAwake(world, x, y, z);
                    if (seen == null) {
                        allLoaded = false;
                        continue;
                    }
                    if (seen.block != null && seen.filler == 0 && family.contains(seen.block)) {
                        found.add(new int[] {x, y, z, seen.rotation});
                    }
                }
            }
        }
        List<int[]> result = List.copyOf(found);
        if (allLoaded) {
            scanned.put(key, result);
            // m2-glue2: a room of no wing (the Receiving Room, back of house) hangs no banner and no sign by design.
            if (result.isEmpty() && place.wingId() != null) {
                LOG.atWarning().log("Museum: set piece %s found no %s inside room %s; that room shows none",
                    read.piece().id(), read.base(), place.roomId());
            }
        }
        return result;
    }

    /** Interior thread. A burst and a sound where a piece just rose during a placing; the fossil keeps its own line. */
    private static void celebrate(
        @Nonnull World interior, @Nonnull MuseumFixturePolicy.ReadPiece read, @Nonnull Placement place, int stage, @Nullable int[] scanned
    ) {
        MuseumSetPiece piece = read.piece();
        int[] at = scanned != null ? new int[] {scanned[0], scanned[1], scanned[2]}
            : piece.cell() != null ? place.cell(piece.cell()[0], piece.cell()[1], piece.cell()[2])
            : !piece.writes().isEmpty() && !piece.writes().get(Math.min(stage, piece.writes().size()) - 1).isEmpty()
                ? place.cell(piece.writes().get(Math.min(stage, piece.writes().size()) - 1).get(0).x(),
                    piece.writes().get(Math.min(stage, piece.writes().size()) - 1).get(0).y(),
                    piece.writes().get(Math.min(stage, piece.writes().size()) - 1).get(0).z())
                : null;
        if (at == null) {
            return;
        }
        Store<EntityStore> store = interior.getEntityStore().getStore();
        try {
            for (int i = 0; i < 4; i++) {
                ParticleUtil.spawnParticleEffect(BURST, new Vector3d(at[0] + 0.5 + (i % 2 == 0 ? -0.8 : 0.8), at[1] + 0.8 + i * 0.5, at[2] + 0.5), store);
            }
            // m2-sense REQUEST 2: a set sealed gets its seal at the plaque, a wing made whole its own fanfare.
            if (piece.when().setComplete() != null
                && com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem.getAssetMap().getAsset(SEAL) != null) {
                ParticleUtil.spawnParticleEffect(SEAL, new Vector3d(at[0] + 0.5, at[1] + 0.5, at[2] + 0.5), store);
            }
            int sound = SoundEvent.getAssetMap().getIndex(piece.when().wingComplete() != null ? WING_FANFARE : SET_FANFARE);
            if (sound < 0) {
                sound = SoundEvent.getAssetMap().getIndex(SET_FANFARE);
            }
            if (sound < 0) {
                sound = SoundEvent.getAssetMap().getIndex(AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
            }
            if (sound >= 0) {
                SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, at[0] + 0.5, at[1] + 1.0, at[2] + 0.5, 1.0f, 1.0f, store);
            }
        } catch (RuntimeException e) {
            LOG.atFine().log("Museum: the set piece moment could not play");
        }
        if (FOSSIL_ID.equals(piece.id()) && stage >= 2) {
            Message line = Message.translation(MuseumFixturePolicy.chatKey(stage));
            for (PlayerRef player : interior.getPlayerRefs()) {
                player.sendMessage(line);
            }
        }
    }

    public static final String FOSSIL_ID = "core_fossil";
    /** The first museum's catalogue, which an old save's fossil high-water is counted against (DESIGN 4.4). */
    static final int OLD_CATALOGUE = 124;
    private static final String SET_FANFARE = "Aetherhaven_Museum_Set_Fanfare";
    private static final String WING_FANFARE = "Aetherhaven_Museum_Wing_Fanfare";
    private static final String SEAL = "Aetherhaven_Museum_Seal";

    /** A banner by a wing's doorway, read from the wing module's prefab: its origin cell and turn. */
    public record Banner(@Nonnull String wingId, int x, int y, int z, int rotation, @Nonnull String moduleId) {}

    /** What the record asks for. */
    public record Want(int stage, int shown, int total, @Nonnull Set<String> completeWings) {}

    /** What one pass found and did. {@code foundStage} is the stage standing before (0 for none). */
    public record Outcome(int foundStage, int stage, int fossilWrites, int bannerWrites, int bannersUnfurled, int bannersTotal) {}

    /** Plugin setup, called at the end of {@link MuseumBootstrap#register}. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        AetherhavenTestCommand.addFeatureCheck(new MuseumFixtureCheck());
        AetherhavenTestCommand.addFeatureCheck(new MuseumFixtureCheck.After());
        AetherhavenTestCommand.addFeatureCheck(new MuseumFixtureCheck.SetPieces());
        MuseumShows.setPieceStep(context -> step(context));
    }

    /**
     * Any thread. Makes the fixtures of a town's loaded interior match its record; completes when they do. Never
     * completes exceptionally: opening the galleries waits on it, and a fixture that cannot be set must not keep the
     * town out of its Museum (the next open tries again).
     */
    @Nonnull
    static CompletableFuture<Void> refresh(@Nonnull World home, @Nonnull World interior, @Nonnull UUID townId) {
        if (!MuseumPlanGenerator.current().isEmpty()) {
            // Museum 2: the plan's reconcile runs the set piece step; one writer of the dais and the banners.
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Outcome> started;
        try {
            started = pass(home, interior, townId, false);
        } catch (RuntimeException e) {
            started = CompletableFuture.failedFuture(e);
        }
        // Bounded: a room that never wakes must not hold the Door's open forever. A pass that finishes after this
        // still writes the right state (it carries its own ticket).
        return started.toCompletableFuture().orTimeout(REFRESH_TIMEOUT_SECONDS, TimeUnit.SECONDS).handle((outcome, error) -> {
            if (error != null) {
                LOG.atWarning().withCause(error).log("Museum fixtures could not be set in %s; the next open tries again", interior.getName());
            }
            return null;
        });
    }

    /** Room thread, right after exhibits went on show there. {@code completed} holds the wings this donation finished. */
    static void afterDonation(@Nonnull World room, @Nonnull List<MuseumWing> completed) {
        if (!MuseumPlanGenerator.current().isEmpty()) {
            return;
        }
        UUID townId = MuseumInteriorService.townIdOf(room);
        World home = townId == null ? null : MuseumInteriorService.homeOf(townId);
        if (home == null) {
            return;
        }
        // Never joined here: the pass hops to the home thread and comes back to this room later. A world that no
        // longer takes tasks throws from execute; that must never reach the donation that called us.
        try {
            pass(home, room, townId, true).whenComplete((outcome, error) -> {
                if (error != null) {
                    LOG.atWarning().withCause(error).log("Museum fixtures could not catch up in %s", room.getName());
                }
            });
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum fixtures could not start catching up in %s", room.getName());
        }
    }

    /** Any thread. One pass; {@code celebrate} marks a stage raised by a donation with a burst, a line and a log entry. */
    @Nonnull
    public static CompletableFuture<Outcome> pass(@Nonnull World home, @Nonnull World interior, @Nonnull UUID townId, boolean celebrate) {
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        // The ticket is taken on the home thread together with the record read, so tickets follow the record's order.
        // A pass whose read is older than one already applied in the room is stale (a donation landed while it was
        // waking the room) and writes nothing; otherwise it would step the fossil back and the next pass would
        // celebrate the same stage twice.
        return CompletableFuture.supplyAsync(() -> new Ticketed(ORDER.ticket(), want(home, townId)), home)
            .thenCompose(read -> MuseumDisplayService.wake(interior, wakeCells(layout)).thenApply(ignored -> read))
            .thenCompose(read -> CompletableFuture.supplyAsync(() -> {
                if (!ORDER.admit(townId, read.ticket())) {
                    return new Outcome(0, read.want().stage(), 0, 0, 0, 0);
                }
                return applyNow(interior, layout, read.want());
            }, interior))
            .thenCompose(outcome -> {
                if (!celebrate || outcome.foundStage() < 1 || outcome.stage() <= outcome.foundStage() || outcome.fossilWrites() == 0) {
                    return CompletableFuture.completedFuture(outcome);
                }
                return CompletableFuture.runAsync(() -> cheer(interior, layout, outcome.stage()), interior)
                    .thenCompose(ignored -> CompletableFuture.runAsync(() -> logStage(home, townId, outcome.stage()), home))
                    .thenApply(ignored -> outcome);
            });
    }

    // ------------------------------------------------------------------------------------------------ the record

    /** Home world thread. What the town record asks the galleries to show, against the catalog as it is now. */
    @Nonnull
    public static Want want(@Nonnull World home, @Nonnull UUID townId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
        return want(town == null ? null : town.peekMuseum(), MuseumCatalog.current());
    }

    /** Pure. Counts against the catalog (not the stored completed flag), so a wing that gained an exhibit furls again. */
    @Nonnull
    public static Want want(@Nullable TownMuseum museum, @Nonnull MuseumCatalog catalog) {
        int shown = 0;
        int total = 0;
        Set<String> complete = new HashSet<>();
        for (MuseumWing wing : catalog.wings()) {
            total += wing.exhibits().size();
            shown += MuseumPolicy.donatedCount(museum, wing);
            if (!wing.exhibits().isEmpty() && MuseumPolicy.complete(museum, wing)) {
                complete.add(wing.id());
            }
        }
        return new Want(MuseumFixturePolicy.stage(shown, total, thresholds()), shown, total, Set.copyOf(complete));
    }

    @Nonnull
    public static List<Double> thresholds() {
        List<Double> loaded = thresholds;
        if (loaded != null) {
            return loaded;
        }
        ClassLoader loader = MuseumFixtures.class.getClassLoader();
        try (InputStream in = loader.getResourceAsStream(CONFIG);
             Reader reader = in == null ? null : new InputStreamReader(in, StandardCharsets.UTF_8)) {
            loaded = MuseumFixturePolicy.parseThresholds(reader);
        } catch (Exception e) {
            LOG.atWarning().withCause(e).log("Museum fixtures: %s could not be read, using the default thresholds", CONFIG);
            loaded = MuseumFixturePolicy.DEFAULT_THRESHOLDS;
        }
        thresholds = loaded;
        return loaded;
    }

    // ------------------------------------------------------------------------------------------------ the layout

    /** The banners of every wing, read once per layout from the wing modules' prefabs (read only). */
    @Nonnull
    public static List<Banner> banners(@Nonnull MuseumInteriorLayout layout) {
        if (bannerLayout == layout) {
            return banners;
        }
        List<Banner> found = new ArrayList<>();
        int furled = BlockType.getAssetMap().getIndex(MuseumFixturePolicy.BANNER_FURLED);
        int unfurled = BlockType.getAssetMap().getIndex(MuseumFixturePolicy.BANNER_UNFURLED);
        // Kept for the layout only when every wing module was read: a prefab that could not be read this time is
        // tried again on the next pass instead of leaving its wing's banners unset until the next reload.
        boolean everyModuleRead = furled >= 0 && unfurled >= 0;
        for (MuseumInteriorLayout.Module module : layout.modules()) {
            if (module.wingId() == null) {
                continue;
            }
            try {
                IPrefabBuffer prefab = PrefabResolveUtil.resolvePrefabBuffer(module.prefab());
                if (prefab == null) {
                    everyModuleRead = false;
                    continue;
                }
                // m2-plan REQUEST 1: a room is read with the turn it was pasted with, or a turned room's banners are
                // looked for (and written) at unturned cells.
                ConstructionPrefabSequence sequence = ConstructionPasteOps.buildSequence(prefab, module.yaw());
                for (ConstructionPasteOps.PendingBlock block : sequence.pendingBlocks()) {
                    if (block.filler() != FillerBlockUtil.NO_FILLER || block.blockId() == 0) {
                        continue;
                    }
                    if (block.blockId() == furled || block.blockId() == unfurled) {
                        found.add(new Banner(module.wingId(), module.x() + block.x(), module.y() + block.y(), module.z() + block.z(), block.blockRotation(), module.id()));
                    }
                }
            } catch (RuntimeException e) {
                everyModuleRead = false;
                LOG.atWarning().withCause(e).log("Museum fixtures: banners of module %s could not be read", module.id());
            }
        }
        List<Banner> result = List.copyOf(found);
        if (everyModuleRead) {
            banners = result;
            bannerLayout = layout;
        }
        return result;
    }

    /** Any thread. Loads and keeps ticking every chunk section the fixtures are in. */
    @Nonnull
    public static CompletableFuture<Void> wake(@Nonnull World interior, @Nonnull MuseumInteriorLayout layout) {
        return MuseumDisplayService.wake(interior, wakeCells(layout));
    }

    /**
     * Interior thread. Null when the dais and every banner stand exactly as {@code want} asks (every cell's id, turn
     * and filler, and no stray fixture cell); otherwise what is wrong. Reads the world only.
     */
    @Nullable
    public static String mismatch(@Nonnull World interior, @Nonnull MuseumInteriorLayout layout, @Nonnull Want want) {
        MuseumFixturePolicy.Reader3 reader = (cx, cy, cz) -> {
            Seen seen = seen(interior, cx, cy, cz);
            return seen == null ? null : new MuseumFixturePolicy.Seen(seen.block, seen.rotation, seen.filler);
        };
        int[] dais = layout.fossilDais();
        if (dais != null) {
            String block = MuseumFixturePolicy.fossilBlock(want.stage());
            List<MuseumFixturePolicy.Cell> cells = footprint(block, 0, dais[0], dais[1], dais[2]);
            List<String> family = new ArrayList<>();
            for (int stage = 1; stage <= MuseumFixturePolicy.FOSSIL_STAGES; stage++) {
                family.add(MuseumFixturePolicy.fossilBlock(stage));
            }
            if (!MuseumFixturePolicy.standsRight(block, 0, cells, cells, family::contains, reader)) {
                return "the dais holds " + blockAt(interior, dais[0], dais[1], dais[2]) + ", expected " + block + " in all " + cells.size() + " cells";
            }
        }
        for (Banner banner : banners(layout)) {
            String block = want.completeWings().contains(banner.wingId()) ? MuseumFixturePolicy.BANNER_UNFURLED : MuseumFixturePolicy.BANNER_FURLED;
            List<MuseumFixturePolicy.Cell> cells = footprint(block, banner.rotation(), banner.x(), banner.y(), banner.z());
            List<MuseumFixturePolicy.Cell> scan = new ArrayList<>(cells);
            scan.addAll(footprint(MuseumFixturePolicy.BANNER_FURLED, banner.rotation(), banner.x(), banner.y(), banner.z()));
            scan.addAll(footprint(MuseumFixturePolicy.BANNER_UNFURLED, banner.rotation(), banner.x(), banner.y(), banner.z()));
            if (!MuseumFixturePolicy.standsRight(block, banner.rotation(), cells, scan,
                List.of(MuseumFixturePolicy.BANNER_FURLED, MuseumFixturePolicy.BANNER_UNFURLED)::contains, reader)) {
                return "the " + banner.wingId() + " banner at " + banner.x() + " " + banner.y() + " " + banner.z() + " holds "
                    + blockAt(interior, banner.x(), banner.y(), banner.z()) + " / " + blockAt(interior, banner.x(), banner.y() + 1, banner.z())
                    + ", expected " + block;
            }
        }
        return null;
    }

    @Nonnull
    private static List<int[]> wakeCells(@Nonnull MuseumInteriorLayout layout) {
        List<int[]> cells = new ArrayList<>();
        int[] dais = layout.fossilDais();
        if (dais != null) {
            cells.addAll(MuseumDisplayService.sectionCells(dais[0] - 2, dais[1] - 1, dais[2] - 2, dais[0] + 3, dais[1] + 4, dais[2] + 3));
        }
        for (Banner banner : banners(layout)) {
            cells.addAll(MuseumDisplayService.sectionCells(banner.x() - 1, banner.y() - 1, banner.z() - 1, banner.x() + 1, banner.y() + 2, banner.z() + 1));
        }
        return cells;
    }

    // ------------------------------------------------------------------------------------------------ the blocks

    /** Interior thread. Makes the dais and every banner match {@code want} right now. The room must be awake. */
    @Nonnull
    public static Outcome applyNow(@Nonnull World interior, @Nonnull MuseumInteriorLayout layout, @Nonnull Want want) {
        int foundStage = 0;
        int fossilWrites = 0;
        int[] dais = layout.fossilDais();
        if (dais != null && BlockType.getAssetMap().getIndex(MuseumFixturePolicy.fossilBlock(want.stage())) >= 0) {
            Seen origin = seen(interior, dais[0], dais[1], dais[2]);
            foundStage = origin != null && origin.filler == 0 ? MuseumFixturePolicy.stageOf(origin.block) : 0;
            List<String> family = new ArrayList<>();
            for (int stage = 1; stage <= MuseumFixturePolicy.FOSSIL_STAGES; stage++) {
                family.add(MuseumFixturePolicy.fossilBlock(stage));
            }
            fossilWrites = place(interior, MuseumFixturePolicy.fossilBlock(want.stage()), 0, dais[0], dais[1], dais[2], family);
        }
        int bannerWrites = 0;
        int unfurled = 0;
        List<Banner> all = banners(layout);
        List<String> bannerFamily = List.of(MuseumFixturePolicy.BANNER_FURLED, MuseumFixturePolicy.BANNER_UNFURLED);
        for (Banner banner : all) {
            boolean complete = want.completeWings().contains(banner.wingId());
            unfurled += complete ? 1 : 0;
            String block = complete ? MuseumFixturePolicy.BANNER_UNFURLED : MuseumFixturePolicy.BANNER_FURLED;
            bannerWrites += place(interior, block, banner.rotation(), banner.x(), banner.y(), banner.z(), bannerFamily);
        }
        if (fossilWrites > 0 || bannerWrites > 0) {
            LOG.atInfo().log("Museum fixtures %s: stage %s (was %s, %s cells written), %s of %s banners unfurled (%s cells written)",
                interior.getName(), want.stage(), foundStage, fossilWrites, unfurled, all.size(), bannerWrites);
        }
        return new Outcome(foundStage, want.stage(), fossilWrites, bannerWrites, unfurled, all.size());
    }

    /** The cells a block fills when its origin is at x, y, z with this turn, origin first. Empty when unknown. */
    @Nonnull
    public static List<MuseumFixturePolicy.Cell> footprint(@Nonnull String blockKey, int rotation, int x, int y, int z) {
        int id = BlockType.getAssetMap().getIndex(blockKey);
        BlockType type = id < 0 ? null : BlockType.getAssetMap().getAsset(id);
        if (type == null) {
            return List.of();
        }
        List<MuseumFixturePolicy.Cell> cells = new ArrayList<>();
        cells.add(new MuseumFixturePolicy.Cell(x, y, z, 0));
        BlockBoundingBoxes hitbox = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (hitbox != null) {
            FillerBlockUtil.forEachFillerBlock(hitbox.get(rotation), (dx, dy, dz) -> {
                if (dx != 0 || dy != 0 || dz != 0) {
                    cells.add(new MuseumFixturePolicy.Cell(x + dx, y + dy, z + dz, FillerBlockUtil.pack(dx, dy, dz)));
                }
            });
        }
        return cells;
    }

    /** One cell as it is now: fixture block id (null for anything else), turn and filler; null when not loaded. */
    @Nullable
    private static Seen seen(@Nonnull World world, int x, int y, int z) {
        var section = ChunkSectionBlockUtil.blockSectionAt(world, x, y, z);
        if (section == null) {
            return null;
        }
        int id = section.get(x, y, z);
        BlockType type = id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
        return new Seen(type == null ? null : type.getId(), section.getRotationIndex(x, y, z), section.getFiller(x, y, z), id);
    }

    private record Seen(@Nullable String block, int rotation, int filler, int id) {}

    /**
     * Interior thread. Whether the chunk section holding a cell is in memory AND ticking (no {@code NonTicking}
     * marker), the state {@link MuseumDisplayService#wake} leaves it in. The engine never reads a cell to decide a
     * write, nor writes one, in a section that is not awake: it waits for the next reconcile after a wake instead.
     */
    private static boolean awake(@Nonnull World world, int x, int y, int z) {
        if (y < ChunkSectionBlockUtil.MIN_Y) {
            return false;
        }
        var chunks = world.getChunkStore();
        var ref = chunks.getChunkSectionReferenceAtBlock(x, y, z);
        return ref != null && ref.isValid()
            && !chunks.getStore().getArchetype(ref).contains(com.hypixel.hytale.server.core.universe.world.storage.ChunkStore.REGISTRY.getNonTickingComponentType());
    }

    /** {@link #seen} only in an awake section: null otherwise, so every caller treats it as not loaded. */
    @Nullable
    private static Seen seenAwake(@Nonnull World world, int x, int y, int z) {
        return awake(world, x, y, z) ? seen(world, x, y, z) : null;
    }

    /** Interior thread. The block id string standing at a cell, or null. For checks. */
    @Nullable
    public static String blockAt(@Nonnull World world, int x, int y, int z) {
        Seen seen = seen(world, x, y, z);
        return seen == null ? null : seen.block;
    }

    /** Interior thread. Turn and filler at a cell, {-1, -1} when not loaded. For checks. */
    @Nonnull
    public static int[] stateAt(@Nonnull World world, int x, int y, int z) {
        Seen seen = seen(world, x, y, z);
        return seen == null ? new int[] {-1, -1} : new int[] {seen.rotation, seen.filler};
    }

    /**
     * Interior thread. Stands {@code blockKey} with this turn at x, y, z: clears every cell of the old and new
     * footprints that holds a block of {@code family}, places the origin the way the paste places it, then writes any
     * filler cell the engine did not. Leaves cells holding anything else alone. Returns the cells written (0 when it
     * was already right).
     */
    public static int place(@Nonnull World world, @Nonnull String blockKey, int rotation, int x, int y, int z, @Nonnull List<String> family) {
        int id = BlockType.getAssetMap().getIndex(blockKey);
        BlockType type = id < 0 ? null : BlockType.getAssetMap().getAsset(id);
        if (type == null) {
            return 0;
        }
        if (!awake(world, x, y, z)) {
            // Review fix: never decide or write in a section that is not awake; the reconcile after the next wake does it.
            LOG.atFine().log("Museum fixtures: %s at %s %s %s waits for its section to wake", blockKey, x, y, z);
            return 0;
        }
        List<MuseumFixturePolicy.Cell> wanted = footprint(blockKey, rotation, x, y, z);
        LinkedHashMap<Long, MuseumFixturePolicy.Cell> scanMap = new LinkedHashMap<>();
        for (String other : family) {
            for (int turn : other.equals(blockKey) ? new int[] {rotation} : new int[] {rotation, 0}) {
                for (MuseumFixturePolicy.Cell cell : footprint(other, turn, x, y, z)) {
                    scanMap.putIfAbsent(key(cell), cell);
                }
            }
        }
        for (MuseumFixturePolicy.Cell cell : wanted) {
            scanMap.putIfAbsent(key(cell), cell);
        }
        List<MuseumFixturePolicy.Cell> scan = new ArrayList<>(scanMap.values());
        Predicate<String> inFamily = family::contains;
        MuseumFixturePolicy.Reader3 reader = (cx, cy, cz) -> {
            Seen seen = seenAwake(world, cx, cy, cz);
            return seen == null ? null : new MuseumFixturePolicy.Seen(seen.block, seen.rotation, seen.filler);
        };
        if (MuseumFixturePolicy.standsRight(blockKey, rotation, wanted, scan, inFamily, reader)) {
            return 0;
        }
        int writes = 0;
        // Fillers first, origin last, so nothing is left pointing at an origin that is already gone.
        for (int i = scan.size() - 1; i >= 0; i--) {
            MuseumFixturePolicy.Cell cell = scan.get(i);
            Seen seen = seenAwake(world, cell.x(), cell.y(), cell.z());
            if (seen != null && seen.block != null && inFamily.test(seen.block)) {
                ChunkSectionBlockUtil.setBlock(world, cell.x(), cell.y(), cell.z(), BlockType.EMPTY_ID, BlockType.EMPTY,
                    0, FillerBlockUtil.NO_FILLER, EXACT);
                writes++;
            }
        }
        Seen originNow = seenAwake(world, x, y, z);
        if (originNow == null || (originNow.id != BlockType.EMPTY_ID && (originNow.block == null || !inFamily.test(originNow.block)))) {
            LOG.atWarning().log("Museum fixtures: %s at %s %s %s is blocked by another block, left as it is", blockKey, x, y, z);
            return writes;
        }
        ChunkSectionBlockUtil.setBlock(world, x, y, z, id, type, rotation, FillerBlockUtil.NO_FILLER, ConstructionPasteOps.SET_BLOCK_SETTINGS_PLACE);
        writes++;
        for (MuseumFixturePolicy.Cell cell : wanted) {
            if (cell.filler() == 0) {
                continue;
            }
            Seen seen = seenAwake(world, cell.x(), cell.y(), cell.z());
            if (seen == null) {
                continue;
            }
            boolean right = blockKey.equals(seen.block) && seen.rotation == rotation && seen.filler == cell.filler();
            boolean free = seen.id == BlockType.EMPTY_ID || (seen.block != null && inFamily.test(seen.block));
            if (!right && free) {
                ChunkSectionBlockUtil.setBlock(world, cell.x(), cell.y(), cell.z(), id, type, rotation, cell.filler(), EXACT);
                writes++;
            }
        }
        return writes;
    }

    private static long key(MuseumFixturePolicy.Cell cell) {
        return ((long) (cell.x() & 0x1FFFFF) << 42) | ((long) (cell.y() & 0x1FFFFF) << 21) | (cell.z() & 0x1FFFFF);
    }

    // ------------------------------------------------------------------------------------------------ the moment

    /** Interior thread. A burst and a sound at the dais and a line to everyone in the galleries. */
    private static void cheer(@Nonnull World interior, @Nonnull MuseumInteriorLayout layout, int stage) {
        int[] dais = layout.fossilDais();
        Store<EntityStore> store = interior.getEntityStore().getStore();
        if (dais != null) {
            double cx = dais[0] + 1.0;
            double cz = dais[2] + 1.0;
            try {
                for (int i = 0; i < 4; i++) {
                    ParticleUtil.spawnParticleEffect(BURST, new Vector3d(cx + (i % 2 == 0 ? -1.2 : 1.2), dais[1] + 1.0 + i * 0.8, cz), store);
                }
            } catch (RuntimeException noBurst) {
                LOG.atFine().log("Museum fixtures: particle %s is not in this game", BURST);
            }
            try {
                int sound = SoundEvent.getAssetMap().getIndex(AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
                if (sound >= 0) {
                    SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, cx, dais[1] + 2.0, cz, 1.0f, 0.9f, store);
                }
            } catch (RuntimeException noSound) {
                LOG.atFine().log("Museum fixtures: the stage sound could not play");
            }
        }
        Message line = Message.translation(MuseumFixturePolicy.chatKey(stage));
        for (PlayerRef player : interior.getPlayerRefs()) {
            player.sendMessage(line);
        }
    }

    /** Home world thread. One town log line naming what was mounted. */
    private static void logStage(@Nonnull World home, @Nonnull UUID townId, int stage) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm.getTown(townId);
        if (town == null) {
            return;
        }
        long day = VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
        TownLogService.appendEntry(town, new TownLogEntry(day, MuseumFixturePolicy.logKey(stage), new LinkedHashMap<>()));
        tm.updateTown(town);
    }
}
