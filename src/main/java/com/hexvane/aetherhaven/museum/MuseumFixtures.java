package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.construction.ConstructionPrefabSequence;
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
    public static void reload(@Nonnull ClassLoader loader) {}

    /** Every set piece as last read, in file order. Never null. m2-plan reads it when it generates a plan. */
    @Nonnull
    public static List<MuseumSetPiece> setPieces() {
        return setPieces;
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
        return Settled.NONE;
    }

    /** A banner by a wing's doorway, read from the wing module's prefab: its origin cell and turn. */
    public record Banner(@Nonnull String wingId, int x, int y, int z, int rotation) {}

    /** What the record asks for. */
    public record Want(int stage, int shown, int total, @Nonnull Set<String> completeWings) {}

    /** What one pass found and did. {@code foundStage} is the stage standing before (0 for none). */
    public record Outcome(int foundStage, int stage, int fossilWrites, int bannerWrites, int bannersUnfurled, int bannersTotal) {}

    /** Plugin setup, called at the end of {@link MuseumBootstrap#register}. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        AetherhavenTestCommand.addFeatureCheck(new MuseumFixtureCheck());
        AetherhavenTestCommand.addFeatureCheck(new MuseumFixtureCheck.After());
    }

    /**
     * Any thread. Makes the fixtures of a town's loaded interior match its record; completes when they do. Never
     * completes exceptionally: opening the galleries waits on it, and a fixture that cannot be set must not keep the
     * town out of its Museum (the next open tries again).
     */
    @Nonnull
    static CompletableFuture<Void> refresh(@Nonnull World home, @Nonnull World interior, @Nonnull UUID townId) {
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
                ConstructionPrefabSequence sequence = ConstructionPasteOps.buildSequence(prefab, Rotation.None);
                for (ConstructionPasteOps.PendingBlock block : sequence.pendingBlocks()) {
                    if (block.filler() != FillerBlockUtil.NO_FILLER || block.blockId() == 0) {
                        continue;
                    }
                    if (block.blockId() == furled || block.blockId() == unfurled) {
                        found.add(new Banner(module.wingId(), module.x() + block.x(), module.y() + block.y(), module.z() + block.z(), block.blockRotation()));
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
            Seen seen = seen(world, cx, cy, cz);
            return seen == null ? null : new MuseumFixturePolicy.Seen(seen.block, seen.rotation, seen.filler);
        };
        if (MuseumFixturePolicy.standsRight(blockKey, rotation, wanted, scan, inFamily, reader)) {
            return 0;
        }
        int writes = 0;
        // Fillers first, origin last, so nothing is left pointing at an origin that is already gone.
        for (int i = scan.size() - 1; i >= 0; i--) {
            MuseumFixturePolicy.Cell cell = scan.get(i);
            Seen seen = seen(world, cell.x(), cell.y(), cell.z());
            if (seen != null && seen.block != null && inFamily.test(seen.block)) {
                ChunkSectionBlockUtil.setBlock(world, cell.x(), cell.y(), cell.z(), BlockType.EMPTY_ID, BlockType.EMPTY,
                    0, FillerBlockUtil.NO_FILLER, EXACT);
                writes++;
            }
        }
        Seen originNow = seen(world, x, y, z);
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
            Seen seen = seen(world, cell.x(), cell.y(), cell.z());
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
